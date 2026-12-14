package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import org.apache.logging.log4j.LogManager;

/** Compiled against the real production dispatch, not a copy of its implementation. */
public final class DispatchRegressionTest {
    private static int assertions;
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        RenderSystem.onRenderThread = true;
        Renderer.ready = true;
        GlCompatRuntime.present = false;
        GlCompatFunctions.fail = false;
        var bind = GlCallsiteDispatch.diagnostics("glBindFramebuffer");
        var status = GlCallsiteDispatch.diagnostics("glCheckFramebufferStatus");
        GlCallsiteDispatch.glBindFramebuffer(17, 23);
        check(GlCallsiteDispatch.glCheckFramebufferStatus(19) == 0x8CD5, "status return preserved");
        delta(bind, "glBindFramebuffer", 1, 1, 0, 0, 0);
        delta(status, "glCheckFramebufferStatus", 1, 1, 0, 0, 0);
        check(GlCompatFunctions.lastFramebuffer == 23, "bind argument preserved");
        check(GlCompatFunctions.lastTarget == 19, "status argument preserved");

        // Provider absence must not hide dispatch entry/rejection counters.
        bind = GlCallsiteDispatch.diagnostics("glBindFramebuffer");
        status = GlCallsiteDispatch.diagnostics("glCheckFramebufferStatus");
        int errors = VRenderSystem.getCompatState().errors().count;
        int warnings = LogManager.LOGGER.warnings;
        RenderSystem.onRenderThread = false;
        for (int i = 0; i < 3; i++) {
            GlCallsiteDispatch.glBindFramebuffer(17, 23);
            check(GlCallsiteDispatch.glCheckFramebufferStatus(17) == 0, "wrong thread status returns zero");
        }
        delta(bind, "glBindFramebuffer", 3, 0, 3, 0, 0);
        delta(status, "glCheckFramebufferStatus", 3, 0, 3, 0, 0);
        check(VRenderSystem.getCompatState().errors().count == errors, "wrong thread does not mutate render-owned state");
        check(LogManager.LOGGER.warnings == warnings + 2, "provider-free rejection logs deduplicate per fixed function");
        check(GlCompatRuntime.lookups >= 6, "provider absence was actually exercised");

        GlCompatRuntime.present = true;
        var providerDiagnostics = GlCompatRuntime.provider().diagnostics();
        int wrongThread = providerDiagnostics.wrongThread;
        GlCallsiteDispatch.glBindFramebuffer(17, 23);
        check(providerDiagnostics.wrongThread == wrongThread + 1, "provider diagnostics preserved when present");
        GlCompatRuntime.present = false;

        RenderSystem.onRenderThread = true;
        Renderer.ready = false;
        bind = GlCallsiteDispatch.diagnostics("glBindFramebuffer");
        status = GlCallsiteDispatch.diagnostics("glCheckFramebufferStatus");
        errors = VRenderSystem.getCompatState().errors().count;
        GlCallsiteDispatch.glBindFramebuffer(17, 23);
        check(GlCallsiteDispatch.glCheckFramebufferStatus(17) == 0, "renderer absent status returns zero");
        delta(bind, "glBindFramebuffer", 1, 0, 0, 1, 0);
        delta(status, "glCheckFramebufferStatus", 1, 0, 0, 1, 0);
        check(VRenderSystem.getCompatState().errors().count == errors + 2, "renderer rejections record errors");

