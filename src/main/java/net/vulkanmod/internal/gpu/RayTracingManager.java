package net.vulkanmod.internal.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.vulkanmod.Initializer;
import net.vulkanmod.api.device.*;
import net.vulkanmod.api.gpu.*;
import net.vulkanmod.api.raytracing.*;
import net.vulkanmod.internal.device.DeviceRequirementRegistry;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Synchronization;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.queue.Queue;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.*;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.KHRBufferDeviceAddress.vkGetBufferDeviceAddressKHR;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK12.VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT;

/** Core entry points. Integration calls these before the compositor and before GPU teardown. */
public final class RayTracingManager {
    static final long CHECKPOINT_RT_FRAME_BEGIN = 1L;
    static final long CHECKPOINT_BEFORE_IMAGE_BARRIER = 2L;
    static final long CHECKPOINT_AFTER_IMAGE_BARRIER = 3L;
    static final long CHECKPOINT_BEFORE_RT_BIND = 4L;
    static final long CHECKPOINT_AFTER_RT_BIND = 5L;
    static final long CHECKPOINT_BEFORE_TRACE = 6L;
    static final long CHECKPOINT_AFTER_TRACE = 7L;
    static final long CHECKPOINT_BEFORE_COMPOSITOR = 8L;
    static final long CHECKPOINT_AFTER_COMPOSITOR = 9L;
    private static final RayTracingManager INSTANCE = new RayTracingManager();
    final Set<ManagedAccelerationStructureImpl> structures = new LinkedHashSet<>();
    final Set<ManagedRayTracingPipelineImpl> pipelines = new LinkedHashSet<>();
    final Set<RayTracingPassRegistrationImpl> passes = new LinkedHashSet<>();
    private final Set<Runnable> retirements = new LinkedHashSet<>();
    private volatile boolean stopped;
    private boolean draining;
    private RayTracingDeviceProperties properties;
    private boolean worldRenderPassEnded;

    private RayTracingManager() {
    }

    public static RayTracingAccess productionAccess(String owner) {
        if (owner == null || owner.isBlank()) {
            throw failure(RayTracingFailure.OWNER_REQUIREMENT_MISSING, "A nonblank addon owner is required");
        }
        // Deliberately no device query, native allocation, or provider registration here.
        return new RayTracingAccessImpl(owner.trim(), INSTANCE);
    }

    boolean available(String owner) {
        var registry = DeviceRequirementRegistry.INSTANCE;
        var declaration = registry.find(owner, DeviceCapability.RAY_TRACING_PIPELINE);
        var snapshot = registry.snapshot();
        return !stopped && declaration.isPresent()
                && declaration.get().status() == DeviceRequirementStatus.ENABLED
                && enabled(snapshot) && ManagedGpuResourceManager.instance().isAvailable()
                && Vulkan.getVkDevice() != null && DeviceManager.getGraphicsQueue() != null;
    }

    private static boolean enabled(DeviceCapabilitySnapshot snapshot) {
        // Compatibility UNKNOWN/SUPPORTED are never treated as logical enablement.
        return snapshot.phase() == DeviceCapabilitySnapshot.Phase.LOGICAL_DEVICE_CREATED
                && snapshot.state(DeviceCapability.BUFFER_DEVICE_ADDRESS) == DeviceCapabilityState.ENABLED
                && snapshot.state(DeviceCapability.ACCELERATION_STRUCTURE) == DeviceCapabilityState.ENABLED
                && snapshot.state(DeviceCapability.RAY_TRACING_PIPELINE) == DeviceCapabilityState.ENABLED;
    }

