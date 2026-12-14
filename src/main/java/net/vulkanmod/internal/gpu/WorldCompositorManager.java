package net.vulkanmod.internal.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.Initializer;
import net.vulkanmod.api.gpu.CompositorAccess;
import net.vulkanmod.api.gpu.CompositorRegistration;
import net.vulkanmod.api.gpu.GpuImageUsage;
import net.vulkanmod.api.gpu.GpuResourceException;
import net.vulkanmod.api.gpu.GpuResourceFailure;
import net.vulkanmod.api.gpu.GpuResourceState;
import net.vulkanmod.api.gpu.ManagedGpuImage;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.pass.MainPass;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.util.DrawUtil;
import org.lwjgl.system.MemoryStack;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Core-owned, single-source world compositor boundary. */
public final class WorldCompositorManager {
    public static final WorldCompositorManager INSTANCE = new WorldCompositorManager();

    private CompositorRegistrationImpl activeRegistration;
    private boolean shuttingDown;
    private long lastComposedFrame = Long.MIN_VALUE;
    private final ManagedGpuResourceManager resourceManager;
    private final BooleanSupplier renderThread;
    private final BooleanSupplier resourcesAvailable;

    private WorldCompositorManager() {
        this(ManagedGpuResourceManager.instance(), RenderSystem::isOnRenderThread,
                ManagedGpuResourceManager.instance()::isAvailable);
    }

    WorldCompositorManager(ManagedGpuResourceManager resourceManager,
                           BooleanSupplier renderThread, BooleanSupplier resourcesAvailable) {
        this.resourceManager = Objects.requireNonNull(resourceManager, "resourceManager cannot be null");
        this.renderThread = Objects.requireNonNull(renderThread, "renderThread cannot be null");
        this.resourcesAvailable = Objects.requireNonNull(resourcesAvailable, "resourcesAvailable cannot be null");
    }

    public static CompositorAccess productionAccess(String ownerId) {
        return INSTANCE.accessFor(requireOwnerId(ownerId));
    }

    CompositorAccess access(String ownerId) {
        return accessFor(requireOwnerId(ownerId));
    }

    private synchronized CompositorAccess accessFor(String ownerId) {
        return new Access(ownerId);
    }

    public synchronized void shutdown() {
        shuttingDown = true;
        if (activeRegistration != null) {
            activeRegistration.deactivate();
            activeRegistration = null;
        }
    }

    public synchronized void invalidateForMemoryManagerReset() {
        if (activeRegistration != null) {
            activeRegistration.deactivate();
            activeRegistration = null;
        }
    }

    synchronized void invalidateImage(ManagedGpuImageImpl image) {
        if (activeRegistration != null && activeRegistration.image() == image) {
            activeRegistration.deactivate();
            activeRegistration = null;
        }
    }

    /** Records at most one source composite for the current VulkanMod frame. */
    public void composeWorld() {
        if (!renderThread.getAsBoolean()) {
            return;
        }
        Renderer renderer = Renderer.getInstance();
        if (renderer == null || Renderer.skipRendering || !Renderer.isRecording()
                || renderer.getMainPass() == null) {
            return;
        }

        ManagedGpuImageImpl image;
        synchronized (this) {
            if (shuttingDown || activeRegistration == null || !activeRegistration.isActive()) {
                return;
            }
            long frame = renderer.getFrameSerial();
            if (lastComposedFrame == frame) {
                return;
            }
            image = activeRegistration.image();
            if (!image.contentReady() || image.state() != GpuResourceState.ACTIVE) {
                return;
            }
            lastComposedFrame = frame;
        }

        try {
            RayTracingManager.checkpoint(Renderer.getCommandBuffer(), RayTracingManager.CHECKPOINT_BEFORE_COMPOSITOR);
            // The source transition and fullscreen draw must not occur inside the
            // world render pass. MainPass then rebinds its LOAD-preserving target.
            renderer.endRenderPass(Renderer.getCommandBuffer());
            MainPass mainPass = renderer.getMainPass();
            mainPass.rebindMainTarget();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                image.vulkanImage().readOnlyLayout(stack, Renderer.getCommandBuffer());
            }
            VTextureSelector.bindTexture(image.vulkanImage());
            DrawUtil.blitToScreen();
            RayTracingManager.checkpoint(Renderer.getCommandBuffer(), RayTracingManager.CHECKPOINT_AFTER_COMPOSITOR);
        } catch (RuntimeException exception) {
            if (renderer.getBoundRenderPass() == null && renderer.getMainPass() != null) {
                try {
                    renderer.getMainPass().rebindMainTarget();
                } catch (RuntimeException recoveryException) {
                    exception.addSuppressed(recoveryException);
                }
            }
            Initializer.LOGGER.error("Managed world compositor failed; normal world output remains active", exception);
        }
    }

    synchronized boolean isCurrent(CompositorRegistrationImpl registration) {
        return activeRegistration == registration && !shuttingDown;
    }

    synchronized CompositorRegistration register(String ownerId, ManagedGpuImage publicImage) {
        ensureAvailable();
        ensureRenderThread();
        if (!(publicImage instanceof ManagedGpuImageImpl image)
                || image.manager() != resourceManager) {
            throw failure(GpuResourceFailure.OWNER_MISMATCH,
                    "Compositor image was not created by Helios's managed image service");
        }
        if (!image.ownerId().equals(ownerId)) {
            throw failure(GpuResourceFailure.OWNER_MISMATCH,
                    "Managed compositor image belongs to a different addon owner");
        }
        if (image.state() != GpuResourceState.ACTIVE) {
            throw failure(GpuResourceFailure.RESOURCE_CLOSED,
                    "Compositor source image is not active: " + image.state());
        }
        if (!image.usage().contains(GpuImageUsage.COMPOSITOR_SOURCE)) {
            throw failure(GpuResourceFailure.INVALID_IMAGE,
                    "Compositor source requires COMPOSITOR_SOURCE image usage");
        }
        if (activeRegistration != null && activeRegistration.isActive()) {
            throw failure(GpuResourceFailure.COMPOSITOR_ALREADY_OWNED,
                    "The world compositor already has an active source");
        }
        CompositorRegistrationImpl registration = new CompositorRegistrationImpl(this, ownerId, image);
        activeRegistration = registration;
        return registration;
    }

    synchronized void release(CompositorRegistrationImpl registration, String ownerId, ManagedGpuImageImpl image) {
        if (activeRegistration == registration && Objects.equals(ownerId, registration.ownerId())
                && image == registration.image()) {
            activeRegistration = null;
        }
    }

    private void ensureAvailable() {
        if (shuttingDown || !resourcesAvailable.getAsBoolean()) {
            throw failure(shuttingDown ? GpuResourceFailure.SHUTDOWN : GpuResourceFailure.SERVICE_UNAVAILABLE,
                    "The world compositor is unavailable before renderer readiness or after shutdown");
        }
    }

    private void ensureRenderThread() {
        if (!renderThread.getAsBoolean()) {
            throw failure(GpuResourceFailure.WRONG_THREAD,
                    "Compositor registration changes must originate on the Minecraft render thread");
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

    private final class Access implements CompositorAccess {
        private final String ownerId;

        private Access(String ownerId) {
            this.ownerId = ownerId;
        }

        @Override
        public boolean isAvailable() {
            return !shuttingDown && resourcesAvailable.getAsBoolean();
        }

        @Override
        public CompositorRegistration setWorldSource(ManagedGpuImage image) {
            return register(ownerId, image);
        }
    }

}
