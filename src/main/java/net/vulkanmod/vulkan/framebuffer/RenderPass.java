package net.vulkanmod.vulkan.framebuffer;

import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.shader.PipelineState;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.nio.LongBuffer;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import static org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT;
import static org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT;
import static org.lwjgl.vulkan.KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
import static org.lwjgl.vulkan.VK10.*;

public class RenderPass {
    private static final Set<RenderPass> LIVE_LEGACY_RENDER_PASSES =
            Collections.newSetFromMap(new IdentityHashMap<>());

    Framebuffer framebuffer;
    long id;
    private boolean active;
    private final MainPassClearState clearState = new MainPassClearState();

    public MainPassClearState clearState() {
        return clearState;
    }
    private boolean cleanupScheduled;
    private int performanceTimestamp = -1;
    private PipelineState.Cache pipelineStates;

    public PipelineState.Cache pipelineStates() {
        if (pipelineStates == null) pipelineStates = new PipelineState.Cache();
        return pipelineStates;
    }

    final int attachmentCount;
    AttachmentInfo colorAttachmentInfo;
    AttachmentInfo depthAttachmentInfo;
    AttachmentInfo stencilAttachmentInfo;

    public RenderPass(Framebuffer framebuffer, AttachmentInfo colorAttachmentInfo, AttachmentInfo depthAttachmentInfo) {
        this(framebuffer, colorAttachmentInfo, depthAttachmentInfo, null);
    }

    public RenderPass(Framebuffer framebuffer, AttachmentInfo colorAttachmentInfo,
                      AttachmentInfo depthAttachmentInfo, AttachmentInfo stencilAttachmentInfo) {
        this.framebuffer = framebuffer;
        this.colorAttachmentInfo = colorAttachmentInfo;
        this.depthAttachmentInfo = depthAttachmentInfo;
        this.stencilAttachmentInfo = stencilAttachmentInfo;

        if (!Vulkan.DYNAMIC_RENDERING && depthAttachmentInfo != null && stencilAttachmentInfo != null
                && !framebuffer.hasSharedDepthStencilSubresource()) {
            throw new IllegalArgumentException("Legacy Vulkan render passes require one shared depth/stencil attachment");
        }

        int count = 0;
        if (colorAttachmentInfo != null)
            count += framebuffer.getColorAttachmentCount();
        if (depthAttachmentInfo != null || stencilAttachmentInfo != null)
            count++;

        this.attachmentCount = framebuffer.getCompatPlan() == null ? count : framebuffer.getCompatPlan().physicalAttachments().size();

        if (!Vulkan.DYNAMIC_RENDERING) {
            createRenderPass();
        }

    }

