package net.vulkanmod.mixin.window;

import com.mojang.blaze3d.platform.DisplayData;
import com.mojang.blaze3d.platform.ScreenManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.WindowEventHandler;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.vulkanmod.Initializer;
import net.vulkanmod.config.Config;
import net.vulkanmod.config.Platform;
import net.vulkanmod.config.video.VideoModeManager;
import net.vulkanmod.config.option.Options;
import net.vulkanmod.config.video.VideoModeSet;
import net.vulkanmod.config.video.WindowMode;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.backend.VulkanStartFailure;
import net.vulkanmod.integration.embeddium.EmbeddiumCompat;
import net.vulkanmod.integration.forge.EarlyDisplayBridge;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GLCapabilities;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import static org.lwjgl.glfw.GLFW.*;

@Mixin(Window.class)
public abstract class WindowMixin {
    @Mutable @Final @Shadow private long window;

    @Shadow private boolean vsync;
    @Shadow private boolean fullscreen;

    @Shadow @Final private static Logger LOGGER;

    @Shadow private int windowedX;
    @Shadow private int windowedY;
    @Shadow private int windowedWidth;
    @Shadow private int windowedHeight;
    @Shadow private int x;
    @Shadow private int y;
    @Shadow private int width;
    @Shadow private int height;

    @Shadow private int framebufferWidth;
    @Shadow private int framebufferHeight;

    @Shadow private void onMove(long window, int x, int y) { }

    @Shadow private void onFocus(long window, boolean focused) { }

