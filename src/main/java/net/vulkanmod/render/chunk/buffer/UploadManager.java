package net.vulkanmod.render.chunk.buffer;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.vulkan.Synchronization;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.memory.buffer.StagingBuffer;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.queue.Queue;
import net.vulkanmod.vulkan.queue.TransferQueue;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkBufferMemoryBarrier;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkMemoryBarrier;

import java.nio.ByteBuffer;

import static org.lwjgl.vulkan.VK10.*;

public class UploadManager {
    public static UploadManager INSTANCE;

    public static void createInstance() {
        INSTANCE = new UploadManager();
    }

    public static final boolean ASYNC_SECTIONS = Boolean.parseBoolean(System.getProperty("vulkanmod.asyncSectionUploads", "true"));
    private Queue queue;
    private CommandPool.CommandBuffer commandBuffer;
    private boolean requiresFence;

    private final LongOpenHashSet dstBuffers = new LongOpenHashSet();
    private final ObjectArrayList<Runnable> completionCallbacks = new ObjectArrayList<>();

    public boolean submitUploads() {
        return submitUploads(false);
    }

    /** The asynchronous path runs after acquisition, so every semaphore has a consuming frame. */
    public void submitFrameUploads() {
        if (commandBuffer == null) return;
        boolean async = ASYNC_SECTIONS && !requiresFence && queue == DeviceManager.getGraphicsQueue();
        submitUploads(async);
        if (!async) Synchronization.INSTANCE.waitFences();
    }

    private boolean submitUploads(boolean async) {
        if (this.commandBuffer == null)
            return false;

        CommandPool.CommandBuffer submitted = this.commandBuffer;
        this.queue.submitCommands(submitted, async);
        this.commandBuffer = null;
        this.dstBuffers.clear();
        this.requiresFence = false;

        Runnable completionCallback = null;
        if (!this.completionCallbacks.isEmpty()) {
            ObjectArrayList<Runnable> callbacks = this.completionCallbacks.clone();
            this.completionCallbacks.clear();
            completionCallback = () -> callbacks.forEach(Runnable::run);
        }

        if (async) {
            Synchronization.INSTANCE.addSectionUpload(submitted);
            PerformanceProbe.count(PerformanceProbe.Count.ASYNC_SECTION_BATCHES);
            // Only publish draw metadata. The GPU waits before any consumer reads the buffers.
            if (completionCallback != null) completionCallback.run();
        } else {
            Synchronization.INSTANCE.addCommandBuffer(submitted, false, completionCallback);
        }
        return true;
    }

    /** Draw offsets become usable once the frame owns the upload dependency. */
    public void addDrawPublication(Runnable callback) {
        this.completionCallbacks.add(callback);
    }

    public void addCompletionCallback(Runnable callback) {
        if (callback != null) {
            requiresFence = true;
            this.completionCallbacks.add(callback);
        }
    }

    public boolean hasPendingUploads() {
        return this.commandBuffer != null;
    }

    /** Fence for the currently recording transfer batch, for explicit upload readiness diagnostics. */
    public long pendingFence() {
        return this.commandBuffer == null ? 0L : this.commandBuffer.getFence();
    }

    public void recordUpload(Buffer buffer, long dstOffset, long bufferSize, ByteBuffer src) {
        recordUpload(buffer, dstOffset, bufferSize, src, false);
    }

    void recordSectionUpload(Buffer buffer, long dstOffset, ByteBuffer src) {
        recordUpload(buffer, dstOffset, src.remaining(), src, true);
    }

    // The allocator packs all face buckets into one contiguous vertex segment.
    void recordSectionVertices(Buffer buffer, int dstOffset, int size, ByteBuffer[] buckets) {
        StagingBuffer staging = Vulkan.getStagingBuffer();
        long address = staging.reserve(size);
        int copied = 0;
        for (ByteBuffer bucket : buckets) {
            if (bucket == null) continue;
            int bytes = bucket.remaining();
            if (bytes > size - copied) throw new IllegalArgumentException("Section exceeds its vertex segment");
            MemoryUtil.memCopy(MemoryUtil.memAddress(bucket), address + copied, bytes);
            copied += bytes;
        }
        if (copied != size) throw new IllegalArgumentException("Incomplete section vertex segment");
        recordStagedCopy(buffer, dstOffset, size, staging, true);
    }

