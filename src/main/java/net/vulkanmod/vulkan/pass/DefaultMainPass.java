package net.vulkanmod.vulkan.pass;

import net.vulkanmod.integration.blaze3d.textures.GpuTexture;
import net.vulkanmod.integration.blaze3d.textures.GpuTextureView;
import net.vulkanmod.render.engine.VkGpuDevice;
import net.vulkanmod.render.engine.VkGpuTexture;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.framebuffer.RenderPass;
import net.vulkanmod.vulkan.framebuffer.SwapChain;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkRect2D;

import static org.lwjgl.vulkan.KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
import static org.lwjgl.vulkan.VK10.*;

public class DefaultMainPass implements MainPass {

    public static DefaultMainPass create() {
        return new DefaultMainPass();
    }

    private final Framebuffer mainFramebuffer;

    private RenderPass mainRenderPass;
    private RenderPass auxRenderPass;

    private GpuTexture[] colorAttachmentTextures;
    private GpuTextureView[] colorAttachmentTextureViews;
    private GpuTexture depthAttachmentTexture;
    /** GL name aliasing the current swapchain image; allocated on first request (0 = none handed out). */
    private int colorAliasId;

    DefaultMainPass() {
        this.mainFramebuffer = Renderer.getInstance().getSwapChain();

        createRenderPasses();
        createAttachmentTextures();
    }

    private void createRenderPasses() {
        RenderPass.Builder builder = RenderPass.builder(this.mainFramebuffer);
        builder.getColorAttachmentInfo().setFinalLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        // The main swapchain pass must start from a defined framebuffer state each frame.
        // DONT_CARE here leaves color/depth contents undefined, which shows up in-world as
        // ghosted movement trails and unstable terrain coloration while menus can still look fine
        // because they redraw most of the screen every frame.
        builder.getColorAttachmentInfo().setOps(VK_ATTACHMENT_LOAD_OP_CLEAR, VK_ATTACHMENT_STORE_OP_STORE);
        builder.getDepthAttachmentInfo().setOps(VK_ATTACHMENT_LOAD_OP_CLEAR, VK_ATTACHMENT_STORE_OP_STORE);

        this.mainRenderPass = builder.build();

        // Create an auxiliary RenderPass needed in case of main target rebinding
        builder = RenderPass.builder(this.mainFramebuffer);
        builder.getColorAttachmentInfo().setOps(VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_STORE_OP_STORE);
        builder.getDepthAttachmentInfo().setOps(VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_STORE_OP_STORE);
        builder.getColorAttachmentInfo().setFinalLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);