    void requireAccess(String owner) {
        requireRenderThread();
        if (stopped) throw failure(RayTracingFailure.SHUTDOWN, "Ray tracing service has shut down");
        var registry = DeviceRequirementRegistry.INSTANCE;
        var declaration = registry.find(owner, DeviceCapability.RAY_TRACING_PIPELINE);
        if (declaration.isEmpty() || declaration.get().status() != DeviceRequirementStatus.ENABLED) {
            throw failure(RayTracingFailure.OWNER_REQUIREMENT_MISSING,
                    "Owner must declare an ENABLED RAY_TRACING_PIPELINE requirement");
        }
        if (!enabled(registry.snapshot())) {
            throw failure(RayTracingFailure.CAPABILITY_NOT_ENABLED,
                    "Buffer addresses, acceleration structures and ray tracing pipelines must all be ENABLED");
        }
        if (!available(owner) || MemoryTypes.GPU_MEM == null || MemoryTypes.HOST_MEM == null) {
            throw failure(RayTracingFailure.SERVICE_UNAVAILABLE, "Ray tracing awaits renderer readiness");
        }
        var caps = device().getCapabilities();
        if (caps.vkCreateAccelerationStructureKHR == 0 || caps.vkCmdBuildAccelerationStructuresKHR == 0
                || caps.vkCreateRayTracingPipelinesKHR == 0 || caps.vkCmdTraceRaysKHR == 0
                || (caps.vkGetBufferDeviceAddress == 0 && caps.vkGetBufferDeviceAddressKHR == 0)) {
            throw failure(RayTracingFailure.CAPABILITY_NOT_ENABLED, "Required ray tracing entry points are unavailable");
        }
    }

    static void requireRenderThread() {
        if (!RenderSystem.isOnRenderThread()) {
            throw failure(RayTracingFailure.WRONG_THREAD, "Ray tracing operations require the render thread");
        }
    }

    VkDevice device() {
        return Vulkan.getVkDevice();
    }

    RayTracingDeviceProperties properties() {
        if (properties == null) properties = RayTracingDeviceProperties.query(device());
        return properties;
    }

    ManagedGpuBufferImpl geometryBuffer(String owner, ManagedGpuBuffer value) {
        if (!(value instanceof ManagedGpuBufferImpl buffer)
                || buffer.manager() != ManagedGpuResourceManager.instance() || !buffer.ownerId().equals(owner)) {
            throw failure(RayTracingFailure.OWNER_MISMATCH, "Geometry buffer belongs to another service or owner");
        }
        requireActive(buffer.state(), buffer.pendingOperations(), "Geometry buffer");
        if (!buffer.usage().contains(GpuBufferUsage.ACCELERATION_STRUCTURE_BUILD_INPUT)
                || !(buffer.backendBuffer() instanceof Buffer)) {
            throw failure(RayTracingFailure.INVALID_GEOMETRY, "Geometry requires managed AS build-input buffers");
        }
        return buffer;
    }

    ManagedAccelerationStructureImpl structure(String owner, ManagedAccelerationStructure value,
                                               AccelerationStructureType type) {
        if (!(value instanceof ManagedAccelerationStructureImpl as) || as.manager != this || !as.owner.equals(owner)) {
            throw failure(RayTracingFailure.OWNER_MISMATCH, "Acceleration structure belongs to another service or owner");
        }
        requireReady(as.state(), "Acceleration structure");
        if (as.type() != type) throw failure(RayTracingFailure.INVALID_RESOURCE, "Incorrect acceleration structure type");
        return as;
    }

    private ManagedGpuImageImpl output(String owner, ManagedGpuImage value) {
        if (!(value instanceof ManagedGpuImageImpl image)
                || image.manager() != ManagedGpuResourceManager.instance() || !image.ownerId().equals(owner)) {
            throw failure(RayTracingFailure.OWNER_MISMATCH, "Output image belongs to another service or owner");
        }
        requireActive(image.state(), image.pendingOperations(), "Output image");
        if (image.format() != GpuImageFormat.RGBA8_UNORM || !image.usage().contains(GpuImageUsage.STORAGE)) {
            throw failure(RayTracingFailure.INVALID_RESOURCE, "Output requires RGBA8_UNORM STORAGE image usage");
        }
        return image;
    }

