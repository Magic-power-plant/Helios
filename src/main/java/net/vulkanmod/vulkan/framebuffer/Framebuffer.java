package net.vulkanmod.vulkan.framebuffer;

import it.unimi.dsi.fastutil.objects.Reference2LongArrayMap;
import net.vulkanmod.integration.opengl.FormatCapabilitySelector;
import net.vulkanmod.integration.opengl.GlFormatTranslator;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.apache.commons.lang3.Validate;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.lwjgl.opengl.GL30;

import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import static net.vulkanmod.vulkan.Vulkan.DYNAMIC_RENDERING;
import static net.vulkanmod.vulkan.device.DeviceManager.deviceProperties;
import static org.lwjgl.vulkan.VK10.*;

public class Framebuffer {
    public static final int DEFAULT_FORMAT = VK_FORMAT_R8G8B8A8_UNORM;

    /**
     * Device-idle shutdown safety net for framebuffer objects whose owning
     * render target did not reach its normal cleanup path.  This tracks only
     * owners with active per-render-pass handles, not image allocations;
     * normal cleanup remains the authoritative path.
     */
    private static final Set<Framebuffer> LIVE_FRAMEBUFFERS =
            Collections.newSetFromMap(new IdentityHashMap<>());

    public final String name;
    /**
     * Rendered rows are stored in OpenGL order (row 0 = bottom): positive viewport, GL scissor rows and an
     * inverted pipeline winding. Set only for framebuffers of mod-created raw GL FBOs, which sample their own
     * attachments with GL texture coordinates; VulkanMod-managed targets keep the flipped convention.
     */
    public boolean glRowOrder;
    protected int format;
    protected int depthFormat;
    protected int stencilFormat;
    protected int width, height;
    protected boolean linearFiltering;
    protected boolean depthLinearFiltering;
    protected int attachmentCount;
    protected boolean ownsImages;
    protected float[][] colorClearValues;

    boolean hasColorAttachment;
    boolean hasDepthAttachment;
    boolean hasStencilAttachment;

    private VulkanImage colorAttachment;
    private VulkanImage[] colorAttachments = new VulkanImage[0];
    protected VulkanImage depthAttachment;
    protected VulkanImage stencilAttachment;

    private int level;
    private net.vulkanmod.integration.opengl.GlFramebufferPlan compatPlan;

    private final Reference2LongArrayMap<RenderPass> renderpassToFramebufferMap = new Reference2LongArrayMap<>();

    // SwapChain
    protected Framebuffer() {
        this.name = null;
    }

    public Framebuffer(Builder builder) {
        this.name = builder.name;
        this.format = builder.format;
        this.depthFormat = builder.depthFormat;
        this.stencilFormat = builder.stencilFormat;
        this.width = builder.useAttachmentMipExtent ? Math.max(1, builder.width >> builder.level) : builder.width;
        this.height = builder.useAttachmentMipExtent ? Math.max(1, builder.height >> builder.level) : builder.height;
        this.linearFiltering = builder.linearFiltering;
        this.depthLinearFiltering = builder.depthLinearFiltering;
        this.attachmentCount = builder.attachmentCount;
        this.hasColorAttachment = builder.hasColorAttachment;
        this.hasDepthAttachment = builder.hasDepthAttachment;
        this.hasStencilAttachment = builder.hasStencilAttachment;
        this.ownsImages = builder.createImages;
        this.colorClearValues = copyClearValues(builder.colorClearValues);

        if (builder.createImages)
            this.createImages();
        else {
            this.colorAttachment = builder.colorAttachment;
            this.colorAttachments = builder.colorAttachments;
            this.depthAttachment = builder.depthAttachment;
            this.stencilAttachment = builder.stencilAttachment;
        }

        this.level = builder.level;
        this.compatPlan = builder.compatPlan;
    }

