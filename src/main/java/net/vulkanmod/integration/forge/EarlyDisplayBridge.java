package net.vulkanmod.integration.forge;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.fml.earlydisplay.DisplayWindow;
import net.minecraftforge.fml.loading.ImmediateWindowHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.system.JNI;
import org.lwjgl.system.Library;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Platform;
import org.lwjgl.system.SharedLibrary;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Keeps Forge's early loading window on screen for the whole startup under the Vulkan backend.
 * <p>
 * With OpenGL, Forge hands its early window (and GL context) over to Minecraft and {@code ForgeLoadingOverlay}
 * keeps drawing the early-display scene into it. The Vulkan backend needs its own {@code GLFW_NO_API} window,
 * so instead the Minecraft window is created hidden, the early window keeps rendering on its own thread and GL
 * context until resource loading finishes, and only then is the Vulkan window shown and the early window torn
 * down. The early-display classes live outside the game layer and cannot be mixed into, hence reflection.
 * <p>
 * Every GL call here runs on the early display's render thread with its context current: the main thread has
 * no GL context under Vulkan.
 */
public final class EarlyDisplayBridge {
    private static final Logger LOGGER = LogManager.getLogger("Helios");
    private static final ResourceLocation MOJANG_LOGO = ResourceLocation.parse("textures/gui/title/mojangstudios.png");
    private static final long SHUTDOWN_TIMEOUT_MS = 2000L;

    private EarlyDisplayBridge() {
    }

    /** Whether Forge's early loading window is in use (it is replaced by a dummy provider when disabled). */
    public static boolean isEarlyDisplayActive() {
        return earlyDisplayWindow() != null;
    }