        this.auxRenderPass = builder.build();
    }

    @Override
    public void begin(VkCommandBuffer commandBuffer, MemoryStack stack) {
        SwapChain framebuffer = Renderer.getInstance().getSwapChain();

        VulkanImage colorAttachment = framebuffer.getColorAttachment();
        colorAttachment.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);

        Renderer.getInstance().beginRenderPass(this.mainRenderPass, framebuffer);

        Renderer.setViewport(0, 0, framebuffer.getWidth(), framebuffer.getHeight(), stack);

        VkRect2D.Buffer pScissor = framebuffer.scissor(stack);
        { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_SCISSOR);
        try { if (net.vulkanmod.dev.Phase4Commands.ENABLED) net.vulkanmod.dev.Phase4Commands.vkCmdSetScissor(commandBuffer, 0, pScissor); else vkCmdSetScissor(commandBuffer, 0, pScissor); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_SCISSOR, commandStart); } }
    }

    @Override
    public RenderPass loadPass() {
        return this.auxRenderPass;
    }

    @Override
    public void resume(VkCommandBuffer commandBuffer, MemoryStack stack) {
        // Same as begin(), but with the LOAD pass: begin() clears colour and depth, so resuming with it after a
        // mid-frame flush (screenshot, texture readback, fence) wiped everything drawn so far and presented only
        // the clear colour: a full-screen white/black flash when screens that read back textures open.
        SwapChain framebuffer = Renderer.getInstance().getSwapChain();
        framebuffer.getColorAttachment().transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        Renderer.getInstance().beginRenderPass(this.auxRenderPass, framebuffer);
        Renderer.setViewport(0, 0, framebuffer.getWidth(), framebuffer.getHeight(), stack);
        Renderer.resetScissor();
    }

    @Override
    public void end(VkCommandBuffer commandBuffer) {
        Renderer.getInstance().endRenderPass(commandBuffer);
        Renderer.getInstance().recordSafeDevCaptureBeforePresent(commandBuffer);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            SwapChain framebuffer = Renderer.getInstance().getSwapChain();
            framebuffer.getColorAttachment().transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
        }

        net.vulkanmod.dev.PerformanceProbe.gpuEnd(commandBuffer, Renderer.getCurrentFrame());
        int result = vkEndCommandBuffer(commandBuffer);
        if (result != VK_SUCCESS) {
            throw new RuntimeException("Failed to record command buffer:" + result);
        }
    }

    @Override
    public void cleanUp() {
        this.mainRenderPass.cleanUp();
        this.auxRenderPass.cleanUp();
    }

    @Override
    public void onResize() {
        this.createAttachmentTextures();
    }

    public void rebindMainTarget() {
        SwapChain swapChain = Renderer.getInstance().getSwapChain();
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

        // Do not rebind if the framebuffer is already bound
        RenderPass boundRenderPass = Renderer.getInstance().getBoundRenderPass();
        if (boundRenderPass == this.mainRenderPass || boundRenderPass == this.auxRenderPass) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                Renderer.setViewport(0, 0, swapChain.getWidth(), swapChain.getHeight(), stack);
                Renderer.resetScissor();
            }
            return;
        }

        Renderer.getInstance().endRenderPass(commandBuffer);
        Renderer.getInstance().beginRenderPass(this.auxRenderPass, swapChain);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            Renderer.setViewport(0, 0, swapChain.getWidth(), swapChain.getHeight(), stack);
            Renderer.resetScissor();
        }
    }

    @Override
    public void bindAsTexture() {
        SwapChain swapChain = Renderer.getInstance().getSwapChain();
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

        // Check if render pass is using the framebuffer
        RenderPass boundRenderPass = Renderer.getInstance().getBoundRenderPass();
        if (boundRenderPass == this.mainRenderPass || boundRenderPass == this.auxRenderPass)
            Renderer.getInstance().endRenderPass(commandBuffer);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            swapChain.getColorAttachment().transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        }

        VTextureSelector.bindTexture(swapChain.getColorAttachment());
    }

    @Override
    public int stableColorTextureId() {
        if (this.colorAliasId == 0) {
            this.colorAliasId = net.vulkanmod.gl.VkGlTexture.genTextureId();
            this.onImageAcquired();
        }
        return this.colorAliasId;
    }

    @Override
    public void onImageAcquired() {
        if (this.colorAliasId == 0 || !Renderer.hasAcquiredSwapchainImage()) return;
        var images = Renderer.getInstance().getSwapChain().getImages();
        int index = Renderer.getCurrentImage();
        if (index >= 0 && index < images.size()) {
            net.vulkanmod.gl.VkGlTexture.retargetBorrowed(this.colorAliasId, images.get(index));
        }
    }

    @Override
    public GpuTexture getColorAttachment() {
        return this.colorAttachmentTextures[Renderer.getCurrentImage()];
    }

    @Override
    public GpuTextureView getColorAttachmentView() {
        return this.colorAttachmentTextureViews[Renderer.getCurrentImage()];
    }

    @Override
    public GpuTexture getDepthAttachment() {
        return this.depthAttachmentTexture;
    }

    private void createAttachmentTextures() {
        VkGpuDevice device = getRenderDevice();

        SwapChain swapChain = Renderer.getInstance().getSwapChain();
        var swapChainImages = swapChain.getImages();

        if (swapChain.getWidth() == 0 && swapChain.getHeight() == 0)
            return;

        int imageCount = swapChainImages.size();
        this.colorAttachmentTextures = new GpuTexture[imageCount];
        this.colorAttachmentTextureViews = new GpuTextureView[imageCount];

        for (int i = 0; i < imageCount; ++i) {
            VkGpuTexture attachmentTexture = device.gpuTextureFromVulkanImage(swapChainImages.get(i));
            GpuTextureView attachmentTextureView = device.createTextureView(attachmentTexture);
            this.colorAttachmentTextures[i] = attachmentTexture;
            this.colorAttachmentTextureViews[i] = attachmentTextureView;
        }

        this.depthAttachmentTexture = device.gpuTextureFromVulkanImage(swapChain.getDepthAttachment());
    }

    private static VkGpuDevice getRenderDevice() {
        VkGpuDevice device = VkGpuDevice.getActive();
        if (device == null) {
            throw new IllegalStateException("Unable to resolve Vulkan render device");
        }

        return device;
    }
}