    RayTracingPassRegistration register(String owner, ManagedRayTracingPipeline value,
                                        ManagedAccelerationStructure topLevel, ManagedGpuImage image) {
        if (!(value instanceof ManagedRayTracingPipelineImpl pipeline)
                || pipeline.manager != this || !pipeline.owner.equals(owner)) {
            throw failure(RayTracingFailure.OWNER_MISMATCH, "Pipeline belongs to another service or owner");
        }
        requireReady(pipeline.state(), "Pipeline");
        var as = structure(owner, topLevel, AccelerationStructureType.TOP_LEVEL);
        for (var dependency : as.dependencies) requireReady(dependency.state(), "Instance BLAS");
        var output = output(owner, image);
        for (var pass : passes) {
            if (pass.output == output && pass.state() == RayTracingResourceState.READY) {
                throw failure(RayTracingFailure.INVALID_RESOURCE, "Output already has an active ray tracing producer");
            }
        }
        return RayTracingPassRegistrationImpl.create(this, owner, pipeline, as, output);
    }

    /** Called once or more at the world hook, before compositor sampling. No provider means no work. */
    public static void executeWorldWork() {
        INSTANCE.worldRenderPassEnded = false;
        if (INSTANCE.passes.isEmpty() || INSTANCE.stopped) return;
        requireRenderThread();
        var renderer = Renderer.getInstance();
        if (renderer == null || Renderer.skipRendering || !Renderer.isRecording()
                || Renderer.getCommandBuffer() == null || renderer.isRecreatingSwapChain()
                || Minecraft.getInstance().level == null || Minecraft.getInstance().player == null) return;
        for (var pass : new ArrayList<>(INSTANCE.passes)) {
            INSTANCE.worldRenderPassEnded |= pass.execute(renderer.getFrameSerial());
        }
    }

    /**
     * Restores the world render target if a trace ended its render pass but
     * no compositor was able to provide the normal continuation. This keeps
     * hand, HUD, and screen rendering valid after a public RT dependency is
     * invalidated or a compositor step fails.
     */
    public static void restoreWorldRenderPassIfNeeded() {
        if (!INSTANCE.worldRenderPassEnded) return;
        try {
            Renderer renderer = Renderer.getInstance();
            if (renderer != null && Renderer.isRecording() && renderer.getBoundRenderPass() == null
                    && renderer.getMainPass() != null) {
                renderer.getMainPass().rebindMainTarget();
            }
        } finally {
            INSTANCE.worldRenderPassEnded = false;
        }
    }

    /** Parent calls before logically closing/retiring a managed image. Does not close the image. */
    public static void beforeImageClose(ManagedGpuImage image) {
        if (INSTANCE.passes.isEmpty()) return;
        for (var pass : new ArrayList<>(INSTANCE.passes)) {
            if (pass.output == image) pass.disable("Ray tracing output image was closed");
        }
    }

    void disableDependents(ManagedAccelerationStructureImpl as) {
        for (var pass : new ArrayList<>(passes)) {
            if (pass.topLevel == as || pass.topLevel.dependencies.contains(as)) {
                pass.disable("Ray tracing acceleration structure was closed");
            }
        }
    }

    void disableDependents(ManagedRayTracingPipelineImpl pipeline) {
        for (var pass : new ArrayList<>(passes)) {
            if (pass.pipeline == pipeline) pass.disable("Ray tracing pipeline was closed");
        }
    }

    void retire(Runnable action) {
        if (draining) {
            action.run();
            return;
        }
        retirements.add(action);
        MemoryManager.getInstance().addFrameOp(() -> {
            if (retirements.remove(action)) action.run();
        });
    }

    /** Call before replacing MemoryManager, after ending/discarding renderer command recording. */
    public static void invalidateForMemoryManagerReset() {
        INSTANCE.drain(false);
    }

    /** Call before the Vulkan device/allocator is destroyed, after ending command recording. */
    public static void shutdown() {
        INSTANCE.drain(true);
    }

