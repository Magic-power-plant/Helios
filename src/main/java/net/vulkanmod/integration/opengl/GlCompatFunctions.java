package net.vulkanmod.integration.opengl;

import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.gl.VkGlRenderbuffer;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * Shared semantic entry points.  Provider callbacks call this class directly;
 * mixin classes remain bytecode adapters and are not runtime services.
 */
public final class GlCompatFunctions {
    private static final int MAX_POINTER_ARRAY_ELEMENTS = 1_000_000;

    private GlCompatFunctions() {
    }

    public static int getError() {
        return VRenderSystem.getCompatState().errors().getAndClear();
    }

    public static long getString(int name) {
        return 0L;
    }

    public static void enable(int cap) {
        if (cap == 0x8C89) { GlTransformFeedback.discard = true; return; }
        if (GlLegacy.context.capability(cap)) { GlLegacy.context.enable(cap, true); return; }
        if (!GlLegacy.context.capture(() -> VRenderSystem.enableCapability(cap))) VRenderSystem.enableCapability(cap);
    }

    public static void disable(int cap) {
        if (cap == 0x8C89) { GlTransformFeedback.discard = false; return; }
        if (GlLegacy.context.capability(cap)) { GlLegacy.context.enable(cap, false); return; }
        if (!GlLegacy.context.capture(() -> VRenderSystem.disableCapability(cap))) VRenderSystem.disableCapability(cap);
    }

    public static boolean isEnabled(int cap) {
        if (cap == 0x8C89) return GlTransformFeedback.discard;
        if (GlLegacy.context.capability(cap)) return GlLegacy.context.enabled(cap);
        return VRenderSystem.getCompatState().isEnabled(cap);
    }

    public static void viewport(int x, int y, int width, int height) {
        VRenderSystem.setViewport(x, y, width, height);
    }

    public static void scissor(int x, int y, int width, int height) {
        VRenderSystem.setScissorBox(x, y, width, height);
    }

    public static void depthMask(boolean enabled) {
        VRenderSystem.depthMask(enabled);
    }

    public static void depthFunc(int function) {
        VRenderSystem.depthFunc(function);
    }

