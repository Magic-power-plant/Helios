package net.vulkanmod.internal.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.Initializer;
import net.vulkanmod.api.device.DeviceCapability;
import net.vulkanmod.api.gpu.GpuBufferDescriptor;
import net.vulkanmod.api.gpu.GpuBufferUsage;
import net.vulkanmod.api.gpu.GpuCompletion;
import net.vulkanmod.api.gpu.GpuImageDescriptor;
import net.vulkanmod.api.gpu.GpuImageUsage;
import net.vulkanmod.api.gpu.GpuResourceAccess;
import net.vulkanmod.api.gpu.GpuResourceException;
import net.vulkanmod.api.gpu.GpuResourceFailure;
import net.vulkanmod.api.gpu.GpuResourceState;
import net.vulkanmod.api.gpu.ManagedGpuBuffer;
import net.vulkanmod.api.gpu.ManagedGpuImage;
import net.vulkanmod.internal.device.DeviceRequirementRegistry;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.render.chunk.buffer.UploadManager;
import org.lwjgl.vulkan.VK12;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_BUFFER_USAGE_ACCELERATION_STRUCTURE_BUILD_INPUT_READ_ONLY_BIT_KHR;
import static org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
import static org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_TRANSFER_DST_BIT;
import static org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_TRANSFER_SRC_BIT;

/** Internal owner and lifetime registry for Phase 3B resources. */
public final class ManagedGpuResourceManager {
    private static final ManagedGpuResourceManager INSTANCE = new ManagedGpuResourceManager(
            new VulkanManagedGpuBackend(), RenderSystem::isOnRenderThread, DeviceRequirementRegistry.INSTANCE,
            new VulkanManagedGpuImageBackend(),
            () -> MemoryManager.getInstance() != null
                    && UploadManager.INSTANCE != null
                    && Vulkan.getVkDevice() != null);

    private final ManagedGpuBackend backend;
    private final ManagedGpuImageBackend imageBackend;
    private final BooleanSupplier renderThread;
    private final DeviceRequirementRegistry requirements;
    private final BooleanSupplier runtimeDependencies;
    private final Set<ManagedGpuBufferImpl> resources = new HashSet<>();
    private final Set<ManagedGpuImageImpl> images = new HashSet<>();

    private boolean runtimeReady;
    private boolean shuttingDown;
    private long ownedBytes;

    ManagedGpuResourceManager(ManagedGpuBackend backend, BooleanSupplier renderThread,
                              DeviceRequirementRegistry requirements) {
        this(backend, new ManagedGpuImageBackend() {
            @Override
            public Object allocate(GpuImageDescriptor descriptor, int usageFlags) {
                throw new UnsupportedOperationException("Image backend is not configured");
            }

            @Override
            public void upload(Object image, java.nio.ByteBuffer source, Runnable completion) {
                throw new UnsupportedOperationException("Image backend is not configured");
            }

            @Override
            public void uploadRegion(Object image, int mipLevel, int x, int y, int width, int height,
                                     java.nio.ByteBuffer source, Runnable completion) {
                throw new UnsupportedOperationException("Image backend is not configured");
            }

            @Override
            public void retire(Object image) {
                throw new UnsupportedOperationException("Image backend is not configured");
            }
        }, renderThread, requirements, () -> true);
    }

    ManagedGpuResourceManager(ManagedGpuBackend backend, ManagedGpuImageBackend imageBackend,
                              BooleanSupplier renderThread, DeviceRequirementRegistry requirements) {
        this(backend, imageBackend, renderThread, requirements, () -> true);
    }

    private ManagedGpuResourceManager(ManagedGpuBackend backend, BooleanSupplier renderThread,
                                      DeviceRequirementRegistry requirements,
                                      ManagedGpuImageBackend imageBackend,
                                      BooleanSupplier runtimeDependencies) {
        this(backend, imageBackend, renderThread, requirements, runtimeDependencies);
    }