    private void createRenderPass() {

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkAttachmentDescription.Buffer attachments = VkAttachmentDescription.calloc(attachmentCount, stack);
            VkAttachmentReference.Buffer attachmentRefs = VkAttachmentReference.calloc(attachmentCount, stack);

            VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, stack);
            subpass.pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS);

            int i = 0;

            int colorAttachmentCount = framebuffer.getColorAttachmentCount();

            // Color attachments
            if (colorAttachmentInfo != null || framebuffer.getCompatPlan() != null) {
                int outputCount = framebuffer.getColorOutputCount();
                VkAttachmentReference.Buffer colorAttachmentRefs = VkAttachmentReference.calloc(outputCount, stack);
                for (int colorIndex = 0; colorIndex < colorAttachmentCount; colorIndex++) {
                    VkAttachmentDescription colorAttachment = attachments.get(i);
                    colorAttachment.format(framebuffer.getColorAttachment(colorIndex).format)
                                   .samples(framebuffer.getColorAttachment(colorIndex).samples)
                                   .loadOp(colorAttachmentInfo.loadOp(colorIndex))
                                   .storeOp(colorAttachmentInfo.storeOp)
                                   .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE)
                                   .stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                                   .initialLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)
                                   .finalLayout(framebuffer.getColorAttachment(colorIndex).arrayLayers > 1
                                           ? VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL : colorAttachmentInfo.finalLayout);

                    ++i;
                }

                if (framebuffer.getCompatPlan() != null) framebuffer.getCompatPlan().describeReferences(colorAttachmentRefs);
                else for (int location = 0; location < outputCount; location++) {
                    colorAttachmentRefs.get(location).attachment(location).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
                }
                subpass.colorAttachmentCount(outputCount);
                subpass.pColorAttachments(colorAttachmentRefs);
            }

            // Depth/stencil attachment. Legacy Vulkan has one combined slot;
            // stencil-only images use that slot with an S8 format.
            if (depthAttachmentInfo != null || stencilAttachmentInfo != null) {
                VkAttachmentDescription depthAttachment = attachments.get(i);
                AttachmentInfo primary = depthAttachmentInfo != null ? depthAttachmentInfo : stencilAttachmentInfo;
                int depthLoadOp = depthAttachmentInfo != null ? depthAttachmentInfo.loadOp : VK_ATTACHMENT_LOAD_OP_DONT_CARE;
                int depthStoreOp = depthAttachmentInfo != null ? depthAttachmentInfo.storeOp : VK_ATTACHMENT_STORE_OP_DONT_CARE;
                int stencilLoadOp = stencilAttachmentInfo != null ? stencilAttachmentInfo.stencilLoadOp
                        : (depthAttachmentInfo != null ? depthAttachmentInfo.stencilLoadOp : VK_ATTACHMENT_LOAD_OP_DONT_CARE);
                int stencilStoreOp = stencilAttachmentInfo != null ? stencilAttachmentInfo.stencilStoreOp
                        : (depthAttachmentInfo != null ? depthAttachmentInfo.stencilStoreOp : VK_ATTACHMENT_STORE_OP_DONT_CARE);
                depthAttachment.format(primary.format)
                               .samples(framebuffer.getSamples())
                               .loadOp(depthLoadOp)
                               .storeOp(depthStoreOp)
                               .stencilLoadOp(stencilLoadOp)
                               .stencilStoreOp(stencilStoreOp)
                               .initialLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL)
                               .finalLayout(primary.finalLayout);

                VkAttachmentReference depthAttachmentRef = attachmentRefs.get(i)
                                                                         .attachment(i)
                                                                         .layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);

                subpass.pDepthStencilAttachment(depthAttachmentRef);
            }

            VkRenderPassCreateInfo renderPassInfo = VkRenderPassCreateInfo.calloc(stack);
            renderPassInfo.sType$Default()
                          .pAttachments(attachments)
                          .pSubpasses(subpass);

            int dependencyCount = 0;
            boolean presentColor = colorAttachmentInfo != null
                    && colorAttachmentInfo.finalLayout == VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
            boolean sampledColor = colorAttachmentInfo != null
                    && colorAttachmentInfo.finalLayout == VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            boolean sampledDepth = (depthAttachmentInfo != null && depthAttachmentInfo.finalLayout == VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL)
                    || (stencilAttachmentInfo != null && stencilAttachmentInfo.finalLayout == VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL);
            if (presentColor) {
                dependencyCount++;
            }
            if (sampledColor) {
                dependencyCount++;
            }
            if (sampledDepth) {
                dependencyCount++;
            }

            if (dependencyCount > 0) {
                VkSubpassDependency.Buffer subpassDependencies = VkSubpassDependency.calloc(dependencyCount, stack);
                int dependencyIndex = 0;
                if (presentColor) {
                    subpassDependencies.get(dependencyIndex++)
                                       .srcSubpass(VK_SUBPASS_EXTERNAL)
                                       .dstSubpass(0)
                                       .srcStageMask(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT)
                                       .dstStageMask(VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT)
                                       .srcAccessMask(0)
                                       .dstAccessMask(0);
                }
                if (sampledColor) {
                    subpassDependencies.get(dependencyIndex++)
                                       .srcSubpass(0)
                                       .dstSubpass(VK_SUBPASS_EXTERNAL)
                                       .srcStageMask(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT)
                                       .dstStageMask(VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT)
                                       .srcAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT)
                                       .dstAccessMask(VK_ACCESS_SHADER_READ_BIT);
                }
                if (sampledDepth) {
                    subpassDependencies.get(dependencyIndex)
                                       .srcSubpass(0)
                                       .dstSubpass(VK_SUBPASS_EXTERNAL)
                                       .srcStageMask(VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT
                                               | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT)
                                       .dstStageMask(VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT)
                                       .srcAccessMask(VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT
                                               | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT)
                                       .dstAccessMask(VK_ACCESS_SHADER_READ_BIT);
                }

                renderPassInfo.pDependencies(subpassDependencies);
            }

            LongBuffer pRenderPass = stack.mallocLong(1);

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.RENDERPASS_CREATE);
            if (vkCreateRenderPass(Vulkan.getVkDevice(), renderPassInfo, null, pRenderPass) != VK_SUCCESS) {
                throw new RuntimeException("Failed to create render pass");
            }

            id = pRenderPass.get(0);
            LIVE_LEGACY_RENDER_PASSES.add(this);
        }
    }

    public void beginRenderPass(VkCommandBuffer commandBuffer, long framebufferId, MemoryStack stack) {

        if (colorAttachmentInfo != null) {
            for (int physical = 0; physical < framebuffer.getColorAttachmentCount(); physical++) {
                var colorAttachment = framebuffer.getColorAttachment(physical);
                int mip = framebuffer.getColorAttachmentLevel(physical);
                colorAttachment.markAttachmentUse();
                if (colorAttachment.getCurrentLayout(mip) != VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL) {
                    colorAttachment.transitionImageLayout(stack, commandBuffer, mip, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
                }
            }
        }
        transitionDepthStencilAttachments(commandBuffer, stack, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);

        VkRenderPassBeginInfo renderPassInfo = VkRenderPassBeginInfo.calloc(stack);
        renderPassInfo.sType$Default();
        renderPassInfo.renderPass(this.id);
        renderPassInfo.framebuffer(framebufferId);

        VkRect2D renderArea = VkRect2D.malloc(stack);
        renderArea.offset().set(0, 0);
        renderArea.extent().set(framebuffer.getWidth(), framebuffer.getHeight());
        renderPassInfo.renderArea(renderArea);

        int colorAttachmentCount = framebuffer.getColorAttachmentCount();
        VkClearValue.Buffer clearValues = VkClearValue.malloc(attachmentCount, stack);
        for (int i = 0; i < colorAttachmentCount; i++) {
            setClearColor(clearValues.get(i), framebuffer.getColorClearValue(i));
        }
        if (depthAttachmentInfo != null || stencilAttachmentInfo != null) {
            for (int physical = colorAttachmentCount; physical < attachmentCount; physical++) {
                clearValues.get(physical).depthStencil().set(VRenderSystem.getCompatState().clearDepth(),
                        VRenderSystem.getCompatState().clearStencil());
            }
        }

        renderPassInfo.pClearValues(clearValues);

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.PASS_BEGIN);
        performanceTimestamp = startPassTimestamp();
        vkCmdBeginRenderPass(commandBuffer, renderPassInfo, VK_SUBPASS_CONTENTS_INLINE);
        clearState.invalidate();
        if (framebuffer instanceof SwapChain && colorAttachmentCount == 1 && depthAttachmentInfo != null
                && colorAttachmentInfo.loadOp(0) == VK_ATTACHMENT_LOAD_OP_CLEAR
                && depthAttachmentInfo.loadOp == VK_ATTACHMENT_LOAD_OP_CLEAR) {
            var color = clearValues.get(0).color();
            clearState.record(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT,
                    color.float32(0), color.float32(1), color.float32(2), color.float32(3),
                    clearValues.get(1).depthStencil().depth());
        }
        this.active = true;
        net.vulkanmod.integration.opengl.GlQueryObjects.onPassBegin(commandBuffer);
    }

    private int startPassTimestamp() {
        if (!PerformanceProbe.active()) return -1;
        if (framebuffer instanceof SwapChain) {
            return PerformanceProbe.gpuStartMainPass(colorAttachmentInfo.loadOp(0) == VK_ATTACHMENT_LOAD_OP_LOAD);
        }
        return PerformanceProbe.DETAIL ? PerformanceProbe.gpuStart("pass_" + (framebuffer.name == null ? "unnamed" : framebuffer.name)) : -1;
    }

    public void endRenderPass(VkCommandBuffer commandBuffer) {
        if (!this.active) {
            return;
        }
        if (PerformanceProbe.ENABLED) PerformanceProbe.endCutout(true);
        // GL query segments must end inside the render pass instance they began in.
        net.vulkanmod.integration.opengl.GlQueryObjects.onPassEnd(commandBuffer);

        PerformanceProbe.count(PerformanceProbe.Count.PASS_END);
        if (Vulkan.DYNAMIC_RENDERING) {
            KHRDynamicRendering.vkCmdEndRenderingKHR(commandBuffer);
        } else {
            vkCmdEndRenderPass(commandBuffer);
        }
        PerformanceProbe.gpuStop(performanceTimestamp);
        performanceTimestamp = -1;

        if (Vulkan.DYNAMIC_RENDERING) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                if (colorAttachmentInfo != null) {
                    for (int physical = 0; physical < framebuffer.getColorAttachmentCount(); physical++) {
                        var colorAttachment = framebuffer.getColorAttachment(physical);
                        int mip = framebuffer.getColorAttachmentLevel(physical);
                        if (colorAttachment.getCurrentLayout(mip) != this.colorAttachmentInfo.finalLayout) {
                            colorAttachment.transitionImageLayout(stack, commandBuffer, mip, this.colorAttachmentInfo.finalLayout);
                        }
                    }
                }
            transitionDepthStencilAttachments(stack, commandBuffer);
            }

        }
        else {
            if (colorAttachmentInfo != null) {
                for (int physical = 0; physical < framebuffer.getColorAttachmentCount(); physical++) {
                    var image = framebuffer.getColorAttachment(physical);
                    int level = framebuffer.getColorAttachmentLevel(physical);
                    // Legacy render passes transition only the attachment view. Track all layers of
                    // an array mip together, just as the barrier on entry and dynamic rendering do.
                    if (image.arrayLayers > 1) {
                        try (MemoryStack stack = MemoryStack.stackPush()) {
                            image.transitionImageLayout(stack, commandBuffer, level, colorAttachmentInfo.finalLayout);
                        }
                    } else image.setCurrentLayout(level, colorAttachmentInfo.finalLayout);
                }
            }

            if (depthAttachmentInfo != null && framebuffer.getDepthAttachment() != null)
                framebuffer.getDepthAttachment().setCurrentLayout(framebuffer.getDepthAttachmentLevel(), depthAttachmentInfo.finalLayout);
            if (stencilAttachmentInfo != null && framebuffer.getStencilAttachment() != null
                    && !framebuffer.hasSharedDepthStencilSubresource())
                framebuffer.getStencilAttachment().setCurrentLayout(framebuffer.getStencilAttachmentLevel(), stencilAttachmentInfo.finalLayout);
        }
        this.active = false;
    }

    public void beginDynamicRendering(VkCommandBuffer commandBuffer, MemoryStack stack) {
        clearState.invalidate();
        if (colorAttachmentInfo != null) {
            for (int physical = 0; physical < framebuffer.getColorAttachmentCount(); physical++) {
                var colorAttachment = framebuffer.getColorAttachment(physical);
                int mip = framebuffer.getColorAttachmentLevel(physical);
                colorAttachment.markAttachmentUse();
                if (colorAttachment.getCurrentLayout(mip) != VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL) {
                    colorAttachment.transitionImageLayout(stack, commandBuffer, mip, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
                }
            }
        }
        transitionDepthStencilAttachments(commandBuffer, stack, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);

        VkRect2D renderArea = VkRect2D.malloc(stack);
        renderArea.offset().set(0, 0);
        renderArea.extent().set(framebuffer.getWidth(), framebuffer.getHeight());

        int colorAttachmentCount = framebuffer.getColorAttachmentCount();
        VkClearValue.Buffer clearValues = VkClearValue.malloc(attachmentCount, stack);
        for (int i = 0; i < colorAttachmentCount; i++) {
            setClearColor(clearValues.get(i), framebuffer.getColorClearValue(i));
        }
        if (depthAttachmentInfo != null || stencilAttachmentInfo != null) {
            for (int physical = colorAttachmentCount; physical < attachmentCount; physical++) {
                clearValues.get(physical).depthStencil().set(VRenderSystem.getCompatState().clearDepth(),
                        VRenderSystem.getCompatState().clearStencil());
            }
        }

        VkRenderingInfo renderingInfo = VkRenderingInfo.calloc(stack);
        renderingInfo.sType(KHRDynamicRendering.VK_STRUCTURE_TYPE_RENDERING_INFO_KHR);
        renderingInfo.renderArea(renderArea);
        renderingInfo.layerCount(framebuffer.getLayers());

        // Color attachment
        if (colorAttachmentInfo != null || framebuffer.getCompatPlan() != null) {
            int outputCount = framebuffer.getColorOutputCount();
            VkRenderingAttachmentInfo.Buffer colorAttachments = VkRenderingAttachmentInfo.calloc(outputCount, stack);
            if (framebuffer.getCompatPlan() != null) framebuffer.getCompatPlan().describeRendering(colorAttachments);
            for (int i = 0; i < outputCount; i++) {
                VkRenderingAttachmentInfo colorAttachment = colorAttachments.get(i);
                colorAttachment.sType(KHRDynamicRendering.VK_STRUCTURE_TYPE_RENDERING_ATTACHMENT_INFO_KHR);
                // Dynamic rendering has the same single-mip attachment requirement as
                // legacy VkFramebuffer creation. Keep the selected framebuffer level in
                // lockstep with Framebuffer#getColorAttachmentView().
                int physical = framebuffer.getColorPhysicalIndex(i);
                if (physical == VK_ATTACHMENT_UNUSED) {
                    colorAttachment.imageView(0L).loadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).storeOp(VK_ATTACHMENT_STORE_OP_DONT_CARE);
                    continue;
                }
                colorAttachment.imageView(framebuffer.getColorAttachmentView(physical));
                colorAttachment.imageLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
                colorAttachment.loadOp(colorAttachmentInfo.loadOp(physical));
                colorAttachment.storeOp(colorAttachmentInfo.storeOp);
                colorAttachment.clearValue(clearValues.get(physical));
            }

            renderingInfo.pColorAttachments(colorAttachments);
        }

        // Depth attachment
        if (depthAttachmentInfo != null) {
            VkRenderingAttachmentInfo depthAttachment = VkRenderingAttachmentInfo.calloc(stack);
            depthAttachment.sType(KHRDynamicRendering.VK_STRUCTURE_TYPE_RENDERING_ATTACHMENT_INFO_KHR);
            depthAttachment.imageView(framebuffer.getDepthAttachmentView());
            depthAttachment.imageLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
            depthAttachment.loadOp(depthAttachmentInfo.loadOp);
            depthAttachment.storeOp(depthAttachmentInfo.storeOp);
            depthAttachment.clearValue(clearValues.get(colorAttachmentCount));

            renderingInfo.pDepthAttachment(depthAttachment);
        }

        if (stencilAttachmentInfo != null) {
            VkRenderingAttachmentInfo stencilAttachment = VkRenderingAttachmentInfo.calloc(stack);
            stencilAttachment.sType(KHRDynamicRendering.VK_STRUCTURE_TYPE_RENDERING_ATTACHMENT_INFO_KHR);
            stencilAttachment.imageView(framebuffer.getStencilAttachmentView());
            stencilAttachment.imageLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
            stencilAttachment.loadOp(stencilAttachmentInfo.stencilLoadOp);
            stencilAttachment.storeOp(stencilAttachmentInfo.stencilStoreOp);
            int stencilIndex = framebuffer.getCompatPlan() == null ? colorAttachmentCount : framebuffer.getCompatPlan().stencilIndex();
            stencilAttachment.clearValue(clearValues.get(stencilIndex));

            renderingInfo.pStencilAttachment(stencilAttachment);
        }

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.PASS_BEGIN);
        performanceTimestamp = startPassTimestamp();
        KHRDynamicRendering.vkCmdBeginRenderingKHR(commandBuffer, renderingInfo);
        this.active = true;
        net.vulkanmod.integration.opengl.GlQueryObjects.onPassBegin(commandBuffer);
    }

    public Framebuffer getFramebuffer() {
        return framebuffer;
    }

    public void setFramebuffer(Framebuffer framebuffer) {
        this.framebuffer = framebuffer;
    }

    private void transitionDepthStencilAttachments(VkCommandBuffer commandBuffer, MemoryStack stack, int layout) {
        if (framebuffer.getDepthAttachment() != null) framebuffer.getDepthAttachment().markAttachmentUse();
        if (framebuffer.getStencilAttachment() != null) framebuffer.getStencilAttachment().markAttachmentUse();
        // Attachment views contain only the selected mip; other mips keep their layouts.
        if (framebuffer.getDepthAttachment() != null
                && framebuffer.getDepthAttachment().getCurrentLayout(framebuffer.getDepthAttachmentLevel()) != layout) {
            framebuffer.getDepthAttachment().transitionImageLayout(stack, commandBuffer, framebuffer.getDepthAttachmentLevel(), layout);
        }
        if (framebuffer.getStencilAttachment() != null
                && !framebuffer.hasSharedDepthStencilSubresource()
                && framebuffer.getStencilAttachment().getCurrentLayout(framebuffer.getStencilAttachmentLevel()) != layout) {
            framebuffer.getStencilAttachment().transitionImageLayout(stack, commandBuffer, framebuffer.getStencilAttachmentLevel(), layout);
        }
    }

    private void transitionDepthStencilAttachments(MemoryStack stack, VkCommandBuffer commandBuffer) {
        if (framebuffer.getDepthAttachment() != null && depthAttachmentInfo != null
                && framebuffer.getDepthAttachment().getCurrentLayout(framebuffer.getDepthAttachmentLevel()) != depthAttachmentInfo.finalLayout) {
            framebuffer.getDepthAttachment().transitionImageLayout(stack, commandBuffer, framebuffer.getDepthAttachmentLevel(), depthAttachmentInfo.finalLayout);
        }
        if (framebuffer.getStencilAttachment() != null && stencilAttachmentInfo != null
                && !framebuffer.hasSharedDepthStencilSubresource()
                && framebuffer.getStencilAttachment().getCurrentLayout(framebuffer.getStencilAttachmentLevel()) != stencilAttachmentInfo.finalLayout) {
            framebuffer.getStencilAttachment().transitionImageLayout(stack, commandBuffer, framebuffer.getStencilAttachmentLevel(), stencilAttachmentInfo.finalLayout);
        }
    }

    public void cleanUp() {
        pipelineStates = null;
        if (!Vulkan.DYNAMIC_RENDERING && this.id != VK_NULL_HANDLE && !this.cleanupScheduled) {
            this.cleanupScheduled = true;
            MemoryManager.getInstance()
                         .addGpuRetirementOp(
                                 this::destroyAfterRetirement);
        }
    }

    private void destroyAfterRetirement() {
        if (this.id == VK_NULL_HANDLE) {
            return;
        }

        vkDestroyRenderPass(Vulkan.getVkDevice(), this.id, null);
        this.id = VK_NULL_HANDLE;
        LIVE_LEGACY_RENDER_PASSES.remove(this);
    }

    /**
     * Final shutdown safety net for a legacy render pass whose owning resource
     * did not reach its normal retirement path. Device idle has already been
     * established by the caller, so this cannot race in-flight work.
     */
    public static int cleanUpLeakedAfterDeviceIdle() {
        if (Vulkan.DYNAMIC_RENDERING || LIVE_LEGACY_RENDER_PASSES.isEmpty()) {
            return 0;
        }

        RenderPass[] leaked = LIVE_LEGACY_RENDER_PASSES.toArray(RenderPass[]::new);
        for (RenderPass renderPass : leaked) {
            renderPass.destroyAfterRetirement();
        }
        return leaked.length;
    }

    public long getId() {
        return id;
    }

    public boolean isActive() {
        return this.active;
    }

    public static class AttachmentInfo {
        final Type type;
        final int format;
        int finalLayout;
        int loadOp;
        int storeOp;
        int stencilLoadOp;
        int stencilStoreOp;
        int[] loadOps;

        public AttachmentInfo(Type type, int format) {
            this.type = type;
            this.format = format;
            this.finalLayout = type.defaultLayout;

            this.loadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
            this.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
            this.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
            this.stencilStoreOp = VK_ATTACHMENT_STORE_OP_STORE;
        }

        public AttachmentInfo setOps(int loadOp, int storeOp) {
            this.loadOp = loadOp;
            this.storeOp = storeOp;

            return this;
        }

        public AttachmentInfo setStencilOps(int loadOp, int storeOp) {
            this.stencilLoadOp = loadOp;
            this.stencilStoreOp = storeOp;
            return this;
        }

        public AttachmentInfo setLoadOps(int[] loadOps) {
            this.loadOps = loadOps == null ? null : loadOps.clone();
            return this;
        }

        public int loadOp(int attachment) {
            return this.loadOps != null && attachment >= 0 && attachment < this.loadOps.length
                    ? this.loadOps[attachment]
                    : this.loadOp;
        }

        public AttachmentInfo setLoadOp(int loadOp) {
            this.loadOp = loadOp;

            return this;
        }

        public AttachmentInfo setFinalLayout(int finalLayout) {
            this.finalLayout = finalLayout;

            return this;
        }

        public enum Type {
            COLOR(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL),
            DEPTH(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL),
            STENCIL(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);

            final int defaultLayout;

            Type(int layout) {
                defaultLayout = layout;
            }
        }
    }

    public static Builder builder(Framebuffer framebuffer) {
        return new Builder(framebuffer);
    }

    public static class Builder {
        Framebuffer framebuffer;
        AttachmentInfo colorAttachmentInfo;
        AttachmentInfo depthAttachmentInfo;
        AttachmentInfo stencilAttachmentInfo;

        public Builder(Framebuffer framebuffer) {
            this.framebuffer = framebuffer;

            if (framebuffer.hasColorAttachment)
                colorAttachmentInfo = new AttachmentInfo(AttachmentInfo.Type.COLOR, framebuffer.format).setOps(VK_ATTACHMENT_LOAD_OP_CLEAR, VK_ATTACHMENT_STORE_OP_STORE);
            if (framebuffer.hasDepthAttachment)
                depthAttachmentInfo = new AttachmentInfo(AttachmentInfo.Type.DEPTH, framebuffer.depthFormat).setOps(VK_ATTACHMENT_LOAD_OP_CLEAR, VK_ATTACHMENT_STORE_OP_DONT_CARE);
            if (framebuffer.hasStencilAttachment)
                stencilAttachmentInfo = new AttachmentInfo(AttachmentInfo.Type.STENCIL, framebuffer.stencilFormat)
                        .setStencilOps(VK_ATTACHMENT_LOAD_OP_CLEAR, VK_ATTACHMENT_STORE_OP_DONT_CARE);
            if (framebuffer.getCompatPlan() != null) {
                if (colorAttachmentInfo != null) {
                    colorAttachmentInfo.setOps(VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_STORE_OP_STORE);
                    // A later draw samples these writes in this command buffer.
                    // The upload queue runs too early to perform this transition.
                    if (allColorsSampleable()) {
                        colorAttachmentInfo.setFinalLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
                    }
                }
                if (depthAttachmentInfo != null) depthAttachmentInfo.setOps(VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_STORE_OP_STORE);
                if (stencilAttachmentInfo != null) stencilAttachmentInfo.setStencilOps(VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_STORE_OP_STORE);
            }
        }

        private boolean allColorsSampleable() {
            for (int i = 0; i < framebuffer.getColorAttachmentCount(); i++) {
                if ((framebuffer.getColorAttachment(i).usage & VK_IMAGE_USAGE_SAMPLED_BIT) == 0) return false;
            }
            return true;
        }

        public RenderPass build() {
            return new RenderPass(framebuffer, colorAttachmentInfo, depthAttachmentInfo, stencilAttachmentInfo);
        }

        public Builder setLoadOp(int loadOp) {
            if (colorAttachmentInfo != null) {
                colorAttachmentInfo.setLoadOp(loadOp);
            }
            if (depthAttachmentInfo != null) {
                depthAttachmentInfo.setLoadOp(loadOp);
            }
            if (stencilAttachmentInfo != null) {
                stencilAttachmentInfo.stencilLoadOp = loadOp;
            }


            return this;
        }

        public AttachmentInfo getColorAttachmentInfo() {
            return colorAttachmentInfo;
        }

        public AttachmentInfo getDepthAttachmentInfo() {
            return depthAttachmentInfo;
        }

        public AttachmentInfo getStencilAttachmentInfo() {
            return stencilAttachmentInfo;
        }
    }

    private static void setClearColor(VkClearValue clearValue, float[] clear) {
        if (clear == null) {
            clearValue.color().float32(VRenderSystem.clearColor);
            return;
        }

        clearValue.color().float32(0, clear[0]);
        clearValue.color().float32(1, clear[1]);
        clearValue.color().float32(2, clear[2]);
        clearValue.color().float32(3, clear[3]);
    }
}