    public static void colorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        VRenderSystem.colorMask(red, green, blue, alpha);
    }

    public static void cullFace(int face) {
        VRenderSystem.setCullFace(face);
    }

    public static void frontFace(int face) {
        VRenderSystem.setFrontFace(face);
    }

    public static void polygonOffset(float factor, float units) {
        VRenderSystem.polygonOffset(factor, units);
    }

    public static void clearColor(float red, float green, float blue, float alpha) {
        VRenderSystem.setClearColor(red, green, blue, alpha);
    }

    public static void clearDepth(double depth) {
        VRenderSystem.clearDepth(depth);
    }

    public static void clearStencil(int stencil) {
        VRenderSystem.clearStencil(stencil);
    }

    public static void clear(int mask) {
        VkGlFramebuffer.clear(mask);
    }

    public static void blendFunc(int source, int destination) {
        VRenderSystem.blendFunc(source, destination);
    }

    public static void blendFuncSeparate(int sourceRgb, int destinationRgb, int sourceAlpha, int destinationAlpha) {
        VRenderSystem.blendFuncSeparate(sourceRgb, destinationRgb, sourceAlpha, destinationAlpha);
    }

    public static void blendEquation(int equation) {
        VRenderSystem.blendOp(equation);
    }

    public static void blendEquationSeparate(int rgb, int alpha) {
        VRenderSystem.blendOpSeparate(rgb, alpha);
    }

    public static void stencilFunc(int function, int reference, int mask) {
        VRenderSystem.stencilFunc(function, reference, mask);
    }

    public static void stencilMask(int mask) {
        VRenderSystem.stencilMask(mask);
    }

    public static void stencilOp(int fail, int depthFail, int pass) {
        VRenderSystem.stencilOp(fail, depthFail, pass);
    }

    public static void activeTexture(int texture) {
        VkGlTexture.activeTexture(texture);
    }

    public static void bindTexture(int target, int texture) { VkGlTexture.bindTexture(target, texture); }
    public static void pixelStore(int pname, int value) { VkGlTexture.pixelStoreI(pname, value); }
    public static void texParameter(int target, int pname, int parameter) { VkGlTexture.textureParameter(target, pname, parameter); }
    public static void texParameterf(int target, int pname, float parameter) { VkGlTexture.textureParameter(target, pname, parameter); }
    public static void genTextures(int count, long textures) {
        if (!validArray(count, textures)) return;
        for (int i = 0; i < count; i++) MemoryUtil.memPutInt(textures + (long) i * Integer.BYTES, VkGlTexture.genTextureId());
    }
    public static void deleteTextures(int count, long textures) {
        if (!validArray(count, textures)) return;
        for (int i = 0; i < count; i++) VkGlTexture.glDeleteTextures(MemoryUtil.memGetInt(textures + (long) i * Integer.BYTES));
    }
    public static void texImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, long pixels) {
        VkGlTexture.texImage(target, level, internalFormat, width, height, 1, border, format, type, pixels, false);
    }
    public static void texSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, long pixels) {
        VkGlTexture.texSubImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false);
    }
    public static void texImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.ByteBuffer pixels) {
        VkGlTexture.texImage(target, level, internalFormat, width, height, 1, border, format, type, pixels, false);
    }
    public static void texSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.ByteBuffer pixels) {
        VkGlTexture.texSubImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false);
    }
    public static void getTexParameteriv(int target, int pname, long data) { VkGlTexture.getTextureParameteriv(target, pname, data, 0); }
    public static void getTexLevelParameteriv(int target, int level, int pname, long data) { VkGlTexture.getTextureLevelParameteriv(target, level, pname, data); }
    public static void generateMipmap(int target) { VkGlTexture.generateTextureMipmap(target); }

    public static int genBuffer() {
        return VkGlBuffer.glGenBuffers();
    }

    public static void genBuffers(int count, long buffers) {
        if (!validArray(count, buffers)) return;
        for (int i = 0; i < count; i++) {
            MemoryUtil.memPutInt(buffers + (long) i * Integer.BYTES, VkGlBuffer.glGenBuffers());
        }
    }

    public static void deleteBuffers(int count, long buffers) {
        if (!validArray(count, buffers)) return;
        for (int i = 0; i < count; i++) {
            VkGlBuffer.glDeleteBuffers(MemoryUtil.memGetInt(buffers + (long) i * Integer.BYTES));
        }
    }

    public static void bindBuffer(int target, int buffer) {
        VkGlBuffer.glBindBuffer(target, buffer);
    }

    public static void bufferData(int target, long size, long data, int usage) {
        VkGlBuffer.glBufferData(target, size, data, usage);
    }

    public static void bufferData(int target, float[] data, int usage) {
        VkGlBuffer.glBufferData(target, data, usage);
    }

    public static void bufferData(int target, int[] data, int usage) {
        VkGlBuffer.glBufferData(target, data, usage);
    }

    public static void bufferSubData(int target, long offset, long size, long data) {
        VkGlBuffer.glBufferSubData(target, offset, size, data);
    }

    public static void bufferSubData(int target, long offset, float[] data) {
        VkGlBuffer.glBufferSubData(target, offset, data);
    }

    public static void bufferSubData(int target, long offset, int[] data) {
        VkGlBuffer.glBufferSubData(target, offset, data);
    }

    public static void getBufferSubData(int target, long offset, long size, long data) {
        VkGlBuffer.glGetBufferSubData(target, offset, size, data);
    }

    public static void getBufferSubData(int target, long offset, float[] data) {
        VkGlBuffer.glGetBufferSubData(target, offset, data);
    }

    public static void getBufferSubData(int target, long offset, int[] data) {
        VkGlBuffer.glGetBufferSubData(target, offset, data);
    }

    public static void getBufferSubData(int target, long offset, java.nio.ByteBuffer data) {
        VkGlBuffer.glGetBufferSubData(target, offset, data);
    }

    public static void getBufferSubData(int target, long offset, java.nio.FloatBuffer data) {
        VkGlBuffer.glGetBufferSubData(target, offset, data);
    }

    public static void getBufferSubData(int target, long offset, java.nio.IntBuffer data) {
        VkGlBuffer.glGetBufferSubData(target, offset, data);
    }

    public static void bindBufferBase(int target, int index, int buffer) {
        VkGlBuffer.glBindBufferBase(target, index, buffer);
    }

    public static void bindBufferRange(int target, int index, int buffer, long offset, long size) {
        VkGlBuffer.glBindBufferRange(target, index, buffer, offset, size);
    }

    public static int getUniformBlockIndex(int program, CharSequence name) {
        try {
            return GlProgramRuntime.glGetUniformBlockIndex(program, name);
        } catch (net.vulkanmod.integration.opengl.shader.GlShaderProgramStore.ApiException invalid) {
            error(invalid.errorCode());
            return -1;
        }
    }

    public static void uniformBlockBinding(int program, int blockIndex, int binding) {
        try {
            GlProgramRuntime.glUniformBlockBinding(program, blockIndex, binding);
        } catch (net.vulkanmod.integration.opengl.shader.GlShaderProgramStore.ApiException invalid) {
            error(invalid.errorCode());
        }
    }

    /** Unadvertised storage descriptors are deliberately not implemented. */
    public static void shaderStorageBlockBinding(int program, int blockIndex, int binding) {
        error(GlCompatErrors.GL_INVALID_OPERATION);
    }

    public static void genFramebuffers(int count, long framebuffers) { VkGlFramebuffer.genFramebuffers(count, framebuffers); }
    public static void deleteFramebuffers(int count, long framebuffers) { VkGlFramebuffer.deleteFramebuffers(count, framebuffers); }
    public static void bindFramebuffer(int target, int framebuffer) { VkGlFramebuffer.bindFramebuffer(target, framebuffer); }
    public static void framebufferTexture2D(int target, int attachment, int texTarget, int texture, int level) { VkGlFramebuffer.framebufferTexture2D(target, attachment, texTarget, texture, level); }
    public static void framebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) { VkGlFramebuffer.framebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer); }
    public static int checkFramebufferStatus(int target) { return VkGlFramebuffer.glCheckFramebufferStatus(target); }
    public static void genRenderbuffers(int count, long renderbuffers) { VkGlRenderbuffer.genRenderbuffers(count, renderbuffers); }
    public static void deleteRenderbuffers(int count, long renderbuffers) { VkGlRenderbuffer.deleteRenderbuffers(count, renderbuffers); }
    public static void bindRenderbuffer(int target, int renderbuffer) { VkGlRenderbuffer.bindRenderbuffer(target, renderbuffer); }
    public static void renderbufferStorage(int target, int internalFormat, int width, int height) { VkGlRenderbuffer.renderbufferStorage(target, internalFormat, width, height); }

    private static boolean validArray(int count, long pointer) {
        if (count < 0 || count > MAX_POINTER_ARRAY_ELEMENTS) {
            error(GlCompatErrors.GL_INVALID_VALUE);
            return false;
        }
        if (count != 0 && pointer == 0L) {
            error(GlCompatErrors.GL_INVALID_VALUE);
            return false;
        }
        return true;
    }

    private static void error(int error) {
        VRenderSystem.getCompatState().errors().record(error);
    }
}