    private ManagedGpuResourceManager(ManagedGpuBackend backend, ManagedGpuImageBackend imageBackend,
                                      BooleanSupplier renderThread, DeviceRequirementRegistry requirements,
                                      BooleanSupplier runtimeDependencies) {
        this.backend = Objects.requireNonNull(backend, "backend cannot be null");
        this.imageBackend = Objects.requireNonNull(imageBackend, "imageBackend cannot be null");
        this.renderThread = Objects.requireNonNull(renderThread, "renderThread cannot be null");
        this.requirements = Objects.requireNonNull(requirements, "requirements cannot be null");
        this.runtimeDependencies = Objects.requireNonNull(runtimeDependencies, "runtimeDependencies cannot be null");
    }

    public static GpuResourceAccess productionAccess(String ownerId) {
        return INSTANCE.accessFor(ownerId);
    }

    static ManagedGpuResourceManager instance() {
        return INSTANCE;
    }

    GpuResourceAccess access(String ownerId) {
        return accessFor(ownerId);
    }

    public static void activateRuntime() {
        INSTANCE.activate();
    }

    public static void invalidateRuntimeForMemoryManagerReset() {
        INSTANCE.invalidateForMemoryManagerReset();
    }

    public static void shutdownRuntime() {
        INSTANCE.shutdown();
    }

    /** Internal bridge used by the standard overlay pipeline; no public handle escapes. */
    public static void validateOverlayTexture(String ownerId, ManagedGpuImage publicImage) {
        INSTANCE.requireOwnedImage(requireOwnerId(ownerId), publicImage);
    }

    /** Resolves a ready managed image for one render-thread descriptor update. */
    public static net.vulkanmod.vulkan.texture.VulkanImage resolveOverlayTexture(ManagedGpuImage publicImage) {
        if (!(publicImage instanceof ManagedGpuImageImpl image)
                || image.manager() != INSTANCE
                || image.state() != GpuResourceState.ACTIVE
                || !image.contentReady()) {
            return null;
        }
        return image.vulkanImage();
    }

    private GpuResourceAccess accessFor(String ownerId) {
        return new ManagedGpuResourceAccessImpl(requireOwnerId(ownerId), this);
    }

    public synchronized void activate() {
        if (!shuttingDown) {
            runtimeReady = true;
        }
    }

    public synchronized boolean isAvailable() {
        return runtimeReady && !shuttingDown && runtimeDependencies.getAsBoolean();
    }

    public synchronized ManagedGpuBuffer create(String ownerId, GpuBufferDescriptor descriptor) {
        ensureRuntimeReady();
        ensureRenderThread();
        validateDescriptor(descriptor);
        ownerId = requireOwnerId(ownerId);
        if (descriptor.size() > Long.MAX_VALUE - ownedBytes) {
            throw failure(GpuResourceFailure.ALLOCATION_FAILED,
                    "Managed GPU allocation accounting overflow");
        }
        int usageFlags = usageFlags(ownerId, descriptor.usage());

        Object backendBuffer;
        try {
            backendBuffer = backend.allocate(descriptor.size(), usageFlags);
        } catch (RuntimeException exception) {
            throw failure(GpuResourceFailure.ALLOCATION_FAILED,
                    "Managed GPU buffer allocation failed: " + safeMessage(exception));
        }

        ManagedGpuBufferImpl buffer = new ManagedGpuBufferImpl(this, ownerId, descriptor, backendBuffer);
        resources.add(buffer);
        ownedBytes += descriptor.size();
        return buffer;
    }

    public synchronized ManagedGpuImage createImage(String ownerId, GpuImageDescriptor descriptor) {
        ensureRuntimeReady();
        ensureRenderThread();
        validateImageDescriptor(descriptor);
        ownerId = requireOwnerId(ownerId);
        long allocationSize;
        try {
            allocationSize = descriptor.byteSize();
        } catch (ArithmeticException exception) {
            throw failure(GpuResourceFailure.INVALID_DESCRIPTOR,
                    "Managed GPU image byte size overflows the supported accounting range");
        }
        if (allocationSize > Long.MAX_VALUE - ownedBytes) {
            throw failure(GpuResourceFailure.ALLOCATION_FAILED,
                    "Managed GPU allocation accounting overflow");
        }

        Object backendImage;
        try {
            backendImage = imageBackend.allocate(descriptor, imageUsageFlags(descriptor));
        } catch (RuntimeException exception) {
            throw failure(GpuResourceFailure.ALLOCATION_FAILED,
                    "Managed GPU image allocation failed: " + safeMessage(exception));
        }

        ManagedGpuImageImpl image = new ManagedGpuImageImpl(this, ownerId, descriptor, backendImage);
        images.add(image);
        ownedBytes += allocationSize;
        return image;
    }

