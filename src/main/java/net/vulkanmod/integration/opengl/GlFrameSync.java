package net.vulkanmod.integration.opengl;

import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.queue.Queue;
import net.vulkanmod.vulkan.shader.Pipeline;

import java.util.function.Supplier;

/**
 * GL completion semantics on top of the frame recorder: every command recorded so far is submitted and waited for,
 * then the GL-visible render state (framebuffers, viewport, scissor, cull, pipeline) is restored so recording can
 * continue as if nothing happened. This is what {@code glFinish} promises and what synchronous readbacks need: the
 * frame's recorded draws are otherwise only submitted at frame end, so a readback would observe stale contents.
 */
public final class GlFrameSync {
    private GlFrameSync() {
    }

    /** {@code glFinish}: returns once every previously issued command has completed on the GPU. */
    public static void finish() {
        submitAndWait(() -> null);
    }

    /** Runs {@code afterCompletion} once all recorded work is complete, restoring render state afterwards. */
    public static <T> T submitAndWait(Supplier<T> afterCompletion) {
        Renderer renderer = Renderer.getInstance();
        if (renderer == null) {
            var device = net.vulkanmod.vulkan.device.DeviceManager.vkDevice;
            if (device == null || net.vulkanmod.vulkan.device.DeviceManager.getGraphicsQueue() == null)
                throw new IllegalStateException("GL completion requires an initialized Vulkan device and graphics queue");
            // Images can be uploaded before Renderer construction. Waiting for a
            // device without submitting the queued upload would retire live handles.
            net.vulkanmod.render.texture.ImageUploadHelper.INSTANCE.submitCommands();
            net.vulkanmod.vulkan.Synchronization.INSTANCE.waitFences();
            int result = Queue.waitDeviceIdle(device);
            if (result != org.lwjgl.vulkan.VK10.VK_SUCCESS)
                throw new IllegalStateException("Pre-renderer GL completion device wait failed: " + result);
            return afterCompletion.get();
        }
        GlCompatState state = VRenderSystem.getCompatState();
        int readId = state.readFramebuffer(), drawId = state.drawFramebuffer();
        Pipeline pipeline = renderer.getBoundPipeline();
        int vx = state.viewportX(), vy = state.viewportY(), vw = state.viewportWidth(), vh = state.viewportHeight();
        int sx = state.scissorX(), sy = state.scissorY(), sw = state.scissorWidth(), sh = state.scissorHeight();
        boolean scissor = state.scissorEnabled();
        boolean cull = state.cullEnabled();
        Renderer.Scissor physicalScissor = Renderer.getScissor();
        // Outside a frame flushForReadback is a no-op. Submit pending uploads and wait for
        // the device explicitly, otherwise a fence could claim completion of an in-flight frame.
        if (!Renderer.isRecording()) {
            renderer.submitUploads();
            int result = Queue.waitDeviceIdle(net.vulkanmod.vulkan.device.DeviceManager.vkDevice);
            if (result != org.lwjgl.vulkan.VK10.VK_SUCCESS)
                throw new IllegalStateException("GL completion device wait failed: " + result);
            return afterCompletion.get();
        }
        // The pass ends below are internal, not GL binds: keep the GL draw binding (restored explicitly after).
        VkGlFramebuffer.preserveBindingBegin();
        try {
        // Submits and waits all recorded draws, then leaves a fresh command buffer without a pass.
        renderer.flushForReadback();
        try {
            return afterCompletion.get();
        } finally {
            if (Renderer.isRecording()) {
                if (drawId != 0 && VkGlFramebuffer.getFramebuffer(drawId) == null) drawId = 0;
                if (readId != 0 && VkGlFramebuffer.getFramebuffer(readId) == null) readId = 0;
                if (drawId != 0) {
                    VkGlFramebuffer.bindFramebuffer(0x8CA9, drawId); // GL_DRAW_FRAMEBUFFER, LOAD on resume
                } else {
                    renderer.getMainPass().rebindMainTarget();
                }
                VkGlFramebuffer.bindFramebuffer(0x8CA8, readId); // GL_READ_FRAMEBUFFER
                VRenderSystem.setViewport(vx, vy, vw, vh);
                VRenderSystem.setScissorBox(sx, sy, sw, sh);
                if (scissor) VRenderSystem.enableScissor(); else VRenderSystem.disableScissor();
                if (physicalScissor != null) Renderer.restoreScissor(physicalScissor);
                if (cull) VRenderSystem.enableCull(); else VRenderSystem.disableCull();
                renderer.restoreGraphicsPipeline(pipeline);
            }
        }
        } finally {
            VkGlFramebuffer.preserveBindingEnd();
        }
    }
}
