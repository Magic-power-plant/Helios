package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.Initializer;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Development-only provider-route probe. It uses the unsuffixed-C LWJGL entry points. */
final class GlProviderRuntimeProbe {
    private GlProviderRuntimeProbe() {
    }

    static String versionString(GLCapabilities ignored) {
        return GlCompatCapabilities.current().version();
    }

    static void run() {
        SemanticGlFunctionProvider provider = GlCompatRuntime.provider();
        GLCapabilities capabilities = GlCompatRuntime.capabilities();
        require(provider != null && capabilities != null, "provider/capabilities missing");
        require(RenderSystem.isOnRenderThread(), "probe is not on render thread");
        require(GlCapabilityPolicy.nativeOpenGlAvailable() == false, "native OpenGL policy became true");
        require(GLFW.glfwGetCurrentContext() == 0L, "a native OpenGL context is current");
        long window = VRenderSystem.windowHandle();
        require(GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_CLIENT_API) == GLFW.GLFW_NO_API, "window client API is not GLFW_NO_API");
        require(GL.getCapabilities() == capabilities, "GL capabilities are not installed on the render thread");

        logCapabilities(capabilities);
        verifyAddresses(provider);
        verifyStatePointers(provider);
        verifyObjectPointers();
        verifyWrongThread(capabilities);