    public synchronized GpuCompletion upload(String ownerId, ManagedGpuBuffer publicBuffer,
                                              ByteBuffer source, long destinationOffset) {
        ownerId = requireOwnerId(ownerId);
        ManagedGpuBufferImpl buffer = requireOwnedBuffer(ownerId, publicBuffer);
        ensureRuntimeReadyOrResourceClosed(buffer);
        ensureRenderThread();
        if (buffer.state() != GpuResourceState.ACTIVE) {
            throw failure(GpuResourceFailure.RESOURCE_CLOSED,
                    "Managed GPU buffer is not active: " + buffer.state());
        }
        if (source == null) {
            throw failure(GpuResourceFailure.INVALID_SOURCE, "Upload source cannot be null");
        }

        long uploadSize = source.remaining();
        if (uploadSize <= 0) {
            throw failure(GpuResourceFailure.INVALID_SOURCE, "Upload source must contain at least one byte");
        }
        if (destinationOffset < 0 || destinationOffset > buffer.size() - uploadSize) {
            throw failure(GpuResourceFailure.OUT_OF_BOUNDS,
                    "Upload range exceeds fixed buffer size " + buffer.size());
        }

        ByteBuffer sourceSlice = source.slice();
        ManagedGpuCompletion completion = new ManagedGpuCompletion();
        buffer.addPending(completion);
        try {
            backend.upload(buffer.backendBuffer(), destinationOffset, sourceSlice,
                    () -> onUploadComplete(buffer, completion));
            return completion;
        } catch (RuntimeException exception) {
            buffer.fail(completion, "Managed GPU upload failed: " + safeMessage(exception));
            retireIfReady(buffer);
            throw failure(GpuResourceFailure.UPLOAD_FAILED,
                    "Managed GPU upload failed: " + safeMessage(exception));
        }
    }

    public synchronized void close(String ownerId, ManagedGpuBuffer publicBuffer) {
        ownerId = requireOwnerId(ownerId);
        ManagedGpuBufferImpl buffer = requireOwnedBuffer(ownerId, publicBuffer);
        if (buffer.state() == GpuResourceState.CLOSED) {
            return;
        }
        if (shuttingDown) {
            buffer.markShutdown("Managed GPU resources have shut down");
            return;
        }
        buffer.markClosing();
        retireIfReady(buffer);
    }

    public synchronized GpuCompletion upload(String ownerId, ManagedGpuImage publicImage, java.nio.ByteBuffer source) {
        ownerId = requireOwnerId(ownerId);
        ManagedGpuImageImpl image = requireOwnedImage(ownerId, publicImage);
        ensureRuntimeReadyOrResourceClosed(image);
        ensureRenderThread();
        if (image.state() != GpuResourceState.ACTIVE) {
            throw failure(GpuResourceFailure.RESOURCE_CLOSED,
                    "Managed GPU image is not active: " + image.state());
        }
        if (source == null) {
            throw failure(GpuResourceFailure.INVALID_SOURCE, "Upload source cannot be null");
        }
        long expectedSize;
        try {
            expectedSize = Math.multiplyExact(Math.multiplyExact((long) image.width(), image.height()), 4L);
        } catch (ArithmeticException exception) {
            throw failure(GpuResourceFailure.INVALID_IMAGE, "Managed GPU image size is not representable");
        }
        if (source.remaining() != expectedSize) {
            throw failure(GpuResourceFailure.INVALID_SOURCE,
                    "Whole-image upload requires exactly " + expectedSize + " bytes");
        }

        ByteBuffer sourceSlice = source.slice();
        ManagedGpuCompletion completion = new ManagedGpuCompletion();
        image.addPending(completion);
        try {
            imageBackend.upload(image.backendImage(), sourceSlice,
                    () -> onUploadComplete(image, completion));
            return completion;
        } catch (RuntimeException exception) {
            image.fail(completion, "Managed GPU image upload failed: " + safeMessage(exception));
            retireIfReady(image);
            throw failure(GpuResourceFailure.UPLOAD_FAILED,
                    "Managed GPU image upload failed: " + safeMessage(exception));
        }
    }