    public void createImages() {
        if (this.hasDepthAttachment && this.hasStencilAttachment
                && !VulkanImage.isStencilFormat(this.depthFormat)) {
            FormatCapabilitySelector.Selection selection = FormatCapabilitySelector.selectForDevice(
                    GlFormatTranslator.translate(GL30.GL_DEPTH24_STENCIL8),
                    VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT);
            if (!selection.supported()) {
                throw new IllegalStateException("No supported combined depth/stencil format: " + selection.reason());
            }
            this.depthFormat = selection.format();
            this.stencilFormat = selection.format();
        }
        else if (this.hasStencilAttachment && !this.hasDepthAttachment) {
            FormatCapabilitySelector.Selection selection = FormatCapabilitySelector.selectForDevice(
                    GlFormatTranslator.translate(GL30.GL_STENCIL_INDEX8),
                    VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT);
            if (!selection.supported()) {
                throw new IllegalStateException("No supported stencil format: " + selection.reason());
            }
            this.stencilFormat = selection.format();
        }

        if (this.hasColorAttachment) {
            this.colorAttachments = new VulkanImage[this.attachmentCount];
            for (int i = 0; i < this.colorAttachments.length; i++) {
                this.colorAttachments[i] =
                        VulkanImage.builder(this.width, this.height)
                                   .setName(this.name != null ? String.format("%s Color %d", this.name, i) : null)
                                   .setFormat(format)
                                   .setUsage(VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT)
                                   .setLinearFiltering(linearFiltering)
                                   .setClamp(true)
                                   .createVulkanImage();
            }
            this.colorAttachment = this.colorAttachments[0];
        }

        if (this.hasDepthAttachment) {
            this.depthAttachment = VulkanImage.builder(width, height)
                                              .setName(this.name != null ? String.format("%s Depth", this.name) : null)
                                              .setFormat(depthFormat)
                                              .setUsage(VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
                                                      | VK_IMAGE_USAGE_TRANSFER_SRC_BIT)
                                              .setLinearFiltering(depthLinearFiltering)
                                              .setClamp(true)
                                              .createVulkanImage();

        }

        if (this.hasStencilAttachment) {
            if (this.depthAttachment != null && VulkanImage.isStencilFormat(this.depthAttachment.format)) {
                this.stencilAttachment = this.depthAttachment;
                this.stencilFormat = this.depthAttachment.format;
            }
            else {
                this.stencilAttachment = VulkanImage.builder(width, height)
                                                     .setName(this.name != null ? String.format("%s Stencil", this.name) : null)
                                                     .setFormat(stencilFormat)
                                                     .setUsage(VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT)
                                                     .setLinearFiltering(false)
                                                     .setClamp(true)
                                                     .createVulkanImage();
            }
        }
    }

    public void resize(int newWidth, int newHeight) {
        this.width = newWidth;
        this.height = newHeight;

        this.cleanUp();

        this.createImages();
    }

