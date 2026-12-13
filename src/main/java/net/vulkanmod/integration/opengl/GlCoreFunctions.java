package net.vulkanmod.integration.opengl;

import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.gl.VkGlRenderbuffer;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLDebugMessageCallbackI;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.LongBuffer;
import java.nio.DoubleBuffer;
import org.lwjgl.PointerBuffer;
import net.vulkanmod.gl.VkGlVertexArray;

/**
 * LWJGL-shaped adapters over the shared GL semantics ({@link GlCompatFunctions} and the {@code VkGl*} objects).
 * Every method keeps the exact name and descriptor of the LWJGL static it replaces, so the call-site dispatch can
 * forward redirected calls one-to-one, whichever {@code GLxx}/{@code GLxxC} class the mod called through.
 * No semantics live here: buffer arguments are unpacked the way LWJGL itself would, then delegated.
 */
public final class GlCoreFunctions {
    private static final int GL_DONT_CARE = 0x1100;
    private static final int GL_FASTEST = 0x1101;
    private static final int GL_NICEST = 0x1102;
    private static final int GL_INFO_LOG_LENGTH = 0x8B84;


    private GlCoreFunctions() {
    }


    // --- uniform values (shared Runtime semantics) -----------------------------------------------------------
    public static void glUniform1f(int p0, float p1) { GlProgramRuntime.uniformFloat(p0, 1, new float[]{p1}); }
    public static void glUniform2f(int p0, float p1, float p2) { GlProgramRuntime.uniformFloat(p0, 2, new float[]{p1, p2}); }
    public static void glUniform3f(int p0, float p1, float p2, float p3) { GlProgramRuntime.uniformFloat(p0, 3, new float[]{p1, p2, p3}); }
    public static void glUniform4f(int p0, float p1, float p2, float p3, float p4) { GlProgramRuntime.uniformFloat(p0, 4, new float[]{p1, p2, p3, p4}); }
    public static void glUniform1i(int p0, int p1) { GlProgramRuntime.uniformInt(p0, 1, new int[]{p1}); }
    public static void glUniform2i(int p0, int p1, int p2) { GlProgramRuntime.uniformInt(p0, 2, new int[]{p1, p2}); }
    public static void glUniform3i(int p0, int p1, int p2, int p3) { GlProgramRuntime.uniformInt(p0, 3, new int[]{p1, p2, p3}); }
    public static void glUniform4i(int p0, int p1, int p2, int p3, int p4) { GlProgramRuntime.uniformInt(p0, 4, new int[]{p1, p2, p3, p4}); }
    public static void nglUniform1fv(int p0, int p1, long p2) { GlProgramRuntime.uniformFloats(p0, 1, p1, p2); }
    public static void glUniform1fv(int p0, FloatBuffer p1) { GlProgramRuntime.uniformFloats(p0, 1, p1); }
    public static void nglUniform2fv(int p0, int p1, long p2) { GlProgramRuntime.uniformFloats(p0, 2, p1, p2); }
    public static void glUniform2fv(int p0, FloatBuffer p1) { GlProgramRuntime.uniformFloats(p0, 2, p1); }
    public static void nglUniform3fv(int p0, int p1, long p2) { GlProgramRuntime.uniformFloats(p0, 3, p1, p2); }
    public static void glUniform3fv(int p0, FloatBuffer p1) { GlProgramRuntime.uniformFloats(p0, 3, p1); }
    public static void nglUniform4fv(int p0, int p1, long p2) { GlProgramRuntime.uniformFloats(p0, 4, p1, p2); }
    public static void glUniform4fv(int p0, FloatBuffer p1) { GlProgramRuntime.uniformFloats(p0, 4, p1); }
    public static void nglUniform1iv(int p0, int p1, long p2) { GlProgramRuntime.uniformInts(p0, 1, p1, p2); }
    public static void glUniform1iv(int p0, IntBuffer p1) { GlProgramRuntime.uniformInts(p0, 1, p1); }
    public static void nglUniform2iv(int p0, int p1, long p2) { GlProgramRuntime.uniformInts(p0, 2, p1, p2); }
    public static void glUniform2iv(int p0, IntBuffer p1) { GlProgramRuntime.uniformInts(p0, 2, p1); }
    public static void nglUniform3iv(int p0, int p1, long p2) { GlProgramRuntime.uniformInts(p0, 3, p1, p2); }
    public static void glUniform3iv(int p0, IntBuffer p1) { GlProgramRuntime.uniformInts(p0, 3, p1); }
    public static void nglUniform4iv(int p0, int p1, long p2) { GlProgramRuntime.uniformInts(p0, 4, p1, p2); }
    public static void glUniform4iv(int p0, IntBuffer p1) { GlProgramRuntime.uniformInts(p0, 4, p1); }
    public static void nglUniformMatrix2fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 2, 2, p1, p2, p3); }
    public static void glUniformMatrix2fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 2, 2, p1, p2); }
    public static void nglUniformMatrix3fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 3, 3, p1, p2, p3); }
    public static void glUniformMatrix3fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 3, 3, p1, p2); }
    public static void nglUniformMatrix4fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 4, 4, p1, p2, p3); }
    public static void glUniformMatrix4fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 4, 4, p1, p2); }
    public static void nglGetUniformfv(int p0, int p1, long p2) { GlProgramRuntime.nglGetUniformfv(p0, p1, p2); }
    public static void glGetUniformfv(int p0, int p1, FloatBuffer p2) { GlProgramRuntime.glGetUniformfv(p0, p1, p2); }
    public static float glGetUniformf(int p0, int p1) { return GlProgramRuntime.glGetUniformf(p0, p1); }
    public static void nglGetUniformiv(int p0, int p1, long p2) { GlProgramRuntime.nglGetUniformiv(p0, p1, p2); }
    public static void glGetUniformiv(int p0, int p1, IntBuffer p2) { GlProgramRuntime.glGetUniformiv(p0, p1, p2); }
    public static int glGetUniformi(int p0, int p1) { return GlProgramRuntime.glGetUniformi(p0, p1); }
    public static void glUniform1fv(int p0, float[] p1) { GlProgramRuntime.uniformFloats(p0, 1, p1); }
    public static void glUniform2fv(int p0, float[] p1) { GlProgramRuntime.uniformFloats(p0, 2, p1); }
    public static void glUniform3fv(int p0, float[] p1) { GlProgramRuntime.uniformFloats(p0, 3, p1); }
    public static void glUniform4fv(int p0, float[] p1) { GlProgramRuntime.uniformFloats(p0, 4, p1); }
    public static void glUniform1iv(int p0, int[] p1) { GlProgramRuntime.uniformInts(p0, 1, p1); }
    public static void glUniform2iv(int p0, int[] p1) { GlProgramRuntime.uniformInts(p0, 2, p1); }
    public static void glUniform3iv(int p0, int[] p1) { GlProgramRuntime.uniformInts(p0, 3, p1); }
    public static void glUniform4iv(int p0, int[] p1) { GlProgramRuntime.uniformInts(p0, 4, p1); }
    public static void glUniformMatrix2fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 2, 2, p1, p2); }
    public static void glUniformMatrix3fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 3, 3, p1, p2); }
    public static void glUniformMatrix4fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 4, 4, p1, p2); }
    public static void glGetUniformfv(int p0, int p1, float[] p2) { GlProgramRuntime.glGetUniformfv(p0, p1, p2); }
    public static void glGetUniformiv(int p0, int p1, int[] p2) { GlProgramRuntime.glGetUniformiv(p0, p1, p2); }
    public static void nglUniformMatrix2x3fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 2, 3, p1, p2, p3); }
    public static void glUniformMatrix2x3fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 2, 3, p1, p2); }
    public static void nglUniformMatrix3x2fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 3, 2, p1, p2, p3); }
    public static void glUniformMatrix3x2fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 3, 2, p1, p2); }
    public static void nglUniformMatrix2x4fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 2, 4, p1, p2, p3); }
    public static void glUniformMatrix2x4fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 2, 4, p1, p2); }
    public static void nglUniformMatrix4x2fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 4, 2, p1, p2, p3); }
    public static void glUniformMatrix4x2fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 4, 2, p1, p2); }
    public static void nglUniformMatrix3x4fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 3, 4, p1, p2, p3); }
    public static void glUniformMatrix3x4fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 3, 4, p1, p2); }
    public static void nglUniformMatrix4x3fv(int p0, int p1, boolean p2, long p3) { GlProgramRuntime.uniformMatrix(p0, 4, 3, p1, p2, p3); }
    public static void glUniformMatrix4x3fv(int p0, boolean p1, FloatBuffer p2) { GlProgramRuntime.uniformMatrix(p0, 4, 3, p1, p2); }
    public static void glUniformMatrix2x3fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 2, 3, p1, p2); }
    public static void glUniformMatrix3x2fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 3, 2, p1, p2); }
    public static void glUniformMatrix2x4fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 2, 4, p1, p2); }
    public static void glUniformMatrix4x2fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 4, 2, p1, p2); }
    public static void glUniformMatrix3x4fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 3, 4, p1, p2); }
    public static void glUniformMatrix4x3fv(int p0, boolean p1, float[] p2) { GlProgramRuntime.uniformMatrix(p0, 4, 3, p1, p2); }
    public static void glUniform1ui(int p0, int p1) { GlProgramRuntime.uniformUInt(p0, 1, new int[]{p1}); }
    public static void glUniform2ui(int p0, int p1, int p2) { GlProgramRuntime.uniformUInt(p0, 2, new int[]{p1, p2}); }
    public static void glUniform3ui(int p0, int p1, int p2, int p3) { GlProgramRuntime.uniformUInt(p0, 3, new int[]{p1, p2, p3}); }
    public static void glUniform4ui(int p0, int p1, int p2, int p3, int p4) { GlProgramRuntime.uniformUInt(p0, 4, new int[]{p1, p2, p3, p4}); }
    public static void nglUniform1uiv(int p0, int p1, long p2) { GlProgramRuntime.uniformUInts(p0, 1, p1, p2); }
    public static void glUniform1uiv(int p0, IntBuffer p1) { GlProgramRuntime.uniformUInts(p0, 1, p1); }
    public static void nglUniform2uiv(int p0, int p1, long p2) { GlProgramRuntime.uniformUInts(p0, 2, p1, p2); }
    public static void glUniform2uiv(int p0, IntBuffer p1) { GlProgramRuntime.uniformUInts(p0, 2, p1); }
    public static void nglUniform3uiv(int p0, int p1, long p2) { GlProgramRuntime.uniformUInts(p0, 3, p1, p2); }
    public static void glUniform3uiv(int p0, IntBuffer p1) { GlProgramRuntime.uniformUInts(p0, 3, p1); }
    public static void nglUniform4uiv(int p0, int p1, long p2) { GlProgramRuntime.uniformUInts(p0, 4, p1, p2); }
    public static void glUniform4uiv(int p0, IntBuffer p1) { GlProgramRuntime.uniformUInts(p0, 4, p1); }
    public static void nglGetUniformuiv(int p0, int p1, long p2) { GlProgramRuntime.nglGetUniformuiv(p0, p1, p2); }
    public static void glGetUniformuiv(int p0, int p1, IntBuffer p2) { GlProgramRuntime.glGetUniformuiv(p0, p1, p2); }
    public static int glGetUniformui(int p0, int p1) { return GlProgramRuntime.glGetUniformui(p0, p1); }
    public static void glUniform1uiv(int p0, int[] p1) { GlProgramRuntime.uniformUInts(p0, 1, p1); }
    public static void glUniform2uiv(int p0, int[] p1) { GlProgramRuntime.uniformUInts(p0, 2, p1); }
    public static void glUniform3uiv(int p0, int[] p1) { GlProgramRuntime.uniformUInts(p0, 3, p1); }
    public static void glUniform4uiv(int p0, int[] p1) { GlProgramRuntime.uniformUInts(p0, 4, p1); }
    public static void glGetUniformuiv(int p0, int p1, int[] p2) { GlProgramRuntime.glGetUniformuiv(p0, p1, p2); }

    // --- program sources, logs and linked reflection (shared Runtime) ----------------------------------------
    public static void nglShaderSource(int p0, int p1, long p2, long p3) { GlProgramRuntime.nglShaderSource(p0, p1, p2, p3); }
    public static void glShaderSource(int p0, PointerBuffer p1, IntBuffer p2) { GlProgramRuntime.glShaderSource(p0, p1, p2); }
    public static void glShaderSource(int p0, CharSequence[] p1) { GlProgramRuntime.glShaderSource(p0, p1); }
    public static void glShaderSource(int p0, CharSequence p1) { GlProgramRuntime.glShaderSource(p0, p1); }
    public static void glValidateProgram(int p0) { GlProgramRuntime.glValidateProgram(p0); }
    public static void nglGetShaderInfoLog(int p0, int p1, long p2, long p3) { GlProgramRuntime.nglGetShaderInfoLog(p0, p1, p2, p3); }
    public static void glGetShaderInfoLog(int p0, IntBuffer p1, ByteBuffer p2) { GlProgramRuntime.glGetShaderInfoLog(p0, p1, p2); }
    public static String glGetShaderInfoLog(int p0, int p1) { return GlProgramRuntime.glGetShaderInfoLog(p0, p1); }
    public static String glGetShaderInfoLog(int p0) { return GlProgramRuntime.glGetShaderInfoLog(p0); }
    public static void nglGetProgramInfoLog(int p0, int p1, long p2, long p3) { GlProgramRuntime.nglGetProgramInfoLog(p0, p1, p2, p3); }
    public static void glGetProgramInfoLog(int p0, IntBuffer p1, ByteBuffer p2) { GlProgramRuntime.glGetProgramInfoLog(p0, p1, p2); }
    public static String glGetProgramInfoLog(int p0, int p1) { return GlProgramRuntime.glGetProgramInfoLog(p0, p1); }
    public static String glGetProgramInfoLog(int p0) { return GlProgramRuntime.glGetProgramInfoLog(p0); }
    public static int nglGetUniformLocation(int p0, long p1) { return GlProgramRuntime.nglGetUniformLocation(p0, p1); }
    public static int glGetUniformLocation(int p0, ByteBuffer p1) { return GlProgramRuntime.glGetUniformLocation(p0, p1); }
    public static int glGetUniformLocation(int p0, CharSequence p1) { return GlProgramRuntime.glGetUniformLocation(p0, p1); }
    public static void nglGetActiveUniform(int p0, int p1, int p2, long p3, long p4, long p5, long p6) { GlProgramRuntime.nglGetActiveUniform(p0, p1, p2, p3, p4, p5, p6); }
    public static void glGetActiveUniform(int p0, int p1, IntBuffer p2, IntBuffer p3, IntBuffer p4, ByteBuffer p5) { GlProgramRuntime.glGetActiveUniform(p0, p1, p2, p3, p4, p5); }
    public static String glGetActiveUniform(int p0, int p1, int p2, IntBuffer p3, IntBuffer p4) { return GlProgramRuntime.glGetActiveUniform(p0, p1, p2, p3, p4); }
    public static String glGetActiveUniform(int p0, int p1, IntBuffer p2, IntBuffer p3) { return GlProgramRuntime.glGetActiveUniform(p0, p1, p2, p3); }
    public static void nglBindAttribLocation(int p0, int p1, long p2) { GlProgramRuntime.nglBindAttribLocation(p0, p1, p2); }
    public static void glBindAttribLocation(int p0, int p1, ByteBuffer p2) { GlProgramRuntime.glBindAttribLocation(p0, p1, p2); }
    public static void glBindAttribLocation(int p0, int p1, CharSequence p2) { GlProgramRuntime.glBindAttribLocation(p0, p1, p2); }
    public static void nglGetActiveAttrib(int p0, int p1, int p2, long p3, long p4, long p5, long p6) { GlProgramRuntime.nglGetActiveAttrib(p0, p1, p2, p3, p4, p5, p6); }
    public static void glGetActiveAttrib(int p0, int p1, IntBuffer p2, IntBuffer p3, IntBuffer p4, ByteBuffer p5) { GlProgramRuntime.glGetActiveAttrib(p0, p1, p2, p3, p4, p5); }
    public static String glGetActiveAttrib(int p0, int p1, int p2, IntBuffer p3, IntBuffer p4) { return GlProgramRuntime.glGetActiveAttrib(p0, p1, p2, p3, p4); }
    public static String glGetActiveAttrib(int p0, int p1, IntBuffer p2, IntBuffer p3) { return GlProgramRuntime.glGetActiveAttrib(p0, p1, p2, p3); }
    public static int nglGetAttribLocation(int p0, long p1) { return GlProgramRuntime.nglGetAttribLocation(p0, p1); }
    public static int glGetAttribLocation(int p0, ByteBuffer p1) { return GlProgramRuntime.glGetAttribLocation(p0, p1); }
    public static int glGetAttribLocation(int p0, CharSequence p1) { return GlProgramRuntime.glGetAttribLocation(p0, p1); }
    public static void glShaderSource(int p0, PointerBuffer p1, int[] p2) { GlProgramRuntime.glShaderSource(p0, p1, p2); }
    public static void glGetShaderInfoLog(int p0, int[] p1, ByteBuffer p2) { GlProgramRuntime.glGetShaderInfoLog(p0, p1, p2); }
    public static void glGetProgramInfoLog(int p0, int[] p1, ByteBuffer p2) { GlProgramRuntime.glGetProgramInfoLog(p0, p1, p2); }
    public static void glGetActiveUniform(int p0, int p1, int[] p2, int[] p3, int[] p4, ByteBuffer p5) { GlProgramRuntime.glGetActiveUniform(p0, p1, p2, p3, p4, p5); }
    public static void glGetActiveAttrib(int p0, int p1, int[] p2, int[] p3, int[] p4, ByteBuffer p5) { GlProgramRuntime.glGetActiveAttrib(p0, p1, p2, p3, p4, p5); }
    public static int glGetUniformIndices(int program, CharSequence name) { return GlProgramRuntime.glGetUniformIndices(program, name); }
    public static void nglGetUniformIndices(int p0, int p1, long p2, long p3) { GlProgramRuntime.nglGetUniformIndices(p0, p1, p2, p3); }
    public static void glGetUniformIndices(int p0, PointerBuffer p1, IntBuffer p2) { GlProgramRuntime.glGetUniformIndices(p0, p1, p2); }
    public static void glGetUniformIndices(int p0, CharSequence[] p1, IntBuffer p2) { GlProgramRuntime.glGetUniformIndices(p0, p1, p2); }
    public static void nglGetActiveUniformsiv(int p0, int p1, long p2, int p3, long p4) { GlProgramRuntime.nglGetActiveUniformsiv(p0, p1, p2, p3, p4); }
    public static void glGetActiveUniformsiv(int p0, IntBuffer p1, int p2, IntBuffer p3) { GlProgramRuntime.glGetActiveUniformsiv(p0, p1, p2, p3); }
    public static int glGetActiveUniformsi(int p0, int p1, int p2) { return GlProgramRuntime.glGetActiveUniformsi(p0, p1, p2); }
    public static void nglGetActiveUniformName(int p0, int p1, int p2, long p3, long p4) { GlProgramRuntime.nglGetActiveUniformName(p0, p1, p2, p3, p4); }
    public static void glGetActiveUniformName(int p0, int p1, IntBuffer p2, ByteBuffer p3) { GlProgramRuntime.glGetActiveUniformName(p0, p1, p2, p3); }
    public static String glGetActiveUniformName(int p0, int p1, int p2) { return GlProgramRuntime.glGetActiveUniformName(p0, p1, p2); }
    public static String glGetActiveUniformName(int p0, int p1) { return GlProgramRuntime.glGetActiveUniformName(p0, p1); }
    public static int nglGetUniformBlockIndex(int p0, long p1) { return GlProgramRuntime.nglGetUniformBlockIndex(p0, p1); }
    public static int glGetUniformBlockIndex(int p0, ByteBuffer p1) { return GlProgramRuntime.glGetUniformBlockIndex(p0, p1); }
    public static int glGetUniformBlockIndex(int p0, CharSequence p1) { return GlProgramRuntime.glGetUniformBlockIndex(p0, p1); }
    public static void nglGetActiveUniformBlockiv(int p0, int p1, int p2, long p3) { GlProgramRuntime.nglGetActiveUniformBlockiv(p0, p1, p2, p3); }
    public static void glGetActiveUniformBlockiv(int p0, int p1, int p2, IntBuffer p3) { GlProgramRuntime.glGetActiveUniformBlockiv(p0, p1, p2, p3); }
    public static int glGetActiveUniformBlocki(int p0, int p1, int p2) { return GlProgramRuntime.glGetActiveUniformBlocki(p0, p1, p2); }
    public static void nglGetActiveUniformBlockName(int p0, int p1, int p2, long p3, long p4) { GlProgramRuntime.nglGetActiveUniformBlockName(p0, p1, p2, p3, p4); }
    public static void glGetActiveUniformBlockName(int p0, int p1, IntBuffer p2, ByteBuffer p3) { GlProgramRuntime.glGetActiveUniformBlockName(p0, p1, p2, p3); }
    public static String glGetActiveUniformBlockName(int p0, int p1, int p2) { return GlProgramRuntime.glGetActiveUniformBlockName(p0, p1, p2); }
    public static String glGetActiveUniformBlockName(int p0, int p1) { return GlProgramRuntime.glGetActiveUniformBlockName(p0, p1); }
    public static void glUniformBlockBinding(int p0, int p1, int p2) { GlProgramRuntime.glUniformBlockBinding(p0, p1, p2); }
    public static void glGetUniformIndices(int p0, PointerBuffer p1, int[] p2) { GlProgramRuntime.glGetUniformIndices(p0, p1, p2); }
    public static void glGetActiveUniformsiv(int p0, int[] p1, int p2, int[] p3) { GlProgramRuntime.glGetActiveUniformsiv(p0, p1, p2, p3); }
    public static void glGetActiveUniformName(int p0, int p1, int[] p2, ByteBuffer p3) { GlProgramRuntime.glGetActiveUniformName(p0, p1, p2, p3); }
    public static void glGetActiveUniformBlockiv(int p0, int p1, int p2, int[] p3) { GlProgramRuntime.glGetActiveUniformBlockiv(p0, p1, p2, p3); }
    public static void glGetActiveUniformBlockName(int p0, int p1, int[] p2, ByteBuffer p3) { GlProgramRuntime.glGetActiveUniformBlockName(p0, p1, p2, p3); }

    public static int glGetShaderi(int shader, int pname) { return GlProgramRuntime.glGetShaderi(shader, pname); }
    public static void nglGetShaderiv(int shader, int pname, long params) { GlProgramRuntime.nglGetShaderiv(shader, pname, params); }
    public static void glGetShaderiv(int shader, int pname, IntBuffer params) { GlProgramRuntime.glGetShaderiv(shader, pname, params); }
    public static void glGetShaderiv(int shader, int pname, int[] params) { GlProgramRuntime.glGetShaderiv(shader, pname, params); }
    public static int glGetProgrami(int program, int pname) { return GlProgramRuntime.glGetProgrami(program, pname); }
    public static void nglGetProgramiv(int program, int pname, long params) { GlProgramRuntime.nglGetProgramiv(program, pname, params); }
    public static void glGetProgramiv(int program, int pname, IntBuffer params) { GlProgramRuntime.glGetProgramiv(program, pname, params); }
    public static void glGetProgramiv(int program, int pname, int[] params) { GlProgramRuntime.glGetProgramiv(program, pname, params); }

    public static void nglGetAttachedShaders(int program, int maxCount, long count, long shaders) { GlProgramRuntime.nglGetAttachedShaders(program, maxCount, count, shaders); }
    public static void glGetAttachedShaders(int program, IntBuffer count, IntBuffer shaders) { GlProgramRuntime.glGetAttachedShaders(program, count, shaders); }
    public static void glGetAttachedShaders(int program, int[] count, int[] shaders) { GlProgramRuntime.glGetAttachedShaders(program, count, shaders); }
    public static void nglGetShaderSource(int shader, int maxLength, long length, long source) { GlProgramRuntime.nglGetShaderSource(shader, maxLength, length, source); }
    public static void glGetShaderSource(int shader, IntBuffer length, ByteBuffer source) { GlProgramRuntime.glGetShaderSource(shader, length, source); }
    public static void glGetShaderSource(int shader, int[] length, ByteBuffer source) { GlProgramRuntime.glGetShaderSource(shader, length, source); }
    public static String glGetShaderSource(int shader, int maxLength) { return GlProgramRuntime.glGetShaderSource(shader, maxLength); }
    public static String glGetShaderSource(int shader) { return GlProgramRuntime.glGetShaderSource(shader); }

    public static boolean glIsShader(int shader) { return GlProgramRuntime.glIsShader(shader); }
    public static boolean glIsProgram(int program) { return GlProgramRuntime.glIsProgram(program); }
    public static void glDetachShader(int program, int shader) { GlProgramRuntime.glDetachShader(program, shader); }

    // --- raster / framebuffer state --------------------------------------------------------------------------
    public static void glViewport(int x, int y, int width, int height) { GlCompatFunctions.viewport(x, y, width, height); }
    public static void glLineWidth(float width) { VRenderSystem.setLineWidth(width); }
    public static boolean glIsEnabled(int cap) { return GlCompatFunctions.isEnabled(cap); }
    public static void glClear(int mask) { GlCompatFunctions.clear(mask); }
    public static int glGetError() { return GlCompatFunctions.getError(); }
    public static void glClearColor(float red, float green, float blue, float alpha) { GlCompatFunctions.clearColor(red, green, blue, alpha); }
    public static void glClearDepth(double depth) { GlCompatFunctions.clearDepth(depth); }
    public static void glClearStencil(int stencil) { GlCompatFunctions.clearStencil(stencil); }
    public static void glDepthMask(boolean flag) { GlCompatFunctions.depthMask(flag); }
    public static void glDepthFunc(int function) { GlCompatFunctions.depthFunc(function); }
    public static void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) { GlCompatFunctions.colorMask(red, green, blue, alpha); }
    public static void glCullFace(int face) { GlCompatFunctions.cullFace(face); }
    public static void glFrontFace(int face) { GlCompatFunctions.frontFace(face); }
    public static void glPolygonOffset(float factor, float units) { GlCompatFunctions.polygonOffset(factor, units); }
    public static void glBlendFunc(int source, int destination) { GlCompatFunctions.blendFunc(source, destination); }
    public static void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) { GlCompatFunctions.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha); }
    public static void glBlendEquation(int mode) { GlCompatFunctions.blendEquation(mode); }
    public static void glBlendEquationSeparate(int rgb, int alpha) { GlCompatFunctions.blendEquationSeparate(rgb, alpha); }
    public static void glStencilFunc(int function, int reference, int mask) { GlCompatFunctions.stencilFunc(function, reference, mask); }
    public static void glStencilMask(int mask) { GlCompatFunctions.stencilMask(mask); }
    public static void glStencilOp(int fail, int depthFail, int pass) { GlCompatFunctions.stencilOp(fail, depthFail, pass); }


    /** Hints are advisory in GL: an implementation may ignore any valid hint. Only the mode is validated. */
    public static void glHint(int target, int mode) {
        if (mode != GL_DONT_CARE && mode != GL_FASTEST && mode != GL_NICEST) error(GlCompatErrors.GL_INVALID_ENUM);
    }

    // --- typed state queries (single semantic source) --------------------------------------------------------
    public static void nglGetBooleanv(int p0, long p1) { GlCompatQueries.glGetBooleanv(p0, p1); }
    public static void glGetBooleanv(int p0, ByteBuffer p1) { GlCompatQueries.glGetBooleanv(p0, p1); }
    public static boolean glGetBoolean(int p0) { return GlCompatQueries.scalarBoolean(p0); }
    public static void nglGetFloatv(int p0, long p1) { GlCompatQueries.glGetFloatv(p0, p1); }
    public static void glGetFloatv(int p0, FloatBuffer p1) { GlCompatQueries.glGetFloatv(p0, p1); }
    public static float glGetFloat(int p0) { return GlCompatQueries.scalarFloat(p0); }
    public static void nglGetIntegerv(int p0, long p1) { GlCompatQueries.glGetIntegerv(p0, p1); }
    public static void glGetIntegerv(int p0, IntBuffer p1) { GlCompatQueries.glGetIntegerv(p0, p1); }
    public static int glGetInteger(int p0) { return GlCompatQueries.scalar(p0); }
    public static void nglGetDoublev(int p0, long p1) { GlCompatQueries.glGetDoublev(p0, p1); }
    public static void glGetDoublev(int p0, DoubleBuffer p1) { GlCompatQueries.glGetDoublev(p0, p1); }
    public static double glGetDouble(int p0) { return GlCompatQueries.scalarDouble(p0); }
    public static void glGetFloatv(int p0, float[] p1) { GlCompatQueries.glGetFloatv(p0, p1); }
    public static void glGetIntegerv(int p0, int[] p1) { GlCompatQueries.glGetIntegerv(p0, p1); }
    public static void glGetDoublev(int p0, double[] p1) { GlCompatQueries.glGetDoublev(p0, p1); }
    public static void nglGetPointerv(int pname, long params) { GlCompatQueries.nglGetPointerv(pname, params); }
    public static void glGetPointerv(int pname, PointerBuffer params) { GlCompatQueries.nglGetPointerv(pname, params == null ? 0L : params.address()); }
    public static long glGetPointer(int pname) { GlCompatQueries.nglGetPointerv(pname, 0L); return 0L; }
    public static long nglGetStringi(int p0, int p1) { return GlCompatQueries.nglGetStringi(p0, p1); }
    public static String glGetStringi(int p0, int p1) { return GlCompatQueries.glGetStringi(p0, p1); }
    public static void nglGetBooleani_v(int p0, int p1, long p2) { GlCompatQueries.glGetBooleani_v(p0, p1, p2); }
    public static void glGetBooleani_v(int p0, int p1, ByteBuffer p2) { GlCompatQueries.glGetBooleani_v(p0, p1, p2); }
    public static boolean glGetBooleani(int p0, int p1) { return GlCompatQueries.scalarBoolean(p0, p1); }
    public static void nglGetIntegeri_v(int p0, int p1, long p2) { GlCompatQueries.glGetIntegeri_v(p0, p1, p2); }
    public static void glGetIntegeri_v(int p0, int p1, IntBuffer p2) { GlCompatQueries.glGetIntegeri_v(p0, p1, p2); }
    public static int glGetIntegeri(int p0, int p1) { return GlCompatQueries.scalarInteger(p0, p1); }
    public static void glGetIntegeri_v(int p0, int p1, int[] p2) { GlCompatQueries.glGetIntegeri_v(p0, p1, p2); }
    public static void nglGetInteger64v(int p0, long p1) { GlCompatQueries.glGetInteger64v(p0, p1); }
    public static void glGetInteger64v(int p0, LongBuffer p1) { GlCompatQueries.glGetInteger64v(p0, p1); }
    public static long glGetInteger64(int p0) { return GlCompatQueries.scalarInteger64(p0); }
    public static void nglGetInteger64i_v(int p0, int p1, long p2) { GlCompatQueries.glGetInteger64i_v(p0, p1, p2); }
    public static void glGetInteger64i_v(int p0, int p1, LongBuffer p2) { GlCompatQueries.glGetInteger64i_v(p0, p1, p2); }
    public static long glGetInteger64i(int p0, int p1) { return GlCompatQueries.scalarInteger64(p0, p1); }
    public static void glGetInteger64v(int p0, long[] p1) { GlCompatQueries.glGetInteger64v(p0, p1); }
    public static void glGetInteger64i_v(int p0, int p1, long[] p2) { GlCompatQueries.glGetInteger64i_v(p0, p1, p2); }

    // --- additional GL3.3 raster state -----------------------------------------------------------------------
    public static void glBlendColor(float p0, float p1, float p2, float p3) { VRenderSystem.blendColor(p0, p1, p2, p3); }
    public static void glDepthRange(double p0, double p1) { VRenderSystem.depthRange(p0, p1); }
    public static void glPolygonMode(int p0, int p1) { VRenderSystem.polygonMode(p0, p1); }
    public static void glPointSize(float p0) { VRenderSystem.pointSize(p0); }
    public static void glSampleCoverage(float p0, boolean p1) { VRenderSystem.sampleCoverage(p0, p1); }
    public static void glSampleMaski(int p0, int p1) { VRenderSystem.sampleMaski(p0, p1); }
    public static void glProvokingVertex(int p0) { VRenderSystem.provokingVertex(p0); }
    public static void glPrimitiveRestartIndex(int p0) { VRenderSystem.primitiveRestartIndex(p0); }
    public static void glClampColor(int p0, int p1) { VRenderSystem.clampColor(p0, p1); }

    // --- textures ----------------------------------------------------------------------------------------------
    public static void glActiveTexture(int texture) { GlCompatFunctions.activeTexture(texture); }
    public static void glBindTexture(int target, int texture) {
        if (!GlLegacy.context.capture(() -> VkGlTexture.bindTexture(target, texture))) VkGlTexture.bindTexture(target, texture);
    }
    /** GL 3.1 buffer texture store; sampled as a Vulkan uniform texel buffer. */
    public static void glTexBuffer(int target, int internalformat, int buffer) { GlTexelBuffers.texBuffer(target, internalformat, buffer); }
    public static int glGenTextures() { return VkGlTexture.genTextureId(); }
    public static void nglGenTextures(int count, long textures) { GlCompatFunctions.genTextures(count, textures); }
    public static void glGenTextures(IntBuffer textures) { GlTextureFunctions.gen(textures); }
    public static void glGenTextures(int[] textures) { GlTextureFunctions.gen(textures); }
    public static void glDeleteTextures(int texture) { VkGlTexture.glDeleteTextures(texture); }
    public static void nglDeleteTextures(int count, long textures) { GlCompatFunctions.deleteTextures(count, textures); }
    public static void glDeleteTextures(IntBuffer textures) { GlTextureFunctions.delete(textures); }
    public static void glDeleteTextures(int[] textures) { GlTextureFunctions.delete(textures); }
    public static boolean glIsTexture(int texture) { return VkGlTexture.isTexture(texture); }
    public static void glPixelStorei(int pname, int param) { GlCompatFunctions.pixelStore(pname, param); }
    public static void glPixelStoref(int pname, float param) { GlTextureFunctions.pixelStore(pname, param); }
    public static void glGenerateMipmap(int target) { VkGlTexture.generateTextureMipmap(target); }
    // GL 1.1 1D textures: native Vulkan 1D images (height one at every level).
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, long pixels) { VkGlTexture.texImage(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void nglTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, long pixels) { VkGlTexture.texImage(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, long pixels) { VkGlTexture.texSubImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void nglTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, long pixels) { VkGlTexture.texSubImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, ByteBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, ByteBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, ShortBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, ShortBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, IntBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, IntBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, FloatBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, FloatBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, DoubleBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, DoubleBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, short[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, short[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, int[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, int[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, float[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, float[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, double[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, 1, 1, border, format, type, pixels, 1); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, double[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, 0, 0, width, 1, 1, format, type, pixels, 1); }
    public static void glCopyTexImage1D(int target, int level, int internalFormat, int x, int y, int width, int border) { VkGlTexture.copyTexImage1D(target, level, internalFormat, x, y, width, border); }
    public static void glCopyTexSubImage1D(int target, int level, int xOffset, int x, int y, int width) { VkGlTexture.copyTexSubImage(target, level, xOffset, 0, 0, x, y, width, 1, 1); }
    public static void glCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, int imageSize, long data) { VkGlTexture.compressedTexImage(target, level, internalFormat, width, 1, 1, border, imageSize, data, 1); }
    public static void nglCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, int imageSize, long data) { VkGlTexture.compressedTexImage(target, level, internalFormat, width, 1, 1, border, imageSize, data, 1); }
    public static void glCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, ByteBuffer data) { GlTextureFunctions.compressedImage(target, level, internalFormat, width, 1, 1, border, data, 1); }
    public static void glCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, int imageSize, long data) { VkGlTexture.compressedTexSubImage(target, level, xOffset, 0, 0, width, 1, 1, format, imageSize, data, 1); }
    public static void nglCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, int imageSize, long data) { VkGlTexture.compressedTexSubImage(target, level, xOffset, 0, 0, width, 1, 1, format, imageSize, data, 1); }
    public static void glCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, ByteBuffer data) { GlTextureFunctions.compressedSubImage(target, level, xOffset, 0, 0, width, 1, 1, format, data, 1); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, long pixels) { VkGlTexture.texImage(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, long pixels) { VkGlTexture.texSubImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, ByteBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, ByteBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, ShortBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, ShortBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, IntBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, IntBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, FloatBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, FloatBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, DoubleBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, DoubleBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, short[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, short[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, int[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, int[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, float[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, float[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, double[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, double[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void nglTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, long pixels) { VkGlTexture.texImage(target, level, internalFormat, width, height, 1, border, format, type, pixels, false); }
    public static void nglTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, long pixels) { VkGlTexture.texSubImage(target, level, xOffset, yOffset, 0, width, height, 1, format, type, pixels, false); }
    public static void glCopyTexSubImage2D(int target, int level, int xOffset, int yOffset, int x, int y, int width, int height) { VkGlTexture.copyTexSubImage(target, level, xOffset, yOffset, 0, x, y, width, height, false); }
    public static void glCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int imageSize, long data) { VkGlTexture.compressedTexImage(target, level, internalFormat, width, height, 1, border, imageSize, data, false); }
    public static void glCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int imageSize, long data) { VkGlTexture.compressedTexSubImage(target, level, xOffset, yOffset, 0, width, height, 1, format, imageSize, data, false); }
    public static void nglCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int imageSize, long data) { VkGlTexture.compressedTexImage(target, level, internalFormat, width, height, 1, border, imageSize, data, false); }
    public static void nglCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int imageSize, long data) { VkGlTexture.compressedTexSubImage(target, level, xOffset, yOffset, 0, width, height, 1, format, imageSize, data, false); }
    public static void glCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, ByteBuffer data) { GlTextureFunctions.compressedImage(target, level, internalFormat, width, height, 1, border, data, false); }
    public static void glCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, ByteBuffer data) { GlTextureFunctions.compressedSubImage(target, level, xOffset, yOffset, 0, width, height, 1, format, data, false); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, long pixels) { VkGlTexture.texImage(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, long pixels) { VkGlTexture.texSubImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, ByteBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, ByteBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, ShortBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, ShortBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, IntBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, IntBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, FloatBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, FloatBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, DoubleBuffer pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, DoubleBuffer pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, short[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, short[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, int[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, int[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, float[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, float[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, double[] pixels) { GlTextureFunctions.image(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, double[] pixels) { GlTextureFunctions.subImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void nglTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, long pixels) { VkGlTexture.texImage(target, level, internalFormat, width, height, depth, border, format, type, pixels, true); }
    public static void nglTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, long pixels) { VkGlTexture.texSubImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels, true); }
    public static void glCopyTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int x, int y, int width, int height) { VkGlTexture.copyTexSubImage(target, level, xOffset, yOffset, zOffset, x, y, width, height, true); }
    public static void glCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int imageSize, long data) { VkGlTexture.compressedTexImage(target, level, internalFormat, width, height, depth, border, imageSize, data, true); }
    public static void glCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int imageSize, long data) { VkGlTexture.compressedTexSubImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, imageSize, data, true); }
    public static void nglCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int imageSize, long data) { VkGlTexture.compressedTexImage(target, level, internalFormat, width, height, depth, border, imageSize, data, true); }
    public static void nglCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int imageSize, long data) { VkGlTexture.compressedTexSubImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, imageSize, data, true); }
    public static void glCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, ByteBuffer data) { GlTextureFunctions.compressedImage(target, level, internalFormat, width, height, depth, border, data, true); }
    public static void glCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, ByteBuffer data) { GlTextureFunctions.compressedSubImage(target, level, xOffset, yOffset, zOffset, width, height, depth, format, data, true); }
    public static void glCopyTexImage2D(int target, int level, int internalFormat, int x, int y, int width, int height, int border) { VkGlTexture.copyTexImage2D(target, level, internalFormat, x, y, width, height, border); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) { GlColorReadback.readPixels(x, y, width, height, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, long pixels) { VkGlTexture.getTextureImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, ByteBuffer pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, ShortBuffer pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, IntBuffer pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, FloatBuffer pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, DoubleBuffer pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, short[] pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, int[] pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, float[] pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, double[] pixels) { GlTextureFunctions.getImage(target, level, format, type, pixels); }
    public static void nglGetTexImage(int target, int level, int format, int type, long pixels) { VkGlTexture.getTextureImage(target, level, format, type, pixels); }
    public static void glGetCompressedTexImage(int target, int level, long pixels) { VkGlTexture.getCompressedTexImage(target, level, pixels); }
    public static void nglGetCompressedTexImage(int target, int level, long pixels) { VkGlTexture.getCompressedTexImage(target, level, pixels); }
    public static void glGetCompressedTexImage(int target, int level, ByteBuffer pixels) { VkGlTexture.getCompressedTexImage(target, level, pixels); }
    public static void glTexParameteri(int target, int pname, int param) { VkGlTexture.textureParameter(target, pname, param); }
    public static void glTexParameterf(int target, int pname, float param) { VkGlTexture.textureParameter(target, pname, param); }
    public static void glTexParameteriv(int target, int pname, IntBuffer params) { GlTextureFunctions.parameterInts(target, pname, params, 0); }
    public static void glTexParameteriv(int target, int pname, int[] params) { GlTextureFunctions.parameterInts(target, pname, params, 0); }
    public static void nglTexParameteriv(int target, int pname, long params) { GlTextureFunctions.parameterInts(target, pname, params, 0); }
    public static void glGetTexParameteriv(int target, int pname, IntBuffer params) { GlTextureFunctions.getParameterInts(target, pname, params, 0); }
    public static void glGetTexParameteriv(int target, int pname, int[] params) { GlTextureFunctions.getParameterInts(target, pname, params, 0); }
    public static void nglGetTexParameteriv(int target, int pname, long params) { GlTextureFunctions.getParameterInts(target, pname, params, 0); }
    public static int glGetTexParameteri(int target, int pname) { return GlTextureFunctions.getInteger(target, pname, 0); }
    public static void glTexParameterIiv(int target, int pname, IntBuffer params) { GlTextureFunctions.parameterInts(target, pname, params, 1); }
    public static void glTexParameterIiv(int target, int pname, int[] params) { GlTextureFunctions.parameterInts(target, pname, params, 1); }
    public static void nglTexParameterIiv(int target, int pname, long params) { GlTextureFunctions.parameterInts(target, pname, params, 1); }
    public static void glGetTexParameterIiv(int target, int pname, IntBuffer params) { GlTextureFunctions.getParameterInts(target, pname, params, 1); }
    public static void glGetTexParameterIiv(int target, int pname, int[] params) { GlTextureFunctions.getParameterInts(target, pname, params, 1); }
    public static void nglGetTexParameterIiv(int target, int pname, long params) { GlTextureFunctions.getParameterInts(target, pname, params, 1); }
    public static int glGetTexParameterIi(int target, int pname) { return GlTextureFunctions.getInteger(target, pname, 1); }
    public static void glTexParameterIi(int target, int pname, int param) { GlTextureFunctions.parameterInteger(target, pname, param, 1); }
    public static void glTexParameterIuiv(int target, int pname, IntBuffer params) { GlTextureFunctions.parameterInts(target, pname, params, 2); }
    public static void glTexParameterIuiv(int target, int pname, int[] params) { GlTextureFunctions.parameterInts(target, pname, params, 2); }
    public static void nglTexParameterIuiv(int target, int pname, long params) { GlTextureFunctions.parameterInts(target, pname, params, 2); }
    public static void glGetTexParameterIuiv(int target, int pname, IntBuffer params) { GlTextureFunctions.getParameterInts(target, pname, params, 2); }
    public static void glGetTexParameterIuiv(int target, int pname, int[] params) { GlTextureFunctions.getParameterInts(target, pname, params, 2); }
    public static void nglGetTexParameterIuiv(int target, int pname, long params) { GlTextureFunctions.getParameterInts(target, pname, params, 2); }
    public static int glGetTexParameterIui(int target, int pname) { return GlTextureFunctions.getInteger(target, pname, 2); }
    public static void glTexParameterIui(int target, int pname, int param) { GlTextureFunctions.parameterInteger(target, pname, param, 2); }
    public static void glTexParameterfv(int target, int pname, FloatBuffer params) { GlTextureFunctions.parameterFloats(target, pname, params); }
    public static void glGetTexParameterfv(int target, int pname, FloatBuffer params) { GlTextureFunctions.getParameterFloats(target, pname, params); }
    public static void glTexParameterfv(int target, int pname, float[] params) { GlTextureFunctions.parameterFloats(target, pname, params); }
    public static void glGetTexParameterfv(int target, int pname, float[] params) { GlTextureFunctions.getParameterFloats(target, pname, params); }
    public static void nglTexParameterfv(int target, int pname, long params) { GlTextureFunctions.parameterFloats(target, pname, params); }
    public static void nglGetTexParameterfv(int target, int pname, long params) { GlTextureFunctions.getParameterFloats(target, pname, params); }
    public static float glGetTexParameterf(int target, int pname) { return GlTextureFunctions.getFloat(target, pname); }
    public static void glGetTexLevelParameteriv(int target, int level, int pname, IntBuffer params) { GlTextureFunctions.getLevelInts(target, level, pname, params); }
    public static void glGetTexLevelParameteriv(int target, int level, int pname, int[] params) { GlTextureFunctions.getLevelInts(target, level, pname, params); }
    public static void nglGetTexLevelParameteriv(int target, int level, int pname, long params) { GlTextureFunctions.getLevelInts(target, level, pname, params); }
    public static int glGetTexLevelParameteri(int target, int level, int pname) { return VkGlTexture.textureLevelParameter(target, level, pname); }
    public static void glGetTexLevelParameterfv(int target, int level, int pname, FloatBuffer params) { GlTextureFunctions.getLevelFloats(target, level, pname, params); }
    public static void glGetTexLevelParameterfv(int target, int level, int pname, float[] params) { GlTextureFunctions.getLevelFloats(target, level, pname, params); }
    public static void nglGetTexLevelParameterfv(int target, int level, int pname, long params) { GlTextureFunctions.getLevelFloats(target, level, pname, params); }
    public static float glGetTexLevelParameterf(int target, int level, int pname) { return (float) VkGlTexture.textureLevelParameter(target, level, pname); }

    // --- buffers -----------------------------------------------------------------------------------------------
    public static int glGenBuffers() { return VkGlBuffer.glGenBuffers(); }
    public static void glGenBuffers(IntBuffer buffers) { VkGlBuffer.glGenBuffers(buffers); }
    public static void glGenBuffers(int[] buffers) { VkGlBuffer.glGenBuffers(buffers); }
    public static void nglGenBuffers(int count, long buffers) { VkGlBuffer.glGenBuffers(count, buffers); }
    public static void glBindBuffer(int target, int buffer) { VkGlBuffer.glBindBuffer(target, buffer); }
    public static boolean glIsBuffer(int buffer) { return VkGlBuffer.glIsBuffer(buffer); }
    public static void glDeleteBuffers(int buffer) { VkGlBuffer.glDeleteBuffers(buffer); }
    public static void glDeleteBuffers(IntBuffer buffers) { VkGlBuffer.glDeleteBuffers(buffers); }
    public static void glDeleteBuffers(int[] buffers) { VkGlBuffer.glDeleteBuffers(buffers); }
    public static void nglDeleteBuffers(int count, long buffers) { VkGlBuffer.glDeleteBuffers(count, buffers); }
    public static void glBufferData(int target, long size, int usage) { VkGlBuffer.glBufferData(target, size, usage); }
    public static void nglBufferData(int target, long size, long data, int usage) { VkGlBuffer.glBufferData(target, size, data, usage); }
    public static void glBufferData(int target, ByteBuffer data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, ShortBuffer data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, IntBuffer data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, LongBuffer data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, FloatBuffer data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, DoubleBuffer data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, short[] data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, int[] data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, long[] data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, float[] data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void glBufferData(int target, double[] data, int usage) { VkGlBuffer.glBufferData(target, data, usage); }
    public static void nglBufferSubData(int target, long offset, long size, long data) { VkGlBuffer.glBufferSubData(target, offset, size, data); }
    public static void glBufferSubData(int target, long offset, ByteBuffer data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, ShortBuffer data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, IntBuffer data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, LongBuffer data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, FloatBuffer data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, DoubleBuffer data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, short[] data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, int[] data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, long[] data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, float[] data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void glBufferSubData(int target, long offset, double[] data) { VkGlBuffer.glBufferSubData(target, offset, data); }
    public static void nglGetBufferSubData(int target, long offset, long size, long data) { VkGlBuffer.glGetBufferSubData(target, offset, size, data); }
    public static void glGetBufferSubData(int target, long offset, ByteBuffer data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, ShortBuffer data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, IntBuffer data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, LongBuffer data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, FloatBuffer data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, DoubleBuffer data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, short[] data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, int[] data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, long[] data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, float[] data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, double[] data) { VkGlBuffer.glGetBufferSubData(target, offset, data); }
    public static void glBindBufferBase(int target, int index, int buffer) { VkGlBuffer.glBindBufferBase(target, index, buffer); }
    public static void glBindBufferRange(int target, int index, int buffer, long offset, long size) { VkGlBuffer.glBindBufferRange(target, index, buffer, offset, size); }
    public static int glCreateBuffers() { return VkGlBuffer.glCreateBuffers(); }
    public static void glShaderStorageBlockBinding(int program, int blockIndex, int binding) { GlCompatFunctions.shaderStorageBlockBinding(program, blockIndex, binding); }
    public static ByteBuffer glMapBuffer(int target, int access) { return VkGlBuffer.glMapBuffer(target, access); }
    public static ByteBuffer glMapBuffer(int target, int access, ByteBuffer oldBuffer) { return VkGlBuffer.glMapBuffer(target, access); }
    public static ByteBuffer glMapBuffer(int target, int access, long length, ByteBuffer oldBuffer) { return VkGlBuffer.glMapBuffer(target, access, length, oldBuffer); }
    public static long nglMapBuffer(int target, int access) { return MemoryUtil.memAddressSafe(VkGlBuffer.glMapBuffer(target, access)); }
    public static ByteBuffer glMapBufferRange(int target, long offset, long length, int access) { return VkGlBuffer.glMapBufferRange(target, offset, length, access); }
    public static ByteBuffer glMapBufferRange(int target, long offset, long length, int access, ByteBuffer oldBuffer) { return VkGlBuffer.glMapBufferRange(target, offset, length, access, oldBuffer); }
    public static long nglMapBufferRange(int target, long offset, long length, int access) { return MemoryUtil.memAddressSafe(VkGlBuffer.glMapBufferRange(target, offset, length, access)); }
    public static void glFlushMappedBufferRange(int target, long offset, long length) { VkGlBuffer.glFlushMappedBufferRange(target, offset, length); }
    public static boolean glUnmapBuffer(int target) { return VkGlBuffer.glUnmapBuffer(target); }
    public static void glCopyBufferSubData(int readTarget, int writeTarget, long readOffset, long writeOffset, long size) { VkGlBuffer.glCopyBufferSubData(readTarget, writeTarget, readOffset, writeOffset, size); }
    public static void nglGetBufferParameteriv(int target, int pname, long params) { VkGlBuffer.glGetBufferParameteriv(target, pname, params); }
    public static void glGetBufferParameteriv(int target, int pname, IntBuffer params) { VkGlBuffer.glGetBufferParameteriv(target, pname, params); }
    public static void glGetBufferParameteriv(int target, int pname, int[] params) { VkGlBuffer.glGetBufferParameteriv(target, pname, params); }
    public static int glGetBufferParameteri(int target, int pname) { return VkGlBuffer.glGetBufferParameteri(target, pname); }
    public static void nglGetBufferParameteri64v(int target, int pname, long params) { VkGlBuffer.glGetBufferParameteri64v(target, pname, params); }
    public static void glGetBufferParameteri64v(int target, int pname, LongBuffer params) { VkGlBuffer.glGetBufferParameteri64v(target, pname, params); }
    public static void glGetBufferParameteri64v(int target, int pname, long[] params) { VkGlBuffer.glGetBufferParameteri64v(target, pname, params); }
    public static long glGetBufferParameteri64(int target, int pname) { return VkGlBuffer.glGetBufferParameteri64(target, pname); }
    public static void nglGetBufferPointerv(int target, int pname, long params) { VkGlBuffer.glGetBufferPointerv(target, pname, params); }
    public static void glGetBufferPointerv(int target, int pname, PointerBuffer params) { VkGlBuffer.glGetBufferPointerv(target, pname, params); }
    public static long glGetBufferPointer(int target, int pname) { return VkGlBuffer.glGetBufferPointer(target, pname); }

    // --- framebuffers / renderbuffers / MRT ---------------------------------------------------------------------
    public static int glGenFramebuffers() { return VkGlFramebuffer.genFramebufferId(); }
    public static void glGenFramebuffers(IntBuffer names) { GlFramebufferFunctions.gen(false, names); }
    public static void glGenFramebuffers(int[] names) { GlFramebufferFunctions.gen(false, names); }
    public static void nglGenFramebuffers(int count, long names) { VkGlFramebuffer.genFramebuffers(count, names); }
    public static void glDeleteFramebuffers(int name) { VkGlFramebuffer.deleteFramebuffer(name); }
    public static void glDeleteFramebuffers(IntBuffer names) { GlFramebufferFunctions.delete(false, names); }
    public static void glDeleteFramebuffers(int[] names) { GlFramebufferFunctions.delete(false, names); }
    public static void nglDeleteFramebuffers(int count, long names) { VkGlFramebuffer.deleteFramebuffers(count, names); }
    public static boolean glIsFramebuffer(int name) { return VkGlFramebuffer.isFramebuffer(name); }
    public static int glGenRenderbuffers() { return VkGlRenderbuffer.genId(); }
    public static void glGenRenderbuffers(IntBuffer names) { GlFramebufferFunctions.gen(true, names); }
    public static void glGenRenderbuffers(int[] names) { GlFramebufferFunctions.gen(true, names); }
    public static void nglGenRenderbuffers(int count, long names) { VkGlRenderbuffer.genRenderbuffers(count, names); }
    public static void glDeleteRenderbuffers(int name) { VkGlRenderbuffer.deleteRenderbuffer(name); }
    public static void glDeleteRenderbuffers(IntBuffer names) { GlFramebufferFunctions.delete(true, names); }
    public static void glDeleteRenderbuffers(int[] names) { GlFramebufferFunctions.delete(true, names); }
    public static void nglDeleteRenderbuffers(int count, long names) { VkGlRenderbuffer.deleteRenderbuffers(count, names); }
    public static boolean glIsRenderbuffer(int name) { return VkGlRenderbuffer.isRenderbuffer(name); }
    public static void glFramebufferTexture1D(int target, int attachment, int texTarget, int texture, int level) { VkGlFramebuffer.framebufferTexture1D(target, attachment, texTarget, texture, level); }
    public static void glFramebufferTexture2D(int target, int attachment, int texTarget, int texture, int level) { VkGlFramebuffer.framebufferTexture2D(target, attachment, texTarget, texture, level); }
    public static void glFramebufferTexture3D(int target, int attachment, int texTarget, int texture, int level, int zOffset) { VkGlFramebuffer.framebufferTexture3D(target, attachment, texTarget, texture, level, zOffset); }
    public static void glFramebufferTextureLayer(int target, int attachment, int texture, int level, int layer) { VkGlFramebuffer.framebufferTextureLayer(target, attachment, texture, level, layer); }
    public static void glFramebufferTexture(int target, int attachment, int texture, int level) { VkGlFramebuffer.framebufferTexture(target, attachment, texture, level); }
    public static void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) { VkGlFramebuffer.framebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer); }
    public static void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) { VkGlFramebuffer.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter); }
    public static void glBindRenderbuffer(int target, int renderbuffer) { VkGlRenderbuffer.bindRenderbuffer(target, renderbuffer); }
    public static void glRenderbufferStorage(int target, int internalFormat, int width, int height) { VkGlRenderbuffer.renderbufferStorage(target, internalFormat, width, height); }
    public static void glRenderbufferStorageMultisample(int target, int samples, int internalFormat, int width, int height) { VkGlRenderbuffer.renderbufferStorageMultisample(target, samples, internalFormat, width, height); }
    public static void glClearBufferiv(int buffer, int drawbuffer, IntBuffer values) { VkGlFramebuffer.clearBufferiv(buffer, drawbuffer, values); }
    public static void glClearBufferiv(int buffer, int drawbuffer, int[] values) { VkGlFramebuffer.clearBufferiv(buffer, drawbuffer, values); }
    public static void nglClearBufferiv(int buffer, int drawbuffer, long values) { VkGlFramebuffer.clearBufferiv(buffer, drawbuffer, values); }
    public static void glClearBufferuiv(int buffer, int drawbuffer, IntBuffer values) { VkGlFramebuffer.clearBufferuiv(buffer, drawbuffer, values); }
    public static void glClearBufferuiv(int buffer, int drawbuffer, int[] values) { VkGlFramebuffer.clearBufferuiv(buffer, drawbuffer, values); }
    public static void nglClearBufferuiv(int buffer, int drawbuffer, long values) { VkGlFramebuffer.clearBufferuiv(buffer, drawbuffer, values); }
    public static void glClearBufferfv(int buffer, int drawbuffer, FloatBuffer values) { VkGlFramebuffer.clearBufferfv(buffer, drawbuffer, values); }
    public static void glClearBufferfv(int buffer, int drawbuffer, float[] values) { VkGlFramebuffer.clearBufferfv(buffer, drawbuffer, values); }
    public static void nglClearBufferfv(int buffer, int drawbuffer, long values) { VkGlFramebuffer.clearBufferfv(buffer, drawbuffer, values); }
    public static void glClearBufferfi(int buffer, int drawbuffer, float depth, int stencil) { VkGlFramebuffer.clearBufferfi(buffer, drawbuffer, depth, stencil); }
    public static void glDrawBuffers(IntBuffer buffers) { VkGlFramebuffer.drawBuffers(buffers); }
    public static void glDrawBuffers(int[] buffers) { VkGlFramebuffer.drawBuffers(buffers); }
    public static void glDrawBuffers(int buffer) { VkGlFramebuffer.drawBuffers(new int[]{buffer}); }
    public static void nglDrawBuffers(int count, long buffers) { VkGlFramebuffer.drawBuffers(count, buffers); }
    public static void glDrawBuffer(int buffer) { VkGlFramebuffer.drawBuffer(buffer); }
    public static void glReadBuffer(int buffer) { VkGlFramebuffer.readBuffer(buffer); }
    public static void glColorMaski(int index, boolean red, boolean green, boolean blue, boolean alpha) { VRenderSystem.colorMaskIndexed(index, red, green, blue, alpha); }
    public static void glEnablei(int cap, int index) { VRenderSystem.enableCapabilityIndexed(cap, index); }
    public static void glDisablei(int cap, int index) { VRenderSystem.disableCapabilityIndexed(cap, index); }
    public static boolean glIsEnabledi(int cap, int index) { return VRenderSystem.getCompatState().isEnabledIndexed(cap, index); }
    public static int glGetFramebufferAttachmentParameteri(int target, int attachment, int pname) { return VkGlFramebuffer.getFramebufferAttachmentParameteri(target, attachment, pname); }
    public static void glGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, IntBuffer values) { VkGlFramebuffer.getFramebufferAttachmentParameteriv(target, attachment, pname, values); }
    public static void glGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, int[] values) { VkGlFramebuffer.getFramebufferAttachmentParameteriv(target, attachment, pname, values); }
    public static void nglGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, long values) { VkGlFramebuffer.getFramebufferAttachmentParameteriv(target, attachment, pname, values); }
    public static int glGetRenderbufferParameteri(int target, int pname) { return VkGlRenderbuffer.getRenderbufferParameteri(target, pname); }
    public static void glGetRenderbufferParameteriv(int target, int pname, IntBuffer values) { VkGlRenderbuffer.getRenderbufferParameteriv(target, pname, values); }
    public static void glGetRenderbufferParameteriv(int target, int pname, int[] values) { VkGlRenderbuffer.getRenderbufferParameteriv(target, pname, values); }
    public static void nglGetRenderbufferParameteriv(int target, int pname, long values) { VkGlRenderbuffer.getRenderbufferParameteriv(target, pname, values); }
    public static void glBindFragDataLocation(int program, int color, ByteBuffer name) { GlFramebufferFunctions.bindFragDataLocation(program, color, name); }
    public static int glGetFragDataLocation(int program, ByteBuffer name) { return GlFramebufferFunctions.getFragDataLocation(program, name); }
    public static void glBindFragDataLocation(int program, int color, CharSequence name) { GlFramebufferFunctions.bindFragDataLocation(program, color, name); }
    public static int glGetFragDataLocation(int program, CharSequence name) { return GlFramebufferFunctions.getFragDataLocation(program, name); }
    public static void nglBindFragDataLocation(int program, int color, long name) { GlFramebufferFunctions.bindFragDataLocation(program, color, name); }
    public static int nglGetFragDataLocation(int program, long name) { return GlFramebufferFunctions.getFragDataLocation(program, name); }
    // GL 3.3 dual-source blending (ARB_blend_func_extended core).
    public static void glBindFragDataLocationIndexed(int program, int colorNumber, int index, ByteBuffer name) { GlFramebufferFunctions.bindFragDataLocationIndexed(program, colorNumber, index, name); }
    public static void glBindFragDataLocationIndexed(int program, int colorNumber, int index, CharSequence name) { GlFramebufferFunctions.bindFragDataLocationIndexed(program, colorNumber, index, name); }
    public static void nglBindFragDataLocationIndexed(int program, int colorNumber, int index, long name) { GlFramebufferFunctions.bindFragDataLocationIndexed(program, colorNumber, index, name); }
    public static int glGetFragDataIndex(int program, ByteBuffer name) { return GlFramebufferFunctions.getFragDataIndex(program, name); }
    public static int glGetFragDataIndex(int program, CharSequence name) { return GlFramebufferFunctions.getFragDataIndex(program, name); }
    public static int nglGetFragDataIndex(int program, long name) { return GlFramebufferFunctions.getFragDataIndex(program, name); }

    // --- current generic vertex attributes (GL20/30/33) -------------------------------------------------------
    public static void glVertexAttrib1f(int p0, float p1) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1); }
    public static void glVertexAttrib1s(int p0, short p1) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1); }
    public static void glVertexAttrib1d(int p0, double p1) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1); }
    public static void glVertexAttrib2f(int p0, float p1, float p2) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2); }
    public static void glVertexAttrib2s(int p0, short p1, short p2) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2); }
    public static void glVertexAttrib2d(int p0, double p1, double p2) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2); }
    public static void glVertexAttrib3f(int p0, float p1, float p2, float p3) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2, p3); }
    public static void glVertexAttrib3s(int p0, short p1, short p2, short p3) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2, p3); }
    public static void glVertexAttrib3d(int p0, double p1, double p2, double p3) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2, p3); }
    public static void glVertexAttrib4f(int p0, float p1, float p2, float p3, float p4) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2, p3, p4); }
    public static void glVertexAttrib4s(int p0, short p1, short p2, short p3, short p4) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2, p3, p4); }
    public static void glVertexAttrib4d(int p0, double p1, double p2, double p3, double p4) { VRenderSystem.getCompatState().vertexAttributes().set(p0, p1, p2, p3, p4); }
    public static void glVertexAttrib4Nub(int p0, byte p1, byte p2, byte p3, byte p4) { GlVertexAttributeFunctions.normalizedBytes(p0, p1, p2, p3, p4); }
    public static void nglVertexAttrib1fv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1406, false, false, p1); }
    public static void glVertexAttrib1fv(int p0, FloatBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1406, false, false, p1); }
    public static void nglVertexAttrib1sv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1402, false, false, p1); }
    public static void glVertexAttrib1sv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1402, false, false, p1); }
    public static void nglVertexAttrib1dv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x140a, false, false, p1); }
    public static void glVertexAttrib1dv(int p0, DoubleBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x140a, false, false, p1); }
    public static void nglVertexAttrib2fv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1406, false, false, p1); }
    public static void glVertexAttrib2fv(int p0, FloatBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1406, false, false, p1); }
    public static void nglVertexAttrib2sv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1402, false, false, p1); }
    public static void glVertexAttrib2sv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1402, false, false, p1); }
    public static void nglVertexAttrib2dv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x140a, false, false, p1); }
    public static void glVertexAttrib2dv(int p0, DoubleBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x140a, false, false, p1); }
    public static void nglVertexAttrib3fv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1406, false, false, p1); }
    public static void glVertexAttrib3fv(int p0, FloatBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1406, false, false, p1); }
    public static void nglVertexAttrib3sv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1402, false, false, p1); }
    public static void glVertexAttrib3sv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1402, false, false, p1); }
    public static void nglVertexAttrib3dv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x140a, false, false, p1); }
    public static void glVertexAttrib3dv(int p0, DoubleBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x140a, false, false, p1); }
    public static void nglVertexAttrib4fv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1406, false, false, p1); }
    public static void glVertexAttrib4fv(int p0, FloatBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1406, false, false, p1); }
    public static void nglVertexAttrib4sv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, false, false, p1); }
    public static void glVertexAttrib4sv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, false, false, p1); }
    public static void nglVertexAttrib4dv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x140a, false, false, p1); }
    public static void glVertexAttrib4dv(int p0, DoubleBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x140a, false, false, p1); }
    public static void nglVertexAttrib4iv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, false, false, p1); }
    public static void glVertexAttrib4iv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, false, false, p1); }
    public static void nglVertexAttrib4bv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1400, false, false, p1); }
    public static void glVertexAttrib4bv(int p0, ByteBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1400, false, false, p1); }
    public static void nglVertexAttrib4ubv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1401, false, false, p1); }
    public static void glVertexAttrib4ubv(int p0, ByteBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1401, false, false, p1); }
    public static void nglVertexAttrib4usv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, false, false, p1); }
    public static void glVertexAttrib4usv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, false, false, p1); }
    public static void nglVertexAttrib4uiv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, false, false, p1); }
    public static void glVertexAttrib4uiv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, false, false, p1); }
    public static void nglVertexAttrib4Nbv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1400, true, false, p1); }
    public static void glVertexAttrib4Nbv(int p0, ByteBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1400, true, false, p1); }
    public static void nglVertexAttrib4Nsv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, true, false, p1); }
    public static void glVertexAttrib4Nsv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, true, false, p1); }
    public static void nglVertexAttrib4Niv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, true, false, p1); }
    public static void glVertexAttrib4Niv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, true, false, p1); }
    public static void nglVertexAttrib4Nubv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1401, true, false, p1); }
    public static void glVertexAttrib4Nubv(int p0, ByteBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1401, true, false, p1); }
    public static void nglVertexAttrib4Nusv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, true, false, p1); }
    public static void glVertexAttrib4Nusv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, true, false, p1); }
    public static void nglVertexAttrib4Nuiv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, true, false, p1); }
    public static void glVertexAttrib4Nuiv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, true, false, p1); }
    public static void nglGetVertexAttribiv(int p0, int p1, long p2) { VkGlVertexArray.query(p0, p1, 2, p2); }
    public static void glGetVertexAttribiv(int p0, int p1, IntBuffer p2) { VkGlVertexArray.query(p0, p1, 2, p2); }
    public static int glGetVertexAttribi(int p0, int p1) { return GlVertexAttributeFunctions.integer(p0, p1, 2); }
    public static void nglGetVertexAttribfv(int p0, int p1, long p2) { VkGlVertexArray.query(p0, p1, 0, p2); }
    public static void glGetVertexAttribfv(int p0, int p1, FloatBuffer p2) { VkGlVertexArray.query(p0, p1, 0, p2); }
    public static void nglGetVertexAttribdv(int p0, int p1, long p2) { VkGlVertexArray.query(p0, p1, 1, p2); }
    public static void glGetVertexAttribdv(int p0, int p1, DoubleBuffer p2) { VkGlVertexArray.query(p0, p1, 1, p2); }
    public static void nglGetVertexAttribPointerv(int p0, int p1, long p2) { VkGlVertexArray.queryPointer(p0, p1, p2); }
    public static void glGetVertexAttribPointerv(int p0, int p1, PointerBuffer p2) { VkGlVertexArray.queryPointer(p0, p1, p2); }
    public static long glGetVertexAttribPointer(int p0, int p1) { return VkGlVertexArray.pointer(p0, p1); }
    public static void glVertexAttrib1fv(int p0, float[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1406, false, false, p1); }
    public static void glVertexAttrib1sv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1402, false, false, p1); }
    public static void glVertexAttrib1dv(int p0, double[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x140a, false, false, p1); }
    public static void glVertexAttrib2fv(int p0, float[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1406, false, false, p1); }
    public static void glVertexAttrib2sv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1402, false, false, p1); }
    public static void glVertexAttrib2dv(int p0, double[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x140a, false, false, p1); }
    public static void glVertexAttrib3fv(int p0, float[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1406, false, false, p1); }
    public static void glVertexAttrib3sv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1402, false, false, p1); }
    public static void glVertexAttrib3dv(int p0, double[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x140a, false, false, p1); }
    public static void glVertexAttrib4fv(int p0, float[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1406, false, false, p1); }
    public static void glVertexAttrib4sv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, false, false, p1); }
    public static void glVertexAttrib4dv(int p0, double[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x140a, false, false, p1); }
    public static void glVertexAttrib4iv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, false, false, p1); }
    public static void glVertexAttrib4usv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, false, false, p1); }
    public static void glVertexAttrib4uiv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, false, false, p1); }
    public static void glVertexAttrib4Nsv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, true, false, p1); }
    public static void glVertexAttrib4Niv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, true, false, p1); }
    public static void glVertexAttrib4Nusv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, true, false, p1); }
    public static void glVertexAttrib4Nuiv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, true, false, p1); }
    public static void glGetVertexAttribiv(int p0, int p1, int[] p2) { VkGlVertexArray.query(p0, p1, 2, p2); }
    public static void glGetVertexAttribfv(int p0, int p1, float[] p2) { VkGlVertexArray.query(p0, p1, 0, p2); }
    public static void glGetVertexAttribdv(int p0, int p1, double[] p2) { VkGlVertexArray.query(p0, p1, 1, p2); }
    public static void glVertexAttribI1i(int p0, int p1) { VRenderSystem.getCompatState().vertexAttributes().setInteger(p0, false, p1); }
    public static void glVertexAttribI2i(int p0, int p1, int p2) { VRenderSystem.getCompatState().vertexAttributes().setInteger(p0, false, p1, p2); }
    public static void glVertexAttribI3i(int p0, int p1, int p2, int p3) { VRenderSystem.getCompatState().vertexAttributes().setInteger(p0, false, p1, p2, p3); }
    public static void glVertexAttribI4i(int p0, int p1, int p2, int p3, int p4) { VRenderSystem.getCompatState().vertexAttributes().setInteger(p0, false, p1, p2, p3, p4); }
    public static void glVertexAttribI1ui(int p0, int p1) { VRenderSystem.getCompatState().vertexAttributes().setInteger(p0, true, p1); }
    public static void glVertexAttribI2ui(int p0, int p1, int p2) { VRenderSystem.getCompatState().vertexAttributes().setInteger(p0, true, p1, p2); }
    public static void glVertexAttribI3ui(int p0, int p1, int p2, int p3) { VRenderSystem.getCompatState().vertexAttributes().setInteger(p0, true, p1, p2, p3); }
    public static void glVertexAttribI4ui(int p0, int p1, int p2, int p3, int p4) { VRenderSystem.getCompatState().vertexAttributes().setInteger(p0, true, p1, p2, p3, p4); }
    public static void nglVertexAttribI1iv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1404, false, true, p1); }
    public static void glVertexAttribI1iv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1404, false, true, p1); }
    public static void nglVertexAttribI2iv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1404, false, true, p1); }
    public static void glVertexAttribI2iv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1404, false, true, p1); }
    public static void nglVertexAttribI3iv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1404, false, true, p1); }
    public static void glVertexAttribI3iv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1404, false, true, p1); }
    public static void nglVertexAttribI4iv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, false, true, p1); }
    public static void glVertexAttribI4iv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, false, true, p1); }
    public static void nglVertexAttribI1uiv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1405, false, true, p1); }
    public static void glVertexAttribI1uiv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1405, false, true, p1); }
    public static void nglVertexAttribI2uiv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1405, false, true, p1); }
    public static void glVertexAttribI2uiv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1405, false, true, p1); }
    public static void nglVertexAttribI3uiv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1405, false, true, p1); }
    public static void glVertexAttribI3uiv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1405, false, true, p1); }
    public static void nglVertexAttribI4uiv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, false, true, p1); }
    public static void glVertexAttribI4uiv(int p0, IntBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, false, true, p1); }
    public static void nglVertexAttribI4bv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1400, false, true, p1); }
    public static void glVertexAttribI4bv(int p0, ByteBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1400, false, true, p1); }
    public static void nglVertexAttribI4sv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, false, true, p1); }
    public static void glVertexAttribI4sv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, false, true, p1); }
    public static void nglVertexAttribI4ubv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1401, false, true, p1); }
    public static void glVertexAttribI4ubv(int p0, ByteBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1401, false, true, p1); }
    public static void nglVertexAttribI4usv(int p0, long p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, false, true, p1); }
    public static void glVertexAttribI4usv(int p0, ShortBuffer p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, false, true, p1); }
    public static void nglGetVertexAttribIiv(int p0, int p1, long p2) { VkGlVertexArray.query(p0, p1, 3, p2); }
    public static void glGetVertexAttribIiv(int p0, int p1, IntBuffer p2) { VkGlVertexArray.query(p0, p1, 3, p2); }
    public static int glGetVertexAttribIi(int p0, int p1) { return GlVertexAttributeFunctions.integer(p0, p1, 3); }
    public static void nglGetVertexAttribIuiv(int p0, int p1, long p2) { VkGlVertexArray.query(p0, p1, 4, p2); }
    public static void glGetVertexAttribIuiv(int p0, int p1, IntBuffer p2) { VkGlVertexArray.query(p0, p1, 4, p2); }
    public static int glGetVertexAttribIui(int p0, int p1) { return GlVertexAttributeFunctions.integer(p0, p1, 4); }
    public static void glVertexAttribI1iv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1404, false, true, p1); }
    public static void glVertexAttribI2iv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1404, false, true, p1); }
    public static void glVertexAttribI3iv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1404, false, true, p1); }
    public static void glVertexAttribI4iv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1404, false, true, p1); }
    public static void glVertexAttribI1uiv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 1, 0x1405, false, true, p1); }
    public static void glVertexAttribI2uiv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 2, 0x1405, false, true, p1); }
    public static void glVertexAttribI3uiv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 3, 0x1405, false, true, p1); }
    public static void glVertexAttribI4uiv(int p0, int[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1405, false, true, p1); }
    public static void glVertexAttribI4sv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1402, false, true, p1); }
    public static void glVertexAttribI4usv(int p0, short[] p1) { VRenderSystem.getCompatState().vertexAttributes().setVector(p0, 4, 0x1403, false, true, p1); }
    public static void glGetVertexAttribIiv(int p0, int p1, int[] p2) { VkGlVertexArray.query(p0, p1, 3, p2); }
    public static void glGetVertexAttribIuiv(int p0, int p1, int[] p2) { VkGlVertexArray.query(p0, p1, 4, p2); }
    public static void glVertexAttribP1ui(int p0, int p1, boolean p2, int p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 1, p1, p2, p3); }
    public static void glVertexAttribP2ui(int p0, int p1, boolean p2, int p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 2, p1, p2, p3); }
    public static void glVertexAttribP3ui(int p0, int p1, boolean p2, int p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 3, p1, p2, p3); }
    public static void glVertexAttribP4ui(int p0, int p1, boolean p2, int p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 4, p1, p2, p3); }
    public static void nglVertexAttribP1uiv(int p0, int p1, boolean p2, long p3) { VRenderSystem.getCompatState().vertexAttributes().setPackedPointer(p0, 1, p1, p2, p3); }
    public static void glVertexAttribP1uiv(int p0, int p1, boolean p2, IntBuffer p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 1, p1, p2, p3); }
    public static void nglVertexAttribP2uiv(int p0, int p1, boolean p2, long p3) { VRenderSystem.getCompatState().vertexAttributes().setPackedPointer(p0, 2, p1, p2, p3); }
    public static void glVertexAttribP2uiv(int p0, int p1, boolean p2, IntBuffer p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 2, p1, p2, p3); }
    public static void nglVertexAttribP3uiv(int p0, int p1, boolean p2, long p3) { VRenderSystem.getCompatState().vertexAttributes().setPackedPointer(p0, 3, p1, p2, p3); }
    public static void glVertexAttribP3uiv(int p0, int p1, boolean p2, IntBuffer p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 3, p1, p2, p3); }
    public static void nglVertexAttribP4uiv(int p0, int p1, boolean p2, long p3) { VRenderSystem.getCompatState().vertexAttributes().setPackedPointer(p0, 4, p1, p2, p3); }
    public static void glVertexAttribP4uiv(int p0, int p1, boolean p2, IntBuffer p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 4, p1, p2, p3); }
    public static void glVertexAttribP1uiv(int p0, int p1, boolean p2, int[] p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 1, p1, p2, p3); }
    public static void glVertexAttribP2uiv(int p0, int p1, boolean p2, int[] p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 2, p1, p2, p3); }
    public static void glVertexAttribP3uiv(int p0, int p1, boolean p2, int[] p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 3, p1, p2, p3); }
    public static void glVertexAttribP4uiv(int p0, int p1, boolean p2, int[] p3) { VRenderSystem.getCompatState().vertexAttributes().setPacked(p0, 4, p1, p2, p3); }

    // --- vertex specification and native draws -------------------------------------------------------------
    public static int glGenVertexArrays() { return VkGlVertexArray.gen(); }
    public static void glGenVertexArrays(IntBuffer arrays) { VkGlVertexArray.gen(arrays); }
    public static void nglGenVertexArrays(int count, long arrays) { VkGlVertexArray.gen(count, arrays); }
    public static void glBindVertexArray(int array) { VkGlVertexArray.bind(array); }
    public static boolean glIsVertexArray(int array) { return VkGlVertexArray.is(array); }
    public static void glDeleteVertexArrays(int array) { VkGlVertexArray.delete(array); }
    public static void glDeleteVertexArrays(IntBuffer arrays) { VkGlVertexArray.delete(arrays); }
    public static void nglDeleteVertexArrays(int count, long arrays) { VkGlVertexArray.delete(count, arrays); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) { VkGlVertexArray.pointer(index, size, type, normalized, false, stride, offset); }
    public static void nglVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) { VkGlVertexArray.pointer(index, size, type, normalized, false, stride, offset); }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, long offset) { VkGlVertexArray.pointer(index, size, type, false, true, stride, offset); }
    public static void nglVertexAttribIPointer(int index, int size, int type, int stride, long offset) { VkGlVertexArray.pointer(index, size, type, false, true, stride, offset); }
    public static void glEnableVertexAttribArray(int index) { VkGlVertexArray.enable(index, true); }
    public static void glDisableVertexAttribArray(int index) { VkGlVertexArray.enable(index, false); }
    public static void glVertexAttribDivisor(int index, int divisor) { VkGlVertexArray.divisor(index, divisor); }
    /** GL 4.3 / ARB_vertex_attrib_binding. glVertexAttribBinding is not offered, so attribute i always reads
     * binding i; under that identity mapping the spec defines VertexAttribDivisor(i,d) as exactly
     * VertexBindingDivisor(i,d), with the same INVALID_VALUE/INVALID_OPERATION (no VAO) errors. */
    public static void glVertexBindingDivisor(int bindingindex, int divisor) { VkGlVertexArray.divisor(bindingindex, divisor); }
    public static void glDrawArrays(int mode, int first, int count) { GlProgramRuntime.drawNative(mode, first, count, false, 0, 0, 1, 0); }
    public static void glDrawArraysInstanced(int mode, int first, int count, int instances) { GlProgramRuntime.drawNative(mode, first, count, false, 0, 0, instances, 0); }
    public static void glDrawElements(int mode, int count, int type, long indices) { GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, 1, 0); }
    public static void nglDrawElements(int mode, int count, int type, long indices) { GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, 1, 0); }
    public static void glDrawElementsInstanced(int mode, int count, int type, long indices, int instances) { GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, instances, 0); }
    public static void nglDrawElementsInstanced(int mode, int count, int type, long indices, int instances) { GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, instances, 0); }
    public static void glDrawElementsBaseVertex(int mode, int count, int type, long indices, int baseVertex) { GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, 1, baseVertex); }
    public static void nglDrawElementsBaseVertex(int mode, int count, int type, long indices, int baseVertex) { GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, 1, baseVertex); }
    public static void glDrawElementsInstancedBaseVertex(int mode, int count, int type, long indices, int instances, int baseVertex) { GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, instances, baseVertex); }
    public static void nglDrawElementsInstancedBaseVertex(int mode, int count, int type, long indices, int instances, int baseVertex) { GlProgramRuntime.drawNative(mode, 0, count, true, type, indices, instances, baseVertex); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, ByteBuffer data) { GlVertexDraw.rejectClientArray(); }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, ByteBuffer data) { GlVertexDraw.rejectClientArray(); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, ShortBuffer data) { GlVertexDraw.rejectClientArray(); }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, ShortBuffer data) { GlVertexDraw.rejectClientArray(); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, IntBuffer data) { GlVertexDraw.rejectClientArray(); }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, IntBuffer data) { GlVertexDraw.rejectClientArray(); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, FloatBuffer data) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElements(int mode, int type, ByteBuffer indices) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElements(int mode, ByteBuffer indices) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElements(int mode, ShortBuffer indices) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElements(int mode, IntBuffer indices) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsInstanced(int mode, int type, ByteBuffer indices, int instances) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsInstanced(int mode, ByteBuffer indices, int instances) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsInstanced(int mode, ShortBuffer indices, int instances) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsInstanced(int mode, IntBuffer indices, int instances) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsBaseVertex(int mode, int type, ByteBuffer indices, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsBaseVertex(int mode, ByteBuffer indices, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsBaseVertex(int mode, ShortBuffer indices, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsBaseVertex(int mode, IntBuffer indices, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsInstancedBaseVertex(int mode, int type, ByteBuffer indices, int instances, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsInstancedBaseVertex(int mode, ByteBuffer indices, int instances, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsInstancedBaseVertex(int mode, ShortBuffer indices, int instances, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawElementsInstancedBaseVertex(int mode, IntBuffer indices, int instances, int baseVertex) { GlVertexDraw.rejectClientArray(); }

    // GL 1.2 / 3.2 range draws: glDrawElements plus an index-range promise (GlMultiDraw validates end >= start).
    public static void glDrawRangeElements(int mode, int start, int end, int count, int type, long indices) { GlMultiDraw.drawRangeElements(mode, start, end, count, type, indices, 0); }
    public static void nglDrawRangeElements(int mode, int start, int end, int count, int type, long indices) { GlMultiDraw.drawRangeElements(mode, start, end, count, type, indices, 0); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, int count, int type, long indices, int baseVertex) { GlMultiDraw.drawRangeElements(mode, start, end, count, type, indices, baseVertex); }
    public static void nglDrawRangeElementsBaseVertex(int mode, int start, int end, int count, int type, long indices, int baseVertex) { GlMultiDraw.drawRangeElements(mode, start, end, count, type, indices, baseVertex); }
    public static void glDrawRangeElements(int mode, int start, int end, int type, ByteBuffer indices) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawRangeElements(int mode, int start, int end, ByteBuffer indices) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawRangeElements(int mode, int start, int end, ShortBuffer indices) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawRangeElements(int mode, int start, int end, IntBuffer indices) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, int type, ByteBuffer indices, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, ByteBuffer indices, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, ShortBuffer indices, int baseVertex) { GlVertexDraw.rejectClientArray(); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, IntBuffer indices, int baseVertex) { GlVertexDraw.rejectClientArray(); }

    // GL 1.4 / 3.2 multi-draws: a validated sequence of single draws.
    public static void glMultiDrawArrays(int mode, IntBuffer first, IntBuffer count) { GlMultiDraw.arrays(mode, first, count); }
    public static void glMultiDrawArrays(int mode, int[] first, int[] count) { GlMultiDraw.arrays(mode, first, count); }
    public static void nglMultiDrawArrays(int mode, long first, long count, int drawcount) { GlMultiDraw.arrays(mode, first, count, drawcount); }
    public static void glMultiDrawElements(int mode, IntBuffer count, int type, PointerBuffer indices) { GlMultiDraw.elements(mode, count, type, indices, null); }
    public static void glMultiDrawElements(int mode, int[] count, int type, PointerBuffer indices) { GlMultiDraw.elements(mode, count, type, indices, null); }
    public static void nglMultiDrawElements(int mode, long count, int type, long indices, int drawcount) { GlMultiDraw.elements(mode, count, type, indices, drawcount, 0L); }
    public static void glMultiDrawElementsBaseVertex(int mode, IntBuffer count, int type, PointerBuffer indices, IntBuffer basevertex) { GlMultiDraw.elements(mode, count, type, indices, basevertex); }
    public static void glMultiDrawElementsBaseVertex(int mode, int[] count, int type, PointerBuffer indices, int[] basevertex) { GlMultiDraw.elements(mode, count, type, indices, basevertex); }
    public static void nglMultiDrawElementsBaseVertex(int mode, long count, int type, long indices, int drawcount, long basevertex) {
        if (basevertex == 0L && drawcount > 0) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        GlMultiDraw.elements(mode, count, type, indices, drawcount, basevertex);
    }

    // GL 1.4 point parameters (state + queries; see GlPointParameters for the rendering limits).
    public static void glPointParameterf(int pname, float param) { GlPointParameters.parameterf(pname, param); }
    public static void glPointParameteri(int pname, int param) { GlPointParameters.parameteri(pname, param); }
    public static void glPointParameterfv(int pname, FloatBuffer params) { GlPointParameters.parameterfv(pname, params); }
    public static void glPointParameterfv(int pname, float[] params) { GlPointParameters.parameterfv(pname, params); }
    public static void nglPointParameterfv(int pname, long params) { GlPointParameters.parameterfv(pname, params); }
    public static void glPointParameteriv(int pname, IntBuffer params) { GlPointParameters.parameteriv(pname, params); }
    public static void glPointParameteriv(int pname, int[] params) { GlPointParameters.parameteriv(pname, params); }
    public static void nglPointParameteriv(int pname, long params) { GlPointParameters.parameteriv(pname, params); }

    // GL 3.2 sample positions of the current draw framebuffer.
    public static void glGetMultisamplefv(int pname, int index, FloatBuffer val) { GlPointParameters.samplePosition(pname, index, val); }
    public static void glGetMultisamplefv(int pname, int index, float[] val) { GlPointParameters.samplePositionArray(pname, index, val); }
    public static void nglGetMultisamplefv(int pname, int index, long val) { GlPointParameters.samplePosition(pname, index, val); }
    public static float glGetMultisamplef(int pname, int index) {
        float[] value = new float[2];
        return GlPointParameters.samplePosition(pname, index, value) ? value[0] : 0.0f;
    }

    // Remaining glReadPixels shapes (same colour/depth contracts as the ByteBuffer/FloatBuffer forms).
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, long pixels) { GlReadPixels.read(x, y, width, height, format, type, pixels); }
    public static void nglReadPixels(int x, int y, int width, int height, int format, int type, long pixels) { GlReadPixels.read(x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, IntBuffer pixels) { GlReadPixels.read(x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, ShortBuffer pixels) { GlReadPixels.read(x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, int[] pixels) { GlReadPixels.read(x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, short[] pixels) { GlReadPixels.read(x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, float[] pixels) { GlReadPixels.read(x, y, width, height, format, type, pixels); }

    // GL 1.5 / 3.3 query objects (GlQueryObjects: Vulkan occlusion, pipeline-statistics and timestamp pools).
    public static int glGenQueries() { return GlQueryObjects.gen(); }
    public static void glGenQueries(IntBuffer ids) { GlQueryObjects.gen(ids); }
    public static void glGenQueries(int[] ids) { GlQueryObjects.gen(ids); }
    public static void nglGenQueries(int n, long ids) { GlQueryObjects.gen(n, ids); }
    public static void glDeleteQueries(int id) { GlQueryObjects.delete(id); }
    public static void glDeleteQueries(IntBuffer ids) { GlQueryObjects.delete(ids); }
    public static void glDeleteQueries(int[] ids) { GlQueryObjects.delete(ids); }
    public static void nglDeleteQueries(int n, long ids) { GlQueryObjects.delete(n, ids); }
    public static boolean glIsQuery(int id) { return GlQueryObjects.isQuery(id); }
    public static void glBeginQuery(int target, int id) { GlQueryObjects.begin(target, id); }
    public static void glEndQuery(int target) { GlQueryObjects.end(target); }
    public static void glQueryCounter(int id, int target) { GlQueryObjects.counter(id, target); }
    public static int glGetQueryi(int target, int pname) { return GlQueryObjects.queryTargetInt(target, pname); }
    public static void glGetQueryiv(int target, int pname, IntBuffer params) { GlQueryObjects.queryTarget(target, pname, params); }
    public static void glGetQueryiv(int target, int pname, int[] params) { GlQueryObjects.queryTarget(target, pname, params); }
    public static void nglGetQueryiv(int target, int pname, long params) { GlQueryObjects.queryTarget(target, pname, params); }
    // No QUERY_BUFFER binding exists (GL 4.4), so the long forms always address client memory.
    public static int glGetQueryObjecti(int id, int pname) { return GlQueryObjects.asInt(GlQueryObjects.queryObject(id, pname), false); }
    public static void glGetQueryObjectiv(int id, int pname, IntBuffer params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) params.put(params.position(), GlQueryObjects.asInt(v, false)); }
    public static void glGetQueryObjectiv(int id, int pname, int[] params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) params[0] = GlQueryObjects.asInt(v, false); }
    public static void glGetQueryObjectiv(int id, int pname, long params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) MemoryUtil.memPutInt(params, GlQueryObjects.asInt(v, false)); }
    public static void nglGetQueryObjectiv(int id, int pname, long params) { glGetQueryObjectiv(id, pname, params); }
    public static int glGetQueryObjectui(int id, int pname) { return GlQueryObjects.asInt(GlQueryObjects.queryObject(id, pname), true); }
    public static void glGetQueryObjectuiv(int id, int pname, IntBuffer params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) params.put(params.position(), GlQueryObjects.asInt(v, true)); }
    public static void glGetQueryObjectuiv(int id, int pname, int[] params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) params[0] = GlQueryObjects.asInt(v, true); }
    public static void glGetQueryObjectuiv(int id, int pname, long params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) MemoryUtil.memPutInt(params, GlQueryObjects.asInt(v, true)); }
    public static void nglGetQueryObjectuiv(int id, int pname, long params) { glGetQueryObjectuiv(id, pname, params); }
    public static long glGetQueryObjecti64(int id, int pname) { Long v = GlQueryObjects.queryObject(id, pname); return v == null ? 0L : v; }
    public static void glGetQueryObjecti64v(int id, int pname, LongBuffer params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) params.put(params.position(), v); }
    public static void glGetQueryObjecti64v(int id, int pname, long[] params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) params[0] = v; }
    public static void glGetQueryObjecti64v(int id, int pname, long params) { Long v = GlQueryObjects.queryObject(id, pname); if (v != null) MemoryUtil.memPutLong(params, v); }
    public static void nglGetQueryObjecti64v(int id, int pname, long params) { glGetQueryObjecti64v(id, pname, params); }
    public static long glGetQueryObjectui64(int id, int pname) { return glGetQueryObjecti64(id, pname); }
    public static void glGetQueryObjectui64v(int id, int pname, LongBuffer params) { glGetQueryObjecti64v(id, pname, params); }
    public static void glGetQueryObjectui64v(int id, int pname, long[] params) { glGetQueryObjecti64v(id, pname, params); }
    public static void glGetQueryObjectui64v(int id, int pname, long params) { glGetQueryObjecti64v(id, pname, params); }
    public static void nglGetQueryObjectui64v(int id, int pname, long params) { glGetQueryObjecti64v(id, pname, params); }

    public static long nglGetString(int name) {
        long address = GlCompatStrings.address(name);
        if (address == 0L) error(GlCompatErrors.GL_INVALID_ENUM);
        return address;
    }

    public static void glGenVertexArrays(int[] arrays) {
        if (arrays == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = 0; i < arrays.length; i++) arrays[i] = VkGlVertexArray.gen();
    }
    public static void glDeleteVertexArrays(int[] arrays) {
        if (arrays == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int array : arrays) VkGlVertexArray.delete(array);
    }

    public static long glFenceSync(int condition, int flags) { return GlSyncObjects.glFenceSync(condition, flags); }
    public static int glClientWaitSync(long sync, int flags, long timeout) { return GlSyncObjects.glClientWaitSync(sync, flags, timeout); }
    public static int nglClientWaitSync(long sync, int flags, long timeout) { return GlSyncObjects.glClientWaitSync(sync, flags, timeout); }
    public static void glWaitSync(long sync, int flags, long timeout) { GlSyncObjects.glWaitSync(sync, flags, timeout); }
    public static void nglWaitSync(long sync, int flags, long timeout) { GlSyncObjects.glWaitSync(sync, flags, timeout); }
    public static void nglDeleteSync(long sync) { GlSyncObjects.glDeleteSync(sync); }
    public static boolean nglIsSync(long sync) { return GlSyncObjects.glIsSync(sync); }
    public static void glDeleteSync(long sync) { GlSyncObjects.glDeleteSync(sync); }
    public static boolean glIsSync(long sync) { return GlSyncObjects.glIsSync(sync); }
    public static void glGetSynciv(long sync, int pname, IntBuffer length, IntBuffer values) { GlSyncObjects.glGetSynciv(sync, pname, length, values); }
    public static void glGetSynciv(long sync, int pname, int[] length, int[] values) { GlSyncObjects.glGetSynciv(sync, pname, length, values); }
    public static void nglGetSynciv(long sync, int pname, int bufSize, long length, long values) { GlSyncObjects.nglGetSynciv(sync, pname, bufSize, length, values); }
    public static int glGetSynci(long sync, int pname, IntBuffer length) { return GlSyncObjects.glGetSynci(sync, pname, length); }

    // --- synchronisation, identification, programs, stencil, samplers ----------------------------------------------
    /** Recorded work is submitted at frame end at the latest, which is all glFlush promises. */
    public static void glFlush() { }

    /** Really submits and waits for every recorded command (frame recording resumes with restored state). */
    public static void glFinish() { GlFrameSync.finish(); }

    public static String glGetString(int name) {
        String value = GlCompatStrings.get(name);
        if (value == null) error(GlCompatErrors.GL_INVALID_ENUM);
        return value;
    }

    /** LWJGL's single-argument forms query GL_INFO_LOG_LENGTH first, exactly as LWJGL itself does. */


    public static void glStencilFuncSeparate(int face, int function, int reference, int mask) { VRenderSystem.stencilFuncSeparate(face, function, reference, mask); }
    public static void glStencilMaskSeparate(int face, int mask) { VRenderSystem.stencilMaskSeparate(face, mask); }
    public static void glStencilOpSeparate(int face, int fail, int depthFail, int pass) { VRenderSystem.stencilOpSeparate(face, fail, depthFail, pass); }

    private static net.vulkanmod.gl.GlSamplerObjects samplers() { return VRenderSystem.getCompatState().samplers(); }
    public static int glGenSamplers() { return samplers().gen(); }
    public static void glGenSamplers(IntBuffer names) { samplers().gen(names); }
    public static void glGenSamplers(int[] names) { samplers().gen(names); }
    public static void nglGenSamplers(int count, long names) { GlSamplerFunctions.gen(samplers(), count, names); }
    public static void glDeleteSamplers(int sampler) { samplers().delete(sampler); }
    public static void glDeleteSamplers(IntBuffer names) { samplers().delete(names); }
    public static void glDeleteSamplers(int[] names) { samplers().delete(names); }
    public static void nglDeleteSamplers(int count, long names) { GlSamplerFunctions.delete(samplers(), count, names); }
    public static boolean glIsSampler(int sampler) { return samplers().isSampler(sampler); }
    public static void glBindSampler(int unit, int sampler) { samplers().bind(unit, sampler); }
    public static void glSamplerParameteri(int sampler, int pname, int param) { samplers().parameteri(sampler, pname, param); }
    public static void glSamplerParameterf(int sampler, int pname, float param) { samplers().parameterf(sampler, pname, param); }
    public static void glSamplerParameteriv(int sampler, int pname, IntBuffer params) { samplers().parameteriv(sampler, pname, params); }
    public static void glSamplerParameteriv(int sampler, int pname, int[] params) { samplers().parameteriv(sampler, pname, params); }
    public static void nglSamplerParameteriv(int sampler, int pname, long params) { GlSamplerFunctions.setInts(samplers(), sampler, pname, params, 0); }
    public static void glSamplerParameterfv(int sampler, int pname, FloatBuffer params) { samplers().parameterfv(sampler, pname, params); }
    public static void glSamplerParameterfv(int sampler, int pname, float[] params) { samplers().parameterfv(sampler, pname, params); }
    public static void nglSamplerParameterfv(int sampler, int pname, long params) { GlSamplerFunctions.setFloats(samplers(), sampler, pname, params); }
    public static void glSamplerParameterIiv(int sampler, int pname, IntBuffer params) { samplers().parameterIiv(sampler, pname, params); }
    public static void glSamplerParameterIiv(int sampler, int pname, int[] params) { samplers().parameterIiv(sampler, pname, params); }
    public static void nglSamplerParameterIiv(int sampler, int pname, long params) { GlSamplerFunctions.setInts(samplers(), sampler, pname, params, 1); }
    public static void glSamplerParameterIuiv(int sampler, int pname, IntBuffer params) { samplers().parameterIuiv(sampler, pname, params); }
    public static void glSamplerParameterIuiv(int sampler, int pname, int[] params) { samplers().parameterIuiv(sampler, pname, params); }
    public static void nglSamplerParameterIuiv(int sampler, int pname, long params) { GlSamplerFunctions.setInts(samplers(), sampler, pname, params, 2); }
    public static void glGetSamplerParameteriv(int sampler, int pname, IntBuffer params) { samplers().getParameteriv(sampler, pname, params); }
    public static void glGetSamplerParameteriv(int sampler, int pname, int[] params) { samplers().getParameteriv(sampler, pname, params); }
    public static void nglGetSamplerParameteriv(int sampler, int pname, long params) { GlSamplerFunctions.getInts(samplers(), sampler, pname, params, 0); }
    public static int glGetSamplerParameteri(int sampler, int pname) { return GlSamplerFunctions.getInteger(samplers(), sampler, pname, 0); }
    public static void glGetSamplerParameterfv(int sampler, int pname, FloatBuffer params) { samplers().getParameterfv(sampler, pname, params); }
    public static void glGetSamplerParameterfv(int sampler, int pname, float[] params) { samplers().getParameterfv(sampler, pname, params); }
    public static void nglGetSamplerParameterfv(int sampler, int pname, long params) { GlSamplerFunctions.getFloats(samplers(), sampler, pname, params); }
    public static float glGetSamplerParameterf(int sampler, int pname) { return GlSamplerFunctions.getFloat(samplers(), sampler, pname); }
    public static void glGetSamplerParameterIiv(int sampler, int pname, IntBuffer params) { samplers().getParameterIiv(sampler, pname, params); }
    public static void glGetSamplerParameterIiv(int sampler, int pname, int[] params) { samplers().getParameterIiv(sampler, pname, params); }
    public static void nglGetSamplerParameterIiv(int sampler, int pname, long params) { GlSamplerFunctions.getInts(samplers(), sampler, pname, params, 1); }
    public static int glGetSamplerParameterIi(int sampler, int pname) { return GlSamplerFunctions.getInteger(samplers(), sampler, pname, 1); }
    public static void glGetSamplerParameterIuiv(int sampler, int pname, IntBuffer params) { samplers().getParameterIuiv(sampler, pname, params); }
    public static void glGetSamplerParameterIuiv(int sampler, int pname, int[] params) { samplers().getParameterIuiv(sampler, pname, params); }
    public static void nglGetSamplerParameterIuiv(int sampler, int pname, long params) { GlSamplerFunctions.getInts(samplers(), sampler, pname, params, 2); }
    public static int glGetSamplerParameterIui(int sampler, int pname) { return GlSamplerFunctions.getInteger(samplers(), sampler, pname, 2); }

    // --- commands removed from the core profile -----------------------------------------------------------------
    // Minecraft 1.17+ runs a 3.2 core, forward-compatible context, where the fixed-function matrix stack does not
    // exist: such calls generate GL_INVALID_OPERATION and change nothing (GL 3.0 spec, appendix E). The layer behaves
    // like that context instead of inventing a matrix stack that nothing in a core pipeline would consume.
    static boolean allowedDuringPrimitive(String name) { return GlLegacy.context.allow(name); }

    public static void glBeginConditionalRender(int id, int mode) {
        GlQueryObjects.beginConditional(id, mode);
    }

    public static void glEndConditionalRender() {
        GlQueryObjects.endConditional();
    }

    public static void glBeginTransformFeedback(int mode) {
        GlTransformFeedback.begin(mode);
    }

    public static void glEndTransformFeedback() {
        GlTransformFeedback.end();
    }

    public static void nglTransformFeedbackVaryings(int program, int count, long names, int mode) {
        GlTransformFeedback.varyings(program, count, names, mode);
    }

    public static void glTransformFeedbackVaryings(int program, org.lwjgl.PointerBuffer names, int mode) {
        GlTransformFeedback.varyings(program, names, mode);
    }

    public static void glTransformFeedbackVaryings(int program, CharSequence[] names, int mode) {
        GlTransformFeedback.varyings(program, names, mode);
    }

    public static void glTransformFeedbackVaryings(int program, CharSequence names, int mode) {
        GlTransformFeedback.varyings(program, new CharSequence[]{names}, mode);
    }

    public static void nglGetTransformFeedbackVarying(int program, int index, int capacity, long length, long size, long type, long name) {
        GlTransformFeedback.get(program, index, capacity, length, size, type, name);
    }

    public static void glGetTransformFeedbackVarying(int program, int index, java.nio.IntBuffer length, java.nio.IntBuffer size, java.nio.IntBuffer type, java.nio.ByteBuffer name) {
        GlTransformFeedback.get(program, index, name.remaining(), length, size, type, name);
    }

    public static void glGetTransformFeedbackVarying(int program, int index, int[] length, int[] size, int[] type, java.nio.ByteBuffer name) {
        GlTransformFeedback.get(program, index, name.remaining(), length == null ? null : IntBuffer.wrap(length), IntBuffer.wrap(size), IntBuffer.wrap(type), name);
    }

    public static String glGetTransformFeedbackVarying(int program, int index, int capacity, java.nio.IntBuffer size, java.nio.IntBuffer type) {
        return GlTransformFeedback.get(program, index, capacity, null, size, type, null);
    }

    public static String glGetTransformFeedbackVarying(int program, int index, java.nio.IntBuffer size, java.nio.IntBuffer type) {
        return GlTransformFeedback.get(program, index, Integer.MAX_VALUE, null, size, type, null);
    }

    public static void glTexImage2DMultisample(int target, int samples, int internal, int width, int height, boolean fixed) {
        VkGlTexture.multisample(target, samples, internal, width, height, 1, fixed, false);
    }

    public static void glTexImage3DMultisample(int target, int samples, int internal, int width, int height, int depth, boolean fixed) {
        VkGlTexture.multisample(target, samples, internal, width, height, depth, fixed, true);
    }

    public static void glBegin(int mode) {
        GlLegacy.context.begin(mode);
    }

    public static void glEnd() {
        GlLegacy.context.end();
    }

    public static void glVertex2f(float x, float y) {
        GlLegacy.context.vertex(x, y, 0, 1);
    }

    public static void glVertex3f(float x, float y, float z) {
        GlLegacy.context.vertex(x, y, z, 1);
    }

    public static void glVertex4f(float x, float y, float z, float w) {
        GlLegacy.context.vertex(x, y, z, w);
    }

    public static void glVertex2d(double x, double y) {
        GlLegacy.context.vertex((float) x, (float) y, 0, 1);
    }

    public static void glVertex3d(double x, double y, double z) {
        GlLegacy.context.vertex((float) x, (float) y, (float) z, 1);
    }

    public static void glVertex2i(int x, int y) {
        GlLegacy.context.vertex(x, y, 0, 1);
    }

    public static void glColor3f(float r, float g, float b) {
        GlLegacy.context.color(r, g, b, 1);
    }

    public static void glColor4f(float r, float g, float b, float a) {
        GlLegacy.context.color(r, g, b, a);
    }

    public static void glNormal3f(float x, float y, float z) {
        GlLegacy.context.normal(x, y, z);
    }

    public static void glTexCoord2f(float s, float t) {
        GlLegacy.context.texCoord(s, t);
    }

    public static void glTexCoord2d(double s, double t) {
        GlLegacy.context.texCoord((float) s, (float) t);
    }

    public static void glShadeModel(int mode) {
        GlLegacy.context.shadeModel(mode);
    }

    public static void glAlphaFunc(int function, float reference) {
        GlLegacy.context.alphaFunc(function, reference);
    }

    public static void glTexEnvi(int target, int pname, int value) {
        GlLegacy.context.texEnv(target, pname, value);
    }

    public static void glFogf(int pname, float value) {
        GlLegacy.context.fog(pname, value);
    }

    public static void glFogi(int pname, int value) {
        GlLegacy.context.fog(pname, value);
    }

    public static int glGenLists(int count) {
        return GlLegacy.context.genLists(count);
    }

    public static void glNewList(int id, int mode) {
        GlLegacy.context.newList(id, mode);
    }

    public static void glEndList() {
        GlLegacy.context.endList();
    }

    public static void glCallList(int id) {
        GlLegacy.context.callList(id);
    }

    public static boolean glIsList(int id) {
        return GlLegacy.context.isList(id);
    }

    public static void glDeleteLists(int id, int count) {
        GlLegacy.context.deleteLists(id, count);
    }

    public static void glMatrixMode(int mode) { GlLegacy.context.matrixMode(mode); }
    public static void glPushMatrix() { GlLegacy.context.push(); }
    public static void glPopMatrix() { GlLegacy.context.pop(); }
    public static void glLoadIdentity() { GlLegacy.context.matrix(new org.joml.Matrix4d(), false); }
    public static void glOrtho(double left, double right, double bottom, double top, double zNear, double zFar) { GlLegacy.context.ortho(left, right, bottom, top, zNear, zFar); }
    public static void glTranslatef(float x, float y, float z) { GlLegacy.context.matrix(new org.joml.Matrix4d().translation(x, y, z), true); }
    public static void glTranslated(double x, double y, double z) { GlLegacy.context.matrix(new org.joml.Matrix4d().translation(x, y, z), true); }
    public static void glScalef(float x, float y, float z) { GlLegacy.context.matrix(new org.joml.Matrix4d().scaling(x, y, z), true); }
    public static void glScaled(double x, double y, double z) { GlLegacy.context.matrix(new org.joml.Matrix4d().scaling(x, y, z), true); }
    public static void glRotatef(float angle, float x, float y, float z) { GlLegacy.context.rotate(angle, x, y, z); }
    public static void glRotated(double angle, double x, double y, double z) { GlLegacy.context.rotate(angle, x, y, z); }
    public static void glMultMatrixf(FloatBuffer matrix) { GlLegacy.context.matrix(matrix, true); }
    public static void glLoadMatrixf(FloatBuffer matrix) { GlLegacy.context.matrix(matrix, false); }


    // --- unadvertised entry points --------------------------------------------------------------------------------
    // KHR_debug / GL 4.3 are not advertised (GlCompatCapabilities), so calling these is a client error. They have no
    // rendering effect, so the call is rejected with GL_INVALID_OPERATION instead of reaching a missing native entry.
    public static void glPushDebugGroup(int source, int id, CharSequence message) { error(GlCompatErrors.GL_INVALID_OPERATION); }
    public static void glPushDebugGroup(int source, int id, ByteBuffer message) { error(GlCompatErrors.GL_INVALID_OPERATION); }
    public static void glPopDebugGroup() { error(GlCompatErrors.GL_INVALID_OPERATION); }
    public static void glDebugMessageCallback(GLDebugMessageCallbackI callback, long userParam) { error(GlCompatErrors.GL_INVALID_OPERATION); }

    private static void error(int code) {
        VRenderSystem.getCompatState().errors().record(code);
    }
}