    public synchronized GpuCompletion uploadRegion(String ownerId, ManagedGpuImage publicImage,
                                                    int mipLevel, int x, int y, int width, int height,
                                                    java.nio.ByteBuffer source) {
        ownerId = requireOwnerId(ownerId);
        ManagedGpuImageImpl image = requireOwnedImage(ownerId, publicImage);
        ensureRuntimeReadyOrResourceClosed(image);
        ensureRenderThread();
        if (image.state() != GpuResourceState.ACTIVE) {
            throw failure(GpuResourceFailure.RESOURCE_CLOSED,
                    "Managed GPU image is not active: " + image.state());
        }
        validateRegion(image, mipLevel, x, y, width, height, source);

        ByteBuffer sourceSlice = source.slice();
        ManagedGpuCompletion completion = new ManagedGpuCompletion();
        image.addPending(completion);
        try {
            imageBackend.uploadRegion(image.backendImage(), mipLevel, x, y, width, height, sourceSlice,
                    () -> onUploadComplete(image, completion));
            return completion;
        } catch (RuntimeException exception) {
            image.fail(completion, "Managed GPU image region upload failed: " + safeMessage(exception));
            retireIfReady(image);
            throw failure(GpuResourceFailure.UPLOAD_FAILED,
                    "Managed GPU image region upload failed: " + safeMessage(exception));
        }
    }

    public synchronized void close(String ownerId, ManagedGpuImage publicImage) {
        ownerId = requireOwnerId(ownerId);
        ManagedGpuImageImpl image = requireOwnedImage(ownerId, publicImage);
        if (image.state() == GpuResourceState.CLOSED) {
            return;
        }
        if (shuttingDown) {
            image.markShutdown("Managed GPU resources have shut down");
            return;
        }
        RayTracingManager.beforeImageClose(image);
        WorldCompositorManager.INSTANCE.invalidateImage(image);
        image.markClosing();
        retireIfReady(image);
    }

    public synchronized long ownedResourceCount(String ownerId) {
        long count = 0;
        for (ManagedGpuBufferImpl buffer : resources) {
            if (buffer.ownerId().equals(ownerId) && buffer.state() != GpuResourceState.CLOSED) {
                count++;
            }
        }
        for (ManagedGpuImageImpl image : images) {
            if (image.ownerId().equals(ownerId) && image.state() != GpuResourceState.CLOSED) {
                count++;
            }
        }
        return count;
    }

    public synchronized long ownedAllocatedBytes(String ownerId) {
        long bytes = 0;
        for (ManagedGpuBufferImpl buffer : resources) {
            if (buffer.ownerId().equals(ownerId) && buffer.state() != GpuResourceState.CLOSED) {
                bytes = Math.addExact(bytes, buffer.size());
            }
        }
        for (ManagedGpuImageImpl image : images) {
            if (image.ownerId().equals(ownerId) && image.state() != GpuResourceState.CLOSED) {
                bytes = Math.addExact(bytes, imageByteSize(image));
            }
        }
        return bytes;
    }

    /**
     * Invalidates managed resources before the existing renderer recreates its
     * frame-count-owned MemoryManager. The service itself remains available
     * after the new MemoryManager is installed.
     */
    public synchronized void invalidateForMemoryManagerReset() {
        // Renderer.recreateSwapChain() has already waited for device/transfer work
        // before replacing MemoryManager, so this path may retire immediately.
        forceCloseAll("Renderer memory-manager reset invalidated the managed buffer", false, true);
    }

    /** Marks and retires every remaining addon resource before VMA destruction. */
    public synchronized void shutdown() {
        if (shuttingDown) {
            return;
        }
        shuttingDown = true;
        runtimeReady = false;
        forceCloseAll("Managed GPU resource manager shut down before Vulkan allocator destruction", true, true);
    }

