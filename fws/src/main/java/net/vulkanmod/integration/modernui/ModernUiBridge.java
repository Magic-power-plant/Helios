package net.vulkanmod.integration.modernui;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import icyllis.arc3d.engine.Engine.SurfaceOrigin;
import icyllis.arc3d.engine.ImageViewProxy;
import icyllis.arc3d.engine.ImmediateContext;
import icyllis.arc3d.granite.Recording;
import icyllis.arc3d.opengl.GLTexture;
import icyllis.modernui.mc.UIManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.Initializer;
import net.vulkanmod.gpu.BlendFunction;
import net.vulkanmod.gpu.DepthTestFunction;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.TextureFormat;
import net.vulkanmod.gpu.vulkan.VulkanTextures;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.gl.VkGlProgram;
import net.vulkanmod.integration.opengl.GlCoreFunctions;
import net.vulkanmod.integration.opengl.GlProgramRuntime;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.opengl.GL30C;
import net.vulkanmod.integration.render.RenderStateSnapshot;
import net.vulkanmod.mixin.compatibility.modernui.ModernUiViewRootAccessor;
import org.apache.commons.lang3.tuple.Pair;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/** Draws Modern UI's premultiplied offscreen surface into VulkanForge's current render target. */
public final class ModernUiBridge {
    private static long window;
    private static GLCapabilities caps;
    private static ByteBuffer readback;
    private static GpuTexture texture;
    private static int sourceId;
    private static boolean lowerLeft;
    private static long composites;
    private static long readbacks;

    public static long composites() { return composites; }
    public static long readbacks() { return readbacks; }

    private ModernUiBridge() {
    }

    /**
     * Creates the offscreen context and its native capabilities while LWJGL still uses its native function
     * provider. Must run before the semantic GL provider replaces that provider: afterwards
     * {@link GL#createCapabilities()} would resolve Modern UI's functions through the semantic provider.
     */
    public static void prepareNativeContext() {
        if (caps != null) return;
        try (var ignored = useOpenGl()) {
            // useOpenGl() created the window and captured the native capabilities.
        }
    }

    public static GlScope useOpenGl() {
        if (!ModernUiCompatibility.isEnabled()) return new GlScope(0, null);
        long previousWindow = GLFW.glfwGetCurrentContext();
        // Under Vulkan no context is current, but the render thread still holds the semantic provider's
        // capabilities; they must come back when the scope closes.
        GLCapabilities previousCaps = currentCapabilities();
        var scope = new GlScope(previousWindow, previousCaps);
        try {
            if (window == 0L) {
                GLFW.glfwDefaultWindowHints();
                try {
                    GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
                    GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
                    GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
                    GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
                    GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
                    window = GLFW.glfwCreateWindow(16, 16, "Modern UI offscreen renderer", 0L, 0L);
                } finally {
                    GLFW.glfwDefaultWindowHints();
                }
                if (window == 0L) throw new IllegalStateException("Could not create the Modern UI OpenGL context");
            }
            if (previousWindow != window) GLFW.glfwMakeContextCurrent(window);
            if (GLFW.glfwGetCurrentContext() != window) {
                throw new IllegalStateException("Could not make the Modern UI OpenGL context current");
            }
            if (caps == null) {
                if (net.vulkanmod.integration.opengl.GlCompatRuntime.isInstalled()) {
                    throw new IllegalStateException("Modern UI OpenGL context requested after the semantic GL provider "
                            + "was installed; its native capabilities must be prepared first");
                }
                caps = GL.createCapabilities();
                Initializer.LOGGER.info("Modern UI offscreen context: {}", GL11C.glGetString(GL11C.GL_VERSION));
            } else {
                GL.setCapabilities(caps);
            }
            return scope;
        } catch (RuntimeException | Error failure) {
            scope.close();
            throw failure;
        }
    }

    private static GLCapabilities currentCapabilities() {
        try {
            return GL.getCapabilities();
        } catch (IllegalStateException none) {
            return null;
        }
    }