    @Shadow private void onEnter(long window, boolean entered) { }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwWindowHint(II)V", remap = false))
    private void skipVanillaWindowHints(int hint, int value) { }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraftforge/fml/loading/ImmediateWindowHandler;setupMinecraftWindow(Ljava/util/function/IntSupplier;Ljava/util/function/IntSupplier;Ljava/util/function/Supplier;Ljava/util/function/LongSupplier;)J", remap = false))
    private long vulkanmod$setupNoApiMinecraftWindow(IntSupplier width, IntSupplier height, Supplier<String> title, LongSupplier monitor) {
        // From here until RenderSystem.initRenderer completes, a failed or crashed start makes the next launch
        // use OpenGL (BackendSelection).
        BackendSelection.markVulkanInitStarted();
        try {
            return this.vulkanmod$createNoApiWindow(width, height, title, monitor);
        } catch (RuntimeException | Error e) {
            VulkanStartFailure.report(e);
            throw e;
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private long vulkanmod$createNoApiWindow(IntSupplier width, IntSupplier height, Supplier<String> title, LongSupplier monitor) {
        GLFW.glfwWindowHint(GLFW_CLIENT_API, GLFW_NO_API);

        boolean undecoratedWayland = (Platform.isGnome() | Platform.isWeston() | Platform.isGeneric()) && Platform.isWayLand();
        GLFW.glfwWindowHint(GLFW_DECORATED, undecoratedWayland ? GLFW_FALSE : GLFW_TRUE);
        // While Forge's early window shows the loading screen, keep this window hidden; it is shown once
        // loading finishes (EarlyDisplayBridge.handOver) so startup looks the same as with OpenGL.
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, EarlyDisplayBridge.isEarlyDisplayActive() ? GLFW_FALSE : GLFW_TRUE);
        GLFW.glfwWindowHint(GLFW.GLFW_MAXIMIZED, EarlyDisplayBridge.isEarlyWindowMaximized() ? GLFW_TRUE : GLFW_FALSE);

        long window = GLFW.glfwCreateWindow(width.getAsInt(), height.getAsInt(), title.get(), monitor.getAsLong(), 0L);
        if (window == 0L) {
            throw new IllegalStateException("Failed to create GLFW_NO_API Minecraft window for Vulkan");
        }

        return window;
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwMakeContextCurrent(J)V", remap = false))
    private void skipOpenGLContext(long window) { }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL;createCapabilities()Lorg/lwjgl/opengl/GLCapabilities;", remap = false))
    private GLCapabilities skipCreateCapabilities() {
        return null;
    }

    @Inject(method = "<init>", at = @At(value = "RETURN"))
    private void getHandle(WindowEventHandler windowEventHandler, ScreenManager screenManager, DisplayData displayData, String string, String string2, CallbackInfo ci) {
        VRenderSystem.setWindow(this.window);
    }

    // Embeddium's max_frame_rate is a vanilla option; keep it authoritative so its bindings cannot leave Window stale.
    @Inject(method = "getFramerateLimit", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$useEmbeddiumFramerateLimit(CallbackInfoReturnable<Integer> cir) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.options != null && EmbeddiumCompat.isLoaded()) {
            cir.setReturnValue(minecraft.options.framerateLimit().get());
        }
    }

    /**
     * @author
     * @reason Forward vsync changes to the Vulkan swapchain instead of an OpenGL context.
     */
    @Overwrite
    public void updateVsync(boolean vsync) {
        this.vsync = vsync;
        Vulkan.setVsync(vsync);
    }

    /**
     * @author
     * @reason Track fullscreen toggles locally and defer the actual mode switch to the Vulkan window flow.
     */
    @Overwrite
    public void toggleFullScreen() {
        this.fullscreen = !this.fullscreen;
        Options.fullscreenDirty = true;
    }

    /**
     * @author
     * @reason Present frames without relying on an OpenGL back buffer and handle deferred fullscreen updates.
     */
    @Overwrite
    public void updateDisplay() {
        RenderSystem.flipFrame(this.window);

        if (Options.fullscreenDirty) {
            Options.fullscreenDirty = false;
            this.updateFullscreen(this.vsync);
        }
    }

    /**
     * @author
     * @reason Defer display resizing until the Vulkan swapchain has been recreated.
     */
    @Overwrite
    private void updateFullscreen(boolean vsync) {
        RenderSystem.assertOnRenderThread();

        try {
            this.setMode();
            this.updateVsync(vsync);
        } catch (Exception exception) {
            LOGGER.error("Couldn't toggle fullscreen", exception);
        }
    }

    private boolean wasOnFullscreen = false;

    private static boolean vulkanmod$isValidVideoMode(VideoModeSet.VideoMode videoMode) {
        return videoMode != null && videoMode.width > 0 && videoMode.height > 0 && videoMode.refreshRate > 0;
    }

    private static VideoModeSet.VideoMode vulkanmod$getSafeFullscreenMode(Config config, long monitor) {
        VideoModeSet.VideoMode configuredMode = config != null ? config.videoMode : null;

        if (vulkanmod$isValidVideoMode(configuredMode)) {
            VideoModeSet set = VideoModeManager.getFromVideoMode(configuredMode);
            if (set != null && set.hasRefreshRate(configuredMode.refreshRate)) {
                return configuredMode;
            }
        }

        LOGGER.error("Resolution not supported, using current monitor mode as fallback");
        VideoModeSet.VideoMode currentMode = VideoModeManager.getCurrentVideoMode(monitor);
        if (vulkanmod$isValidVideoMode(currentMode)) {
            return currentMode;
        }

        return VideoModeManager.getFirstAvailable().getVideoMode();
    }

    private void vulkanmod$setWindowMonitor(long monitor, int x, int y, int width, int height, int refreshRate) {
        if (Renderer.getInstance() != null) {
            Vulkan.waitIdle();
        }

        GLFW.glfwSetWindowMonitor(this.window, monitor, x, y, width, height, refreshRate);
        Renderer.scheduleSwapChainUpdate();
    }

    /**
     * @author
     * @reason Replace vanilla OpenGL window-mode switching with Vulkan-compatible fullscreen and borderless handling.
     */
    @Overwrite
    private void setMode() {
        Config config = Initializer.CONFIG;
        if (config == null) {
            if (this.fullscreen) {
                long monitor = GLFW.glfwGetPrimaryMonitor();
                VideoModeSet.VideoMode videoMode = vulkanmod$getSafeFullscreenMode(null, monitor);
                this.width = videoMode.width;
                this.height = videoMode.height;
                this.vulkanmod$setWindowMonitor(monitor, 0, 0, this.width, this.height, videoMode.refreshRate);
            } else {
                this.x = this.windowedX;
                this.y = this.windowedY;
                this.width = this.windowedWidth;
                this.height = this.windowedHeight;
                this.vulkanmod$setWindowMonitor(0L, this.x, this.y, this.width, this.height, -1);
                GLFW.glfwSetWindowAttrib(this.window, GLFW_DECORATED, GLFW_TRUE);
            }

            this.wasOnFullscreen = this.fullscreen;
            return;
        }

        long monitor = GLFW.glfwGetPrimaryMonitor();
        if (this.fullscreen) {
            {
                VideoModeSet.VideoMode videoMode = vulkanmod$getSafeFullscreenMode(config, monitor);

                if (!this.wasOnFullscreen) {
                    this.windowedX = this.x;
                    this.windowedY = this.y;
                    this.windowedWidth = this.width;
                    this.windowedHeight = this.height;
                }

                this.x = 0;
                this.y = 0;
                this.width = videoMode.width;
                this.height = videoMode.height;
                this.vulkanmod$setWindowMonitor(monitor, this.x, this.y, this.width, this.height, videoMode.refreshRate);

                this.wasOnFullscreen = true;
            }
        }
        else if (config.windowMode == WindowMode.WINDOWED_FULLSCREEN.mode) {
            VideoModeSet.VideoMode videoMode = VideoModeManager.getOsVideoMode();

            if (!this.wasOnFullscreen) {
                this.windowedX = this.x;
                this.windowedY = this.y;
                this.windowedWidth = this.width;
                this.windowedHeight = this.height;
            }

            int width = videoMode.width;
            int height = videoMode.height;

            GLFW.glfwSetWindowAttrib(this.window, GLFW_DECORATED, GLFW_FALSE);
            this.vulkanmod$setWindowMonitor(0L, 0, 0, width, height, -1);

            this.width = width;
            this.height = height;
            this.wasOnFullscreen = true;
        } else {
            this.x = this.windowedX;
            this.y = this.windowedY;
            this.width = this.windowedWidth;
            this.height = this.windowedHeight;

            this.vulkanmod$setWindowMonitor(0L, this.x, this.y, this.width, this.height, -1);
            GLFW.glfwSetWindowAttrib(this.window, GLFW_DECORATED, GLFW_TRUE);

            this.wasOnFullscreen = false;
        }
    }

    /**
     * @author
     * @reason
     */
    @Overwrite
    private void onFramebufferResize(long window, int width, int height) {
        if (window == this.window) {
            if(width > 0 && height > 0) {
                this.framebufferWidth = width;
                this.framebufferHeight = height;
                Renderer.scheduleSwapChainUpdate();
            }

        }
    }

    /**
     * @author
     * @reason
     */
    @Overwrite
    private void onResize(long window, int width, int height) {
        if (window != this.window) {
            return;
        }

        boolean sizeChanged = this.width != width || this.height != height;
        this.width = width;
        this.height = height;

        if(width > 0 && height > 0 && sizeChanged) {
            Renderer.scheduleSwapChainUpdate();
        }
    }

}
