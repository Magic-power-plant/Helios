package net.vulkanmod.vulkan;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.vulkanmod.Initializer;
import net.vulkanmod.internal.gpu.RayTracingManager;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.util.VUtil;
import net.vulkanmod.vulkan.util.VkResult;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkSubmitInfo;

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
    private final IntArrayList waitStages = new IntArrayList();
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
            addWaitSemaphore(commandBuffer.getSemaphore());
            this.semaphoreCbs.add(commandBuffer);
        }
    }

    /** Graphics uploads share queue order, staging storage and the consuming frame's retirement. */
    public synchronized void addGraphicsUpload(CommandPool.CommandBuffer commandBuffer, Runnable callback) {
        addGraphicsUpload(commandBuffer, callback, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT);
    }

    public synchronized void addSectionUpload(CommandPool.CommandBuffer commandBuffer) {
        // Only vertex and index fetches consume terrain transfers.
        addGraphicsUpload(commandBuffer, null, VK_PIPELINE_STAGE_VERTEX_INPUT_BIT);
    }

    private void addGraphicsUpload(CommandPool.CommandBuffer commandBuffer, Runnable callback, int waitStage) {
        this.semaphores.add(commandBuffer.getSemaphore());
        this.waitStages.add(waitStage);
        this.semaphoreCbs.add(commandBuffer);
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
        checkResult(waitResult, "Upload fence wait");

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
        this.waitStages.add(VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT);
    }

    public synchronized int prepareSubmit(MemoryStack stack, VkSubmitInfo submit, long acquireSemaphore) {
        if (acquireSemaphore != VK_NULL_HANDLE) {
            semaphores.add(acquireSemaphore);
            waitStages.add(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);
        }
        int count = semaphores.size();
        if (count > 0) {
            submit.pWaitDstStageMask(stack.mallocInt(count).put(waitStages.elements(), 0, count).flip());
            submit.pWaitSemaphores(getWaitSemaphores(stack));
            submit.waitSemaphoreCount(count);
        }
        return count;
    }

    public synchronized LongBuffer getWaitSemaphores(MemoryStack stack) {
        var buffer = stack.mallocLong(this.semaphores.size())
                          .put(this.semaphores.elements(), 0, this.semaphores.size());
        buffer.flip();

        this.semaphores.clear();
        this.waitStages.clear();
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

    public static void checkResult(int result, String operation) {
        if (result == VK_SUCCESS) return;
        Initializer.LOGGER.error("{} failed: {} ({})", operation, VkResult.decode(result), result);
        if (result == VK_ERROR_DEVICE_LOST) {
            RayTracingManager.recordDeviceLost(operation);
        }
        throw new IllegalStateException(operation + " failed: " + VkResult.decode(result));
    }

    public static void waitFence(long fence) {
        waitFence(fence, VUtil.UINT64_MAX);
    }

    public static boolean waitFence(long fence, long timeout) {
        int result = vkWaitForFences(Vulkan.getVkDevice(), fence, true, timeout);
        if (result == VK_TIMEOUT && timeout != VUtil.UINT64_MAX) return false;
        checkResult(result, "Fence wait");
        return true;
    }

    public static boolean checkFenceStatus(long fence) {
        int result = vkGetFenceStatus(Vulkan.getVkDevice(), fence);
        if (result == VK_NOT_READY) return false;
        checkResult(result, "Fence status query");
        return true;
    }

}