        Renderer.ready = true;
        GlCompatFunctions.fail = true;
        bind = GlCallsiteDispatch.diagnostics("glBindFramebuffer");
        status = GlCallsiteDispatch.diagnostics("glCheckFramebufferStatus");
        int logged = LogManager.LOGGER.errors;
        errors = VRenderSystem.getCompatState().errors().count;
        for (int i = 0; i < 3; i++) {
            GlCallsiteDispatch.glBindFramebuffer(17, 23);
            check(GlCallsiteDispatch.glCheckFramebufferStatus(17) == 0, "fault status returns zero");
        }
        delta(bind, "glBindFramebuffer", 3, 0, 0, 0, 3);
        delta(status, "glCheckFramebufferStatus", 3, 0, 0, 0, 3);
        check(LogManager.LOGGER.errors == logged + 2, "fault logs deduplicate per fixed function");
        check(VRenderSystem.getCompatState().errors().count == errors + 6, "all faults record errors, not just first");
        GlCompatFunctions.fail = false;
        try {
            GlCallsiteDispatch.diagnostics("glUnknown");
            throw new AssertionError("unknown diagnostics function accepted");
        } catch (IllegalArgumentException expected) { assertions++; }
        testScissorPolicy();
        testAllStrictServices();
        testCapabilities();
        System.out.println("PASS real dispatch: " + assertions + " assertions (snapshot deltas, no reset)");
    }
    private static void testScissorPolicy() {
        RenderSystem.onRenderThread = true; Renderer.ready = true; GlCompatFunctions.fail = false;
        var before = GlCallsiteDispatch.diagnostics("glScissor");
        GlCallsiteDispatch.glScissor(1, 2, 3, 4);
        delta(before, "glScissor", 1, 1, 0, 0, 0);
        check(GlCompatFunctions.lastX == 1 && GlCompatFunctions.lastY == 2 && GlCompatFunctions.lastWidth == 3
                && GlCompatFunctions.lastHeight == 4, "real scissor coordinates preserved");
        RenderSystem.onRenderThread = false; GlCompatRuntime.present = false;
        before = GlCallsiteDispatch.diagnostics("glScissor");
        int errors = VRenderSystem.getCompatState().errors().count;
        int warnings = LogManager.LOGGER.warnings;
        GlCallsiteDispatch.glScissor(1, 2, 3, 4); GlCallsiteDispatch.glScissor(1, 2, 3, 4);
        delta(before, "glScissor", 2, 0, 2, 0, 0);
        check(VRenderSystem.getCompatState().errors().count == errors, "wrong-thread scissor avoids render-owned mutation");
        check(LogManager.LOGGER.warnings == warnings + 1, "provider-free scissor rejection log deduplicates");
        RenderSystem.onRenderThread = true; Renderer.ready = false;
        before = GlCallsiteDispatch.diagnostics("glScissor");
        errors = VRenderSystem.getCompatState().errors().count;
        GlCallsiteDispatch.glScissor(1, 2, 3, 4); GlCallsiteDispatch.glScissor(1, 2, 3, 4);
        delta(before, "glScissor", 2, 0, 0, 2, 0);
        check(VRenderSystem.getCompatState().errors().count == errors + 2, "unready scissor errors counted");
        Renderer.ready = true; GlCompatFunctions.fail = true;
        before = GlCallsiteDispatch.diagnostics("glScissor");
        errors = VRenderSystem.getCompatState().errors().count;
        int logs = LogManager.LOGGER.errors;
        GlCallsiteDispatch.glScissor(1, 2, 3, 4); GlCallsiteDispatch.glScissor(1, 2, 3, 4);
        delta(before, "glScissor", 2, 0, 0, 0, 2);
        check(VRenderSystem.getCompatState().errors().count == errors + 2, "scissor faults record every error");
        check(LogManager.LOGGER.errors == logs + 1, "scissor fault log deduplicates");
        GlCompatFunctions.fail = false;
    }

    private static void testAllStrictServices() {
        RenderSystem.onRenderThread = true; Renderer.ready = true;
        // capability/getCapabilities are pure queries (any thread, no Renderer), covered by testCapabilities.
        java.util.Set<String> legacy = java.util.Set.of("glBindFramebuffer", "glCheckFramebufferStatus", "glScissor", "capability", "getCapabilities");
        int methods = 0;
        for (var method : GlCallsiteDispatch.class.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isPublic(method.getModifiers()) || legacy.contains(method.getName())) continue;
            methods++;
            String name = method.getName();
            Class<?>[] types = method.getParameterTypes();
            // Only the FloatBuffer overload is the hand-written depth readback; the ByteBuffer one is a Core adapter.
            boolean depthRead = name.equals("glReadPixels") && types[types.length - 1] == java.nio.FloatBuffer.class;
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                Class<?> type = types[i];
                args[i] = type == byte.class ? (Object) (byte) (0x80 + i) : type == short.class ? (Object) (short) (-32768 + i)
                        : type == int.class ? 19 + i : type == long.class ? 99999999999L + i
                        : type == float.class ? (Object) (1.5f + i) : type == double.class ? (Object) (0.5 + i)
                        : type == boolean.class ? false
                        : type == CharSequence[].class ? new CharSequence[]{"uniform-a", "uniform-b"}
                        : type == CharSequence.class ? "uniform" : type == java.nio.FloatBuffer.class
                        ? java.nio.FloatBuffer.allocate(16) : type == java.nio.ByteBuffer.class
                        ? java.nio.ByteBuffer.allocate(16) : type == org.lwjgl.opengl.GLDebugMessageCallbackI.class
                        ? (org.lwjgl.opengl.GLDebugMessageCallbackI) (a, b, c, d, e, f, g) -> { }
                        : type == float[].class ? new float[]{1.25f, -2.5f}
                        : type == int[].class ? new int[]{19, -31}
                        : type == java.nio.ShortBuffer.class ? java.nio.ShortBuffer.allocate(4)
                        : type == java.nio.IntBuffer.class ? java.nio.IntBuffer.allocate(4)
                        : type == java.nio.LongBuffer.class ? java.nio.LongBuffer.allocate(4)
                        : type == java.nio.DoubleBuffer.class ? java.nio.DoubleBuffer.allocate(4)
                        : type == org.lwjgl.PointerBuffer.class ? org.lwjgl.PointerBuffer.allocateDirect(4)
                        : type == short[].class ? new short[]{19, -31}
                        : type == long[].class ? new long[]{0x123456789abcdefL, -31}
                        : type == double[].class ? new double[]{1.25, -2.5} : null;
                if (args[i] == null) throw new AssertionError("Unhandled service argument: " + type);
            }
            // Status zero is a legitimate compile/link result returned by the real service, not a dispatch fault.
            GlProgramRuntime.intResult = 0;
            GlProgramRuntime.longResult = 0;
            var before = GlCallsiteDispatch.diagnostics(name);
            Object result = invoke(method, args, null);
            delta(before, name, 1, 1, 0, 0, 0);
            if (method.getReturnType() == int.class) check(result.equals(0), name + " preserves real zero/false result");
            if (method.getReturnType() == long.class) check(result.equals(0L), name + " preserves long handle zero");
            if (method.getReturnType() == boolean.class) check(result.equals(false), name + " preserves real false result");
            if (method.getReturnType() == java.nio.ByteBuffer.class) check(result == GlCoreFunctions.MAPPED, name + " returns the service buffer");
            if (method.getReturnType() == double.class) check(result.equals(2.5d), name + " preserves the double query result");
            if (method.getReturnType() == float.class) check(result.equals(GlCoreFunctions.FLOAT_RESULT), name + " preserves the float query result");
            if (!legacy.contains(name) && !java.util.Set.of("glEnable", "glDisable", "glLogicOp").contains(name) && !depthRead) {
                check(name.equals(GlProgramRuntime.lastFunction) && java.util.Arrays.equals(args, GlProgramRuntime.lastArgs),
                        name + " forwards to the same-named service with unchanged arguments");
            }
            if (method.getReturnType() == String.class) check(result.equals(GlProgramRuntime.stringResult), name + " preserves diagnostics");
            if (method.getReturnType() == long.class) {
                GlProgramRuntime.longResult = 0x123456789abcdefL;
                before = GlCallsiteDispatch.diagnostics(name);
                check(invoke(method, args, null).equals(GlProgramRuntime.longResult), name + " preserves all 64 handle bits");
                delta(before, name, 1, 1, 0, 0, 0);
            }
            RenderSystem.onRenderThread = false;
            before = GlCallsiteDispatch.diagnostics(name);
            invoke(method, args, IllegalStateException.class);
            delta(before, name, 1, 0, 1, 0, 0);
            RenderSystem.onRenderThread = true; Renderer.ready = false;
            before = GlCallsiteDispatch.diagnostics(name);
            invoke(method, args, IllegalStateException.class);
            delta(before, name, 1, 0, 0, 1, 0);
            Renderer.ready = true;
            IllegalArgumentException fault = new IllegalArgumentException("service fixture failure: " + name);
            boolean capability = name.equals("glEnable") || name.equals("glDisable");
            boolean logic = name.equals("glLogicOp");
            if (depthRead) GlDepthReadback.failure = fault;
            else if (logic) VRenderSystem.failure = fault;
            else if (capability) GlCompatFunctions.failure = fault;
            else GlProgramRuntime.failure = fault;
            before = GlCallsiteDispatch.diagnostics(name);
            check(invoke(method, args, IllegalArgumentException.class) == fault, name + " rethrows same service fault");
            delta(before, name, 1, 0, 0, 0, 1);
            GlDepthReadback.failure = null; GlProgramRuntime.failure = null; GlCompatFunctions.failure = null; VRenderSystem.failure = null;
            if (!depthRead) {
                UnsatisfiedLinkError linkage = new UnsatisfiedLinkError("native service unavailable");
                if (logic) VRenderSystem.linkageFailure = linkage;
                else if (capability) GlCompatFunctions.linkageFailure = linkage;
                else GlProgramRuntime.linkageFailure = linkage;
                before = GlCallsiteDispatch.diagnostics(name);
                check(invoke(method, args, UnsatisfiedLinkError.class) == linkage, name + " rethrows same linkage fault");
                delta(before, name, 1, 0, 0, 0, 1);
                GlProgramRuntime.linkageFailure = null; GlCompatFunctions.linkageFailure = null; VRenderSystem.linkageFailure = null;
            }
        }
        GlProgramRuntime.intResult = 73;
        // 893 Core adapters, seventeen exact hand-written ABIs shared, plus 30 existing audited services.
        check(methods == 945, "all 945 strict services exercised: " + methods);
    }

    private static void testCapabilities() {
        // The stub's native flags are all true; the compatibility layer must answer from its own policy only.
        for (String flag : java.util.List.of("OpenGL11", "OpenGL21", "GL_ARB_shader_bit_encoding")) {
            check(GlCallsiteDispatch.capability(flag), "complete capability claimed: " + flag);
        }
        for (String flag : java.util.List.of("OpenGL30", "OpenGL31", "OpenGL32", "OpenGL33", "OpenGL40", "OpenGL43", "GL_KHR_debug", "GL_ARB_compute_shader", "", "nonsense")) {
            check(!GlCallsiteDispatch.capability(flag), "capability answered honestly: " + flag);
        }
        RenderSystem.onRenderThread = false; Renderer.ready = false;
        int errors = VRenderSystem.getCompatState().errors().count;
        check(!GlCallsiteDispatch.capability("OpenGL43"), "capability query is pure: any thread, renderer absent");
        check(VRenderSystem.getCompatState().errors().count == errors, "capability query records no GL error");
        RenderSystem.onRenderThread = true; Renderer.ready = true;

        // No native GL context exists under Vulkan: the real GL.getCapabilities() must never be reached.
        GlProgramRuntime.lastFunction = null;
        GlProgramRuntime.failure = new IllegalStateException("No GLCapabilities instance set for the current thread");
        var before = GlCallsiteDispatch.diagnostics("getCapabilities");
        org.lwjgl.opengl.GLCapabilities caps = GlCallsiteDispatch.getCapabilities();
        GlProgramRuntime.failure = null;
        delta(before, "getCapabilities", 1, 1, 0, 0, 0);
        check(caps != null && caps != org.lwjgl.opengl.GL.CURRENT, "an own capabilities object, not the driver's");
        check(GlProgramRuntime.lastFunction == null, "native GL.getCapabilities() is never called");
        try {
            for (var field : org.lwjgl.opengl.GLCapabilities.class.getDeclaredFields()) {
                field.setAccessible(true);
                Object value = field.get(caps);
                check(Boolean.FALSE.equals(value) || Long.valueOf(0L).equals(value), "empty capabilities field " + field.getName() + " = " + value);
            }
        } catch (IllegalAccessException failure) {
            throw new AssertionError(failure);
        }
        check(GlCallsiteDispatch.getCapabilities() == caps, "one shared instance");
        // Class initialisers probe capabilities on any thread and before the Renderer exists.
        RenderSystem.onRenderThread = false; Renderer.ready = false;
        before = GlCallsiteDispatch.diagnostics("getCapabilities");
        check(GlCallsiteDispatch.getCapabilities() == caps, "capabilities object is available off the render thread");
        delta(before, "getCapabilities", 1, 1, 0, 0, 0);
        RenderSystem.onRenderThread = true; Renderer.ready = true;
    }

    private static Object invoke(java.lang.reflect.Method method, Object[] args, Class<? extends Throwable> expected) {
        try {
            Object value = method.invoke(null, args);
            if (expected != null) throw new AssertionError(method.getName() + " silently accepted failure");
            return value;
        } catch (java.lang.reflect.InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            check(expected != null && expected.isInstance(cause), method.getName() + " expected explicit " + expected + " got " + cause);
            return cause;
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private static void delta(GlCallsiteDispatch.Snapshot before, String name, long entered,
                              long returned, long wrong, long absent, long faults) {
        var after = GlCallsiteDispatch.diagnostics(name);
        check(after.entered() - before.entered() == entered, name + " entered");
        check(after.delegatedReturned() - before.delegatedReturned() == returned, name + " returned");
        check(after.wrongThread() - before.wrongThread() == wrong, name + " wrong thread");
        check(after.rendererNotReady() - before.rendererNotReady() == absent, name + " renderer absent");
        check(after.faults() - before.faults() == faults, name + " faults");
    }
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
}