    private long createFramebuffer(RenderPass renderPass) {
        try (MemoryStack stack = MemoryStack.stackPush()) {

            int attachmentCount = getColorAttachmentCount()
                    + (depthAttachment != null ? 1 : 0)
                    + (stencilAttachment != null && stencilAttachment != depthAttachment ? 1 : 0);
            if (attachmentCount == 0) {
                throw new IllegalStateException();
            }
            LongBuffer attachments = stack.mallocLong(attachmentCount);
            for (int i = 0; i < this.colorAttachments.length; i++) {
                attachments.put(getColorAttachmentView(i));
            }
            if (depthAttachment != null) {
                attachments.put(getDepthAttachmentView());
            }
            if (stencilAttachment != null && stencilAttachment != depthAttachment) {
                attachments.put(getStencilAttachmentView());
            }
            attachments.flip();

            LongBuffer pFramebuffer = stack.mallocLong(1);

            VkFramebufferCreateInfo framebufferInfo = VkFramebufferCreateInfo.calloc(stack);
            framebufferInfo.sType$Default();
            framebufferInfo.renderPass(renderPass.getId());
            framebufferInfo.width(this.width);
            framebufferInfo.height(this.height);
            framebufferInfo.layers(getLayers());
            framebufferInfo.pAttachments(attachments);

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.FRAMEBUFFER_CREATE);
            if (VK10.vkCreateFramebuffer(Vulkan.getVkDevice(), framebufferInfo, null, pFramebuffer) != VK_SUCCESS) {
                throw new RuntimeException("Failed to create framebuffer");
            }

            return pFramebuffer.get(0);
        }
    }

    public void beginRenderPass(VkCommandBuffer commandBuffer, RenderPass renderPass, MemoryStack stack) {
        renderPass.setFramebuffer(this);

        if (!DYNAMIC_RENDERING) {
            long framebufferId = this.getFramebufferId(renderPass);
            renderPass.beginRenderPass(commandBuffer, framebufferId, stack);
        }
        else {
            renderPass.beginDynamicRendering(commandBuffer, stack);
        }
    }

    protected long getFramebufferId(RenderPass renderPass) {
        LIVE_FRAMEBUFFERS.add(this);
        return this.renderpassToFramebufferMap.computeIfAbsent(renderPass, renderPass1 -> createFramebuffer(renderPass));
    }

    public VkViewport.Buffer viewport(MemoryStack stack) {
        VkViewport.Buffer viewport = VkViewport.malloc(1, stack);
        viewport.x(0.0f);
        viewport.y(this.height);
        viewport.width(this.width);
        viewport.height(-this.height);
        viewport.minDepth(0.0f);
        viewport.maxDepth(1.0f);

        return viewport;
    }

    public VkRect2D.Buffer scissor(MemoryStack stack) {
        VkRect2D.Buffer scissor = VkRect2D.malloc(1, stack);
        scissor.offset().set(0, 0);
        scissor.extent().set(this.width, this.height);

        return scissor;
    }

    public void cleanUp() {
        cleanUp(this.ownsImages);
    }

    public void cleanUp(boolean cleanImages) {
        if (cleanImages) {
            if (this.colorAttachment != null)
                this.colorAttachment.free();
            for (int i = 1; i < this.colorAttachments.length; i++) {
                this.colorAttachments[i].free();
            }

            if (this.depthAttachment != null)
                this.depthAttachment.free();
            if (this.stencilAttachment != null && this.stencilAttachment != this.depthAttachment)
                this.stencilAttachment.free();
        }

        final VkDevice device = Vulkan.getVkDevice();
        final var ids = renderpassToFramebufferMap.values().toLongArray();

        MemoryManager.getInstance().addGpuRetirementOp(
                () -> Arrays.stream(ids).forEach(id ->
                        vkDestroyFramebuffer(device, id, null))
        );


        renderpassToFramebufferMap.clear();
        LIVE_FRAMEBUFFERS.remove(this);
    }

    /**
     * Final device-idle recovery for framebuffer handles that were never
     * reached by a normal owner cleanup path.  The caller must have already
     * waited for the device and drained normal GPU retirement operations.
     */
    public static int cleanUpLeakedAfterDeviceIdle() {
        int destroyed = 0;
        Framebuffer[] framebuffers = LIVE_FRAMEBUFFERS.toArray(Framebuffer[]::new);
        VkDevice device = Vulkan.getVkDevice();
        for (Framebuffer framebuffer : framebuffers) {
            long[] ids = framebuffer.renderpassToFramebufferMap.values().toLongArray();
            for (long id : ids) {
                if (id != VK_NULL_HANDLE) {
                    vkDestroyFramebuffer(device, id, null);
                    destroyed++;
                }
            }
            framebuffer.renderpassToFramebufferMap.clear();
            LIVE_FRAMEBUFFERS.remove(framebuffer);
        }
        return destroyed;
    }

    public void setLevel(int level) {
        int maxLevel = this.colorAttachment.mipLevels - 1;
        if (level > maxLevel) {
            throw new IllegalStateException(
                    "Requested mip level (%d) greater than color attachments max mip level (%d)"
                            .formatted(level, maxLevel));
        }

        this.level = level;
    }

    public int getLevel() {
        return this.level;
    }

    public long getDepthImageView() {
        return depthAttachment == null ? 0L : compatPlan == null ? depthAttachment.getImageView() : getDepthAttachmentView();
    }

    public net.vulkanmod.integration.opengl.GlFramebufferPlan getCompatPlan() { return compatPlan; }
    public net.vulkanmod.integration.opengl.GlFramebufferPlan getGlFramebufferPlan() { return compatPlan; }
    public int getLayers() { return compatPlan == null ? 1 : compatPlan.layers(); }
    public int getLayerCount() { return getLayers(); }
    public int getSamples() {
        if (compatPlan != null) return compatPlan.vkSamples();
        VulkanImage image = colorAttachment != null ? colorAttachment : depthAttachment != null ? depthAttachment : stencilAttachment;
        return image == null ? VK_SAMPLE_COUNT_1_BIT : image.samples;
    }
    /** Number of fragment-output locations, NOT number of populated images. */
    public int getColorOutputCount() { return compatPlan == null ? getColorAttachmentCount() : compatPlan.outputCount(); }
    public int getColorPhysicalIndex(int location) { return compatPlan == null ? location : compatPlan.physicalIndex(location); }
    public VulkanImage getColorOutputAttachment(int location) {
        int physical = getColorPhysicalIndex(location);
        return physical == VK_ATTACHMENT_UNUSED ? null : getColorAttachment(physical);
    }
    public int getColorOutputFormat(int location) {
        VulkanImage image = getColorOutputAttachment(location);
        return image == null ? VK_FORMAT_UNDEFINED : image.format;
    }
    public long getColorAttachmentView(int physical) {
        return compatPlan == null ? colorAttachments[physical].getLevelImageView(level) : compatPlan.physicalAttachments().get(physical).view();
    }
    public int getColorAttachmentLevel(int physical) {
        return compatPlan == null ? level : compatPlan.physicalAttachments().get(physical).mip();
    }
    public long getDepthAttachmentView() {
        return depthAttachment == null ? 0L : compatPlan == null ? depthAttachment.getLevelImageView(level) : compatPlan.depth().view();
    }
    public long getStencilAttachmentView() {
        return stencilAttachment == null ? 0L : compatPlan == null ? stencilAttachment.getLevelImageView(level) : compatPlan.stencil().view();
    }
    public int getDepthAttachmentLevel() { return compatPlan == null || compatPlan.depth() == null ? level : compatPlan.depth().mip(); }
    public int getStencilAttachmentLevel() { return compatPlan == null || compatPlan.stencil() == null ? level : compatPlan.stencil().mip(); }
    public boolean hasSharedDepthStencilSubresource() {
        return compatPlan == null ? depthAttachment == stencilAttachment : compatPlan.depth() != null && compatPlan.stencil() != null
                && net.vulkanmod.integration.opengl.GlFramebufferPlan.sameImage(compatPlan.depth(), compatPlan.stencil());
    }


    public VulkanImage getDepthAttachment() {
        return depthAttachment;
    }

    public VulkanImage getStencilAttachment() {
        return stencilAttachment;
    }

    public VulkanImage getColorAttachment() {
        return colorAttachment;
    }

    public VulkanImage getColorAttachment(int index) {
        if (index < 0 || index >= this.colorAttachments.length) {
            throw new IndexOutOfBoundsException(index);
        }
        return this.colorAttachments[index];
    }

    public VulkanImage[] getColorAttachments() {
        return this.colorAttachments;
    }

    public float[] getColorClearValue(int index) {
        if (this.colorClearValues == null || index < 0 || index >= this.colorClearValues.length || this.colorClearValues[index] == null) {
            return null;
        }
        return this.colorClearValues[index];
    }

    public int getColorAttachmentCount() {
        return this.colorAttachments.length;
    }

    public long getColorAttachmentView() {
        return getColorAttachmentView(0);
    }

    public int getWidth() {
        return this.width;
    }

    public int getHeight() {
        return this.height;
    }

    public int getFormat() {
        return this.format;
    }

    public int getColorAttachmentFormat(int index) {
        if (index < 0 || index >= this.colorAttachments.length) {
            throw new IndexOutOfBoundsException(index);
        }
        return this.colorAttachments[index].format;
    }

    public int getDepthFormat() {
        return this.depthFormat;
    }

    public int getStencilFormat() {
        return this.stencilFormat;
    }

    public boolean hasDepthAttachment() {
        return hasDepthAttachment;
    }

    public boolean hasStencilAttachment() {
        return hasStencilAttachment;
    }

    public boolean hasCombinedDepthStencilAttachment() {
        return depthAttachment != null && depthAttachment == stencilAttachment;
    }

    public static Builder builder(int width, int height, int colorAttachments, boolean hasDepthAttachment) {
        return new Builder(width, height, colorAttachments, hasDepthAttachment);
    }

    public static Builder builder(int width, int height, int colorAttachments,
                                  boolean hasDepthAttachment, boolean hasStencilAttachment) {
        return new Builder(width, height, colorAttachments, hasDepthAttachment, hasStencilAttachment);
    }

    /** Borrowed attachment views and images retain their original ownership. */
    public static Builder builder(net.vulkanmod.integration.opengl.GlFramebufferPlan plan, VulkanImage[] physicalImages) {
        return new Builder(plan, physicalImages);
    }

    public static Builder builder(VulkanImage colorAttachment, VulkanImage depthAttachment) {
        return new Builder(colorAttachment, depthAttachment);
    }

    public static Builder builder(VulkanImage[] colorAttachments, VulkanImage depthAttachment) {
        return new Builder(colorAttachments, depthAttachment);
    }

    public static Builder builder(VulkanImage colorAttachment, VulkanImage depthAttachment,
                                  VulkanImage stencilAttachment) {
        return new Builder(new VulkanImage[] { colorAttachment }, depthAttachment, stencilAttachment);
    }

    public static Builder builder(VulkanImage[] colorAttachments, VulkanImage depthAttachment,
                                  VulkanImage stencilAttachment) {
        return new Builder(colorAttachments, depthAttachment, stencilAttachment);
    }

    private static float[][] copyClearValues(float[][] values) {
        if (values == null) {
            return null;
        }
        float[][] copy = new float[values.length][];
        for (int i = 0; i < values.length; i++) {
            copy[i] = values[i] == null ? null : values[i].clone();
        }
        return copy;
    }

    public static class Builder {
        final String name;
        final boolean createImages;
        final int width, height;
        int format, depthFormat, stencilFormat;

        VulkanImage colorAttachment;
        VulkanImage[] colorAttachments = new VulkanImage[0];
        VulkanImage depthAttachment;
        VulkanImage stencilAttachment;

        boolean hasColorAttachment;
        boolean hasDepthAttachment;
        boolean hasStencilAttachment;

        boolean linearFiltering;
        boolean depthLinearFiltering;
        int attachmentCount;
        float[][] colorClearValues;

        int level = 0;
        boolean useAttachmentMipExtent;
        net.vulkanmod.integration.opengl.GlFramebufferPlan compatPlan;

        public Builder(int width, int height, int colorAttachments, boolean hasDepthAttachment) {
            this(null, width, height, colorAttachments, hasDepthAttachment, false);
        }

        public Builder(int width, int height, int colorAttachments,
                       boolean hasDepthAttachment, boolean hasStencilAttachment) {
            this(null, width, height, colorAttachments, hasDepthAttachment, hasStencilAttachment);
        }

        public Builder(String name, int width, int height, int colorAttachments, boolean hasDepthAttachment) {
            this(name, width, height, colorAttachments, hasDepthAttachment, false);
        }

        public Builder(String name, int width, int height, int colorAttachments,
                       boolean hasDepthAttachment, boolean hasStencilAttachment) {
            Validate.isTrue(colorAttachments > 0 || hasDepthAttachment || hasStencilAttachment, "At least 1 attachment needed");

            if (deviceProperties != null) {
                Validate.isTrue(colorAttachments <= deviceProperties.limits().maxColorAttachments(),
                        "Requested %d color attachments, but the selected Vulkan device supports only %d",
                        colorAttachments, deviceProperties.limits().maxColorAttachments());
            }

            this.name = name;
            this.createImages = true;
            this.format = DEFAULT_FORMAT;
            this.depthFormat = Vulkan.getDefaultDepthFormat();
            this.stencilFormat = VK_FORMAT_S8_UINT;
            this.linearFiltering = true;
            this.depthLinearFiltering = false;

            this.width = width;
            this.height = height;
            this.attachmentCount = colorAttachments;
            this.hasColorAttachment = colorAttachments > 0;
            this.hasDepthAttachment = hasDepthAttachment;
            this.hasStencilAttachment = hasStencilAttachment;
        }

        public Builder(VulkanImage colorAttachment, VulkanImage depthAttachment) {
            this(new VulkanImage[] { colorAttachment }, depthAttachment, null);
        }

        public Builder(VulkanImage[] colorAttachments, VulkanImage depthAttachment) {
            this(colorAttachments, depthAttachment, null);
        }

        public Builder(VulkanImage[] colorAttachments, VulkanImage depthAttachment,
                       VulkanImage stencilAttachment) {
            Validate.isTrue(colorAttachments.length > 0 || depthAttachment != null || stencilAttachment != null,
                    "At least 1 attachment needed");
            this.name = null;
            this.createImages = false;
            this.colorAttachment = colorAttachments.length > 0 ? colorAttachments[0] : null;
            this.colorAttachments = colorAttachments;
            this.depthAttachment = depthAttachment;
            this.stencilAttachment = stencilAttachment;

            VulkanImage sizeSource = this.colorAttachment != null ? this.colorAttachment
                    : (depthAttachment != null ? depthAttachment : stencilAttachment);
            this.format = this.colorAttachment != null ? this.colorAttachment.format : 0;

            this.width = sizeSource.width;
            this.height = sizeSource.height;
            this.attachmentCount = colorAttachments.length;
            this.hasColorAttachment = colorAttachments.length > 0;
            this.hasDepthAttachment = depthAttachment != null;
            this.hasStencilAttachment = stencilAttachment != null;

            this.depthFormat = this.hasDepthAttachment ? depthAttachment.format : 0;
            this.stencilFormat = this.hasStencilAttachment ? stencilAttachment.format : 0;
            this.linearFiltering = true;
            this.depthLinearFiltering = false;
        }

        public Builder(net.vulkanmod.integration.opengl.GlFramebufferPlan plan, VulkanImage[] images) {
            Validate.isTrue(plan != null && images != null && images.length == plan.physicalAttachments().size(), "Plan/images mismatch");
            String backendLimitation = plan.backendLimitation();
            if (backendLimitation != null) throw new IllegalArgumentException(backendLimitation);
            for (int i = 0; i < images.length; i++) {
                var a = plan.physicalAttachments().get(i);
                Validate.isTrue(images[i] != null && images[i].getId() == a.image() && images[i].format == a.format()
                        && images[i].samples == a.vkSamples() && a.view() != 0L, "Unprepared or mismatched framebuffer attachment %d", i);
            }
            int colorCount = images.length - (plan.depthIndex() >= 0 ? 1 : 0)
                    - (plan.stencilIndex() >= 0 && plan.stencilIndex() != plan.depthIndex() ? 1 : 0);
            this.name = null;
            this.createImages = false;
            this.width = plan.width(); this.height = plan.height();
            this.compatPlan = plan;
            this.colorAttachments = Arrays.copyOf(images, colorCount);
            this.colorAttachment = colorCount == 0 ? null : this.colorAttachments[0];
            this.depthAttachment = plan.depthIndex() < 0 ? null : images[plan.depthIndex()];
            this.stencilAttachment = plan.stencilIndex() < 0 ? null : images[plan.stencilIndex()];
            this.attachmentCount = colorCount;
            this.hasColorAttachment = colorCount != 0;
            this.hasDepthAttachment = depthAttachment != null;
            this.hasStencilAttachment = stencilAttachment != null;
            this.format = colorAttachment == null ? VK_FORMAT_UNDEFINED : colorAttachment.format;
            this.depthFormat = depthAttachment == null ? VK_FORMAT_UNDEFINED : depthAttachment.format;
            this.stencilFormat = stencilAttachment == null ? VK_FORMAT_UNDEFINED : stencilAttachment.format;
        }

        public Framebuffer build() {
            return new Framebuffer(this);
        }

        public Builder setColorClearValues(float[][] colorClearValues) {
            this.colorClearValues = copyClearValues(colorClearValues);
            return this;
        }

        public Builder setLevel(int level) {
            this.level = level;

            return this;
        }

        /** Selects one mip of the supplied attachments and matches the framebuffer extent to it. */
        public Builder setAttachmentMipLevel(int level) {
            this.useAttachmentMipExtent = true;
            return this.setLevel(level);
        }

        public Builder setFormat(int format) {
            this.format = format;

            return this;
        }

        public Builder setDepthFormat(int format) {
            this.depthFormat = format;
            return this;
        }

        public Builder setStencilFormat(int format) {
            this.stencilFormat = format;
            return this;
        }

        public Builder setLinearFiltering(boolean b) {
            this.linearFiltering = b;

            return this;
        }

        public Builder setDepthLinearFiltering(boolean b) {
            this.depthLinearFiltering = b;

            return this;
        }

    }
}