    /**
     * Whether the early window is maximized (Forge's {@code earlyWindowMaximized}, the launcher's maximized flag, or
     * the player maximizing it while loading). With OpenGL Minecraft keeps that window and so its state; the Vulkan
     * window has to be created the same way.
     */
    public static boolean isEarlyWindowMaximized() {
        DisplayWindow displayWindow = earlyDisplayWindow();
        if (displayWindow == null) {
            return false;
        }
        try {
            long window = windowHandle(displayWindow);
            return window != 0L && GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_MAXIMIZED) == GLFW.GLFW_TRUE;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static DisplayWindow earlyDisplayWindow() {
        try {
            Field providerField = ImmediateWindowHandler.class.getDeclaredField("provider");
            providerField.setAccessible(true);
            return unwrapDisplayWindow(providerField.get(null));
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("Unable to query Forge early display provider; assuming it is inactive", e);
            return null;
        }
    }

    /**
     * Newer Forge builds (47.4.2x) wrap the provider ({@code ImmediateWindowHandler$Wrapper}, field {@code delegate}).
     * Follows any field holding another {@link ImmediateWindowProvider} rather than a specific wrapper class, so
     * both older and newer Forge (and further wrapping) resolve to the real {@code DisplayWindow}.
     */
    private static DisplayWindow unwrapDisplayWindow(Object provider) throws IllegalAccessException {
        for (int depth = 0; depth < 4 && provider != null; depth++) {
            if (provider instanceof DisplayWindow displayWindow) {
                return displayWindow;
            }
            Object inner = null;
            for (Field field : provider.getClass().getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())
                        && net.minecraftforge.fml.loading.ImmediateWindowProvider.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    inner = field.get(provider);
                    break;
                }
            }
            provider = inner;
        }
        return null;
    }

    /**
     * Gives the early window its Mojang logo element. Forge passes Minecraft's texture id, which only exists in the
     * early window's context when that context is shared with Minecraft (OpenGL backend), so the logo is uploaded
     * again into the early window's own context.
     */
    public static void addMojangLogo(DisplayWindow displayWindow, ResourceManager resources) {
        int width;
        int height;
        ByteBuffer pixels;
        try (InputStream in = resources.open(MOJANG_LOGO); NativeImage image = NativeImage.read(in)) {
            width = image.getWidth();
            height = image.getHeight();
            pixels = MemoryUtil.memAlloc(width * height * 4);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    // NativeImage packs ABGR, i.e. RGBA bytes in little-endian memory order.
                    pixels.putInt((y * width + x) * 4, image.getPixelRGBA(x, y));
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Unable to load Mojang logo for the early loading window", e);
            return;
        }

        try {
            long window = windowHandle(displayWindow);
            renderScheduler(displayWindow).execute(() -> {
                try {
                    GLFW.glfwMakeContextCurrent(window);
                    int texture = GL11C.glGenTextures();
                    GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
                    GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR);
                    GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_LINEAR);
                    GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL12C.GL_CLAMP_TO_EDGE);
                    GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL12C.GL_CLAMP_TO_EDGE);
                    GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, width, height, 0,
                            GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
                    GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0);
                    displayWindow.addMojangTexture(texture);
                } catch (Throwable t) {
                    LOGGER.warn("Unable to upload Mojang logo to the early loading window", t);
                } finally {
                    GLFW.glfwMakeContextCurrent(0L);
                    MemoryUtil.memFree(pixels);
                }
            });
        } catch (ReflectiveOperationException | RuntimeException e) {
            MemoryUtil.memFree(pixels);
            LOGGER.warn("Unable to schedule Mojang logo upload for the early loading window", e);
        }
    }

    /** Pixels of the early window's scene framebuffer, top row first, plus the layout data needed to place it. */
    public record SceneSnapshot(NativeImage image, int sceneWidth, int sceneHeight, int sceneScale, int backgroundArgb) {
    }

    /**
     * Reads back the early window's current scene (logo, progress bars, ...) so the Vulkan window can show the very
     * same frame while it fades out, as {@code ForgeLoadingOverlay} does with OpenGL. Returns {@code null} on failure.
     */
    public static SceneSnapshot captureScene(DisplayWindow displayWindow) {
        try {
            var context = displayWindow.context();
            int sceneWidth = context.width();
            int sceneHeight = context.height();
            int sceneScale = context.scale();
            int width = sceneWidth * sceneScale;
            int height = sceneHeight * sceneScale;
            var background = context.colourScheme().background();
            int backgroundArgb = 0xFF000000 | background.red() << 16 | background.green() << 8 | background.blue();

            long window = windowHandle(displayWindow);
            int texture = displayWindow.getFramebufferTextureId();
            ByteBuffer pixels = MemoryUtil.memAlloc(width * height * 4);
            try {
                renderScheduler(displayWindow).submit(() -> {
                    try {
                        GLFW.glfwMakeContextCurrent(window);
                        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
                        GL11C.glPixelStorei(GL11C.GL_PACK_ALIGNMENT, 4);
                        GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
                        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0);
                    } finally {
                        GLFW.glfwMakeContextCurrent(0L);
                    }
                }).get(SHUTDOWN_TIMEOUT_MS, TimeUnit.MILLISECONDS);

                // The scene is painted with a top-left origin, so the first texture row is the top of the image.
                NativeImage image = new NativeImage(width, height, false);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        image.setPixelRGBA(x, y, pixels.getInt((y * width + x) * 4));
                    }
                }
                return new SceneSnapshot(image, sceneWidth, sceneHeight, sceneScale, backgroundArgb);
            } finally {
                MemoryUtil.memFree(pixels);
            }
        } catch (Exception e) {
            LOGGER.warn("Unable to capture Forge early loading window for the fade-out", e);
            return null;
        }
    }

    /** Shows the Vulkan window where the early window is, so the swap does not move anything on screen. */
    public static void showMinecraftWindow(long minecraftWindow, DisplayWindow displayWindow) {
        try {
            long earlyWindow = windowHandle(displayWindow);
            boolean windowed = GLFW.glfwGetWindowMonitor(minecraftWindow) == 0L
                    && GLFW.glfwGetWindowAttrib(minecraftWindow, GLFW.GLFW_MAXIMIZED) == GLFW.GLFW_FALSE
                    && GLFW.glfwGetWindowAttrib(earlyWindow, GLFW.GLFW_MAXIMIZED) == GLFW.GLFW_FALSE;
            // Windows animates a window that appears or disappears (zoom + fade); both windows animating
            // at once reads as a jump, so the swap is made instant.
            disableWindowTransitions(minecraftWindow);
            disableWindowTransitions(earlyWindow);
            if (earlyWindow != 0L && windowed) {
                int[] x = new int[1];
                int[] y = new int[1];
                GLFW.glfwGetWindowPos(earlyWindow, x, y);
                GLFW.glfwSetWindowPos(minecraftWindow, x[0], y[0]);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.debug("Unable to align the Vulkan window with the early loading window", e);
        }
        GLFW.glfwShowWindow(minecraftWindow);
        GLFW.glfwFocusWindow(minecraftWindow);
    }

    private static final int DWMWA_TRANSITIONS_FORCEDISABLED = 3;
    private static long dwmSetWindowAttribute = -1L;

    /** Turns off the DWM show/hide animation of a window; no-op outside Windows or when unavailable. */
    private static void disableWindowTransitions(long glfwWindow) {
        if (glfwWindow == 0L || Platform.get() != Platform.WINDOWS) {
            return;
        }
        try {
            if (dwmSetWindowAttribute == -1L) {
                SharedLibrary dwmapi = Library.loadNative(EarlyDisplayBridge.class, "org.lwjgl", "dwmapi");
                dwmSetWindowAttribute = dwmapi.getFunctionAddress("DwmSetWindowAttribute");
            }
            long hwnd = GLFWNativeWin32.glfwGetWin32Window(glfwWindow);
            if (dwmSetWindowAttribute == 0L || hwnd == 0L) {
                return;
            }
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer disabled = stack.ints(1);
                JNI.callPPI(hwnd, DWMWA_TRANSITIONS_FORCEDISABLED, MemoryUtil.memAddress(disabled), Integer.BYTES,
                        dwmSetWindowAttribute);
            }
        } catch (Throwable t) {
            dwmSetWindowAttribute = 0L;
            LOGGER.debug("Unable to disable window transitions", t);
        }
    }

    /**
     * Retires the early window: its render loop is stopped, its GL resources are freed on its own thread, then the
     * window is destroyed on the main thread as GLFW requires.
     */
    public static void retire(DisplayWindow displayWindow) {
        long earlyWindow = 0L;
        try {
            earlyWindow = windowHandle(displayWindow);
            if (earlyWindow != 0L) {
                GLFW.glfwHideWindow(earlyWindow);
            }

            Field tickField = DisplayWindow.class.getDeclaredField("windowTick");
            tickField.setAccessible(true);
            Object tick = tickField.get(displayWindow);
            if (tick instanceof ScheduledFuture<?> future) {
                future.cancel(false);
            }

            long window = earlyWindow;
            Future<?> shutdown = renderScheduler(displayWindow).submit(() -> {
                try {
                    GLFW.glfwMakeContextCurrent(window);
                    displayWindow.close();
                } finally {
                    GLFW.glfwMakeContextCurrent(0L);
                }
            });
            shutdown.get(SHUTDOWN_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            LOGGER.warn("Unable to shut down Forge early loading window cleanly", e);
        }

        if (earlyWindow != 0L) {
            GLFW.glfwDestroyWindow(earlyWindow);
        }
    }

    private static long windowHandle(DisplayWindow displayWindow) throws ReflectiveOperationException {
        Field windowField = DisplayWindow.class.getDeclaredField("window");
        windowField.setAccessible(true);
        return windowField.getLong(displayWindow);
    }

    private static ScheduledExecutorService renderScheduler(DisplayWindow displayWindow) throws ReflectiveOperationException {
        Field schedulerField = DisplayWindow.class.getDeclaredField("renderScheduler");
        schedulerField.setAccessible(true);
        return (ScheduledExecutorService) schedulerField.get(displayWindow);
    }
}
