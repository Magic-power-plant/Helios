package net.vulkanmod.integration.opengl;
/** Generated: records into GlProgramRuntime so the existing service assertions cover these adapters too. */
public final class GlCoreFunctions {
    public static final java.nio.ByteBuffer MAPPED = java.nio.ByteBuffer.allocate(8);
    public static final float FLOAT_RESULT = 1.25f;
    private static void call(String function, Object... args) {
        GlProgramRuntime.lastFunction = function; GlProgramRuntime.lastArgs = args;
        if (GlProgramRuntime.failure != null) throw GlProgramRuntime.failure;
        if (GlProgramRuntime.linkageFailure != null) throw GlProgramRuntime.linkageFailure;
    }
    public static void glUniform1f(int p0, float p1) { call("glUniform1f", p0, p1); }
    public static void glUniform2f(int p0, float p1, float p2) { call("glUniform2f", p0, p1, p2); }
    public static void glUniform3f(int p0, float p1, float p2, float p3) { call("glUniform3f", p0, p1, p2, p3); }
    public static void glUniform4f(int p0, float p1, float p2, float p3, float p4) { call("glUniform4f", p0, p1, p2, p3, p4); }
    public static void glUniform1i(int p0, int p1) { call("glUniform1i", p0, p1); }
    public static void glUniform2i(int p0, int p1, int p2) { call("glUniform2i", p0, p1, p2); }
    public static void glUniform3i(int p0, int p1, int p2, int p3) { call("glUniform3i", p0, p1, p2, p3); }
    public static void glUniform4i(int p0, int p1, int p2, int p3, int p4) { call("glUniform4i", p0, p1, p2, p3, p4); }
    public static void nglUniform1fv(int p0, int p1, long p2) { call("nglUniform1fv", p0, p1, p2); }
    public static void glUniform1fv(int p0, java.nio.FloatBuffer p1) { call("glUniform1fv", p0, p1); }
    public static void nglUniform2fv(int p0, int p1, long p2) { call("nglUniform2fv", p0, p1, p2); }
    public static void glUniform2fv(int p0, java.nio.FloatBuffer p1) { call("glUniform2fv", p0, p1); }
    public static void nglUniform3fv(int p0, int p1, long p2) { call("nglUniform3fv", p0, p1, p2); }
    public static void glUniform3fv(int p0, java.nio.FloatBuffer p1) { call("glUniform3fv", p0, p1); }
    public static void nglUniform4fv(int p0, int p1, long p2) { call("nglUniform4fv", p0, p1, p2); }
    public static void glUniform4fv(int p0, java.nio.FloatBuffer p1) { call("glUniform4fv", p0, p1); }
    public static void nglUniform1iv(int p0, int p1, long p2) { call("nglUniform1iv", p0, p1, p2); }
    public static void glUniform1iv(int p0, java.nio.IntBuffer p1) { call("glUniform1iv", p0, p1); }
    public static void nglUniform2iv(int p0, int p1, long p2) { call("nglUniform2iv", p0, p1, p2); }
    public static void glUniform2iv(int p0, java.nio.IntBuffer p1) { call("glUniform2iv", p0, p1); }
    public static void nglUniform3iv(int p0, int p1, long p2) { call("nglUniform3iv", p0, p1, p2); }
    public static void glUniform3iv(int p0, java.nio.IntBuffer p1) { call("glUniform3iv", p0, p1); }
    public static void nglUniform4iv(int p0, int p1, long p2) { call("nglUniform4iv", p0, p1, p2); }
    public static void glUniform4iv(int p0, java.nio.IntBuffer p1) { call("glUniform4iv", p0, p1); }
    public static void nglUniformMatrix2fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix2fv", p0, p1, p2, p3); }
    public static void glUniformMatrix2fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix2fv", p0, p1, p2); }
    public static void nglUniformMatrix3fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix3fv", p0, p1, p2, p3); }
    public static void glUniformMatrix3fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix3fv", p0, p1, p2); }
    public static void nglUniformMatrix4fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix4fv", p0, p1, p2, p3); }
    public static void glUniformMatrix4fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix4fv", p0, p1, p2); }
    public static void nglGetUniformfv(int p0, int p1, long p2) { call("nglGetUniformfv", p0, p1, p2); }
    public static void glGetUniformfv(int p0, int p1, java.nio.FloatBuffer p2) { call("glGetUniformfv", p0, p1, p2); }
    public static float glGetUniformf(int p0, int p1) { call("glGetUniformf", p0, p1); return FLOAT_RESULT; }
    public static void nglGetUniformiv(int p0, int p1, long p2) { call("nglGetUniformiv", p0, p1, p2); }
    public static void glGetUniformiv(int p0, int p1, java.nio.IntBuffer p2) { call("glGetUniformiv", p0, p1, p2); }
    public static int glGetUniformi(int p0, int p1) { call("glGetUniformi", p0, p1); return GlProgramRuntime.intResult; }
    public static void glUniform1fv(int p0, float[] p1) { call("glUniform1fv", p0, p1); }
    public static void glUniform2fv(int p0, float[] p1) { call("glUniform2fv", p0, p1); }
    public static void glUniform3fv(int p0, float[] p1) { call("glUniform3fv", p0, p1); }
    public static void glUniform4fv(int p0, float[] p1) { call("glUniform4fv", p0, p1); }
    public static void glUniform1iv(int p0, int[] p1) { call("glUniform1iv", p0, p1); }
    public static void glUniform2iv(int p0, int[] p1) { call("glUniform2iv", p0, p1); }
    public static void glUniform3iv(int p0, int[] p1) { call("glUniform3iv", p0, p1); }
    public static void glUniform4iv(int p0, int[] p1) { call("glUniform4iv", p0, p1); }
    public static void glUniformMatrix2fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix2fv", p0, p1, p2); }
    public static void glUniformMatrix3fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix3fv", p0, p1, p2); }
    public static void glUniformMatrix4fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix4fv", p0, p1, p2); }
    public static void glGetUniformfv(int p0, int p1, float[] p2) { call("glGetUniformfv", p0, p1, p2); }
    public static void glGetUniformiv(int p0, int p1, int[] p2) { call("glGetUniformiv", p0, p1, p2); }
    public static void nglUniformMatrix2x3fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix2x3fv", p0, p1, p2, p3); }
    public static void glUniformMatrix2x3fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix2x3fv", p0, p1, p2); }
    public static void nglUniformMatrix3x2fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix3x2fv", p0, p1, p2, p3); }
    public static void glUniformMatrix3x2fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix3x2fv", p0, p1, p2); }
    public static void nglUniformMatrix2x4fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix2x4fv", p0, p1, p2, p3); }
    public static void glUniformMatrix2x4fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix2x4fv", p0, p1, p2); }
    public static void nglUniformMatrix4x2fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix4x2fv", p0, p1, p2, p3); }
    public static void glUniformMatrix4x2fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix4x2fv", p0, p1, p2); }
    public static void nglUniformMatrix3x4fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix3x4fv", p0, p1, p2, p3); }
    public static void glUniformMatrix3x4fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix3x4fv", p0, p1, p2); }
    public static void nglUniformMatrix4x3fv(int p0, int p1, boolean p2, long p3) { call("nglUniformMatrix4x3fv", p0, p1, p2, p3); }
    public static void glUniformMatrix4x3fv(int p0, boolean p1, java.nio.FloatBuffer p2) { call("glUniformMatrix4x3fv", p0, p1, p2); }
    public static void glUniformMatrix2x3fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix2x3fv", p0, p1, p2); }
    public static void glUniformMatrix3x2fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix3x2fv", p0, p1, p2); }
    public static void glUniformMatrix2x4fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix2x4fv", p0, p1, p2); }
    public static void glUniformMatrix4x2fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix4x2fv", p0, p1, p2); }
    public static void glUniformMatrix3x4fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix3x4fv", p0, p1, p2); }
    public static void glUniformMatrix4x3fv(int p0, boolean p1, float[] p2) { call("glUniformMatrix4x3fv", p0, p1, p2); }
    public static void glUniform1ui(int p0, int p1) { call("glUniform1ui", p0, p1); }
    public static void glUniform2ui(int p0, int p1, int p2) { call("glUniform2ui", p0, p1, p2); }
    public static void glUniform3ui(int p0, int p1, int p2, int p3) { call("glUniform3ui", p0, p1, p2, p3); }
    public static void glUniform4ui(int p0, int p1, int p2, int p3, int p4) { call("glUniform4ui", p0, p1, p2, p3, p4); }
    public static void nglUniform1uiv(int p0, int p1, long p2) { call("nglUniform1uiv", p0, p1, p2); }
    public static void glUniform1uiv(int p0, java.nio.IntBuffer p1) { call("glUniform1uiv", p0, p1); }
    public static void nglUniform2uiv(int p0, int p1, long p2) { call("nglUniform2uiv", p0, p1, p2); }
    public static void glUniform2uiv(int p0, java.nio.IntBuffer p1) { call("glUniform2uiv", p0, p1); }
    public static void nglUniform3uiv(int p0, int p1, long p2) { call("nglUniform3uiv", p0, p1, p2); }
    public static void glUniform3uiv(int p0, java.nio.IntBuffer p1) { call("glUniform3uiv", p0, p1); }
    public static void nglUniform4uiv(int p0, int p1, long p2) { call("nglUniform4uiv", p0, p1, p2); }
    public static void glUniform4uiv(int p0, java.nio.IntBuffer p1) { call("glUniform4uiv", p0, p1); }
    public static void nglGetUniformuiv(int p0, int p1, long p2) { call("nglGetUniformuiv", p0, p1, p2); }
    public static void glGetUniformuiv(int p0, int p1, java.nio.IntBuffer p2) { call("glGetUniformuiv", p0, p1, p2); }
    public static int glGetUniformui(int p0, int p1) { call("glGetUniformui", p0, p1); return GlProgramRuntime.intResult; }
    public static void glUniform1uiv(int p0, int[] p1) { call("glUniform1uiv", p0, p1); }
    public static void glUniform2uiv(int p0, int[] p1) { call("glUniform2uiv", p0, p1); }
    public static void glUniform3uiv(int p0, int[] p1) { call("glUniform3uiv", p0, p1); }
    public static void glUniform4uiv(int p0, int[] p1) { call("glUniform4uiv", p0, p1); }
    public static void glGetUniformuiv(int p0, int p1, int[] p2) { call("glGetUniformuiv", p0, p1, p2); }
    public static void nglShaderSource(int p0, int p1, long p2, long p3) { call("nglShaderSource", p0, p1, p2, p3); }
    public static void glShaderSource(int p0, org.lwjgl.PointerBuffer p1, java.nio.IntBuffer p2) { call("glShaderSource", p0, p1, p2); }
    public static void glShaderSource(int p0, CharSequence[] p1) { call("glShaderSource", p0, p1); }
    public static void glShaderSource(int p0, CharSequence p1) { call("glShaderSource", p0, p1); }
    public static void glValidateProgram(int p0) { call("glValidateProgram", p0); }
    public static void nglGetShaderInfoLog(int p0, int p1, long p2, long p3) { call("nglGetShaderInfoLog", p0, p1, p2, p3); }
    public static void glGetShaderInfoLog(int p0, java.nio.IntBuffer p1, java.nio.ByteBuffer p2) { call("glGetShaderInfoLog", p0, p1, p2); }
    public static String glGetShaderInfoLog(int p0, int p1) { call("glGetShaderInfoLog", p0, p1); return GlProgramRuntime.stringResult; }
    public static String glGetShaderInfoLog(int p0) { call("glGetShaderInfoLog", p0); return GlProgramRuntime.stringResult; }
    public static void nglGetProgramInfoLog(int p0, int p1, long p2, long p3) { call("nglGetProgramInfoLog", p0, p1, p2, p3); }
    public static void glGetProgramInfoLog(int p0, java.nio.IntBuffer p1, java.nio.ByteBuffer p2) { call("glGetProgramInfoLog", p0, p1, p2); }
    public static String glGetProgramInfoLog(int p0, int p1) { call("glGetProgramInfoLog", p0, p1); return GlProgramRuntime.stringResult; }
    public static String glGetProgramInfoLog(int p0) { call("glGetProgramInfoLog", p0); return GlProgramRuntime.stringResult; }
    public static int nglGetUniformLocation(int p0, long p1) { call("nglGetUniformLocation", p0, p1); return GlProgramRuntime.intResult; }
    public static int glGetUniformLocation(int p0, java.nio.ByteBuffer p1) { call("glGetUniformLocation", p0, p1); return GlProgramRuntime.intResult; }
    public static int glGetUniformLocation(int p0, CharSequence p1) { call("glGetUniformLocation", p0, p1); return GlProgramRuntime.intResult; }
    public static void nglGetActiveUniform(int p0, int p1, int p2, long p3, long p4, long p5, long p6) { call("nglGetActiveUniform", p0, p1, p2, p3, p4, p5, p6); }
    public static void glGetActiveUniform(int p0, int p1, java.nio.IntBuffer p2, java.nio.IntBuffer p3, java.nio.IntBuffer p4, java.nio.ByteBuffer p5) { call("glGetActiveUniform", p0, p1, p2, p3, p4, p5); }
    public static String glGetActiveUniform(int p0, int p1, int p2, java.nio.IntBuffer p3, java.nio.IntBuffer p4) { call("glGetActiveUniform", p0, p1, p2, p3, p4); return GlProgramRuntime.stringResult; }
    public static String glGetActiveUniform(int p0, int p1, java.nio.IntBuffer p2, java.nio.IntBuffer p3) { call("glGetActiveUniform", p0, p1, p2, p3); return GlProgramRuntime.stringResult; }
    public static void nglBindAttribLocation(int p0, int p1, long p2) { call("nglBindAttribLocation", p0, p1, p2); }
    public static void glBindAttribLocation(int p0, int p1, java.nio.ByteBuffer p2) { call("glBindAttribLocation", p0, p1, p2); }
    public static void glBindAttribLocation(int p0, int p1, CharSequence p2) { call("glBindAttribLocation", p0, p1, p2); }
    public static void nglGetActiveAttrib(int p0, int p1, int p2, long p3, long p4, long p5, long p6) { call("nglGetActiveAttrib", p0, p1, p2, p3, p4, p5, p6); }
    public static void glGetActiveAttrib(int p0, int p1, java.nio.IntBuffer p2, java.nio.IntBuffer p3, java.nio.IntBuffer p4, java.nio.ByteBuffer p5) { call("glGetActiveAttrib", p0, p1, p2, p3, p4, p5); }
    public static String glGetActiveAttrib(int p0, int p1, int p2, java.nio.IntBuffer p3, java.nio.IntBuffer p4) { call("glGetActiveAttrib", p0, p1, p2, p3, p4); return GlProgramRuntime.stringResult; }
    public static String glGetActiveAttrib(int p0, int p1, java.nio.IntBuffer p2, java.nio.IntBuffer p3) { call("glGetActiveAttrib", p0, p1, p2, p3); return GlProgramRuntime.stringResult; }
    public static int nglGetAttribLocation(int p0, long p1) { call("nglGetAttribLocation", p0, p1); return GlProgramRuntime.intResult; }
    public static int glGetAttribLocation(int p0, java.nio.ByteBuffer p1) { call("glGetAttribLocation", p0, p1); return GlProgramRuntime.intResult; }
    public static int glGetAttribLocation(int p0, CharSequence p1) { call("glGetAttribLocation", p0, p1); return GlProgramRuntime.intResult; }
    public static void glShaderSource(int p0, org.lwjgl.PointerBuffer p1, int[] p2) { call("glShaderSource", p0, p1, p2); }
    public static void glGetShaderInfoLog(int p0, int[] p1, java.nio.ByteBuffer p2) { call("glGetShaderInfoLog", p0, p1, p2); }
    public static void glGetProgramInfoLog(int p0, int[] p1, java.nio.ByteBuffer p2) { call("glGetProgramInfoLog", p0, p1, p2); }
    public static void glGetActiveUniform(int p0, int p1, int[] p2, int[] p3, int[] p4, java.nio.ByteBuffer p5) { call("glGetActiveUniform", p0, p1, p2, p3, p4, p5); }
    public static void glGetActiveAttrib(int p0, int p1, int[] p2, int[] p3, int[] p4, java.nio.ByteBuffer p5) { call("glGetActiveAttrib", p0, p1, p2, p3, p4, p5); }
    public static int glGetUniformIndices(int program, CharSequence name) { call("glGetUniformIndices", program, name); return GlProgramRuntime.intResult; }
    public static void nglGetUniformIndices(int p0, int p1, long p2, long p3) { call("nglGetUniformIndices", p0, p1, p2, p3); }
    public static void glGetUniformIndices(int p0, org.lwjgl.PointerBuffer p1, java.nio.IntBuffer p2) { call("glGetUniformIndices", p0, p1, p2); }
    public static void glGetUniformIndices(int p0, CharSequence[] p1, java.nio.IntBuffer p2) { call("glGetUniformIndices", p0, p1, p2); }
    public static void nglGetActiveUniformsiv(int p0, int p1, long p2, int p3, long p4) { call("nglGetActiveUniformsiv", p0, p1, p2, p3, p4); }
    public static void glGetActiveUniformsiv(int p0, java.nio.IntBuffer p1, int p2, java.nio.IntBuffer p3) { call("glGetActiveUniformsiv", p0, p1, p2, p3); }
    public static int glGetActiveUniformsi(int p0, int p1, int p2) { call("glGetActiveUniformsi", p0, p1, p2); return GlProgramRuntime.intResult; }
    public static void nglGetActiveUniformName(int p0, int p1, int p2, long p3, long p4) { call("nglGetActiveUniformName", p0, p1, p2, p3, p4); }
    public static void glGetActiveUniformName(int p0, int p1, java.nio.IntBuffer p2, java.nio.ByteBuffer p3) { call("glGetActiveUniformName", p0, p1, p2, p3); }
    public static String glGetActiveUniformName(int p0, int p1, int p2) { call("glGetActiveUniformName", p0, p1, p2); return GlProgramRuntime.stringResult; }
    public static String glGetActiveUniformName(int p0, int p1) { call("glGetActiveUniformName", p0, p1); return GlProgramRuntime.stringResult; }
    public static int nglGetUniformBlockIndex(int p0, long p1) { call("nglGetUniformBlockIndex", p0, p1); return GlProgramRuntime.intResult; }
    public static int glGetUniformBlockIndex(int p0, java.nio.ByteBuffer p1) { call("glGetUniformBlockIndex", p0, p1); return GlProgramRuntime.intResult; }
    public static int glGetUniformBlockIndex(int p0, CharSequence p1) { call("glGetUniformBlockIndex", p0, p1); return GlProgramRuntime.intResult; }
    public static void nglGetActiveUniformBlockiv(int p0, int p1, int p2, long p3) { call("nglGetActiveUniformBlockiv", p0, p1, p2, p3); }
    public static void glGetActiveUniformBlockiv(int p0, int p1, int p2, java.nio.IntBuffer p3) { call("glGetActiveUniformBlockiv", p0, p1, p2, p3); }
    public static int glGetActiveUniformBlocki(int p0, int p1, int p2) { call("glGetActiveUniformBlocki", p0, p1, p2); return GlProgramRuntime.intResult; }
    public static void nglGetActiveUniformBlockName(int p0, int p1, int p2, long p3, long p4) { call("nglGetActiveUniformBlockName", p0, p1, p2, p3, p4); }
    public static void glGetActiveUniformBlockName(int p0, int p1, java.nio.IntBuffer p2, java.nio.ByteBuffer p3) { call("glGetActiveUniformBlockName", p0, p1, p2, p3); }
    public static String glGetActiveUniformBlockName(int p0, int p1, int p2) { call("glGetActiveUniformBlockName", p0, p1, p2); return GlProgramRuntime.stringResult; }
    public static String glGetActiveUniformBlockName(int p0, int p1) { call("glGetActiveUniformBlockName", p0, p1); return GlProgramRuntime.stringResult; }
    public static void glUniformBlockBinding(int p0, int p1, int p2) { call("glUniformBlockBinding", p0, p1, p2); }
    public static void glGetUniformIndices(int p0, org.lwjgl.PointerBuffer p1, int[] p2) { call("glGetUniformIndices", p0, p1, p2); }
    public static void glGetActiveUniformsiv(int p0, int[] p1, int p2, int[] p3) { call("glGetActiveUniformsiv", p0, p1, p2, p3); }
    public static void glGetActiveUniformName(int p0, int p1, int[] p2, java.nio.ByteBuffer p3) { call("glGetActiveUniformName", p0, p1, p2, p3); }
    public static void glGetActiveUniformBlockiv(int p0, int p1, int p2, int[] p3) { call("glGetActiveUniformBlockiv", p0, p1, p2, p3); }
    public static void glGetActiveUniformBlockName(int p0, int p1, int[] p2, java.nio.ByteBuffer p3) { call("glGetActiveUniformBlockName", p0, p1, p2, p3); }
    public static int glGetShaderi(int shader, int pname) { call("glGetShaderi", shader, pname); return GlProgramRuntime.intResult; }
    public static void nglGetShaderiv(int shader, int pname, long params) { call("nglGetShaderiv", shader, pname, params); }
    public static void glGetShaderiv(int shader, int pname, java.nio.IntBuffer params) { call("glGetShaderiv", shader, pname, params); }
    public static void glGetShaderiv(int shader, int pname, int[] params) { call("glGetShaderiv", shader, pname, params); }
    public static int glGetProgrami(int program, int pname) { call("glGetProgrami", program, pname); return GlProgramRuntime.intResult; }
    public static void nglGetProgramiv(int program, int pname, long params) { call("nglGetProgramiv", program, pname, params); }
    public static void glGetProgramiv(int program, int pname, java.nio.IntBuffer params) { call("glGetProgramiv", program, pname, params); }
    public static void glGetProgramiv(int program, int pname, int[] params) { call("glGetProgramiv", program, pname, params); }
    public static void nglGetAttachedShaders(int program, int maxCount, long count, long shaders) { call("nglGetAttachedShaders", program, maxCount, count, shaders); }
    public static void glGetAttachedShaders(int program, java.nio.IntBuffer count, java.nio.IntBuffer shaders) { call("glGetAttachedShaders", program, count, shaders); }
    public static void glGetAttachedShaders(int program, int[] count, int[] shaders) { call("glGetAttachedShaders", program, count, shaders); }
    public static void nglGetShaderSource(int shader, int maxLength, long length, long source) { call("nglGetShaderSource", shader, maxLength, length, source); }
    public static void glGetShaderSource(int shader, java.nio.IntBuffer length, java.nio.ByteBuffer source) { call("glGetShaderSource", shader, length, source); }
    public static void glGetShaderSource(int shader, int[] length, java.nio.ByteBuffer source) { call("glGetShaderSource", shader, length, source); }
    public static String glGetShaderSource(int shader, int maxLength) { call("glGetShaderSource", shader, maxLength); return GlProgramRuntime.stringResult; }
    public static String glGetShaderSource(int shader) { call("glGetShaderSource", shader); return GlProgramRuntime.stringResult; }
    public static boolean glIsShader(int shader) { call("glIsShader", shader); return GlProgramRuntime.intResult != 0; }
    public static boolean glIsProgram(int program) { call("glIsProgram", program); return GlProgramRuntime.intResult != 0; }
    public static void glDetachShader(int program, int shader) { call("glDetachShader", program, shader); }
    public static void glViewport(int x, int y, int width, int height) { call("glViewport", x, y, width, height); }
    public static void glLineWidth(float width) { call("glLineWidth", width); }
    public static boolean glIsEnabled(int cap) { call("glIsEnabled", cap); return GlProgramRuntime.intResult != 0; }
    public static void glClear(int mask) { call("glClear", mask); }
    public static int glGetError() { call("glGetError"); return GlProgramRuntime.intResult; }
    public static void glClearColor(float red, float green, float blue, float alpha) { call("glClearColor", red, green, blue, alpha); }
    public static void glClearDepth(double depth) { call("glClearDepth", depth); }
    public static void glClearStencil(int stencil) { call("glClearStencil", stencil); }
    public static void glDepthMask(boolean flag) { call("glDepthMask", flag); }
    public static void glDepthFunc(int function) { call("glDepthFunc", function); }
    public static void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) { call("glColorMask", red, green, blue, alpha); }
    public static void glCullFace(int face) { call("glCullFace", face); }
    public static void glFrontFace(int face) { call("glFrontFace", face); }
    public static void glPolygonOffset(float factor, float units) { call("glPolygonOffset", factor, units); }
    public static void glBlendFunc(int source, int destination) { call("glBlendFunc", source, destination); }
    public static void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) { call("glBlendFuncSeparate", srcRgb, dstRgb, srcAlpha, dstAlpha); }
    public static void glBlendEquation(int mode) { call("glBlendEquation", mode); }
    public static void glBlendEquationSeparate(int rgb, int alpha) { call("glBlendEquationSeparate", rgb, alpha); }
    public static void glStencilFunc(int function, int reference, int mask) { call("glStencilFunc", function, reference, mask); }
    public static void glStencilMask(int mask) { call("glStencilMask", mask); }
    public static void glStencilOp(int fail, int depthFail, int pass) { call("glStencilOp", fail, depthFail, pass); }
    public static void glHint(int target, int mode) { call("glHint", target, mode); }
    public static void nglGetBooleanv(int p0, long p1) { call("nglGetBooleanv", p0, p1); }
    public static void glGetBooleanv(int p0, java.nio.ByteBuffer p1) { call("glGetBooleanv", p0, p1); }
    public static boolean glGetBoolean(int p0) { call("glGetBoolean", p0); return GlProgramRuntime.intResult != 0; }
    public static void nglGetFloatv(int p0, long p1) { call("nglGetFloatv", p0, p1); }
    public static void glGetFloatv(int p0, java.nio.FloatBuffer p1) { call("glGetFloatv", p0, p1); }
    public static float glGetFloat(int p0) { call("glGetFloat", p0); return FLOAT_RESULT; }
    public static void nglGetIntegerv(int p0, long p1) { call("nglGetIntegerv", p0, p1); }
    public static void glGetIntegerv(int p0, java.nio.IntBuffer p1) { call("glGetIntegerv", p0, p1); }
    public static int glGetInteger(int p0) { call("glGetInteger", p0); return GlProgramRuntime.intResult; }
    public static void nglGetDoublev(int p0, long p1) { call("nglGetDoublev", p0, p1); }
    public static void glGetDoublev(int p0, java.nio.DoubleBuffer p1) { call("glGetDoublev", p0, p1); }
    public static double glGetDouble(int p0) { call("glGetDouble", p0); return 2.5d; }
    public static void glGetFloatv(int p0, float[] p1) { call("glGetFloatv", p0, p1); }
    public static void glGetIntegerv(int p0, int[] p1) { call("glGetIntegerv", p0, p1); }
    public static void glGetDoublev(int p0, double[] p1) { call("glGetDoublev", p0, p1); }
    public static void nglGetPointerv(int pname, long params) { call("nglGetPointerv", pname, params); }
    public static void glGetPointerv(int pname, org.lwjgl.PointerBuffer params) { call("glGetPointerv", pname, params); }
    public static long glGetPointer(int pname) { call("glGetPointer", pname); return GlProgramRuntime.longResult; }
    public static long nglGetStringi(int p0, int p1) { call("nglGetStringi", p0, p1); return GlProgramRuntime.longResult; }
    public static String glGetStringi(int p0, int p1) { call("glGetStringi", p0, p1); return GlProgramRuntime.stringResult; }
    public static void nglGetBooleani_v(int p0, int p1, long p2) { call("nglGetBooleani_v", p0, p1, p2); }
    public static void glGetBooleani_v(int p0, int p1, java.nio.ByteBuffer p2) { call("glGetBooleani_v", p0, p1, p2); }
    public static boolean glGetBooleani(int p0, int p1) { call("glGetBooleani", p0, p1); return GlProgramRuntime.intResult != 0; }
    public static void nglGetIntegeri_v(int p0, int p1, long p2) { call("nglGetIntegeri_v", p0, p1, p2); }
    public static void glGetIntegeri_v(int p0, int p1, java.nio.IntBuffer p2) { call("glGetIntegeri_v", p0, p1, p2); }
    public static int glGetIntegeri(int p0, int p1) { call("glGetIntegeri", p0, p1); return GlProgramRuntime.intResult; }
    public static void glGetIntegeri_v(int p0, int p1, int[] p2) { call("glGetIntegeri_v", p0, p1, p2); }
    public static void nglGetInteger64v(int p0, long p1) { call("nglGetInteger64v", p0, p1); }
    public static void glGetInteger64v(int p0, java.nio.LongBuffer p1) { call("glGetInteger64v", p0, p1); }
    public static long glGetInteger64(int p0) { call("glGetInteger64", p0); return GlProgramRuntime.longResult; }
    public static void nglGetInteger64i_v(int p0, int p1, long p2) { call("nglGetInteger64i_v", p0, p1, p2); }
    public static void glGetInteger64i_v(int p0, int p1, java.nio.LongBuffer p2) { call("glGetInteger64i_v", p0, p1, p2); }
    public static long glGetInteger64i(int p0, int p1) { call("glGetInteger64i", p0, p1); return GlProgramRuntime.longResult; }
    public static void glGetInteger64v(int p0, long[] p1) { call("glGetInteger64v", p0, p1); }
    public static void glGetInteger64i_v(int p0, int p1, long[] p2) { call("glGetInteger64i_v", p0, p1, p2); }
    public static void glBlendColor(float p0, float p1, float p2, float p3) { call("glBlendColor", p0, p1, p2, p3); }
    public static void glDepthRange(double p0, double p1) { call("glDepthRange", p0, p1); }
    public static void glPolygonMode(int p0, int p1) { call("glPolygonMode", p0, p1); }
    public static void glPointSize(float p0) { call("glPointSize", p0); }
    public static void glSampleCoverage(float p0, boolean p1) { call("glSampleCoverage", p0, p1); }
    public static void glSampleMaski(int p0, int p1) { call("glSampleMaski", p0, p1); }
    public static void glProvokingVertex(int p0) { call("glProvokingVertex", p0); }
    public static void glPrimitiveRestartIndex(int p0) { call("glPrimitiveRestartIndex", p0); }
    public static void glClampColor(int p0, int p1) { call("glClampColor", p0, p1); }
    public static void glActiveTexture(int texture) { call("glActiveTexture", texture); }
    public static void glBindTexture(int target, int texture) { call("glBindTexture", target, texture); }
    public static void glTexBuffer(int target, int internalformat, int buffer) { call("glTexBuffer", target, internalformat, buffer); }
    public static int glGenTextures() { call("glGenTextures"); return GlProgramRuntime.intResult; }
    public static void nglGenTextures(int count, long textures) { call("nglGenTextures", count, textures); }
    public static void glGenTextures(java.nio.IntBuffer textures) { call("glGenTextures", textures); }
    public static void glGenTextures(int[] textures) { call("glGenTextures", textures); }
    public static void glDeleteTextures(int texture) { call("glDeleteTextures", texture); }
    public static void nglDeleteTextures(int count, long textures) { call("nglDeleteTextures", count, textures); }
    public static void glDeleteTextures(java.nio.IntBuffer textures) { call("glDeleteTextures", textures); }
    public static void glDeleteTextures(int[] textures) { call("glDeleteTextures", textures); }
    public static boolean glIsTexture(int texture) { call("glIsTexture", texture); return GlProgramRuntime.intResult != 0; }
    public static void glPixelStorei(int pname, int param) { call("glPixelStorei", pname, param); }
    public static void glPixelStoref(int pname, float param) { call("glPixelStoref", pname, param); }
    public static void glGenerateMipmap(int target) { call("glGenerateMipmap", target); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, long pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void nglTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, long pixels) { call("nglTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, long pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void nglTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, long pixels) { call("nglTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.ByteBuffer pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.ByteBuffer pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.ShortBuffer pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.ShortBuffer pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.IntBuffer pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.IntBuffer pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.FloatBuffer pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.FloatBuffer pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.DoubleBuffer pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.DoubleBuffer pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, short[] pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, short[] pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, int[] pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, int[] pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, float[] pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, float[] pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, double[] pixels) { call("glTexImage1D", target, level, internalFormat, width, border, format, type, pixels); }
    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, double[] pixels) { call("glTexSubImage1D", target, level, xOffset, width, format, type, pixels); }
    public static void glCopyTexImage1D(int target, int level, int internalFormat, int x, int y, int width, int border) { call("glCopyTexImage1D", target, level, internalFormat, x, y, width, border); }
    public static void glCopyTexSubImage1D(int target, int level, int xOffset, int x, int y, int width) { call("glCopyTexSubImage1D", target, level, xOffset, x, y, width); }
    public static void glCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, int imageSize, long data) { call("glCompressedTexImage1D", target, level, internalFormat, width, border, imageSize, data); }
    public static void nglCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, int imageSize, long data) { call("nglCompressedTexImage1D", target, level, internalFormat, width, border, imageSize, data); }
    public static void glCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, java.nio.ByteBuffer data) { call("glCompressedTexImage1D", target, level, internalFormat, width, border, data); }
    public static void glCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, int imageSize, long data) { call("glCompressedTexSubImage1D", target, level, xOffset, width, format, imageSize, data); }
    public static void nglCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, int imageSize, long data) { call("nglCompressedTexSubImage1D", target, level, xOffset, width, format, imageSize, data); }
    public static void glCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, java.nio.ByteBuffer data) { call("glCompressedTexSubImage1D", target, level, xOffset, width, format, data); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, long pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, long pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.ByteBuffer pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.ByteBuffer pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.ShortBuffer pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.ShortBuffer pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.IntBuffer pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.IntBuffer pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.FloatBuffer pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.FloatBuffer pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.DoubleBuffer pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.DoubleBuffer pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, short[] pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, short[] pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, int[] pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, int[] pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, float[] pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, float[] pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, double[] pixels) { call("glTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, double[] pixels) { call("glTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void nglTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, long pixels) { call("nglTexImage2D", target, level, internalFormat, width, height, border, format, type, pixels); }
    public static void nglTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, long pixels) { call("nglTexSubImage2D", target, level, xOffset, yOffset, width, height, format, type, pixels); }
    public static void glCopyTexSubImage2D(int target, int level, int xOffset, int yOffset, int x, int y, int width, int height) { call("glCopyTexSubImage2D", target, level, xOffset, yOffset, x, y, width, height); }
    public static void glCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int imageSize, long data) { call("glCompressedTexImage2D", target, level, internalFormat, width, height, border, imageSize, data); }
    public static void glCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int imageSize, long data) { call("glCompressedTexSubImage2D", target, level, xOffset, yOffset, width, height, format, imageSize, data); }
    public static void nglCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int imageSize, long data) { call("nglCompressedTexImage2D", target, level, internalFormat, width, height, border, imageSize, data); }
    public static void nglCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int imageSize, long data) { call("nglCompressedTexSubImage2D", target, level, xOffset, yOffset, width, height, format, imageSize, data); }
    public static void glCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, java.nio.ByteBuffer data) { call("glCompressedTexImage2D", target, level, internalFormat, width, height, border, data); }
    public static void glCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, java.nio.ByteBuffer data) { call("glCompressedTexSubImage2D", target, level, xOffset, yOffset, width, height, format, data); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, long pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, long pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.ByteBuffer pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.ByteBuffer pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.ShortBuffer pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.ShortBuffer pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.IntBuffer pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.IntBuffer pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.FloatBuffer pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.FloatBuffer pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.DoubleBuffer pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.DoubleBuffer pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, short[] pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, short[] pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, int[] pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, int[] pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, float[] pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, float[] pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, double[] pixels) { call("glTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, double[] pixels) { call("glTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void nglTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, long pixels) { call("nglTexImage3D", target, level, internalFormat, width, height, depth, border, format, type, pixels); }
    public static void nglTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, long pixels) { call("nglTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels); }
    public static void glCopyTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int x, int y, int width, int height) { call("glCopyTexSubImage3D", target, level, xOffset, yOffset, zOffset, x, y, width, height); }
    public static void glCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int imageSize, long data) { call("glCompressedTexImage3D", target, level, internalFormat, width, height, depth, border, imageSize, data); }
    public static void glCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int imageSize, long data) { call("glCompressedTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, imageSize, data); }
    public static void nglCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int imageSize, long data) { call("nglCompressedTexImage3D", target, level, internalFormat, width, height, depth, border, imageSize, data); }
    public static void nglCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int imageSize, long data) { call("nglCompressedTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, imageSize, data); }
    public static void glCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, java.nio.ByteBuffer data) { call("glCompressedTexImage3D", target, level, internalFormat, width, height, depth, border, data); }
    public static void glCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, java.nio.ByteBuffer data) { call("glCompressedTexSubImage3D", target, level, xOffset, yOffset, zOffset, width, height, depth, format, data); }
    public static void glCopyTexImage2D(int target, int level, int internalFormat, int x, int y, int width, int height, int border) { call("glCopyTexImage2D", target, level, internalFormat, x, y, width, height, border); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, java.nio.ByteBuffer pixels) { call("glReadPixels", x, y, width, height, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, long pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, java.nio.ByteBuffer pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, java.nio.ShortBuffer pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, java.nio.IntBuffer pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, java.nio.FloatBuffer pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, java.nio.DoubleBuffer pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, short[] pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, int[] pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, float[] pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void glGetTexImage(int target, int level, int format, int type, double[] pixels) { call("glGetTexImage", target, level, format, type, pixels); }
    public static void nglGetTexImage(int target, int level, int format, int type, long pixels) { call("nglGetTexImage", target, level, format, type, pixels); }
    public static void glGetCompressedTexImage(int target, int level, long pixels) { call("glGetCompressedTexImage", target, level, pixels); }
    public static void nglGetCompressedTexImage(int target, int level, long pixels) { call("nglGetCompressedTexImage", target, level, pixels); }
    public static void glGetCompressedTexImage(int target, int level, java.nio.ByteBuffer pixels) { call("glGetCompressedTexImage", target, level, pixels); }
    public static void glTexParameteri(int target, int pname, int param) { call("glTexParameteri", target, pname, param); }
    public static void glTexParameterf(int target, int pname, float param) { call("glTexParameterf", target, pname, param); }
    public static void glTexParameteriv(int target, int pname, java.nio.IntBuffer params) { call("glTexParameteriv", target, pname, params); }
    public static void glTexParameteriv(int target, int pname, int[] params) { call("glTexParameteriv", target, pname, params); }
    public static void nglTexParameteriv(int target, int pname, long params) { call("nglTexParameteriv", target, pname, params); }
    public static void glGetTexParameteriv(int target, int pname, java.nio.IntBuffer params) { call("glGetTexParameteriv", target, pname, params); }
    public static void glGetTexParameteriv(int target, int pname, int[] params) { call("glGetTexParameteriv", target, pname, params); }
    public static void nglGetTexParameteriv(int target, int pname, long params) { call("nglGetTexParameteriv", target, pname, params); }
    public static int glGetTexParameteri(int target, int pname) { call("glGetTexParameteri", target, pname); return GlProgramRuntime.intResult; }
    public static void glTexParameterIiv(int target, int pname, java.nio.IntBuffer params) { call("glTexParameterIiv", target, pname, params); }
    public static void glTexParameterIiv(int target, int pname, int[] params) { call("glTexParameterIiv", target, pname, params); }
    public static void nglTexParameterIiv(int target, int pname, long params) { call("nglTexParameterIiv", target, pname, params); }
    public static void glGetTexParameterIiv(int target, int pname, java.nio.IntBuffer params) { call("glGetTexParameterIiv", target, pname, params); }
    public static void glGetTexParameterIiv(int target, int pname, int[] params) { call("glGetTexParameterIiv", target, pname, params); }
    public static void nglGetTexParameterIiv(int target, int pname, long params) { call("nglGetTexParameterIiv", target, pname, params); }
    public static int glGetTexParameterIi(int target, int pname) { call("glGetTexParameterIi", target, pname); return GlProgramRuntime.intResult; }
    public static void glTexParameterIi(int target, int pname, int param) { call("glTexParameterIi", target, pname, param); }
    public static void glTexParameterIuiv(int target, int pname, java.nio.IntBuffer params) { call("glTexParameterIuiv", target, pname, params); }
    public static void glTexParameterIuiv(int target, int pname, int[] params) { call("glTexParameterIuiv", target, pname, params); }
    public static void nglTexParameterIuiv(int target, int pname, long params) { call("nglTexParameterIuiv", target, pname, params); }
    public static void glGetTexParameterIuiv(int target, int pname, java.nio.IntBuffer params) { call("glGetTexParameterIuiv", target, pname, params); }
    public static void glGetTexParameterIuiv(int target, int pname, int[] params) { call("glGetTexParameterIuiv", target, pname, params); }
    public static void nglGetTexParameterIuiv(int target, int pname, long params) { call("nglGetTexParameterIuiv", target, pname, params); }
    public static int glGetTexParameterIui(int target, int pname) { call("glGetTexParameterIui", target, pname); return GlProgramRuntime.intResult; }
    public static void glTexParameterIui(int target, int pname, int param) { call("glTexParameterIui", target, pname, param); }
    public static void glTexParameterfv(int target, int pname, java.nio.FloatBuffer params) { call("glTexParameterfv", target, pname, params); }
    public static void glGetTexParameterfv(int target, int pname, java.nio.FloatBuffer params) { call("glGetTexParameterfv", target, pname, params); }
    public static void glTexParameterfv(int target, int pname, float[] params) { call("glTexParameterfv", target, pname, params); }
    public static void glGetTexParameterfv(int target, int pname, float[] params) { call("glGetTexParameterfv", target, pname, params); }
    public static void nglTexParameterfv(int target, int pname, long params) { call("nglTexParameterfv", target, pname, params); }
    public static void nglGetTexParameterfv(int target, int pname, long params) { call("nglGetTexParameterfv", target, pname, params); }
    public static float glGetTexParameterf(int target, int pname) { call("glGetTexParameterf", target, pname); return FLOAT_RESULT; }
    public static void glGetTexLevelParameteriv(int target, int level, int pname, java.nio.IntBuffer params) { call("glGetTexLevelParameteriv", target, level, pname, params); }
    public static void glGetTexLevelParameteriv(int target, int level, int pname, int[] params) { call("glGetTexLevelParameteriv", target, level, pname, params); }
    public static void nglGetTexLevelParameteriv(int target, int level, int pname, long params) { call("nglGetTexLevelParameteriv", target, level, pname, params); }
    public static int glGetTexLevelParameteri(int target, int level, int pname) { call("glGetTexLevelParameteri", target, level, pname); return GlProgramRuntime.intResult; }
    public static void glGetTexLevelParameterfv(int target, int level, int pname, java.nio.FloatBuffer params) { call("glGetTexLevelParameterfv", target, level, pname, params); }
    public static void glGetTexLevelParameterfv(int target, int level, int pname, float[] params) { call("glGetTexLevelParameterfv", target, level, pname, params); }
    public static void nglGetTexLevelParameterfv(int target, int level, int pname, long params) { call("nglGetTexLevelParameterfv", target, level, pname, params); }
    public static float glGetTexLevelParameterf(int target, int level, int pname) { call("glGetTexLevelParameterf", target, level, pname); return FLOAT_RESULT; }
    public static int glGenBuffers() { call("glGenBuffers"); return GlProgramRuntime.intResult; }
    public static void glGenBuffers(java.nio.IntBuffer buffers) { call("glGenBuffers", buffers); }
    public static void glGenBuffers(int[] buffers) { call("glGenBuffers", buffers); }
    public static void nglGenBuffers(int count, long buffers) { call("nglGenBuffers", count, buffers); }
    public static void glBindBuffer(int target, int buffer) { call("glBindBuffer", target, buffer); }
    public static boolean glIsBuffer(int buffer) { call("glIsBuffer", buffer); return GlProgramRuntime.intResult != 0; }
    public static void glDeleteBuffers(int buffer) { call("glDeleteBuffers", buffer); }
    public static void glDeleteBuffers(java.nio.IntBuffer buffers) { call("glDeleteBuffers", buffers); }
    public static void glDeleteBuffers(int[] buffers) { call("glDeleteBuffers", buffers); }
    public static void nglDeleteBuffers(int count, long buffers) { call("nglDeleteBuffers", count, buffers); }
    public static void glBufferData(int target, long size, int usage) { call("glBufferData", target, size, usage); }
    public static void nglBufferData(int target, long size, long data, int usage) { call("nglBufferData", target, size, data, usage); }
    public static void glBufferData(int target, java.nio.ByteBuffer data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, java.nio.ShortBuffer data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, java.nio.IntBuffer data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, java.nio.LongBuffer data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, java.nio.FloatBuffer data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, java.nio.DoubleBuffer data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, short[] data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, int[] data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, long[] data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, float[] data, int usage) { call("glBufferData", target, data, usage); }
    public static void glBufferData(int target, double[] data, int usage) { call("glBufferData", target, data, usage); }
    public static void nglBufferSubData(int target, long offset, long size, long data) { call("nglBufferSubData", target, offset, size, data); }
    public static void glBufferSubData(int target, long offset, java.nio.ByteBuffer data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, java.nio.ShortBuffer data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, java.nio.IntBuffer data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, java.nio.LongBuffer data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, java.nio.FloatBuffer data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, java.nio.DoubleBuffer data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, short[] data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, int[] data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, long[] data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, float[] data) { call("glBufferSubData", target, offset, data); }
    public static void glBufferSubData(int target, long offset, double[] data) { call("glBufferSubData", target, offset, data); }
    public static void nglGetBufferSubData(int target, long offset, long size, long data) { call("nglGetBufferSubData", target, offset, size, data); }
    public static void glGetBufferSubData(int target, long offset, java.nio.ByteBuffer data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, java.nio.ShortBuffer data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, java.nio.IntBuffer data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, java.nio.LongBuffer data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, java.nio.FloatBuffer data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, java.nio.DoubleBuffer data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, short[] data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, int[] data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, long[] data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, float[] data) { call("glGetBufferSubData", target, offset, data); }
    public static void glGetBufferSubData(int target, long offset, double[] data) { call("glGetBufferSubData", target, offset, data); }
    public static void glBindBufferBase(int target, int index, int buffer) { call("glBindBufferBase", target, index, buffer); }
    public static void glBindBufferRange(int target, int index, int buffer, long offset, long size) { call("glBindBufferRange", target, index, buffer, offset, size); }
    public static int glCreateBuffers() { call("glCreateBuffers"); return GlProgramRuntime.intResult; }
    public static void glShaderStorageBlockBinding(int program, int blockIndex, int binding) { call("glShaderStorageBlockBinding", program, blockIndex, binding); }
    public static java.nio.ByteBuffer glMapBuffer(int target, int access) { call("glMapBuffer", target, access); return MAPPED; }
    public static java.nio.ByteBuffer glMapBuffer(int target, int access, java.nio.ByteBuffer oldBuffer) { call("glMapBuffer", target, access, oldBuffer); return MAPPED; }
    public static java.nio.ByteBuffer glMapBuffer(int target, int access, long length, java.nio.ByteBuffer oldBuffer) { call("glMapBuffer", target, access, length, oldBuffer); return MAPPED; }
    public static long nglMapBuffer(int target, int access) { call("nglMapBuffer", target, access); return GlProgramRuntime.longResult; }
    public static java.nio.ByteBuffer glMapBufferRange(int target, long offset, long length, int access) { call("glMapBufferRange", target, offset, length, access); return MAPPED; }
    public static java.nio.ByteBuffer glMapBufferRange(int target, long offset, long length, int access, java.nio.ByteBuffer oldBuffer) { call("glMapBufferRange", target, offset, length, access, oldBuffer); return MAPPED; }
    public static long nglMapBufferRange(int target, long offset, long length, int access) { call("nglMapBufferRange", target, offset, length, access); return GlProgramRuntime.longResult; }
    public static void glFlushMappedBufferRange(int target, long offset, long length) { call("glFlushMappedBufferRange", target, offset, length); }
    public static boolean glUnmapBuffer(int target) { call("glUnmapBuffer", target); return GlProgramRuntime.intResult != 0; }
    public static void glCopyBufferSubData(int readTarget, int writeTarget, long readOffset, long writeOffset, long size) { call("glCopyBufferSubData", readTarget, writeTarget, readOffset, writeOffset, size); }
    public static void nglGetBufferParameteriv(int target, int pname, long params) { call("nglGetBufferParameteriv", target, pname, params); }
    public static void glGetBufferParameteriv(int target, int pname, java.nio.IntBuffer params) { call("glGetBufferParameteriv", target, pname, params); }
    public static void glGetBufferParameteriv(int target, int pname, int[] params) { call("glGetBufferParameteriv", target, pname, params); }
    public static int glGetBufferParameteri(int target, int pname) { call("glGetBufferParameteri", target, pname); return GlProgramRuntime.intResult; }
    public static void nglGetBufferParameteri64v(int target, int pname, long params) { call("nglGetBufferParameteri64v", target, pname, params); }
    public static void glGetBufferParameteri64v(int target, int pname, java.nio.LongBuffer params) { call("glGetBufferParameteri64v", target, pname, params); }
    public static void glGetBufferParameteri64v(int target, int pname, long[] params) { call("glGetBufferParameteri64v", target, pname, params); }
    public static long glGetBufferParameteri64(int target, int pname) { call("glGetBufferParameteri64", target, pname); return GlProgramRuntime.longResult; }
    public static void nglGetBufferPointerv(int target, int pname, long params) { call("nglGetBufferPointerv", target, pname, params); }
    public static void glGetBufferPointerv(int target, int pname, org.lwjgl.PointerBuffer params) { call("glGetBufferPointerv", target, pname, params); }
    public static long glGetBufferPointer(int target, int pname) { call("glGetBufferPointer", target, pname); return GlProgramRuntime.longResult; }
    public static int glGenFramebuffers() { call("glGenFramebuffers"); return GlProgramRuntime.intResult; }
    public static void glGenFramebuffers(java.nio.IntBuffer names) { call("glGenFramebuffers", names); }
    public static void glGenFramebuffers(int[] names) { call("glGenFramebuffers", names); }
    public static void nglGenFramebuffers(int count, long names) { call("nglGenFramebuffers", count, names); }
    public static void glDeleteFramebuffers(int name) { call("glDeleteFramebuffers", name); }
    public static void glDeleteFramebuffers(java.nio.IntBuffer names) { call("glDeleteFramebuffers", names); }
    public static void glDeleteFramebuffers(int[] names) { call("glDeleteFramebuffers", names); }
    public static void nglDeleteFramebuffers(int count, long names) { call("nglDeleteFramebuffers", count, names); }
    public static boolean glIsFramebuffer(int name) { call("glIsFramebuffer", name); return GlProgramRuntime.intResult != 0; }
    public static int glGenRenderbuffers() { call("glGenRenderbuffers"); return GlProgramRuntime.intResult; }
    public static void glGenRenderbuffers(java.nio.IntBuffer names) { call("glGenRenderbuffers", names); }
    public static void glGenRenderbuffers(int[] names) { call("glGenRenderbuffers", names); }
    public static void nglGenRenderbuffers(int count, long names) { call("nglGenRenderbuffers", count, names); }
    public static void glDeleteRenderbuffers(int name) { call("glDeleteRenderbuffers", name); }
    public static void glDeleteRenderbuffers(java.nio.IntBuffer names) { call("glDeleteRenderbuffers", names); }
    public static void glDeleteRenderbuffers(int[] names) { call("glDeleteRenderbuffers", names); }
    public static void nglDeleteRenderbuffers(int count, long names) { call("nglDeleteRenderbuffers", count, names); }
    public static boolean glIsRenderbuffer(int name) { call("glIsRenderbuffer", name); return GlProgramRuntime.intResult != 0; }
    public static void glFramebufferTexture1D(int target, int attachment, int texTarget, int texture, int level) { call("glFramebufferTexture1D", target, attachment, texTarget, texture, level); }
    public static void glFramebufferTexture2D(int target, int attachment, int texTarget, int texture, int level) { call("glFramebufferTexture2D", target, attachment, texTarget, texture, level); }
    public static void glFramebufferTexture3D(int target, int attachment, int texTarget, int texture, int level, int zOffset) { call("glFramebufferTexture3D", target, attachment, texTarget, texture, level, zOffset); }
    public static void glFramebufferTextureLayer(int target, int attachment, int texture, int level, int layer) { call("glFramebufferTextureLayer", target, attachment, texture, level, layer); }
    public static void glFramebufferTexture(int target, int attachment, int texture, int level) { call("glFramebufferTexture", target, attachment, texture, level); }
    public static void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) { call("glFramebufferRenderbuffer", target, attachment, renderbufferTarget, renderbuffer); }
    public static void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) { call("glBlitFramebuffer", srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter); }
    public static void glBindRenderbuffer(int target, int renderbuffer) { call("glBindRenderbuffer", target, renderbuffer); }
    public static void glRenderbufferStorage(int target, int internalFormat, int width, int height) { call("glRenderbufferStorage", target, internalFormat, width, height); }
    public static void glRenderbufferStorageMultisample(int target, int samples, int internalFormat, int width, int height) { call("glRenderbufferStorageMultisample", target, samples, internalFormat, width, height); }
    public static void glClearBufferiv(int buffer, int drawbuffer, java.nio.IntBuffer values) { call("glClearBufferiv", buffer, drawbuffer, values); }
    public static void glClearBufferiv(int buffer, int drawbuffer, int[] values) { call("glClearBufferiv", buffer, drawbuffer, values); }
    public static void nglClearBufferiv(int buffer, int drawbuffer, long values) { call("nglClearBufferiv", buffer, drawbuffer, values); }
    public static void glClearBufferuiv(int buffer, int drawbuffer, java.nio.IntBuffer values) { call("glClearBufferuiv", buffer, drawbuffer, values); }
    public static void glClearBufferuiv(int buffer, int drawbuffer, int[] values) { call("glClearBufferuiv", buffer, drawbuffer, values); }
    public static void nglClearBufferuiv(int buffer, int drawbuffer, long values) { call("nglClearBufferuiv", buffer, drawbuffer, values); }
    public static void glClearBufferfv(int buffer, int drawbuffer, java.nio.FloatBuffer values) { call("glClearBufferfv", buffer, drawbuffer, values); }
    public static void glClearBufferfv(int buffer, int drawbuffer, float[] values) { call("glClearBufferfv", buffer, drawbuffer, values); }
    public static void nglClearBufferfv(int buffer, int drawbuffer, long values) { call("nglClearBufferfv", buffer, drawbuffer, values); }
    public static void glClearBufferfi(int buffer, int drawbuffer, float depth, int stencil) { call("glClearBufferfi", buffer, drawbuffer, depth, stencil); }
    public static void glDrawBuffers(java.nio.IntBuffer buffers) { call("glDrawBuffers", buffers); }
    public static void glDrawBuffers(int[] buffers) { call("glDrawBuffers", buffers); }
    public static void glDrawBuffers(int buffer) { call("glDrawBuffers", buffer); }
    public static void nglDrawBuffers(int count, long buffers) { call("nglDrawBuffers", count, buffers); }
    public static void glDrawBuffer(int buffer) { call("glDrawBuffer", buffer); }
    public static void glReadBuffer(int buffer) { call("glReadBuffer", buffer); }
    public static void glColorMaski(int index, boolean red, boolean green, boolean blue, boolean alpha) { call("glColorMaski", index, red, green, blue, alpha); }
    public static void glEnablei(int cap, int index) { call("glEnablei", cap, index); }
    public static void glDisablei(int cap, int index) { call("glDisablei", cap, index); }
    public static boolean glIsEnabledi(int cap, int index) { call("glIsEnabledi", cap, index); return GlProgramRuntime.intResult != 0; }
    public static int glGetFramebufferAttachmentParameteri(int target, int attachment, int pname) { call("glGetFramebufferAttachmentParameteri", target, attachment, pname); return GlProgramRuntime.intResult; }
    public static void glGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, java.nio.IntBuffer values) { call("glGetFramebufferAttachmentParameteriv", target, attachment, pname, values); }
    public static void glGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, int[] values) { call("glGetFramebufferAttachmentParameteriv", target, attachment, pname, values); }
    public static void nglGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, long values) { call("nglGetFramebufferAttachmentParameteriv", target, attachment, pname, values); }
    public static int glGetRenderbufferParameteri(int target, int pname) { call("glGetRenderbufferParameteri", target, pname); return GlProgramRuntime.intResult; }
    public static void glGetRenderbufferParameteriv(int target, int pname, java.nio.IntBuffer values) { call("glGetRenderbufferParameteriv", target, pname, values); }
    public static void glGetRenderbufferParameteriv(int target, int pname, int[] values) { call("glGetRenderbufferParameteriv", target, pname, values); }
    public static void nglGetRenderbufferParameteriv(int target, int pname, long values) { call("nglGetRenderbufferParameteriv", target, pname, values); }
    public static void glBindFragDataLocation(int program, int color, java.nio.ByteBuffer name) { call("glBindFragDataLocation", program, color, name); }
    public static int glGetFragDataLocation(int program, java.nio.ByteBuffer name) { call("glGetFragDataLocation", program, name); return GlProgramRuntime.intResult; }
    public static void glBindFragDataLocation(int program, int color, CharSequence name) { call("glBindFragDataLocation", program, color, name); }
    public static int glGetFragDataLocation(int program, CharSequence name) { call("glGetFragDataLocation", program, name); return GlProgramRuntime.intResult; }
    public static void nglBindFragDataLocation(int program, int color, long name) { call("nglBindFragDataLocation", program, color, name); }
    public static int nglGetFragDataLocation(int program, long name) { call("nglGetFragDataLocation", program, name); return GlProgramRuntime.intResult; }
    public static void glBindFragDataLocationIndexed(int program, int colorNumber, int index, java.nio.ByteBuffer name) { call("glBindFragDataLocationIndexed", program, colorNumber, index, name); }
    public static void glBindFragDataLocationIndexed(int program, int colorNumber, int index, CharSequence name) { call("glBindFragDataLocationIndexed", program, colorNumber, index, name); }
    public static void nglBindFragDataLocationIndexed(int program, int colorNumber, int index, long name) { call("nglBindFragDataLocationIndexed", program, colorNumber, index, name); }
    public static int glGetFragDataIndex(int program, java.nio.ByteBuffer name) { call("glGetFragDataIndex", program, name); return GlProgramRuntime.intResult; }
    public static int glGetFragDataIndex(int program, CharSequence name) { call("glGetFragDataIndex", program, name); return GlProgramRuntime.intResult; }
    public static int nglGetFragDataIndex(int program, long name) { call("nglGetFragDataIndex", program, name); return GlProgramRuntime.intResult; }
    public static void glVertexAttrib1f(int p0, float p1) { call("glVertexAttrib1f", p0, p1); }
    public static void glVertexAttrib1s(int p0, short p1) { call("glVertexAttrib1s", p0, p1); }
    public static void glVertexAttrib1d(int p0, double p1) { call("glVertexAttrib1d", p0, p1); }
    public static void glVertexAttrib2f(int p0, float p1, float p2) { call("glVertexAttrib2f", p0, p1, p2); }
    public static void glVertexAttrib2s(int p0, short p1, short p2) { call("glVertexAttrib2s", p0, p1, p2); }
    public static void glVertexAttrib2d(int p0, double p1, double p2) { call("glVertexAttrib2d", p0, p1, p2); }
    public static void glVertexAttrib3f(int p0, float p1, float p2, float p3) { call("glVertexAttrib3f", p0, p1, p2, p3); }
    public static void glVertexAttrib3s(int p0, short p1, short p2, short p3) { call("glVertexAttrib3s", p0, p1, p2, p3); }
    public static void glVertexAttrib3d(int p0, double p1, double p2, double p3) { call("glVertexAttrib3d", p0, p1, p2, p3); }
    public static void glVertexAttrib4f(int p0, float p1, float p2, float p3, float p4) { call("glVertexAttrib4f", p0, p1, p2, p3, p4); }
    public static void glVertexAttrib4s(int p0, short p1, short p2, short p3, short p4) { call("glVertexAttrib4s", p0, p1, p2, p3, p4); }
    public static void glVertexAttrib4d(int p0, double p1, double p2, double p3, double p4) { call("glVertexAttrib4d", p0, p1, p2, p3, p4); }
    public static void glVertexAttrib4Nub(int p0, byte p1, byte p2, byte p3, byte p4) { call("glVertexAttrib4Nub", p0, p1, p2, p3, p4); }
    public static void nglVertexAttrib1fv(int p0, long p1) { call("nglVertexAttrib1fv", p0, p1); }
    public static void glVertexAttrib1fv(int p0, java.nio.FloatBuffer p1) { call("glVertexAttrib1fv", p0, p1); }
    public static void nglVertexAttrib1sv(int p0, long p1) { call("nglVertexAttrib1sv", p0, p1); }
    public static void glVertexAttrib1sv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttrib1sv", p0, p1); }
    public static void nglVertexAttrib1dv(int p0, long p1) { call("nglVertexAttrib1dv", p0, p1); }
    public static void glVertexAttrib1dv(int p0, java.nio.DoubleBuffer p1) { call("glVertexAttrib1dv", p0, p1); }
    public static void nglVertexAttrib2fv(int p0, long p1) { call("nglVertexAttrib2fv", p0, p1); }
    public static void glVertexAttrib2fv(int p0, java.nio.FloatBuffer p1) { call("glVertexAttrib2fv", p0, p1); }
    public static void nglVertexAttrib2sv(int p0, long p1) { call("nglVertexAttrib2sv", p0, p1); }
    public static void glVertexAttrib2sv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttrib2sv", p0, p1); }
    public static void nglVertexAttrib2dv(int p0, long p1) { call("nglVertexAttrib2dv", p0, p1); }
    public static void glVertexAttrib2dv(int p0, java.nio.DoubleBuffer p1) { call("glVertexAttrib2dv", p0, p1); }
    public static void nglVertexAttrib3fv(int p0, long p1) { call("nglVertexAttrib3fv", p0, p1); }
    public static void glVertexAttrib3fv(int p0, java.nio.FloatBuffer p1) { call("glVertexAttrib3fv", p0, p1); }
    public static void nglVertexAttrib3sv(int p0, long p1) { call("nglVertexAttrib3sv", p0, p1); }
    public static void glVertexAttrib3sv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttrib3sv", p0, p1); }
    public static void nglVertexAttrib3dv(int p0, long p1) { call("nglVertexAttrib3dv", p0, p1); }
    public static void glVertexAttrib3dv(int p0, java.nio.DoubleBuffer p1) { call("glVertexAttrib3dv", p0, p1); }
    public static void nglVertexAttrib4fv(int p0, long p1) { call("nglVertexAttrib4fv", p0, p1); }
    public static void glVertexAttrib4fv(int p0, java.nio.FloatBuffer p1) { call("glVertexAttrib4fv", p0, p1); }
    public static void nglVertexAttrib4sv(int p0, long p1) { call("nglVertexAttrib4sv", p0, p1); }
    public static void glVertexAttrib4sv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttrib4sv", p0, p1); }
    public static void nglVertexAttrib4dv(int p0, long p1) { call("nglVertexAttrib4dv", p0, p1); }
    public static void glVertexAttrib4dv(int p0, java.nio.DoubleBuffer p1) { call("glVertexAttrib4dv", p0, p1); }
    public static void nglVertexAttrib4iv(int p0, long p1) { call("nglVertexAttrib4iv", p0, p1); }
    public static void glVertexAttrib4iv(int p0, java.nio.IntBuffer p1) { call("glVertexAttrib4iv", p0, p1); }
    public static void nglVertexAttrib4bv(int p0, long p1) { call("nglVertexAttrib4bv", p0, p1); }
    public static void glVertexAttrib4bv(int p0, java.nio.ByteBuffer p1) { call("glVertexAttrib4bv", p0, p1); }
    public static void nglVertexAttrib4ubv(int p0, long p1) { call("nglVertexAttrib4ubv", p0, p1); }
    public static void glVertexAttrib4ubv(int p0, java.nio.ByteBuffer p1) { call("glVertexAttrib4ubv", p0, p1); }
    public static void nglVertexAttrib4usv(int p0, long p1) { call("nglVertexAttrib4usv", p0, p1); }
    public static void glVertexAttrib4usv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttrib4usv", p0, p1); }
    public static void nglVertexAttrib4uiv(int p0, long p1) { call("nglVertexAttrib4uiv", p0, p1); }
    public static void glVertexAttrib4uiv(int p0, java.nio.IntBuffer p1) { call("glVertexAttrib4uiv", p0, p1); }
    public static void nglVertexAttrib4Nbv(int p0, long p1) { call("nglVertexAttrib4Nbv", p0, p1); }
    public static void glVertexAttrib4Nbv(int p0, java.nio.ByteBuffer p1) { call("glVertexAttrib4Nbv", p0, p1); }
    public static void nglVertexAttrib4Nsv(int p0, long p1) { call("nglVertexAttrib4Nsv", p0, p1); }
    public static void glVertexAttrib4Nsv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttrib4Nsv", p0, p1); }
    public static void nglVertexAttrib4Niv(int p0, long p1) { call("nglVertexAttrib4Niv", p0, p1); }
    public static void glVertexAttrib4Niv(int p0, java.nio.IntBuffer p1) { call("glVertexAttrib4Niv", p0, p1); }
    public static void nglVertexAttrib4Nubv(int p0, long p1) { call("nglVertexAttrib4Nubv", p0, p1); }
    public static void glVertexAttrib4Nubv(int p0, java.nio.ByteBuffer p1) { call("glVertexAttrib4Nubv", p0, p1); }
    public static void nglVertexAttrib4Nusv(int p0, long p1) { call("nglVertexAttrib4Nusv", p0, p1); }
    public static void glVertexAttrib4Nusv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttrib4Nusv", p0, p1); }
    public static void nglVertexAttrib4Nuiv(int p0, long p1) { call("nglVertexAttrib4Nuiv", p0, p1); }
    public static void glVertexAttrib4Nuiv(int p0, java.nio.IntBuffer p1) { call("glVertexAttrib4Nuiv", p0, p1); }
    public static void nglGetVertexAttribiv(int p0, int p1, long p2) { call("nglGetVertexAttribiv", p0, p1, p2); }
    public static void glGetVertexAttribiv(int p0, int p1, java.nio.IntBuffer p2) { call("glGetVertexAttribiv", p0, p1, p2); }
    public static int glGetVertexAttribi(int p0, int p1) { call("glGetVertexAttribi", p0, p1); return GlProgramRuntime.intResult; }
    public static void nglGetVertexAttribfv(int p0, int p1, long p2) { call("nglGetVertexAttribfv", p0, p1, p2); }
    public static void glGetVertexAttribfv(int p0, int p1, java.nio.FloatBuffer p2) { call("glGetVertexAttribfv", p0, p1, p2); }
    public static void nglGetVertexAttribdv(int p0, int p1, long p2) { call("nglGetVertexAttribdv", p0, p1, p2); }
    public static void glGetVertexAttribdv(int p0, int p1, java.nio.DoubleBuffer p2) { call("glGetVertexAttribdv", p0, p1, p2); }
    public static void nglGetVertexAttribPointerv(int p0, int p1, long p2) { call("nglGetVertexAttribPointerv", p0, p1, p2); }
    public static void glGetVertexAttribPointerv(int p0, int p1, org.lwjgl.PointerBuffer p2) { call("glGetVertexAttribPointerv", p0, p1, p2); }
    public static long glGetVertexAttribPointer(int p0, int p1) { call("glGetVertexAttribPointer", p0, p1); return GlProgramRuntime.longResult; }
    public static void glVertexAttrib1fv(int p0, float[] p1) { call("glVertexAttrib1fv", p0, p1); }
    public static void glVertexAttrib1sv(int p0, short[] p1) { call("glVertexAttrib1sv", p0, p1); }
    public static void glVertexAttrib1dv(int p0, double[] p1) { call("glVertexAttrib1dv", p0, p1); }
    public static void glVertexAttrib2fv(int p0, float[] p1) { call("glVertexAttrib2fv", p0, p1); }
    public static void glVertexAttrib2sv(int p0, short[] p1) { call("glVertexAttrib2sv", p0, p1); }
    public static void glVertexAttrib2dv(int p0, double[] p1) { call("glVertexAttrib2dv", p0, p1); }
    public static void glVertexAttrib3fv(int p0, float[] p1) { call("glVertexAttrib3fv", p0, p1); }
    public static void glVertexAttrib3sv(int p0, short[] p1) { call("glVertexAttrib3sv", p0, p1); }
    public static void glVertexAttrib3dv(int p0, double[] p1) { call("glVertexAttrib3dv", p0, p1); }
    public static void glVertexAttrib4fv(int p0, float[] p1) { call("glVertexAttrib4fv", p0, p1); }
    public static void glVertexAttrib4sv(int p0, short[] p1) { call("glVertexAttrib4sv", p0, p1); }
    public static void glVertexAttrib4dv(int p0, double[] p1) { call("glVertexAttrib4dv", p0, p1); }
    public static void glVertexAttrib4iv(int p0, int[] p1) { call("glVertexAttrib4iv", p0, p1); }
    public static void glVertexAttrib4usv(int p0, short[] p1) { call("glVertexAttrib4usv", p0, p1); }
    public static void glVertexAttrib4uiv(int p0, int[] p1) { call("glVertexAttrib4uiv", p0, p1); }
    public static void glVertexAttrib4Nsv(int p0, short[] p1) { call("glVertexAttrib4Nsv", p0, p1); }
    public static void glVertexAttrib4Niv(int p0, int[] p1) { call("glVertexAttrib4Niv", p0, p1); }
    public static void glVertexAttrib4Nusv(int p0, short[] p1) { call("glVertexAttrib4Nusv", p0, p1); }
    public static void glVertexAttrib4Nuiv(int p0, int[] p1) { call("glVertexAttrib4Nuiv", p0, p1); }
    public static void glGetVertexAttribiv(int p0, int p1, int[] p2) { call("glGetVertexAttribiv", p0, p1, p2); }
    public static void glGetVertexAttribfv(int p0, int p1, float[] p2) { call("glGetVertexAttribfv", p0, p1, p2); }
    public static void glGetVertexAttribdv(int p0, int p1, double[] p2) { call("glGetVertexAttribdv", p0, p1, p2); }
    public static void glVertexAttribI1i(int p0, int p1) { call("glVertexAttribI1i", p0, p1); }
    public static void glVertexAttribI2i(int p0, int p1, int p2) { call("glVertexAttribI2i", p0, p1, p2); }
    public static void glVertexAttribI3i(int p0, int p1, int p2, int p3) { call("glVertexAttribI3i", p0, p1, p2, p3); }
    public static void glVertexAttribI4i(int p0, int p1, int p2, int p3, int p4) { call("glVertexAttribI4i", p0, p1, p2, p3, p4); }
    public static void glVertexAttribI1ui(int p0, int p1) { call("glVertexAttribI1ui", p0, p1); }
    public static void glVertexAttribI2ui(int p0, int p1, int p2) { call("glVertexAttribI2ui", p0, p1, p2); }
    public static void glVertexAttribI3ui(int p0, int p1, int p2, int p3) { call("glVertexAttribI3ui", p0, p1, p2, p3); }
    public static void glVertexAttribI4ui(int p0, int p1, int p2, int p3, int p4) { call("glVertexAttribI4ui", p0, p1, p2, p3, p4); }
    public static void nglVertexAttribI1iv(int p0, long p1) { call("nglVertexAttribI1iv", p0, p1); }
    public static void glVertexAttribI1iv(int p0, java.nio.IntBuffer p1) { call("glVertexAttribI1iv", p0, p1); }
    public static void nglVertexAttribI2iv(int p0, long p1) { call("nglVertexAttribI2iv", p0, p1); }
    public static void glVertexAttribI2iv(int p0, java.nio.IntBuffer p1) { call("glVertexAttribI2iv", p0, p1); }
    public static void nglVertexAttribI3iv(int p0, long p1) { call("nglVertexAttribI3iv", p0, p1); }
    public static void glVertexAttribI3iv(int p0, java.nio.IntBuffer p1) { call("glVertexAttribI3iv", p0, p1); }
    public static void nglVertexAttribI4iv(int p0, long p1) { call("nglVertexAttribI4iv", p0, p1); }
    public static void glVertexAttribI4iv(int p0, java.nio.IntBuffer p1) { call("glVertexAttribI4iv", p0, p1); }
    public static void nglVertexAttribI1uiv(int p0, long p1) { call("nglVertexAttribI1uiv", p0, p1); }
    public static void glVertexAttribI1uiv(int p0, java.nio.IntBuffer p1) { call("glVertexAttribI1uiv", p0, p1); }
    public static void nglVertexAttribI2uiv(int p0, long p1) { call("nglVertexAttribI2uiv", p0, p1); }
    public static void glVertexAttribI2uiv(int p0, java.nio.IntBuffer p1) { call("glVertexAttribI2uiv", p0, p1); }
    public static void nglVertexAttribI3uiv(int p0, long p1) { call("nglVertexAttribI3uiv", p0, p1); }
    public static void glVertexAttribI3uiv(int p0, java.nio.IntBuffer p1) { call("glVertexAttribI3uiv", p0, p1); }
    public static void nglVertexAttribI4uiv(int p0, long p1) { call("nglVertexAttribI4uiv", p0, p1); }
    public static void glVertexAttribI4uiv(int p0, java.nio.IntBuffer p1) { call("glVertexAttribI4uiv", p0, p1); }
    public static void nglVertexAttribI4bv(int p0, long p1) { call("nglVertexAttribI4bv", p0, p1); }
    public static void glVertexAttribI4bv(int p0, java.nio.ByteBuffer p1) { call("glVertexAttribI4bv", p0, p1); }
    public static void nglVertexAttribI4sv(int p0, long p1) { call("nglVertexAttribI4sv", p0, p1); }
    public static void glVertexAttribI4sv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttribI4sv", p0, p1); }
    public static void nglVertexAttribI4ubv(int p0, long p1) { call("nglVertexAttribI4ubv", p0, p1); }
    public static void glVertexAttribI4ubv(int p0, java.nio.ByteBuffer p1) { call("glVertexAttribI4ubv", p0, p1); }
    public static void nglVertexAttribI4usv(int p0, long p1) { call("nglVertexAttribI4usv", p0, p1); }
    public static void glVertexAttribI4usv(int p0, java.nio.ShortBuffer p1) { call("glVertexAttribI4usv", p0, p1); }
    public static void nglGetVertexAttribIiv(int p0, int p1, long p2) { call("nglGetVertexAttribIiv", p0, p1, p2); }
    public static void glGetVertexAttribIiv(int p0, int p1, java.nio.IntBuffer p2) { call("glGetVertexAttribIiv", p0, p1, p2); }
    public static int glGetVertexAttribIi(int p0, int p1) { call("glGetVertexAttribIi", p0, p1); return GlProgramRuntime.intResult; }
    public static void nglGetVertexAttribIuiv(int p0, int p1, long p2) { call("nglGetVertexAttribIuiv", p0, p1, p2); }
    public static void glGetVertexAttribIuiv(int p0, int p1, java.nio.IntBuffer p2) { call("glGetVertexAttribIuiv", p0, p1, p2); }
    public static int glGetVertexAttribIui(int p0, int p1) { call("glGetVertexAttribIui", p0, p1); return GlProgramRuntime.intResult; }
    public static void glVertexAttribI1iv(int p0, int[] p1) { call("glVertexAttribI1iv", p0, p1); }
    public static void glVertexAttribI2iv(int p0, int[] p1) { call("glVertexAttribI2iv", p0, p1); }
    public static void glVertexAttribI3iv(int p0, int[] p1) { call("glVertexAttribI3iv", p0, p1); }
    public static void glVertexAttribI4iv(int p0, int[] p1) { call("glVertexAttribI4iv", p0, p1); }
    public static void glVertexAttribI1uiv(int p0, int[] p1) { call("glVertexAttribI1uiv", p0, p1); }
    public static void glVertexAttribI2uiv(int p0, int[] p1) { call("glVertexAttribI2uiv", p0, p1); }
    public static void glVertexAttribI3uiv(int p0, int[] p1) { call("glVertexAttribI3uiv", p0, p1); }
    public static void glVertexAttribI4uiv(int p0, int[] p1) { call("glVertexAttribI4uiv", p0, p1); }
    public static void glVertexAttribI4sv(int p0, short[] p1) { call("glVertexAttribI4sv", p0, p1); }
    public static void glVertexAttribI4usv(int p0, short[] p1) { call("glVertexAttribI4usv", p0, p1); }
    public static void glGetVertexAttribIiv(int p0, int p1, int[] p2) { call("glGetVertexAttribIiv", p0, p1, p2); }
    public static void glGetVertexAttribIuiv(int p0, int p1, int[] p2) { call("glGetVertexAttribIuiv", p0, p1, p2); }
    public static void glVertexAttribP1ui(int p0, int p1, boolean p2, int p3) { call("glVertexAttribP1ui", p0, p1, p2, p3); }
    public static void glVertexAttribP2ui(int p0, int p1, boolean p2, int p3) { call("glVertexAttribP2ui", p0, p1, p2, p3); }
    public static void glVertexAttribP3ui(int p0, int p1, boolean p2, int p3) { call("glVertexAttribP3ui", p0, p1, p2, p3); }
    public static void glVertexAttribP4ui(int p0, int p1, boolean p2, int p3) { call("glVertexAttribP4ui", p0, p1, p2, p3); }
    public static void nglVertexAttribP1uiv(int p0, int p1, boolean p2, long p3) { call("nglVertexAttribP1uiv", p0, p1, p2, p3); }
    public static void glVertexAttribP1uiv(int p0, int p1, boolean p2, java.nio.IntBuffer p3) { call("glVertexAttribP1uiv", p0, p1, p2, p3); }
    public static void nglVertexAttribP2uiv(int p0, int p1, boolean p2, long p3) { call("nglVertexAttribP2uiv", p0, p1, p2, p3); }
    public static void glVertexAttribP2uiv(int p0, int p1, boolean p2, java.nio.IntBuffer p3) { call("glVertexAttribP2uiv", p0, p1, p2, p3); }
    public static void nglVertexAttribP3uiv(int p0, int p1, boolean p2, long p3) { call("nglVertexAttribP3uiv", p0, p1, p2, p3); }
    public static void glVertexAttribP3uiv(int p0, int p1, boolean p2, java.nio.IntBuffer p3) { call("glVertexAttribP3uiv", p0, p1, p2, p3); }
    public static void nglVertexAttribP4uiv(int p0, int p1, boolean p2, long p3) { call("nglVertexAttribP4uiv", p0, p1, p2, p3); }
    public static void glVertexAttribP4uiv(int p0, int p1, boolean p2, java.nio.IntBuffer p3) { call("glVertexAttribP4uiv", p0, p1, p2, p3); }
    public static void glVertexAttribP1uiv(int p0, int p1, boolean p2, int[] p3) { call("glVertexAttribP1uiv", p0, p1, p2, p3); }
    public static void glVertexAttribP2uiv(int p0, int p1, boolean p2, int[] p3) { call("glVertexAttribP2uiv", p0, p1, p2, p3); }
    public static void glVertexAttribP3uiv(int p0, int p1, boolean p2, int[] p3) { call("glVertexAttribP3uiv", p0, p1, p2, p3); }
    public static void glVertexAttribP4uiv(int p0, int p1, boolean p2, int[] p3) { call("glVertexAttribP4uiv", p0, p1, p2, p3); }
    public static int glGenVertexArrays() { call("glGenVertexArrays"); return GlProgramRuntime.intResult; }
    public static void glGenVertexArrays(java.nio.IntBuffer arrays) { call("glGenVertexArrays", arrays); }
    public static void nglGenVertexArrays(int count, long arrays) { call("nglGenVertexArrays", count, arrays); }
    public static void glBindVertexArray(int array) { call("glBindVertexArray", array); }
    public static boolean glIsVertexArray(int array) { call("glIsVertexArray", array); return GlProgramRuntime.intResult != 0; }
    public static void glDeleteVertexArrays(int array) { call("glDeleteVertexArrays", array); }
    public static void glDeleteVertexArrays(java.nio.IntBuffer arrays) { call("glDeleteVertexArrays", arrays); }
    public static void nglDeleteVertexArrays(int count, long arrays) { call("nglDeleteVertexArrays", count, arrays); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) { call("glVertexAttribPointer", index, size, type, normalized, stride, offset); }
    public static void nglVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) { call("nglVertexAttribPointer", index, size, type, normalized, stride, offset); }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, long offset) { call("glVertexAttribIPointer", index, size, type, stride, offset); }
    public static void nglVertexAttribIPointer(int index, int size, int type, int stride, long offset) { call("nglVertexAttribIPointer", index, size, type, stride, offset); }
    public static void glEnableVertexAttribArray(int index) { call("glEnableVertexAttribArray", index); }
    public static void glDisableVertexAttribArray(int index) { call("glDisableVertexAttribArray", index); }
    public static void glVertexAttribDivisor(int index, int divisor) { call("glVertexAttribDivisor", index, divisor); }
    public static void glVertexBindingDivisor(int bindingindex, int divisor) { call("glVertexBindingDivisor", bindingindex, divisor); }
    public static void glDrawArrays(int mode, int first, int count) { call("glDrawArrays", mode, first, count); }
    public static void glDrawArraysInstanced(int mode, int first, int count, int instances) { call("glDrawArraysInstanced", mode, first, count, instances); }
    public static void glDrawElements(int mode, int count, int type, long indices) { call("glDrawElements", mode, count, type, indices); }
    public static void nglDrawElements(int mode, int count, int type, long indices) { call("nglDrawElements", mode, count, type, indices); }
    public static void glDrawElementsInstanced(int mode, int count, int type, long indices, int instances) { call("glDrawElementsInstanced", mode, count, type, indices, instances); }
    public static void nglDrawElementsInstanced(int mode, int count, int type, long indices, int instances) { call("nglDrawElementsInstanced", mode, count, type, indices, instances); }
    public static void glDrawElementsBaseVertex(int mode, int count, int type, long indices, int baseVertex) { call("glDrawElementsBaseVertex", mode, count, type, indices, baseVertex); }
    public static void nglDrawElementsBaseVertex(int mode, int count, int type, long indices, int baseVertex) { call("nglDrawElementsBaseVertex", mode, count, type, indices, baseVertex); }
    public static void glDrawElementsInstancedBaseVertex(int mode, int count, int type, long indices, int instances, int baseVertex) { call("glDrawElementsInstancedBaseVertex", mode, count, type, indices, instances, baseVertex); }
    public static void nglDrawElementsInstancedBaseVertex(int mode, int count, int type, long indices, int instances, int baseVertex) { call("nglDrawElementsInstancedBaseVertex", mode, count, type, indices, instances, baseVertex); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, java.nio.ByteBuffer data) { call("glVertexAttribPointer", index, size, type, normalized, stride, data); }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, java.nio.ByteBuffer data) { call("glVertexAttribIPointer", index, size, type, stride, data); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, java.nio.ShortBuffer data) { call("glVertexAttribPointer", index, size, type, normalized, stride, data); }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, java.nio.ShortBuffer data) { call("glVertexAttribIPointer", index, size, type, stride, data); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, java.nio.IntBuffer data) { call("glVertexAttribPointer", index, size, type, normalized, stride, data); }
    public static void glVertexAttribIPointer(int index, int size, int type, int stride, java.nio.IntBuffer data) { call("glVertexAttribIPointer", index, size, type, stride, data); }
    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, java.nio.FloatBuffer data) { call("glVertexAttribPointer", index, size, type, normalized, stride, data); }
    public static void glDrawElements(int mode, int type, java.nio.ByteBuffer indices) { call("glDrawElements", mode, type, indices); }
    public static void glDrawElements(int mode, java.nio.ByteBuffer indices) { call("glDrawElements", mode, indices); }
    public static void glDrawElements(int mode, java.nio.ShortBuffer indices) { call("glDrawElements", mode, indices); }
    public static void glDrawElements(int mode, java.nio.IntBuffer indices) { call("glDrawElements", mode, indices); }
    public static void glDrawElementsInstanced(int mode, int type, java.nio.ByteBuffer indices, int instances) { call("glDrawElementsInstanced", mode, type, indices, instances); }
    public static void glDrawElementsInstanced(int mode, java.nio.ByteBuffer indices, int instances) { call("glDrawElementsInstanced", mode, indices, instances); }
    public static void glDrawElementsInstanced(int mode, java.nio.ShortBuffer indices, int instances) { call("glDrawElementsInstanced", mode, indices, instances); }
    public static void glDrawElementsInstanced(int mode, java.nio.IntBuffer indices, int instances) { call("glDrawElementsInstanced", mode, indices, instances); }
    public static void glDrawElementsBaseVertex(int mode, int type, java.nio.ByteBuffer indices, int baseVertex) { call("glDrawElementsBaseVertex", mode, type, indices, baseVertex); }
    public static void glDrawElementsBaseVertex(int mode, java.nio.ByteBuffer indices, int baseVertex) { call("glDrawElementsBaseVertex", mode, indices, baseVertex); }
    public static void glDrawElementsBaseVertex(int mode, java.nio.ShortBuffer indices, int baseVertex) { call("glDrawElementsBaseVertex", mode, indices, baseVertex); }
    public static void glDrawElementsBaseVertex(int mode, java.nio.IntBuffer indices, int baseVertex) { call("glDrawElementsBaseVertex", mode, indices, baseVertex); }
    public static void glDrawElementsInstancedBaseVertex(int mode, int type, java.nio.ByteBuffer indices, int instances, int baseVertex) { call("glDrawElementsInstancedBaseVertex", mode, type, indices, instances, baseVertex); }
    public static void glDrawElementsInstancedBaseVertex(int mode, java.nio.ByteBuffer indices, int instances, int baseVertex) { call("glDrawElementsInstancedBaseVertex", mode, indices, instances, baseVertex); }
    public static void glDrawElementsInstancedBaseVertex(int mode, java.nio.ShortBuffer indices, int instances, int baseVertex) { call("glDrawElementsInstancedBaseVertex", mode, indices, instances, baseVertex); }
    public static void glDrawElementsInstancedBaseVertex(int mode, java.nio.IntBuffer indices, int instances, int baseVertex) { call("glDrawElementsInstancedBaseVertex", mode, indices, instances, baseVertex); }
    public static void glDrawRangeElements(int mode, int start, int end, int count, int type, long indices) { call("glDrawRangeElements", mode, start, end, count, type, indices); }
    public static void nglDrawRangeElements(int mode, int start, int end, int count, int type, long indices) { call("nglDrawRangeElements", mode, start, end, count, type, indices); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, int count, int type, long indices, int baseVertex) { call("glDrawRangeElementsBaseVertex", mode, start, end, count, type, indices, baseVertex); }
    public static void nglDrawRangeElementsBaseVertex(int mode, int start, int end, int count, int type, long indices, int baseVertex) { call("nglDrawRangeElementsBaseVertex", mode, start, end, count, type, indices, baseVertex); }
    public static void glDrawRangeElements(int mode, int start, int end, int type, java.nio.ByteBuffer indices) { call("glDrawRangeElements", mode, start, end, type, indices); }
    public static void glDrawRangeElements(int mode, int start, int end, java.nio.ByteBuffer indices) { call("glDrawRangeElements", mode, start, end, indices); }
    public static void glDrawRangeElements(int mode, int start, int end, java.nio.ShortBuffer indices) { call("glDrawRangeElements", mode, start, end, indices); }
    public static void glDrawRangeElements(int mode, int start, int end, java.nio.IntBuffer indices) { call("glDrawRangeElements", mode, start, end, indices); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, int type, java.nio.ByteBuffer indices, int baseVertex) { call("glDrawRangeElementsBaseVertex", mode, start, end, type, indices, baseVertex); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, java.nio.ByteBuffer indices, int baseVertex) { call("glDrawRangeElementsBaseVertex", mode, start, end, indices, baseVertex); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, java.nio.ShortBuffer indices, int baseVertex) { call("glDrawRangeElementsBaseVertex", mode, start, end, indices, baseVertex); }
    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, java.nio.IntBuffer indices, int baseVertex) { call("glDrawRangeElementsBaseVertex", mode, start, end, indices, baseVertex); }
    public static void glMultiDrawArrays(int mode, java.nio.IntBuffer first, java.nio.IntBuffer count) { call("glMultiDrawArrays", mode, first, count); }
    public static void glMultiDrawArrays(int mode, int[] first, int[] count) { call("glMultiDrawArrays", mode, first, count); }
    public static void nglMultiDrawArrays(int mode, long first, long count, int drawcount) { call("nglMultiDrawArrays", mode, first, count, drawcount); }
    public static void glMultiDrawElements(int mode, java.nio.IntBuffer count, int type, org.lwjgl.PointerBuffer indices) { call("glMultiDrawElements", mode, count, type, indices); }
    public static void glMultiDrawElements(int mode, int[] count, int type, org.lwjgl.PointerBuffer indices) { call("glMultiDrawElements", mode, count, type, indices); }
    public static void nglMultiDrawElements(int mode, long count, int type, long indices, int drawcount) { call("nglMultiDrawElements", mode, count, type, indices, drawcount); }
    public static void glMultiDrawElementsBaseVertex(int mode, java.nio.IntBuffer count, int type, org.lwjgl.PointerBuffer indices, java.nio.IntBuffer basevertex) { call("glMultiDrawElementsBaseVertex", mode, count, type, indices, basevertex); }
    public static void glMultiDrawElementsBaseVertex(int mode, int[] count, int type, org.lwjgl.PointerBuffer indices, int[] basevertex) { call("glMultiDrawElementsBaseVertex", mode, count, type, indices, basevertex); }
    public static void nglMultiDrawElementsBaseVertex(int mode, long count, int type, long indices, int drawcount, long basevertex) { call("nglMultiDrawElementsBaseVertex", mode, count, type, indices, drawcount, basevertex); }
    public static void glPointParameterf(int pname, float param) { call("glPointParameterf", pname, param); }
    public static void glPointParameteri(int pname, int param) { call("glPointParameteri", pname, param); }
    public static void glPointParameterfv(int pname, java.nio.FloatBuffer params) { call("glPointParameterfv", pname, params); }
    public static void glPointParameterfv(int pname, float[] params) { call("glPointParameterfv", pname, params); }
    public static void nglPointParameterfv(int pname, long params) { call("nglPointParameterfv", pname, params); }
    public static void glPointParameteriv(int pname, java.nio.IntBuffer params) { call("glPointParameteriv", pname, params); }
    public static void glPointParameteriv(int pname, int[] params) { call("glPointParameteriv", pname, params); }
    public static void nglPointParameteriv(int pname, long params) { call("nglPointParameteriv", pname, params); }
    public static void glGetMultisamplefv(int pname, int index, java.nio.FloatBuffer val) { call("glGetMultisamplefv", pname, index, val); }
    public static void glGetMultisamplefv(int pname, int index, float[] val) { call("glGetMultisamplefv", pname, index, val); }
    public static void nglGetMultisamplefv(int pname, int index, long val) { call("nglGetMultisamplefv", pname, index, val); }
    public static float glGetMultisamplef(int pname, int index) { call("glGetMultisamplef", pname, index); return FLOAT_RESULT; }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, long pixels) { call("glReadPixels", x, y, width, height, format, type, pixels); }
    public static void nglReadPixels(int x, int y, int width, int height, int format, int type, long pixels) { call("nglReadPixels", x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, java.nio.IntBuffer pixels) { call("glReadPixels", x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, java.nio.ShortBuffer pixels) { call("glReadPixels", x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, int[] pixels) { call("glReadPixels", x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, short[] pixels) { call("glReadPixels", x, y, width, height, format, type, pixels); }
    public static void glReadPixels(int x, int y, int width, int height, int format, int type, float[] pixels) { call("glReadPixels", x, y, width, height, format, type, pixels); }
    public static int glGenQueries() { call("glGenQueries"); return GlProgramRuntime.intResult; }
    public static void glGenQueries(java.nio.IntBuffer ids) { call("glGenQueries", ids); }
    public static void glGenQueries(int[] ids) { call("glGenQueries", ids); }
    public static void nglGenQueries(int n, long ids) { call("nglGenQueries", n, ids); }
    public static void glDeleteQueries(int id) { call("glDeleteQueries", id); }
    public static void glDeleteQueries(java.nio.IntBuffer ids) { call("glDeleteQueries", ids); }
    public static void glDeleteQueries(int[] ids) { call("glDeleteQueries", ids); }
    public static void nglDeleteQueries(int n, long ids) { call("nglDeleteQueries", n, ids); }
    public static boolean glIsQuery(int id) { call("glIsQuery", id); return GlProgramRuntime.intResult != 0; }
    public static void glBeginQuery(int target, int id) { call("glBeginQuery", target, id); }
    public static void glEndQuery(int target) { call("glEndQuery", target); }
    public static void glQueryCounter(int id, int target) { call("glQueryCounter", id, target); }
    public static int glGetQueryi(int target, int pname) { call("glGetQueryi", target, pname); return GlProgramRuntime.intResult; }
    public static void glGetQueryiv(int target, int pname, java.nio.IntBuffer params) { call("glGetQueryiv", target, pname, params); }
    public static void glGetQueryiv(int target, int pname, int[] params) { call("glGetQueryiv", target, pname, params); }
    public static void nglGetQueryiv(int target, int pname, long params) { call("nglGetQueryiv", target, pname, params); }
    public static int glGetQueryObjecti(int id, int pname) { call("glGetQueryObjecti", id, pname); return GlProgramRuntime.intResult; }
    public static void glGetQueryObjectiv(int id, int pname, java.nio.IntBuffer params) { call("glGetQueryObjectiv", id, pname, params); }
    public static void glGetQueryObjectiv(int id, int pname, int[] params) { call("glGetQueryObjectiv", id, pname, params); }
    public static void glGetQueryObjectiv(int id, int pname, long params) { call("glGetQueryObjectiv", id, pname, params); }
    public static void nglGetQueryObjectiv(int id, int pname, long params) { call("nglGetQueryObjectiv", id, pname, params); }
    public static int glGetQueryObjectui(int id, int pname) { call("glGetQueryObjectui", id, pname); return GlProgramRuntime.intResult; }
    public static void glGetQueryObjectuiv(int id, int pname, java.nio.IntBuffer params) { call("glGetQueryObjectuiv", id, pname, params); }
    public static void glGetQueryObjectuiv(int id, int pname, int[] params) { call("glGetQueryObjectuiv", id, pname, params); }
    public static void glGetQueryObjectuiv(int id, int pname, long params) { call("glGetQueryObjectuiv", id, pname, params); }
    public static void nglGetQueryObjectuiv(int id, int pname, long params) { call("nglGetQueryObjectuiv", id, pname, params); }
    public static long glGetQueryObjecti64(int id, int pname) { call("glGetQueryObjecti64", id, pname); return GlProgramRuntime.longResult; }
    public static void glGetQueryObjecti64v(int id, int pname, java.nio.LongBuffer params) { call("glGetQueryObjecti64v", id, pname, params); }
    public static void glGetQueryObjecti64v(int id, int pname, long[] params) { call("glGetQueryObjecti64v", id, pname, params); }
    public static void glGetQueryObjecti64v(int id, int pname, long params) { call("glGetQueryObjecti64v", id, pname, params); }
    public static void nglGetQueryObjecti64v(int id, int pname, long params) { call("nglGetQueryObjecti64v", id, pname, params); }
    public static long glGetQueryObjectui64(int id, int pname) { call("glGetQueryObjectui64", id, pname); return GlProgramRuntime.longResult; }
    public static void glGetQueryObjectui64v(int id, int pname, java.nio.LongBuffer params) { call("glGetQueryObjectui64v", id, pname, params); }
    public static void glGetQueryObjectui64v(int id, int pname, long[] params) { call("glGetQueryObjectui64v", id, pname, params); }
    public static void glGetQueryObjectui64v(int id, int pname, long params) { call("glGetQueryObjectui64v", id, pname, params); }
    public static void nglGetQueryObjectui64v(int id, int pname, long params) { call("nglGetQueryObjectui64v", id, pname, params); }
    public static long nglGetString(int name) { call("nglGetString", name); return GlProgramRuntime.longResult; }
    public static void glGenVertexArrays(int[] arrays) { call("glGenVertexArrays", arrays); }
    public static void glDeleteVertexArrays(int[] arrays) { call("glDeleteVertexArrays", arrays); }
    public static long glFenceSync(int condition, int flags) { call("glFenceSync", condition, flags); return GlProgramRuntime.longResult; }
    public static int glClientWaitSync(long sync, int flags, long timeout) { call("glClientWaitSync", sync, flags, timeout); return GlProgramRuntime.intResult; }
    public static int nglClientWaitSync(long sync, int flags, long timeout) { call("nglClientWaitSync", sync, flags, timeout); return GlProgramRuntime.intResult; }
    public static void glWaitSync(long sync, int flags, long timeout) { call("glWaitSync", sync, flags, timeout); }
    public static void nglWaitSync(long sync, int flags, long timeout) { call("nglWaitSync", sync, flags, timeout); }
    public static void nglDeleteSync(long sync) { call("nglDeleteSync", sync); }
    public static boolean nglIsSync(long sync) { call("nglIsSync", sync); return GlProgramRuntime.intResult != 0; }
    public static void glDeleteSync(long sync) { call("glDeleteSync", sync); }
    public static boolean glIsSync(long sync) { call("glIsSync", sync); return GlProgramRuntime.intResult != 0; }
    public static void glGetSynciv(long sync, int pname, java.nio.IntBuffer length, java.nio.IntBuffer values) { call("glGetSynciv", sync, pname, length, values); }
    public static void glGetSynciv(long sync, int pname, int[] length, int[] values) { call("glGetSynciv", sync, pname, length, values); }
    public static void nglGetSynciv(long sync, int pname, int bufSize, long length, long values) { call("nglGetSynciv", sync, pname, bufSize, length, values); }
    public static int glGetSynci(long sync, int pname, java.nio.IntBuffer length) { call("glGetSynci", sync, pname, length); return GlProgramRuntime.intResult; }
    public static void glFlush() { call("glFlush"); }
    public static void glFinish() { call("glFinish"); }
    public static String glGetString(int name) { call("glGetString", name); return GlProgramRuntime.stringResult; }
    public static void glStencilFuncSeparate(int face, int function, int reference, int mask) { call("glStencilFuncSeparate", face, function, reference, mask); }
    public static void glStencilMaskSeparate(int face, int mask) { call("glStencilMaskSeparate", face, mask); }
    public static void glStencilOpSeparate(int face, int fail, int depthFail, int pass) { call("glStencilOpSeparate", face, fail, depthFail, pass); }
    public static int glGenSamplers() { call("glGenSamplers"); return GlProgramRuntime.intResult; }
    public static void glGenSamplers(java.nio.IntBuffer names) { call("glGenSamplers", names); }
    public static void glGenSamplers(int[] names) { call("glGenSamplers", names); }
    public static void nglGenSamplers(int count, long names) { call("nglGenSamplers", count, names); }
    public static void glDeleteSamplers(int sampler) { call("glDeleteSamplers", sampler); }
    public static void glDeleteSamplers(java.nio.IntBuffer names) { call("glDeleteSamplers", names); }
    public static void glDeleteSamplers(int[] names) { call("glDeleteSamplers", names); }
    public static void nglDeleteSamplers(int count, long names) { call("nglDeleteSamplers", count, names); }
    public static boolean glIsSampler(int sampler) { call("glIsSampler", sampler); return GlProgramRuntime.intResult != 0; }
    public static void glBindSampler(int unit, int sampler) { call("glBindSampler", unit, sampler); }
    public static void glSamplerParameteri(int sampler, int pname, int param) { call("glSamplerParameteri", sampler, pname, param); }
    public static void glSamplerParameterf(int sampler, int pname, float param) { call("glSamplerParameterf", sampler, pname, param); }
    public static void glSamplerParameteriv(int sampler, int pname, java.nio.IntBuffer params) { call("glSamplerParameteriv", sampler, pname, params); }
    public static void glSamplerParameteriv(int sampler, int pname, int[] params) { call("glSamplerParameteriv", sampler, pname, params); }
    public static void nglSamplerParameteriv(int sampler, int pname, long params) { call("nglSamplerParameteriv", sampler, pname, params); }
    public static void glSamplerParameterfv(int sampler, int pname, java.nio.FloatBuffer params) { call("glSamplerParameterfv", sampler, pname, params); }
    public static void glSamplerParameterfv(int sampler, int pname, float[] params) { call("glSamplerParameterfv", sampler, pname, params); }
    public static void nglSamplerParameterfv(int sampler, int pname, long params) { call("nglSamplerParameterfv", sampler, pname, params); }
    public static void glSamplerParameterIiv(int sampler, int pname, java.nio.IntBuffer params) { call("glSamplerParameterIiv", sampler, pname, params); }
    public static void glSamplerParameterIiv(int sampler, int pname, int[] params) { call("glSamplerParameterIiv", sampler, pname, params); }
    public static void nglSamplerParameterIiv(int sampler, int pname, long params) { call("nglSamplerParameterIiv", sampler, pname, params); }
    public static void glSamplerParameterIuiv(int sampler, int pname, java.nio.IntBuffer params) { call("glSamplerParameterIuiv", sampler, pname, params); }
    public static void glSamplerParameterIuiv(int sampler, int pname, int[] params) { call("glSamplerParameterIuiv", sampler, pname, params); }
    public static void nglSamplerParameterIuiv(int sampler, int pname, long params) { call("nglSamplerParameterIuiv", sampler, pname, params); }
    public static void glGetSamplerParameteriv(int sampler, int pname, java.nio.IntBuffer params) { call("glGetSamplerParameteriv", sampler, pname, params); }
    public static void glGetSamplerParameteriv(int sampler, int pname, int[] params) { call("glGetSamplerParameteriv", sampler, pname, params); }
    public static void nglGetSamplerParameteriv(int sampler, int pname, long params) { call("nglGetSamplerParameteriv", sampler, pname, params); }
    public static int glGetSamplerParameteri(int sampler, int pname) { call("glGetSamplerParameteri", sampler, pname); return GlProgramRuntime.intResult; }
    public static void glGetSamplerParameterfv(int sampler, int pname, java.nio.FloatBuffer params) { call("glGetSamplerParameterfv", sampler, pname, params); }
    public static void glGetSamplerParameterfv(int sampler, int pname, float[] params) { call("glGetSamplerParameterfv", sampler, pname, params); }
    public static void nglGetSamplerParameterfv(int sampler, int pname, long params) { call("nglGetSamplerParameterfv", sampler, pname, params); }
    public static float glGetSamplerParameterf(int sampler, int pname) { call("glGetSamplerParameterf", sampler, pname); return FLOAT_RESULT; }
    public static void glGetSamplerParameterIiv(int sampler, int pname, java.nio.IntBuffer params) { call("glGetSamplerParameterIiv", sampler, pname, params); }
    public static void glGetSamplerParameterIiv(int sampler, int pname, int[] params) { call("glGetSamplerParameterIiv", sampler, pname, params); }
    public static void nglGetSamplerParameterIiv(int sampler, int pname, long params) { call("nglGetSamplerParameterIiv", sampler, pname, params); }
    public static int glGetSamplerParameterIi(int sampler, int pname) { call("glGetSamplerParameterIi", sampler, pname); return GlProgramRuntime.intResult; }
    public static void glGetSamplerParameterIuiv(int sampler, int pname, java.nio.IntBuffer params) { call("glGetSamplerParameterIuiv", sampler, pname, params); }
    public static void glGetSamplerParameterIuiv(int sampler, int pname, int[] params) { call("glGetSamplerParameterIuiv", sampler, pname, params); }
    public static void nglGetSamplerParameterIuiv(int sampler, int pname, long params) { call("nglGetSamplerParameterIuiv", sampler, pname, params); }
    public static int glGetSamplerParameterIui(int sampler, int pname) { call("glGetSamplerParameterIui", sampler, pname); return GlProgramRuntime.intResult; }
    static boolean allowedDuringPrimitive(String name) { return true; }
    public static void glBeginConditionalRender(int id, int mode) { call("glBeginConditionalRender", id, mode); }
    public static void glEndConditionalRender() { call("glEndConditionalRender"); }
    public static void glBeginTransformFeedback(int mode) { call("glBeginTransformFeedback", mode); }
    public static void glEndTransformFeedback() { call("glEndTransformFeedback"); }
    public static void nglTransformFeedbackVaryings(int program, int count, long names, int mode) { call("nglTransformFeedbackVaryings", program, count, names, mode); }
    public static void glTransformFeedbackVaryings(int program, org.lwjgl.PointerBuffer names, int mode) { call("glTransformFeedbackVaryings", program, names, mode); }
    public static void glTransformFeedbackVaryings(int program, CharSequence[] names, int mode) { call("glTransformFeedbackVaryings", program, names, mode); }
    public static void glTransformFeedbackVaryings(int program, CharSequence names, int mode) { call("glTransformFeedbackVaryings", program, names, mode); }
    public static void nglGetTransformFeedbackVarying(int program, int index, int capacity, long length, long size, long type, long name) { call("nglGetTransformFeedbackVarying", program, index, capacity, length, size, type, name); }
    public static void glGetTransformFeedbackVarying(int program, int index, java.nio.IntBuffer length, java.nio.IntBuffer size, java.nio.IntBuffer type, java.nio.ByteBuffer name) { call("glGetTransformFeedbackVarying", program, index, length, size, type, name); }
    public static void glGetTransformFeedbackVarying(int program, int index, int[] length, int[] size, int[] type, java.nio.ByteBuffer name) { call("glGetTransformFeedbackVarying", program, index, length, size, type, name); }
    public static String glGetTransformFeedbackVarying(int program, int index, int capacity, java.nio.IntBuffer size, java.nio.IntBuffer type) { call("glGetTransformFeedbackVarying", program, index, capacity, size, type); return GlProgramRuntime.stringResult; }
    public static String glGetTransformFeedbackVarying(int program, int index, java.nio.IntBuffer size, java.nio.IntBuffer type) { call("glGetTransformFeedbackVarying", program, index, size, type); return GlProgramRuntime.stringResult; }
    public static void glTexImage2DMultisample(int target, int samples, int internal, int width, int height, boolean fixed) { call("glTexImage2DMultisample", target, samples, internal, width, height, fixed); }
    public static void glTexImage3DMultisample(int target, int samples, int internal, int width, int height, int depth, boolean fixed) { call("glTexImage3DMultisample", target, samples, internal, width, height, depth, fixed); }
    public static void glBegin(int mode) { call("glBegin", mode); }
    public static void glEnd() { call("glEnd"); }
    public static void glVertex2f(float x, float y) { call("glVertex2f", x, y); }
    public static void glVertex3f(float x, float y, float z) { call("glVertex3f", x, y, z); }
    public static void glVertex4f(float x, float y, float z, float w) { call("glVertex4f", x, y, z, w); }
    public static void glVertex2d(double x, double y) { call("glVertex2d", x, y); }
    public static void glVertex3d(double x, double y, double z) { call("glVertex3d", x, y, z); }
    public static void glVertex2i(int x, int y) { call("glVertex2i", x, y); }
    public static void glColor3f(float r, float g, float b) { call("glColor3f", r, g, b); }
    public static void glColor4f(float r, float g, float b, float a) { call("glColor4f", r, g, b, a); }
    public static void glNormal3f(float x, float y, float z) { call("glNormal3f", x, y, z); }
    public static void glTexCoord2f(float s, float t) { call("glTexCoord2f", s, t); }
    public static void glTexCoord2d(double s, double t) { call("glTexCoord2d", s, t); }
    public static void glShadeModel(int mode) { call("glShadeModel", mode); }
    public static void glAlphaFunc(int function, float reference) { call("glAlphaFunc", function, reference); }
    public static void glTexEnvi(int target, int pname, int value) { call("glTexEnvi", target, pname, value); }
    public static void glFogf(int pname, float value) { call("glFogf", pname, value); }
    public static void glFogi(int pname, int value) { call("glFogi", pname, value); }
    public static int glGenLists(int count) { call("glGenLists", count); return GlProgramRuntime.intResult; }
    public static void glNewList(int id, int mode) { call("glNewList", id, mode); }
    public static void glEndList() { call("glEndList"); }
    public static void glCallList(int id) { call("glCallList", id); }
    public static boolean glIsList(int id) { call("glIsList", id); return GlProgramRuntime.intResult != 0; }
    public static void glDeleteLists(int id, int count) { call("glDeleteLists", id, count); }
    public static void glMatrixMode(int mode) { call("glMatrixMode", mode); }
    public static void glPushMatrix() { call("glPushMatrix"); }
    public static void glPopMatrix() { call("glPopMatrix"); }
    public static void glLoadIdentity() { call("glLoadIdentity"); }
    public static void glOrtho(double left, double right, double bottom, double top, double zNear, double zFar) { call("glOrtho", left, right, bottom, top, zNear, zFar); }
    public static void glTranslatef(float x, float y, float z) { call("glTranslatef", x, y, z); }
    public static void glTranslated(double x, double y, double z) { call("glTranslated", x, y, z); }
    public static void glScalef(float x, float y, float z) { call("glScalef", x, y, z); }
    public static void glScaled(double x, double y, double z) { call("glScaled", x, y, z); }
    public static void glRotatef(float angle, float x, float y, float z) { call("glRotatef", angle, x, y, z); }
    public static void glRotated(double angle, double x, double y, double z) { call("glRotated", angle, x, y, z); }
    public static void glMultMatrixf(java.nio.FloatBuffer matrix) { call("glMultMatrixf", matrix); }
    public static void glLoadMatrixf(java.nio.FloatBuffer matrix) { call("glLoadMatrixf", matrix); }
    public static void glPushDebugGroup(int source, int id, CharSequence message) { call("glPushDebugGroup", source, id, message); }
    public static void glPushDebugGroup(int source, int id, java.nio.ByteBuffer message) { call("glPushDebugGroup", source, id, message); }
    public static void glPopDebugGroup() { call("glPopDebugGroup"); }
    public static void glDebugMessageCallback(org.lwjgl.opengl.GLDebugMessageCallbackI callback, long userParam) { call("glDebugMessageCallback", callback, userParam); }
}
