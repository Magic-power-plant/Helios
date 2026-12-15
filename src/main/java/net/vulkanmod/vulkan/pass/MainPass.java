package net.vulkanmod.vulkan.pass;

import net.vulkanmod.integration.blaze3d.textures.GpuTexture;
import net.vulkanmod.integration.blaze3d.textures.GpuTextureView;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;

public interface MainPass {

    void begin(VkCommandBuffer commandBuffer, MemoryStack stack);

    void end(VkCommandBuffer commandBuffer);

    /** Compatible LOAD pass for an in-place interruption of the current command buffer. */
    default net.vulkanmod.vulkan.framebuffer.RenderPass loadPass() { return null; }

    /**
     * Re-opens the main pass after a mid-frame submit ({@code Renderer.flushCmds}), keeping what the frame already drew.
     * {@link #begin} clears, so it is only right at the start of a frame.
     */
    default void resume(VkCommandBuffer commandBuffer, MemoryStack stack) {
        begin(commandBuffer, stack);
    }

    void cleanUp();

    void onResize();

    default void mainTargetBindWrite() {}

    default void mainTargetUnbindWrite() {}

    default void rebindMainTarget() {}

    default void prepareGuiRenderPass() {
        rebindMainTarget();
    }

    default void drawInWorldScreenBackground() {}

    default void captureDepthBeforeHand() {}

    default void prepareFirstPersonHand() {}

    default void bindAsTexture() {}

    default GpuTexture getColorAttachment() {
        return null;
    }

    default GpuTextureView getColorAttachmentView() {
        return null;
    }

    default GpuTexture getDepthAttachment() {
        return null;
    }

    /**
     * A GL texture name that stays the same across frames for the main color attachment, or -1.
     * GL code caches MainTarget.getColorTextureId() (e.g. attaching it to its own FBO); swapchain
     * images rotate per frame, so a per-image name would pin that code to one image.
     */
    default int stableColorTextureId() {
        return -1;
    }

    /** Called after a swapchain image is acquired, before the main pass begins. */
    default void onImageAcquired() {}

}