    private void forceCloseAll(String diagnostic, boolean logLeaks) {
        forceCloseAll(diagnostic, logLeaks, false);
    }

    private void forceCloseAll(String diagnostic, boolean logLeaks, boolean forceRetire) {
        for (ManagedGpuBufferImpl buffer : new ArrayList<>(resources)) {
            if (logLeaks && buffer.state() != GpuResourceState.CLOSED) {
                Initializer.LOGGER.warn(
                        "Managed GPU resource leaked by addon owner={} size={} usage={} label={}",
                        buffer.ownerId(), buffer.size(), buffer.usage(), buffer.debugLabel());
            }
            buffer.failPending(diagnostic);
            buffer.markShutdown(diagnostic);
            retireIfReady(buffer, forceRetire);
        }
        for (ManagedGpuImageImpl image : new ArrayList<>(images)) {
            if (logLeaks && image.state() != GpuResourceState.CLOSED) {
                Initializer.LOGGER.warn(
                        "Managed GPU image leaked by addon owner={} size={}x{} format={} label={}",
                        image.ownerId(), image.width(), image.height(), image.format(), image.debugLabel());
            }
            image.failPending(diagnostic);
            image.markShutdown(diagnostic);
            retireIfReady(image, forceRetire);
        }
    }

    private void onUploadComplete(ManagedGpuBufferImpl buffer, ManagedGpuCompletion completion) {
        synchronized (this) {
            if (!buffer.complete(completion)) {
                return;
            }
            retireIfReady(buffer);
        }
    }

    private void onUploadComplete(ManagedGpuImageImpl image, ManagedGpuCompletion completion) {
        synchronized (this) {
            if (!image.complete(completion)) {
                return;
            }
            retireIfReady(image);
        }
    }

    private void retireIfReady(ManagedGpuBufferImpl buffer) {
        retireIfReady(buffer, false);
    }

    private void retireIfReady(ManagedGpuBufferImpl buffer, boolean forced) {
        if (buffer.retirementScheduled() || buffer.pendingOperations() != 0) {
            return;
        }
        if (!forced && buffer.state() != GpuResourceState.CLOSING
                && buffer.state() != GpuResourceState.FAILED
                && !shuttingDown) {
            return;
        }
        try {
            backend.retire(buffer.backendBuffer());
            buffer.markRetirementScheduled();
            resources.remove(buffer);
            ownedBytes -= buffer.size();
        } catch (RuntimeException exception) {
            buffer.failPending("Managed GPU retirement failed: " + safeMessage(exception));
            Initializer.LOGGER.error("Managed GPU buffer retirement failed for owner {}", exception,
                    buffer.ownerId());
        }
    }

    private void retireIfReady(ManagedGpuImageImpl image) {
        retireIfReady(image, false);
    }

    private void retireIfReady(ManagedGpuImageImpl image, boolean forced) {
        if (image.retirementScheduled() || image.pendingOperations() != 0) {
            return;
        }
        if (!forced && image.state() != GpuResourceState.CLOSING
                && image.state() != GpuResourceState.FAILED
                && !shuttingDown) {
            return;
        }
        try {
            imageBackend.retire(image.backendImage());
            image.markRetirementScheduled();
            images.remove(image);
            ownedBytes -= imageByteSize(image);
        } catch (RuntimeException exception) {
            image.failPending("Managed GPU image retirement failed: " + safeMessage(exception));
            Initializer.LOGGER.error("Managed GPU image retirement failed for owner {}", exception,
                    image.ownerId());
        }
    }

