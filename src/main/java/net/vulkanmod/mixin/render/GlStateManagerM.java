package net.vulkanmod.mixin.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.gl.*;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.function.Consumer;

@Mixin(GlStateManager.class)
public class GlStateManagerM {
    @Unique
    private static int vulkanmod$numBuffers;

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _bindTexture(int i) {
        VkGlTexture.bindTexture(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _disableBlend() {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.disableBlend();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _enableBlend() {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.enableBlend();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _blendFunc(int srcFactor, int dstFactor) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.blendFunc(srcFactor, dstFactor);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _blendFuncSeparate(int i, int j, int k, int l) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.blendFuncSeparate(i, j, k, l);

    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _blendEquation(int mode) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.blendOp(mode);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _disableScissorTest() {
        VRenderSystem.disableCapability(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST); // also resets the Vulkan scissor
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _enableScissorTest() {
        VRenderSystem.enableCapability(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _enableCull() {
        VRenderSystem.enableCull();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _disableCull() {
        VRenderSystem.disableCull();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Redirect(method = "_viewport", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glViewport(IIII)V"), remap = false)
    private static void _viewport(int x, int y, int width, int height) {
        // Renderer.setInvertedViewport flips via a negative height. That internal call is not a GL viewport:
        // leave the GL state alone instead of raising a GL_INVALID_VALUE a mod's glGetError would blame on itself.
        if (height >= 0) VRenderSystem.getCompatState().setViewport(x, y, width, height);
        Renderer.setViewport(x, y, width, height);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _scissorBox(int x, int y, int width, int height) {
        VRenderSystem.getCompatState().setScissorBox(x, y, width, height);
        Renderer.setScissor(x, y, width, height);
    }

    // NOTE: compatibility behavior still needs work here
    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int _getError() {
        return VRenderSystem.getCompatState().errors().getAndClear();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int _getInteger(int pname) {
        if (pname == org.lwjgl.opengl.GL11.GL_MAX_TEXTURE_SIZE) {
            return VRenderSystem.maxSupportedTextureSize();
        }
        return VRenderSystem.getCompatState().getInteger(pname);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static String _getString(int name) {
        var info = GpuDevice.getDeviceInfoIfInitialized();
        if (info == null) {
            return "";
        }

        return switch (name) {
            case 7936 -> info.vendor();
            case 7937 -> info.renderer();
            case 7938 -> info.implementationInformation();
            case 35724 -> info.shadingLanguageVersion();
            default -> "";
        };
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _texImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, @Nullable IntBuffer pixels) {
        RenderSystem.assertOnRenderThread();
        ByteBuffer byteBuffer = pixels == null ? null : MemoryUtil.memByteBuffer(MemoryUtil.memAddress(pixels), pixels.remaining() * Integer.BYTES);
        VkGlTexture.texImage2D(target, level, internalFormat, width, height, border, format, type, byteBuffer);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _texSubImage2D(int target, int level, int offsetX, int offsetY, int width, int height, int format, int type, long pixels) {
        RenderSystem.assertOnRenderThread();
        VkGlTexture.texSubImage2D(target, level, offsetX, offsetY, width, height, format, type, pixels);
    }

    /**
     * @author
     * @reason Font glyph atlas uploads use GlStateManager.upload, which vanilla implements with a direct
     * GL11.glTexSubImage2D call. Route it through the Vulkan texture bridge instead.
     */
    @Overwrite(remap = false)
    public static void upload(int level, int xOffset, int yOffset, int width, int height, NativeImage.Format format,
                              IntBuffer pixels, Consumer<IntBuffer> preUpload) {
        RenderSystem.assertOnRenderThread();
        int oldPosition = pixels.position();
        int oldLimit = pixels.limit();

        try {
            IntBuffer uploadPixels = pixels.duplicate();
            preUpload.accept(uploadPixels);
            uploadPixels.position(oldPosition);
            uploadPixels.limit(oldLimit);
            ByteBuffer byteBuffer = MemoryUtil.memByteBuffer(MemoryUtil.memAddress(uploadPixels), uploadPixels.remaining() * Integer.BYTES);
            VkGlTexture.texSubImage2D(3553, level, xOffset, yOffset, width, height, format.glFormat(), 5121, byteBuffer);
        } finally {
            pixels.limit(oldLimit);
            pixels.position(oldPosition);
        }
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _activeTexture(int i) {
        VkGlTexture.activeTexture(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _texParameter(int i, int j, int k) {
        VkGlTexture.texParameteri(i, j, k);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _texParameter(int target, int pname, float param) {
        VkGlTexture.texParameterf(target, pname, param);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int _getTexLevelParameter(int i, int j, int k) {
        return VkGlTexture.getTexLevelParameter(i, j, k);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _pixelStore(int pname, int param) {
        //Used during upload to set copy offsets
        RenderSystem.assertOnRenderThread();
        VkGlTexture.pixelStoreI(pname, param);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int _genTexture() {
        RenderSystem.assertOnRenderThread();
        return VkGlTexture.genTextureId();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _deleteTexture(int i) {
        RenderSystem.assertOnRenderThread();
        VkGlTexture.glDeleteTextures(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _colorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.colorMask(red, green, blue, alpha);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _depthFunc(int i) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.depthFunc(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _polygonMode(int face, int mode) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.setPolygonModeGL(mode);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _enablePolygonOffset() {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.enablePolygonOffset();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _disablePolygonOffset() {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.disablePolygonOffset();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _polygonOffset(float f, float g) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.polygonOffset(f, g);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _enableColorLogicOp() {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.enableColorLogicOp();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _disableColorLogicOp() {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.disableColorLogicOp();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _logicOp(int i) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.logicOp(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _clearColor(float red, float green, float blue, float alpha) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.setClearColor(red, green, blue, alpha);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _clearDepth(double depth) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.clearDepth(depth);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _clear(int mask, boolean getError) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.clear(mask);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _disableDepthTest() {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.disableDepthTest();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _enableDepthTest() {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.enableDepthTest();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _depthMask(boolean bl) {
        RenderSystem.assertOnRenderThread();
        VRenderSystem.depthMask(bl);

    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int glGenFramebuffers() {
        RenderSystem.assertOnRenderThread();
        return VkGlFramebuffer.genFramebufferId();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glBindFramebuffer(int i, int j) {
        RenderSystem.assertOnRenderThread();
        VkGlFramebuffer.bindFramebuffer(i, j);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glFramebufferTexture2D(int i, int j, int k, int l, int m) {
        RenderSystem.assertOnRenderThread();
        VkGlFramebuffer.framebufferTexture2D(i, j, k, l, m);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glBlitFrameBuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) {
        RenderSystem.assertOnRenderThread();
        VkGlFramebuffer.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) {
        RenderSystem.assertOnRenderThread();
        VkGlFramebuffer.framebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int glCheckFramebufferStatus(int target) {
        RenderSystem.assertOnRenderThread();
        return VkGlFramebuffer.glCheckFramebufferStatus(target);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glDeleteFramebuffers(int framebuffer) {
        RenderSystem.assertOnRenderThread();
        VkGlFramebuffer.deleteFramebuffer(framebuffer);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int glGenRenderbuffers() {
        RenderSystem.assertOnRenderThread();
        return VkGlRenderbuffer.genId();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glBindRenderbuffer(int target, int renderbuffer) {
        RenderSystem.assertOnRenderThread();
        VkGlRenderbuffer.bindRenderbuffer(target, renderbuffer);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glDeleteRenderbuffers(int renderbuffer) {
        RenderSystem.assertOnRenderThread();
        VkGlRenderbuffer.deleteRenderbuffer(renderbuffer);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glRenderbufferStorage(int target, int internalFormat, int width, int height) {
        RenderSystem.assertOnRenderThread();
        VkGlRenderbuffer.renderbufferStorage(target, internalFormat, width, height);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int _glGenBuffers() {
        RenderSystem.assertOnRenderThread();

        vulkanmod$numBuffers++;

        return VkGlBuffer.glGenBuffers();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int _glGenVertexArrays() {
        RenderSystem.assertOnRenderThread();
        return net.vulkanmod.gl.VkGlVertexArray.gen();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glBindVertexArray(int vertexArray) {
        RenderSystem.assertOnRenderThread();
        net.vulkanmod.gl.VkGlVertexArray.bind(vertexArray);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glDeleteVertexArrays(int vertexArray) {
        RenderSystem.assertOnRenderThread();
        net.vulkanmod.gl.VkGlVertexArray.delete(vertexArray);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _enableVertexAttribArray(int index) {
        RenderSystem.assertOnRenderThread();
        // Recorded into a bound VAO only: mod copies of VertexBuffer draw from it (see _drawElements).
        if (net.vulkanmod.gl.VkGlVertexArray.current() != null) net.vulkanmod.gl.VkGlVertexArray.enable(index, true);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _disableVertexAttribArray(int index) {
        RenderSystem.assertOnRenderThread();
        if (net.vulkanmod.gl.VkGlVertexArray.current() != null) net.vulkanmod.gl.VkGlVertexArray.enable(index, false);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _drawElements(int mode, int count, int type, long indices) {
        RenderSystem.assertOnRenderThread();
        // Vanilla's VertexBuffer never gets here (replaced by VertexBufferM); mods with their own copy do.
        if (net.vulkanmod.integration.opengl.GlProgramRuntime.customProgramActive()) {
            net.vulkanmod.integration.opengl.GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, 1, 0);
        } else {
            net.vulkanmod.gl.VkGlVertexArrayDraw.drawElements(mode, count, type, indices);
        }
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _vertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long pointer) {
        RenderSystem.assertOnRenderThread();
        if (net.vulkanmod.gl.VkGlVertexArray.current() != null)
            net.vulkanmod.gl.VkGlVertexArray.pointer(index, size, type, normalized, false, stride, pointer);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _vertexAttribIPointer(int index, int size, int type, int stride, long pointer) {
        RenderSystem.assertOnRenderThread();
        if (net.vulkanmod.gl.VkGlVertexArray.current() != null)
            net.vulkanmod.gl.VkGlVertexArray.pointer(index, size, type, false, true, stride, pointer);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glBindBuffer(int i, int j) {
        RenderSystem.assertOnRenderThread();
        VkGlBuffer.glBindBuffer(i, j);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glBufferData(int i, ByteBuffer byteBuffer, int j) {
        RenderSystem.assertOnRenderThread();
        VkGlBuffer.glBufferData(i, byteBuffer, j);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glBufferData(int i, long l, int j) {
        RenderSystem.assertOnRenderThread();
        VkGlBuffer.glBufferData(i, l, j);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUnmapBuffer(int i) {
        RenderSystem.assertOnRenderThread();
        VkGlBuffer.glUnmapBuffer(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static ByteBuffer _glMapBuffer(int target, int access) {
        RenderSystem.assertOnRenderThread();
        return VkGlBuffer.glMapBuffer(target, access);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glDeleteBuffers(int i) {
        RenderSystem.assertOnRenderThread();
        VkGlBuffer.glDeleteBuffers(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void glDeleteShader(int i) {
        RenderSystem.assertOnRenderThread();
        VkGlShader.glDeleteShader(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int glCreateShader(int i) {
        RenderSystem.assertOnRenderThread();
        return VkGlShader.glCreateShader(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void glShaderSource(int i, List<String> strings) {
        RenderSystem.assertOnRenderThread();
        VkGlShader.glShaderSource(i, String.join("", strings));
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void glCompileShader(int i) {
        RenderSystem.assertOnRenderThread();
        VkGlShader.glCompileShader(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int glGetShaderi(int i, int j) {
        RenderSystem.assertOnRenderThread();
        return VkGlShader.glGetShaderi(i, j);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static String glGetShaderInfoLog(int shader, int maxLength) {
        RenderSystem.assertOnRenderThread();
        return VkGlShader.glGetShaderInfoLog(shader, maxLength);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void glAttachShader(int program, int shader) {
        RenderSystem.assertOnRenderThread();
        VkGlProgram.glAttachShader(program, shader);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void glLinkProgram(int program) {
        RenderSystem.assertOnRenderThread();
        VkGlProgram.glLinkProgram(program);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int glGetProgrami(int program, int pname) {
        RenderSystem.assertOnRenderThread();
        return VkGlProgram.glGetProgrami(program, pname);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static String glGetProgramInfoLog(int program, int maxLength) {
        RenderSystem.assertOnRenderThread();
        return VkGlProgram.glGetProgramInfoLog(program, maxLength);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int _glGetUniformLocation(int program, CharSequence name) {
        RenderSystem.assertOnRenderThread();
        return 0;
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform1(int location, IntBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform1i(int location, int value) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform1(int location, FloatBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform2(int location, IntBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform2(int location, FloatBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform3(int location, IntBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform3(int location, FloatBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform4(int location, IntBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniform4(int location, FloatBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniformMatrix2(int location, boolean transpose, FloatBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniformMatrix3(int location, boolean transpose, FloatBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUniformMatrix4(int location, boolean transpose, FloatBuffer values) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int _glGetAttribLocation(int program, CharSequence name) {
        RenderSystem.assertOnRenderThread();
        return 0;
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glBindAttribLocation(int program, int index, CharSequence name) {
        RenderSystem.assertOnRenderThread();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void _glUseProgram(int i) {
        RenderSystem.assertOnRenderThread();
        if (i > 0 && VkGlProgram.getProgram(i) == null) {
            net.vulkanmod.integration.opengl.GlProgramRuntime.glUseProgram(i);
            return;
        }
        net.vulkanmod.integration.opengl.GlProgramRuntime.minecraftShaderSelected();
        VkGlProgram.glUseProgram(i);
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static int glCreateProgram() {
        RenderSystem.assertOnRenderThread();
        return VkGlProgram.genProgramId();
    }

    /**
     * @author
     * @reason Redirect OpenGL entry points to Vulkan-compatible implementations.
     */
    @Overwrite(remap = false)
    public static void glDeleteProgram(int i) {
        RenderSystem.assertOnRenderThread();
        if (i > 0 && VkGlProgram.getProgram(i) == null) {
            net.vulkanmod.integration.opengl.GlProgramRuntime.glDeleteProgram(i);
            return;
        }
        VkGlProgram.glDeleteProgram(i);
    }
}
