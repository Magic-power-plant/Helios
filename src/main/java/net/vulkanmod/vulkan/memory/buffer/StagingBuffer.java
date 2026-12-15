package net.vulkanmod.vulkan.memory.buffer;

import net.vulkanmod.render.chunk.buffer.UploadManager;
import net.vulkanmod.render.chunk.util.Util;
import net.vulkanmod.render.texture.ImageUploadHelper;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Synchronization;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.lwjgl.vulkan.VK10.*;

public class StagingBuffer extends Buffer {
    private static final long DEFAULT_SIZE = 64 * 1024 * 1024;
    private long pendingFence;

    public StagingBuffer() {
        this(DEFAULT_SIZE);
    }

    public StagingBuffer(long size) {
        super(VK_BUFFER_USAGE_TRANSFER_SRC_BIT, MemoryTypes.HOST_MEM);
        this.createBuffer(size);
    }

    public void copyBuffer(int size, ByteBuffer byteBuffer) {
        this.copyBuffer(size, MemoryUtil.memAddress(byteBuffer));
    }

    public void copyBuffer(int size, long scrPtr) {
        MemoryUtil.memCopy(scrPtr, reserve(size), size);
    }

    /** The returned mapped range belongs to the caller until the next staging allocation. */
    public long reserve(long size) {
        if (pendingFence != 0) reset();
        if (size < 0 || size > this.bufferSize) {
            throw new IllegalArgumentException("Upload size is greater than staging buffer size.");
        }

        if (size > this.bufferSize - this.usedBytes) {
            submitUploads();
        }

        this.offset = this.usedBytes;
        this.usedBytes += size;
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.STAGING_RESERVATIONS);
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.STAGING_RESERVED_BYTES, size);
        return this.dataPtr + this.offset;
    }

    public void copyBufferRows(int rowBytes, int rowCount, long sourceRowStride, long sourcePtr) {
        long destinationPtr = reserve((long) rowBytes * rowCount);
        for (int row = 0; row < rowCount; row++) {
            MemoryUtil.memCopy(sourcePtr + (long) row * sourceRowStride, destinationPtr + (long) row * rowBytes, rowBytes);
        }
    }

    public void align(int alignment) {
        if (pendingFence != 0) reset();
        long alignedOffset = Util.align(usedBytes, alignment);

        if (alignedOffset > this.bufferSize) {
            submitUploads();
            alignedOffset = 0;
        }

        this.usedBytes = alignedOffset;
    }

    public void deferReset(long fence) {
        if (pendingFence != 0) reset();
        pendingFence = fence;
    }

    public void retireUpload(long fence) {
        if (pendingFence == fence) {
            pendingFence = 0;
            super.reset();
        }
    }

    @Override
    public void reset() {
        // Tick uploads can precede beginFrame and its frame-slot fence wait.
        if (pendingFence != 0) {
            Synchronization.waitFence(pendingFence);
            pendingFence = 0;
        }
        super.reset();
    }

    private void submitUploads() {
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.STAGING_SUBMITS);
        // Submit and wait all recorded uploads before resetting the buffer
        UploadManager.INSTANCE.submitUploads();
        Renderer renderer = Renderer.getInstance();
        if (renderer == null) ImageUploadHelper.INSTANCE.submitCommands();
        else renderer.submitUploads();
        Synchronization.INSTANCE.waitFences();

        this.reset();
    }
}