    private int usageFlags(String ownerId, Set<GpuBufferUsage> usage) {
        // Every managed buffer is an upload destination; keep this internal transfer
        // capability out of the public semantic usage contract.
        int flags = VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        if (usage.contains(GpuBufferUsage.STORAGE)) {
            flags |= VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
        }
        if (usage.contains(GpuBufferUsage.DEVICE_ADDRESS)) {
            requireCapabilityEnabled(DeviceCapability.BUFFER_DEVICE_ADDRESS);
            requireOwnerRequirement(ownerId, "DEVICE_ADDRESS",
                    DeviceCapability.BUFFER_DEVICE_ADDRESS,
                    DeviceCapability.ACCELERATION_STRUCTURE,
                    DeviceCapability.RAY_QUERY,
                    DeviceCapability.RAY_TRACING_PIPELINE);
            flags |= VK12.VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT;
        }
        if (usage.contains(GpuBufferUsage.ACCELERATION_STRUCTURE_BUILD_INPUT)) {
            requireCapabilityEnabled(DeviceCapability.BUFFER_DEVICE_ADDRESS);
            requireCapabilityEnabled(DeviceCapability.ACCELERATION_STRUCTURE);
            requireOwnerRequirement(ownerId, "ACCELERATION_STRUCTURE_BUILD_INPUT",
                    DeviceCapability.ACCELERATION_STRUCTURE,
                    DeviceCapability.RAY_QUERY,
                    DeviceCapability.RAY_TRACING_PIPELINE);
          flags |= VK12.VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT;
          flags |= VK_BUFFER_USAGE_ACCELERATION_STRUCTURE_BUILD_INPUT_READ_ONLY_BIT_KHR;
          // Internal AS builds snapshot addon geometry into core-owned input
          // storage, so the source buffer needs the Vulkan transfer-source
          // capability without adding a public usage semantic.
          flags |= VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
        }
        return flags;
    }

    private static int imageUsageFlags(GpuImageDescriptor descriptor) {
        return VulkanManagedGpuImageBackend.usageFlags(descriptor);
    }

    private void requireCapabilityEnabled(DeviceCapability capability) {
        var snapshot = requirements.snapshot();
        if (!snapshot.isEnabled(capability)) {
            throw failure(GpuResourceFailure.CAPABILITY_NOT_ENABLED,
                    "Capability " + capability + " is not logically enabled; state is "
                            + snapshot.state(capability));
        }
    }

    private void requireOwnerRequirement(String ownerId, String usageName, DeviceCapability... capabilities) {
        for (DeviceCapability capability : capabilities) {
            var registration = requirements.find(ownerId, capability);
            if (registration.isPresent() && registration.get().status()
                    == net.vulkanmod.api.device.DeviceRequirementStatus.ENABLED) {
                return;
            }
        }
        throw failure(GpuResourceFailure.OWNER_REQUIREMENT_MISSING,
                "Owner " + ownerId + " did not declare an enabled Phase 3A requirement for " + usageName);
    }

    private ManagedGpuBufferImpl requireOwnedBuffer(String ownerId, ManagedGpuBuffer publicBuffer) {
        if (!(publicBuffer instanceof ManagedGpuBufferImpl buffer)) {
            throw failure(GpuResourceFailure.OWNER_MISMATCH,
                    "Buffer was not allocated by Helios's managed GPU resource service");
        }
        if (buffer.manager() != this || !buffer.ownerId().equals(ownerId)) {
            throw failure(GpuResourceFailure.OWNER_MISMATCH,
                    "Managed GPU buffer belongs to a different addon owner");
        }
        return buffer;
    }

    private ManagedGpuImageImpl requireOwnedImage(String ownerId, ManagedGpuImage publicImage) {
        if (!(publicImage instanceof ManagedGpuImageImpl image)) {
            throw failure(GpuResourceFailure.OWNER_MISMATCH,
                    "Image was not allocated by Helios's managed GPU resource service");
        }
        if (image.manager() != this || !image.ownerId().equals(ownerId)) {
            throw failure(GpuResourceFailure.OWNER_MISMATCH,
                    "Managed GPU image belongs to a different addon owner");
        }
        return image;
    }

    private void ensureRuntimeReady() {
        if (!isAvailable()) {
            throw failure(shuttingDown ? GpuResourceFailure.SHUTDOWN
                            : GpuResourceFailure.SERVICE_UNAVAILABLE,
                    shuttingDown
                            ? "Managed GPU resources have shut down"
                            : "Managed GPU resources are unavailable until renderer readiness");
        }
    }

    private void ensureRuntimeReadyOrResourceClosed(ManagedGpuBufferImpl buffer) {
        if (shuttingDown || buffer.state() == GpuResourceState.CLOSED) {
            throw failure(shuttingDown ? GpuResourceFailure.SHUTDOWN : GpuResourceFailure.RESOURCE_CLOSED,
                    shuttingDown ? "Managed GPU resources have shut down" : "Managed GPU buffer is closed");
        }
        ensureRuntimeReady();
    }

