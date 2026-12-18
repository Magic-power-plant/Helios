package net.vulkanmod.vulkan;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.util.VUtil;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkDevice;

import java.nio.LongBuffer;

import static org.lwjgl.vulkan.VK10.*;

/***
 * Synchronization utility to sync in frame ops that need to be completed before executing main cmd buffer.
 */
public class Synchronization {
    private static final int ALLOCATION_SIZE = 50;

    public static final Synchronization INSTANCE = new Synchronization(ALLOCATION_SIZE);

    private final LongBuffer fences;
    private int idx = 0;
    private int deferredGraphicsFences;

    private final ObjectArrayList<CommandPool.CommandBuffer> fenceCbs = new ObjectArrayList<>();
    private final ObjectArrayList<Runnable> fenceCallbacks = new ObjectArrayList<>();

    private final LongArrayList semaphores = new LongArrayList();
    private final ObjectArrayList<CommandPool.CommandBuffer> semaphoreCbs = new ObjectArrayList<>();

    Synchronization(int allocSize) {
        this.fences = MemoryUtil.memAllocLong(allocSize);
    }

    public void addCommandBuffer(CommandPool.CommandBuffer commandBuffer) {
        addCommandBuffer(commandBuffer, false);
    }

    public synchronized void addCommandBuffer(CommandPool.CommandBuffer commandBuffer, boolean useSemaphore) {
        addCommandBuffer(commandBuffer, useSemaphore, null);
    }

    public synchronized void addCommandBuffer(CommandPool.CommandBuffer commandBuffer, boolean useSemaphore, Runnable callback) {
        if (!useSemaphore) {
            this.addFence(commandBuffer.getFence());
            this.fenceCbs.add(commandBuffer);
            if (callback != null) {
                this.fenceCallbacks.add(callback);
            }
        }
        else {
            this.semaphores.add(commandBuffer.getSemaphore());
            this.semaphoreCbs.add(commandBuffer);
        }
    }

    /** Graphics uploads share queue order, staging storage and the consuming frame's retirement. */
    public synchronized void addGraphicsUpload(CommandPool.CommandBuffer commandBuffer, Runnable callback) {
        this.addCommandBuffer(commandBuffer, true);
        this.addFence(commandBuffer.getFence());
        if (callback != null) {
            this.fenceCallbacks.add(callback);
        } else {
            deferredGraphicsFences++;
        }
    }

    /** Only callback-free graphics batches may defer a CPU wait to staging reuse. */
    public synchronized void finishFrameUploads(net.vulkanmod.vulkan.memory.buffer.StagingBuffer staging) {
        if (idx == 0 || idx != deferredGraphicsFences) {
            waitFences();
            staging.reset();
            return;
        }
        // The last graphics queue fence covers all earlier graphics uploads. The frame
        // waits their semaphores and owns their command buffers until retirement.
        long fence = fences.get(idx - 1);
        staging.deferReset(fence);
        MemoryManager.getInstance().addGpuRetirementOp(() -> staging.retireUpload(fence));
        idx = deferredGraphicsFences = 0;
    }

    public synchronized void addFence(long fence) {
        if (idx == fences.capacity())
            waitFences();

        fences.put(idx, fence);
        idx++;
    }

    public synchronized void waitFences() {
        if (idx == 0)
            return;

        VkDevice device = Vulkan.getVkDevice();

        fences.limit(idx);

        int waitResult = vkWaitForFences(device, fences, true, VUtil.UINT64_MAX);
        if (waitResult == VK_ERROR_DEVICE_LOST) {
            net.vulkanmod.internal.gpu.RayTracingManager.recordDeviceLost("synchronization-fence-wait");
            throw new RuntimeException("Synchronization fence wait failed: VK_ERROR_DEVICE_LOST");
        }
        if (waitResult != VK_SUCCESS) throw new IllegalStateException("Upload fence wait failed: " + waitResult);

        this.fenceCbs.forEach(CommandPool.CommandBuffer::reset);
        this.fenceCbs.clear();
        this.fenceCallbacks.forEach(Runnable::run);
        this.fenceCallbacks.clear();

        fences.limit(fences.capacity());
        idx = 0;
        deferredGraphicsFences = 0;
    }

    public synchronized void addWaitSemaphore(long semaphore) {
        this.semaphores.add(semaphore);
    }

    public LongBuffer getWaitSemaphores(MemoryStack stack) {
        var buffer = stack.mallocLong(this.semaphores.size())
                          .put(this.semaphores.elements(), 0, this.semaphores.size());
        buffer.flip();

        this.semaphores.clear();
        return buffer;
    }

    public void scheduleCbReset() {
        if (this.semaphoreCbs.isEmpty()) return;
        final var frameSemaphoreCbs = this.semaphoreCbs.clone();
        MemoryManager.getInstance().addGpuRetirementOp(
                () -> {
                    frameSemaphoreCbs.forEach(CommandPool.CommandBuffer::reset);
                }
        );

        this.semaphoreCbs.clear();
    }

    public static void waitFence(long fence) {
        VkDevice device = Vulkan.getVkDevice();

        int waitResult = vkWaitForFences(device, fence, true, VUtil.UINT64_MAX);
        if (waitResult == VK_ERROR_DEVICE_LOST) {
            net.vulkanmod.internal.gpu.RayTracingManager.recordDeviceLost("single-fence-wait");
            throw new RuntimeException("Fence wait failed: VK_ERROR_DEVICE_LOST");
        }
        if (waitResult != VK_SUCCESS) throw new IllegalStateException("Fence wait failed: " + waitResult);
    }

    public static boolean checkFenceStatus(long fence) {
        VkDevice device = Vulkan.getVkDevice();
        return vkGetFenceStatus(device, fence) == VK_SUCCESS;
    }

}