    private void drain(boolean shutdown) {
        if (structures.isEmpty() && pipelines.isEmpty() && passes.isEmpty() && retirements.isEmpty()) {
            properties = null;
            stopped |= shutdown;
            return;
        }
        requireRenderThread();
        if (Renderer.isRecording()) {
            throw failure(RayTracingFailure.RESOURCE_NOT_READY,
                    "End or discard renderer command recording before ray tracing teardown");
        }
        checked(Queue.waitDeviceIdle(device()), RayTracingFailure.SHUTDOWN, "Wait for ray tracing teardown");
        Synchronization.INSTANCE.waitFences();
        draining = true;
        try {
            for (var pass : new ArrayList<>(passes)) pass.close();
            for (var as : new ArrayList<>(structures)) {
                if (as.type() == AccelerationStructureType.TOP_LEVEL) as.close();
            }
            for (var as : new ArrayList<>(structures)) as.close();
            for (var pipeline : new ArrayList<>(pipelines)) pipeline.close();
            while (!retirements.isEmpty()) {
                var action = retirements.iterator().next();
                retirements.remove(action);
                action.run();
            }
            properties = null;
            stopped |= shutdown;
        } finally {
            draining = false;
        }
    }

    static void requireReady(RayTracingResourceState state, String name) {
        if (state != RayTracingResourceState.READY) {
            throw failure(state == RayTracingResourceState.CLOSED || state == RayTracingResourceState.CLOSING
                    ? RayTracingFailure.RESOURCE_CLOSED : RayTracingFailure.RESOURCE_NOT_READY,
                    name + " is " + state);
        }
    }

    static void requireActive(GpuResourceState state, int pending, String name) {
        if (state != GpuResourceState.ACTIVE || pending != 0) {
            throw failure(state == GpuResourceState.CLOSING || state == GpuResourceState.CLOSED
                    ? RayTracingFailure.RESOURCE_CLOSED : RayTracingFailure.RESOURCE_NOT_READY,
                    name + " must be ACTIVE with no pending operations");
        }
    }

    static RayTracingException failure(RayTracingFailure category, String message) {
        return new RayTracingException(category, message);
    }

    static RayTracingException failure(RayTracingFailure category, String operation, RuntimeException cause) {
        if (cause instanceof RayTracingException typed) return typed;
        // Driver/allocator details stay in the core log, never raw handles/addresses in the public diagnostic.
        Initializer.LOGGER.error("[RT_FAILURE] {}", operation, cause);
        return failure(category, operation + " failed; see the core diagnostic log");
    }

    static void checked(int result, RayTracingFailure category, String operation) {
        try {
            Vulkan.checkResult(result, operation);
        } catch (RuntimeException cause) {
            throw failure(category, operation, cause);
        }
    }

    static void checkpoint(VkCommandBuffer command, long marker) {
        if (Boolean.getBoolean("vulkanmod.rt.diagnostics") && Vulkan.getVkDevice() != null
                && Vulkan.getVkDevice().getCapabilities().vkCmdSetCheckpointNV != 0) {
            org.lwjgl.vulkan.NVDeviceDiagnosticCheckpoints.vkCmdSetCheckpointNV(command, marker);
        }
    }