    private void recordUpload(Buffer buffer, long dstOffset, long bufferSize, ByteBuffer src, boolean section) {
        StagingBuffer stagingBuffer = Vulkan.getStagingBuffer();
        stagingBuffer.copyBuffer((int) bufferSize, src);
        recordStagedCopy(buffer, dstOffset, bufferSize, stagingBuffer, section);
    }

    private void recordStagedCopy(Buffer buffer, long dstOffset, long bufferSize, StagingBuffer stagingBuffer, boolean section) {

        beginCommands(section);
        VkCommandBuffer commandBuffer = this.commandBuffer.getHandle();

        if (!this.dstBuffers.add(buffer.getId())) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
                barrier.sType$Default();
                barrier.srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
                barrier.dstAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);

                net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.BARRIERS);
                { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_BARRIER);
                try { vkCmdPipelineBarrier(commandBuffer,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                        0,
                        barrier,
                        null,
                        null); }
                finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_BARRIER, commandStart); } }
            }

            this.dstBuffers.clear();
            this.dstBuffers.add(buffer.getId());
        }

        TransferQueue.uploadBufferCmd(commandBuffer, stagingBuffer.getId(), stagingBuffer.getOffset(), buffer.getId(), dstOffset, bufferSize);
    }

    public void copyBuffer(Buffer src, Buffer dst) {
        copyBuffer(src, 0, dst, 0, src.getBufferSize());
    }

    void copySectionBuffer(Buffer src, Buffer dst) {
        copyBuffer(src, 0, dst, 0, src.getBufferSize(), true);
    }

    public void copyBuffer(Buffer src, long srcOffset, Buffer dst, long dstOffset, long size) {
        copyBuffer(src, srcOffset, dst, dstOffset, size, false);
    }

    private void copyBuffer(Buffer src, long srcOffset, Buffer dst, long dstOffset, long size, boolean section) {
        beginCommands(section);

        VkCommandBuffer commandBuffer = this.commandBuffer.getHandle();

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
            barrier.sType$Default();

            VkBufferMemoryBarrier.Buffer bufferMemoryBarriers = VkBufferMemoryBarrier.calloc(1, stack);
            VkBufferMemoryBarrier bufferMemoryBarrier = bufferMemoryBarriers.get(0);
            bufferMemoryBarrier.sType$Default();
            bufferMemoryBarrier.buffer(src.getId());
            bufferMemoryBarrier.srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
            bufferMemoryBarrier.dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
            bufferMemoryBarrier.srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
            bufferMemoryBarrier.dstAccessMask(VK_ACCESS_TRANSFER_READ_BIT);
            bufferMemoryBarrier.size(VK_WHOLE_SIZE);

            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.BARRIERS);
            { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_BARRIER);
            try { vkCmdPipelineBarrier(commandBuffer,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                    0,
                    barrier,
                    bufferMemoryBarriers,
                    null); }
            finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_BARRIER, commandStart); } }
        }

        this.dstBuffers.add(dst.getId());

        TransferQueue.uploadBufferCmd(commandBuffer, src.getId(), srcOffset, dst.getId(), dstOffset, size);
    }

    public void syncUploads() {
        submitUploads();

        Synchronization.INSTANCE.waitFences();
    }

    private void beginCommands(boolean section) {
        if (this.commandBuffer == null) {
            // Terrain buffers are exclusive. Keep copies and draws in the same queue family.
            queue = section && ASYNC_SECTIONS ? DeviceManager.getGraphicsQueue() : DeviceManager.getTransferQueue();
            this.commandBuffer = queue.beginCommands();
        }
        if (!section) requiresFence = true;
    }

}