    private void ensureRuntimeReadyOrResourceClosed(ManagedGpuImageImpl image) {
        if (shuttingDown || image.state() == GpuResourceState.CLOSED) {
            throw failure(shuttingDown ? GpuResourceFailure.SHUTDOWN : GpuResourceFailure.RESOURCE_CLOSED,
                    shuttingDown ? "Managed GPU resources have shut down" : "Managed GPU image is closed");
        }
        ensureRuntimeReady();
    }

    private void ensureRenderThread() {
        if (!renderThread.getAsBoolean()) {
            throw failure(GpuResourceFailure.WRONG_THREAD,
                    "Managed GPU resource operations must originate on the Minecraft render thread");
        }
    }

    private static void validateDescriptor(GpuBufferDescriptor descriptor) {
        if (descriptor == null || descriptor.size() <= 0 || descriptor.usage().isEmpty()) {
            throw failure(GpuResourceFailure.INVALID_DESCRIPTOR,
                    "Managed GPU buffer descriptors require size > 0 and at least one semantic usage");
        }
    }

    private static void validateImageDescriptor(GpuImageDescriptor descriptor) {
        if (descriptor == null || descriptor.width() <= 0 || descriptor.height() <= 0
                || descriptor.usage().isEmpty()) {
            throw failure(GpuResourceFailure.INVALID_DESCRIPTOR,
                    "Managed GPU image descriptors require positive dimensions and semantic usage");
        }
        if (descriptor.format() != net.vulkanmod.api.gpu.GpuImageFormat.RGBA8_UNORM) {
            throw failure(GpuResourceFailure.UNSUPPORTED_FORMAT,
                    "Only RGBA8_UNORM managed images are currently supported");
        }
        try {
            descriptor.byteSize();
        } catch (ArithmeticException exception) {
            throw failure(GpuResourceFailure.INVALID_DESCRIPTOR,
                    "Managed GPU image byte size overflows the supported range");
        }
    }

    private static long imageByteSize(ManagedGpuImageImpl image) {
        return Math.multiplyExact(Math.multiplyExact((long) image.width(), image.height()), 4L);
    }

    private static void validateRegion(ManagedGpuImageImpl image, int mipLevel, int x, int y,
                                       int width, int height, ByteBuffer source) {
        if (mipLevel != 0) {
            throw failure(GpuResourceFailure.INVALID_IMAGE,
                    "Managed GPU images currently expose only mip level 0");
        }
        if (width <= 0 || height <= 0 || x < 0 || y < 0
                || x > image.width() - width || y > image.height() - height) {
            throw failure(GpuResourceFailure.OUT_OF_BOUNDS,
                    "Image region " + x + "," + y + " " + width + "x" + height
                            + " exceeds image bounds " + image.width() + "x" + image.height());
        }
        if (source == null) {
            throw failure(GpuResourceFailure.INVALID_SOURCE, "Image region source cannot be null");
        }
        long expectedSize;
        try {
            expectedSize = Math.multiplyExact(Math.multiplyExact((long) width, height), 4L);
        } catch (ArithmeticException exception) {
            throw failure(GpuResourceFailure.INVALID_SOURCE, "Image region byte size is not representable");
        }
        if (source.remaining() != expectedSize) {
            throw failure(GpuResourceFailure.INVALID_SOURCE,
                    "RGBA8 image region upload requires exactly " + expectedSize + " bytes");
        }
    }

    private static String requireOwnerId(String ownerId) {
        ownerId = Objects.requireNonNull(ownerId, "ownerId cannot be null").trim();
        if (ownerId.isEmpty()) {
            throw new IllegalArgumentException("ownerId cannot be blank");
        }
        return ownerId;
    }

    private static GpuResourceException failure(GpuResourceFailure failure, String diagnostic) {
        return new GpuResourceException(failure, diagnostic);
    }

    private static String safeMessage(RuntimeException exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    synchronized ManagedGpuResourceManager manager() {
        return this;
    }
}