        require(provider.diagnostics().callbackFaults() == 0L, "provider callback faults were recorded");
        Initializer.LOGGER.info("VULKANMOD_GL_PROVIDER_PROBE_PASS advertised={} addressRequests={} callbackCalls={} wrongThreadCalls={} missingRequests={} callbackFaults={}",
                provider.registry().advertisedCount(), provider.diagnostics().addressRequests(),
                provider.diagnostics().callbackCalls(), provider.diagnostics().wrongThreadCalls(),
                provider.diagnostics().missingRequests(), provider.diagnostics().callbackFaults());
    }

    private static void logCapabilities(GLCapabilities capabilities) {
        Initializer.LOGGER.info("VULKANMOD_GL_PROVIDER_CAPABILITIES version={} OpenGL11={} OpenGL12={} OpenGL13={} OpenGL14={} OpenGL15={} OpenGL20={} OpenGL21={} OpenGL30={} OpenGL31={} OpenGL32={} OpenGL33={} OpenGL40={} OpenGL41={} OpenGL42={} OpenGL43={} OpenGL44={} OpenGL45={} OpenGL46={} ARB_shader_bit_encoding={} ARB_compute_shader={} ARB_DSA={} ARB_gpu_shader5={} ARB_multi_bind={} ARB_MDI={} ARB_shader_draw_parameters={} ARB_SSBO={} ARB_shading_language_420pack={} ARB_shader_image_load_store={} ARB_shader_image_size={}",
                versionString(capabilities), capabilities.OpenGL11, capabilities.OpenGL12, capabilities.OpenGL13,
                capabilities.OpenGL14, capabilities.OpenGL15, capabilities.OpenGL20, capabilities.OpenGL21,
                capabilities.OpenGL30, capabilities.OpenGL31, capabilities.OpenGL32, capabilities.OpenGL33,
                capabilities.OpenGL40, capabilities.OpenGL41, capabilities.OpenGL42, capabilities.OpenGL43,
                capabilities.OpenGL44, capabilities.OpenGL45, capabilities.OpenGL46,
                capabilities.GL_ARB_shader_bit_encoding, capabilities.GL_ARB_compute_shader,
                capabilities.GL_ARB_direct_state_access, capabilities.GL_ARB_gpu_shader5,
                capabilities.GL_ARB_multi_bind, capabilities.GL_ARB_multi_draw_indirect,
                capabilities.GL_ARB_shader_draw_parameters, capabilities.GL_ARB_shader_storage_buffer_object,
                capabilities.GL_ARB_shading_language_420pack, capabilities.GL_ARB_shader_image_load_store,
                capabilities.GL_ARB_shader_image_size);
        require(capabilities.OpenGL21 && !capabilities.OpenGL30 && !capabilities.OpenGL31
                && !capabilities.OpenGL32 && !capabilities.OpenGL33 && capabilities.GL_ARB_shader_bit_encoding,
                "LWJGL version flags differ from compatibility policy");
        require(!capabilities.OpenGL40 && !capabilities.OpenGL46, "OpenGL 4.x capability was fabricated");
        require(!capabilities.GL_ARB_compute_shader
                        && !capabilities.GL_ARB_direct_state_access && !capabilities.GL_ARB_gpu_shader5
                        && !capabilities.GL_ARB_multi_bind && !capabilities.GL_ARB_multi_draw_indirect
                        && !capabilities.GL_ARB_shader_draw_parameters && !capabilities.GL_ARB_shader_storage_buffer_object
                        && !capabilities.GL_ARB_shading_language_420pack && !capabilities.GL_ARB_shader_image_load_store
                        && !capabilities.GL_ARB_shader_image_size,
                "a Flywheel indirect-backend extension capability was fabricated");
    }

    private static void verifyAddresses(SemanticGlFunctionProvider provider) {
        for (Map.Entry<String, GlFunctionContract> entry : provider.registry().contracts().entrySet()) {
            long address = provider.getFunctionAddress(entry.getKey());
            if (entry.getValue().advertised()) {
                require(address != 0L, "advertised function has no address: " + entry.getKey());
                require(address == provider.getFunctionAddress(entry.getKey()), "function address is unstable: " + entry.getKey());
            } else {
                require(address == 0L, "unadvertised function has an address: " + entry.getKey());
            }
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer name = stack.UTF8("glEnable");
            require(provider.getFunctionAddress(name) == provider.getFunctionAddress("glEnable"), "ByteBuffer lookup differs");
        }
        // Families with no implementation (compute, image load/store).
        String[] forbidden = {"glDispatchCompute", "glBindImageTexture", "glMemoryBarrier",
                "glMultiDrawArraysIndirect"};
        for (String name : forbidden) require(provider.getFunctionAddress(name) == 0L, "forbidden address is non-zero: " + name);
    }

    private static void verifyStatePointers(SemanticGlFunctionProvider provider) {
        long disable = address(provider, "glDisable");
        long enable = address(provider, "glEnable");
        long isEnabled = address(provider, "glIsEnabled");
        long viewportFunction = address(provider, "glViewport");
        long getInteger = address(provider, "glGetIntegerv");
        long clearDepth = address(provider, "glClearDepth");
        long clearColor = address(provider, "glClearColor");
        long activeTexture = address(provider, "glActiveTexture");
        long getString = address(provider, "glGetString");
        long getError = address(provider, "glGetError");

        long versionPointer = JNI.callP(GL11.GL_VERSION, getString);
        require(versionPointer != 0L && GlCompatCapabilities.current().version().equals(MemoryUtil.memASCII(versionPointer)),
                "glGetString did not return the pinned compatibility version");

        JNI.callV(GL11.GL_BLEND, disable);
        JNI.callV(GL11.GL_BLEND, enable);
        require(JNI.callZ(GL11.GL_BLEND, isEnabled), "glIsEnabled did not observe glEnable");
        JNI.callV(GL11.GL_BLEND, disable);
        require(!JNI.callZ(GL11.GL_BLEND, isEnabled), "glIsEnabled did not observe glDisable");

        JNI.callV(7, 11, 320, 240, viewportFunction);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer viewport = stack.mallocInt(4);
            JNI.callPV(GL11.GL_VIEWPORT, MemoryUtil.memAddress(viewport), getInteger);
            require(viewport.get(0) == 7 && viewport.get(1) == 11 && viewport.get(2) == 320 && viewport.get(3) == 240,
                    "glGetIntegerv did not write the four-component viewport");
        }

        JNI.callV(0.25d, clearDepth);
        require(Math.abs(VRenderSystem.getCompatState().clearDepth() - 0.25f) < 0.0001f, "double ABI/state mismatch");
        JNI.callV(0.125f, 0.25f, 0.5f, 0.75f, clearColor);
        require(Math.abs(VRenderSystem.getCompatState().clearColorRed() - 0.125f) < 0.0001f, "float ABI/state mismatch");

        JNI.callV(org.lwjgl.opengl.GL13.GL_TEXTURE3, activeTexture);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer active = stack.mallocInt(1);
            JNI.callPV(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE, MemoryUtil.memAddress(active), getInteger);
            require(active.get(0) == org.lwjgl.opengl.GL13.GL_TEXTURE3, "active texture query mismatch");
        }
        require(provider.diagnostics().callbackFaults() == 0L, "state probe caused callback faults");
        require(JNI.callI(getError) == GL11.GL_NO_ERROR, "valid pointer probe left a GL error");
    }

    private static void verifyObjectPointers() {
        SemanticGlFunctionProvider provider = GlCompatRuntime.provider();
        long genTextures = address(provider, "glGenTextures");
        long deleteTextures = address(provider, "glDeleteTextures");
        long genBuffers = address(provider, "glGenBuffers");
        long deleteBuffers = address(provider, "glDeleteBuffers");
        long genFramebuffers = address(provider, "glGenFramebuffers");
        long bindFramebuffer = address(provider, "glBindFramebuffer");
        long checkFramebufferStatus = address(provider, "glCheckFramebufferStatus");
        long deleteFramebuffers = address(provider, "glDeleteFramebuffers");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer textures = stack.mallocInt(2);
            JNI.callPV(2, MemoryUtil.memAddress(textures), genTextures);
            require(textures.get(0) != 0 && textures.get(1) != 0, "texture pointer output was incomplete");
            JNI.callPV(2, MemoryUtil.memAddress(textures), deleteTextures);

            IntBuffer buffers = stack.mallocInt(2);
            JNI.callPV(2, MemoryUtil.memAddress(buffers), genBuffers);
            require(buffers.get(0) != 0 && buffers.get(1) != 0, "buffer pointer output was incomplete");
            JNI.callPV(2, MemoryUtil.memAddress(buffers), deleteBuffers);

            IntBuffer framebuffers = stack.mallocInt(1);
            JNI.callPV(1, MemoryUtil.memAddress(framebuffers), genFramebuffers);
            require(framebuffers.get(0) != 0, "framebuffer pointer output was incomplete");
            JNI.callV(GL30.GL_FRAMEBUFFER, framebuffers.get(0), bindFramebuffer);
            int status = JNI.callI(GL30.GL_FRAMEBUFFER, checkFramebufferStatus);
            require(status == GL30.GL_FRAMEBUFFER_INCOMPLETE_MISSING_ATTACHMENT || status == GL30.GL_FRAMEBUFFER_COMPLETE,
                    "unexpected framebuffer status: " + status);
            JNI.callV(GL30.GL_FRAMEBUFFER, 0, bindFramebuffer);
            JNI.callPV(1, MemoryUtil.memAddress(framebuffers), deleteFramebuffers);
        }
    }

    private static void verifyWrongThread(GLCapabilities capabilities) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        long enable = address(GlCompatRuntime.provider(), "glEnable");
        Thread worker = new Thread(() -> {
            try {
                JNI.callV(GL11.GL_BLEND, enable);
            } catch (Throwable throwable) {
                failure.set(throwable);
            }
        }, "vulkanmod-gl-provider-wrong-thread-probe");
        worker.start();
        try {
            worker.join(5000L);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("wrong-thread probe interrupted", interrupted);
        }
        require(!worker.isAlive(), "wrong-thread probe did not finish");
        require(failure.get() == null, "wrong-thread provider call threw", failure.get());
        require(providerDiagnostics().wrongThreadCalls() > 0L, "wrong-thread call was not recorded");
        require(!VRenderSystem.getCompatState().blendEnabled(), "wrong-thread call mutated renderer state");
        providerDiagnostics().consumeThreadError();
    }

    private static GlProviderDiagnostics providerDiagnostics() {
        return GlCompatRuntime.provider().diagnostics();
    }

    private static long address(SemanticGlFunctionProvider provider, String name) {
        long address = provider.getFunctionAddress(name);
        require(address != 0L, "missing provider address: " + name);
        return address;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void require(boolean condition, String message, Throwable cause) {
        if (!condition) throw new IllegalStateException(message, cause);
    }
}