    public record GlScope(long previousWindow, GLCapabilities previousCaps) implements AutoCloseable {
        @Override
        public void close() {
            if (!ModernUiCompatibility.isEnabled()) return;
            GLFW.glfwMakeContextCurrent(this.previousWindow);
            GL.setCapabilities(this.previousCaps);
        }
    }

    public static void draw(ImmediateContext context, Pair<Recording, ImageViewProxy> frame) {
        Recording commands = frame.getLeft();
        ImageViewProxy layer = frame.getRight();
        try {
            if (ModernUiCompatibility.isEnabled()) {
                drawNative(context, commands, layer);
            } else {
                var state = RenderStateSnapshot.capture();
                var gl = VRenderSystem.getCompatState();
                int draw = gl.drawFramebuffer();
                int read = gl.readFramebuffer();
                int program = gl.currentProgram();
                int vao = gl.vertexArray();
                int arrayBuffer = gl.arrayBuffer();
                int unit = gl.activeTexture();
                try {
                    submit(context, commands);
                } finally {
                    if (draw != gl.drawFramebuffer()) VkGlFramebuffer.bindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, draw);
                    if (read != gl.readFramebuffer()) VkGlFramebuffer.bindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, read);
                    if (vao != gl.vertexArray()) GlCoreFunctions.glBindVertexArray(vao);
                    if (arrayBuffer != gl.arrayBuffer()) GlCoreFunctions.glBindBuffer(GL21C.GL_ARRAY_BUFFER, arrayBuffer);
                    if (unit != gl.activeTexture()) GlCoreFunctions.glActiveTexture(unit);
                    if (program != gl.currentProgram()) {
                        if (VkGlProgram.getProgram(program) != null) {
                            GlProgramRuntime.minecraftShaderSelected();
                            VkGlProgram.glUseProgram(program);
                        } else {
                            GlProgramRuntime.glUseProgram(program);
                        }
                    }
                    state.restore();
                }
                if (layer == null || !(layer.getImage() instanceof GLTexture image)) return;
                // A resized proxy may still be awaiting its first recording on the UI thread.
                if (commands == null && image.getHandle() == 0) return;
                var source = VkGlTexture.getTexture(image.getHandle());
                if (source == null || source.getVulkanImage() == null) {
                    throw new IllegalStateException("Missing Arc3D surface " + image.getHandle());
                }
                composite(VulkanTextures.texture(source.getVulkanImage()), layer.getOrigin() == SurfaceOrigin.kLowerLeft);
            }
        } finally {
            if (commands != null) commands.close();
            if (layer != null) layer.unref();
        }
    }

    private static void submit(ImmediateContext context, Recording commands) {
        if (commands == null) {
            context.checkForFinishedWork();
        } else if (!context.addTask(commands) || !context.submit()) {
            throw new IllegalStateException("Modern UI could not submit its offscreen commands");
        }
    }

    private static void drawNative(ImmediateContext context, Recording commands, ImageViewProxy layer) {
        int width;
        int height;
        boolean upload;
        try (var ignored = useOpenGl()) {
            submit(context, commands);
            if (layer == null || !(layer.getImage() instanceof GLTexture image)) return;
            width = image.getWidth();
            height = image.getHeight();
            upload = commands != null || image.getHandle() != sourceId || texture == null
                    || texture.width() != width || texture.height() != height;
            if (upload) {
                readPixels(image, width, height);
                readbacks++;
                lowerLeft = layer.getOrigin() == SurfaceOrigin.kLowerLeft;
            }
            sourceId = image.getHandle();
        }
        GpuDevice device = GpuDevice.get();
        if (texture == null || texture.width() != width || texture.height() != height) {
            if (texture != null) texture.close();
            texture = device.createTexture("Modern UI offscreen image", GpuTexture.USAGE_COPY_DST
                    | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, width, height);
            Initializer.LOGGER.info("Modern UI Vulkan composite surface: {}x{}", width, height);
        }
        if (upload) {
            try (var encoder = device.createCommandEncoder()) {
                encoder.writeToTexture(texture, readback, 0, 0, width, height);
            }
        }
        composite(texture, lowerLeft);
    }

    private static void composite(GpuTexture texture, boolean lowerLeft) {
        var device = GpuDevice.get();
        if (!device.preparePipeline(Presentation.PIPELINE)) return;
        try (var encoder = device.createCommandEncoder()) {
            try (var stack = MemoryStack.stackPush(); var pass = encoder.createRenderPass(() -> "Modern UI composite")) {
                float firstV = lowerLeft ? 0 : 1;
                float lastV = lowerLeft ? 2 : -1;
                ByteBuffer vertices = stack.malloc(3 * DefaultVertexFormat.POSITION_TEX.getVertexSize());
                vertices.asFloatBuffer().put(new float[]{-1, -1, 0, 0, firstV, 3, -1, 0, 2, firstV, -1, 3, 0, 0, lastV});
                pass.setPipeline(Presentation.PIPELINE);
                pass.bindTexture("DiffuseSampler", device.createTextureView(texture));
                pass.drawStreamed(vertices, 3, null, VertexFormat.IndexType.SHORT, 3);
                if (++composites == 1) Initializer.LOGGER.info("MUI_COMPOSITE nativeBridge={} size={}x{} readbacks={}",
                        ModernUiCompatibility.isEnabled(), texture.width(), texture.height(), readbacks);
            }
        }
    }

    /**
     * Runs after swapFrameTask has synchronized the list, with the offscreen GL context released.
     * Like UIManager's original render tail, Minecraft surfaces draw above the composed MUI layer.
     * Popup/surface interleaving requires a separate layered-composition implementation.
     */
    public static void drawMinecraft(UIManager manager, GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        try {
            Object root = ViewRootField.ROOT.get(manager);
            if (root instanceof ModernUiViewRootAccessor accessor) {
                var window = Minecraft.getInstance().getWindow();
                for (var handler : accessor.vulkanmod$getRawDrawHandlers()) {
                    handler.render(graphics, mouseX, mouseY, delta, window);
                }
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Could not access Modern UI Minecraft draw handlers", e);
        }
    }

    private static final class ViewRootField {
        private static final Field ROOT = find();

        private static Field find() {
            try {
                Field field = UIManager.class.getDeclaredField("mRoot");
                field.setAccessible(true);
                return field;
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Unsupported Modern UI view root", e);
            }
        }
    }

    private static void readPixels(GLTexture image, int width, int height) {
        int bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        if (readback == null || readback.capacity() < bytes) readback = MemoryUtil.memRealloc(readback, bytes);
        readback.clear().limit(bytes);
        int previousTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int packBuffer = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
        int alignment = GL11C.glGetInteger(GL11C.GL_PACK_ALIGNMENT);
        int rowLength = GL11C.glGetInteger(GL11C.GL_PACK_ROW_LENGTH);
        int skipRows = GL11C.glGetInteger(GL11C.GL_PACK_SKIP_ROWS);
        int skipPixels = GL11C.glGetInteger(GL11C.GL_PACK_SKIP_PIXELS);
        try {
            GL21C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_ALIGNMENT, 1);
            GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS, 0);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, image.getHandle());
            GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, readback);
        } finally {
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, previousTexture);
            GL21C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, packBuffer);
            GL11C.glPixelStorei(GL11C.GL_PACK_ALIGNMENT, alignment);
            GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH, rowLength);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS, skipRows);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS, skipPixels);
        }
    }

    public static void close() {
        ModernUiTextBridge.close();
        if (texture != null) texture.close();
        texture = null;
        MemoryUtil.memFree(readback);
        readback = null;
        if (window != 0L) GLFW.glfwDestroyWindow(window);
        window = 0L;
        caps = null;
        sourceId = 0;
    }

    private static final class Presentation {
        private static final ResourceLocation SHADER = ResourceLocation.tryParse("vulkanmod:basic/screen_target_blit");
        private static final RenderPipeline PIPELINE = RenderPipeline.builder(ResourceLocation.tryParse("vulkanmod:modernui_composite"))
                .withVertexShader(SHADER).withFragmentShader(SHADER)
                .withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.TRIANGLES)
                .withSampler("DiffuseSampler").withCull(false).withColorWrite(true, false)
                .withBlend(new BlendFunction(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA))
                .withDepthWrite(false).withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).build();
    }
}