    /** Only queries the opt-in NV diagnostic extension; no normal renderer recovery is attempted. */
    public static void recordDeviceLost(String location) {
        if (!Boolean.getBoolean("vulkanmod.rt.diagnostics") || Vulkan.getVkDevice() == null
                || Vulkan.getVkDevice().getCapabilities().vkGetQueueCheckpointDataNV == 0) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var count = stack.ints(0);
            var queue = DeviceManager.getGraphicsQueue();
            if (queue == null) return;
            org.lwjgl.vulkan.NVDeviceDiagnosticCheckpoints.vkGetQueueCheckpointDataNV(
                    queue.vkQueue(), count, null);
            if (count.get(0) == 0) {
                Initializer.LOGGER.error("[RT_DEVICE_LOST] location={} checkpoints=NONE", location);
                return;
            }
            var data = org.lwjgl.vulkan.VkCheckpointDataNV.calloc(count.get(0), stack);
            org.lwjgl.vulkan.NVDeviceDiagnosticCheckpoints.vkGetQueueCheckpointDataNV(
                    queue.vkQueue(), count, data);
            for (int i = 0; i < data.capacity(); i++) {
                Initializer.LOGGER.error("[RT_CHECKPOINT] location={} stage={} marker={}", location,
                        data.get(i).stage(), checkpointName(data.get(i).pCheckpointMarker()));
            }
        } catch (RuntimeException diagnosticFailure) {
            Initializer.LOGGER.error("[RT_DEVICE_LOST] checkpoint query failed at {}", location, diagnosticFailure);
        }
    }

    private static String checkpointName(long marker) {
        if (marker == CHECKPOINT_RT_FRAME_BEGIN) return "RT_FRAME_BEGIN";
        if (marker == CHECKPOINT_BEFORE_IMAGE_BARRIER) return "BEFORE_IMAGE_BARRIER";
        if (marker == CHECKPOINT_AFTER_IMAGE_BARRIER) return "AFTER_IMAGE_BARRIER";
        if (marker == CHECKPOINT_BEFORE_RT_BIND) return "BEFORE_RT_BIND";
        if (marker == CHECKPOINT_AFTER_RT_BIND) return "AFTER_RT_BIND";
        if (marker == CHECKPOINT_BEFORE_TRACE) return "BEFORE_TRACE";
        if (marker == CHECKPOINT_AFTER_TRACE) return "AFTER_TRACE";
        if (marker == CHECKPOINT_BEFORE_COMPOSITOR) return "BEFORE_COMPOSITOR";
        if (marker == CHECKPOINT_AFTER_COMPOSITOR) return "AFTER_COMPOSITOR";
        return "UNKNOWN";
    }

    long address(Buffer buffer, MemoryStack stack) {
        var info = VkBufferDeviceAddressInfo.calloc(stack).sType$Default().buffer(buffer.getId());
        long address = device().getCapabilities().vkGetBufferDeviceAddress != 0
                ? VK12.vkGetBufferDeviceAddress(device(), info) : vkGetBufferDeviceAddressKHR(device(), info);
        if (address == 0) throw failure(RayTracingFailure.INVALID_RESOURCE, "Internal buffer has no device address");
        return address;
    }

    /** Checked one-time submission using the existing queue's command pool and completion recycler. */
    void submit(Queue queue, Consumer<VkCommandBuffer> record, Runnable completion,
                boolean wait, RayTracingFailure category) {
        CommandPool.CommandBuffer command = null;
        boolean submitted = false;
        boolean registered = false;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            command = queue.getCommandPool().getCommandBuffer(stack);
            checked(vkResetCommandBuffer(command.handle, 0), category, "Reset ray tracing command buffer");
            var begin = VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                    .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
            checked(vkBeginCommandBuffer(command.handle, begin), category, "Begin ray tracing commands");
            record.accept(command.handle);
            checked(vkEndCommandBuffer(command.handle), category, "End ray tracing commands");
            checked(vkResetFences(device(), command.fence), category, "Reset ray tracing fence");
            var submit = VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(stack.pointers(command.handle));
            checked(queue.submit(submit, command.fence), category, "Submit ray tracing commands");
            submitted = true;
            Synchronization.INSTANCE.addCommandBuffer(command, false, completion);
            registered = true;
            if (wait) {
                checked(vkWaitForFences(device(), command.fence, true, -1L), category, "Wait for static geometry snapshot");
                Synchronization.INSTANCE.waitFences();
            }
        } catch (RuntimeException cause) {
            // A lost device cannot be made safe by resetting command buffers,
            // waiting idle, or draining normal completion callbacks.  Query
            // only the opt-in diagnostic path, then let the caller terminate
            // the diagnostic run without touching the VkDevice again.
            if (isDeviceLost(cause)) {
                recordDeviceLost("ray-tracing-submit");
                throw failure(category, "Ray tracing command submission", cause);
            }
            if (command != null && !submitted) {
                vkResetCommandBuffer(command.handle, 0);
                command.reset();
            } else if (submitted) {
                // Submitted work must be finished before callers can unwind partial native allocations.
                checked(Queue.waitDeviceIdle(device()), category, "Drain failed ray tracing submission");
                if (registered) Synchronization.INSTANCE.waitFences();
                else {
                    command.reset();
                    completion.run();
                }
            }
            throw failure(category, "Ray tracing command submission", cause);
        }
    }

    private static boolean isDeviceLost(Throwable cause) {
        for (Throwable current = cause; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains("VK_ERROR_DEVICE_LOST")) return true;
        }
        return false;
    }

    static void barrier(VkCommandBuffer command, MemoryStack stack, int srcStage, int srcAccess,
                        int dstStage, int dstAccess) {
        var barrier = VkMemoryBarrier.calloc(1, stack).sType$Default()
                .srcAccessMask(srcAccess).dstAccessMask(dstAccess);
        vkCmdPipelineBarrier(command, srcStage, dstStage, 0, barrier, null, null);
    }

    /** Buffer storage privately owned and retired by this service, independent of frame-count resets. */
    static final class Storage extends Buffer {
        private final long allocator;
        private final boolean host;
        private boolean mapped;
        private boolean coherent;

        Storage(long size, int usage, boolean host, RayTracingFailure category) {
            super(usage, host ? MemoryTypes.HOST_MEM : MemoryTypes.GPU_MEM);
            this.host = host;
            allocator = Vulkan.getAllocator();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var info = VkBufferCreateInfo.calloc(stack).sType$Default().size(Math.max(16, size))
                        .usage(usage).sharingMode(VK_SHARING_MODE_EXCLUSIVE);
                var allocationInfo = VmaAllocationCreateInfo.calloc(stack).requiredFlags(host
                        ? VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
                        : VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
                var bufferOut = stack.callocLong(1);
                var allocationOut = stack.callocPointer(1);
                checked(vmaCreateBuffer(allocator, info, allocationInfo, bufferOut, allocationOut, null),
                        category, "Allocate internal ray tracing buffer");
                id = bufferOut.get(0);
                allocation = allocationOut.get(0);
                bufferSize = info.size();
                var memoryFlags = stack.callocInt(1);
                vmaGetAllocationMemoryProperties(allocator, allocation, memoryFlags);
                int actualMemoryFlags = memoryFlags.get(0);
                if (host && (actualMemoryFlags & VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT) == 0) {
                    throw failure(category, "VMA returned non-host-visible memory for host ray tracing storage");
                }
                coherent = (actualMemoryFlags & VK_MEMORY_PROPERTY_HOST_COHERENT_BIT) != 0;
                if (Boolean.getBoolean("vulkanmod.rt.diagnostics")) {
                    Initializer.LOGGER.info("[RT_STORAGE_MEMORY] host={} flags=0x{} coherent={}", host,
                            Integer.toHexString(actualMemoryFlags), coherent);
                }
                if (host) {
                    var pointer = stack.callocPointer(1);
                    checked(vmaMapMemory(allocator, allocation, pointer), category, "Map internal ray tracing buffer");
                    mapped = true;
                    dataPtr = pointer.get(0);
                    MemoryUtil.memSet(dataPtr, 0, bufferSize);
                }
            } catch (RuntimeException cause) {
                destroy();
                throw failure(category, "Allocate internal ray tracing storage", cause);
            }
        }

        void destroy() {
            if (id == 0) return;
            if (mapped) vmaUnmapMemory(allocator, allocation);
            vmaDestroyBuffer(allocator, id, allocation);
            id = allocation = dataPtr = 0;
            mapped = false;
            coherent = false;
        }

        void flushHostWrites() {
            if (!host || !mapped || coherent || id == 0) return;
            // This path is defensive: current allocations request HOST_COHERENT.
            // Keep the call centralized if a future allocator policy relaxes that requirement.
            vmaFlushAllocation(allocator, allocation, 0, bufferSize);
        }
    }
}
