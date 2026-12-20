package net.vulkanmod.vulkan.shader.descriptor;

import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;

import java.util.List;

import static org.lwjgl.vulkan.VK10.*;

public class ImageDescriptor implements Descriptor {

    public enum AttachmentBindingDecision {
        WRITE_DESCRIPTOR,
        OMIT_UNUSED_ALIAS,
        REJECT_FEEDBACK_LOOP
    }

    private final int descriptorType;
    private final int binding;
    public final String qualifier;
    public final String name;
    public final int imageIdx;

    public boolean useSampler;
    public boolean isReadOnlyLayout;
    private int layout;
    private int mipLevel = -1;
    private ImageDescriptor[] storagePeers;
    private net.vulkanmod.integration.opengl.GlSamplerParameters compatibilityTextureParameters;
    private VulkanImage boundImage;
    private long boundImageView;
    private long boundSampler;

    /** Prepared only by the GL program owner; MC's legacy zero-sampler path stays unchanged. */
    public void setCompatibilityTextureParameters(net.vulkanmod.integration.opengl.GlSamplerParameters parameters) {
        this.compatibilityTextureParameters = parameters;
    }

    /** Pins a descriptor to an explicit image for backend-owned compute dispatches. */
    public void setImageBinding(VulkanImage image, long imageView, long sampler) {
        this.boundImage = java.util.Objects.requireNonNull(image, "image");
        this.boundImageView = imageView;
        this.boundSampler = sampler;
    }

    public void clearImageBinding() {
        this.boundImage = null;
        this.boundImageView = VK_NULL_HANDLE;
        this.boundSampler = VK_NULL_HANDLE;
    }

    public ImageDescriptor(int binding, String type, String name, int imageIdx) {
        this(binding, type, name, imageIdx, false);
    }

    public ImageDescriptor(int binding, String type, String name, int imageIdx, boolean isStorageImage) {
        this(binding, type, name, imageIdx, isStorageImage ? VK_DESCRIPTOR_TYPE_STORAGE_IMAGE : VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER);
    }

    public ImageDescriptor(int binding, String type, String name, int imageIdx, int descriptorType) {
        this.binding = binding;
        this.qualifier = type;
        this.name = name;
        this.imageIdx = imageIdx;

        if (this.imageIdx == -1) {
            throw new IllegalArgumentException();
        }

        this.descriptorType = descriptorType;

        boolean isStorageImage = isStorageImage();
        this.useSampler = !isStorageImage;
        setLayout(isStorageImage ? VK_IMAGE_LAYOUT_GENERAL
                : isDepthSamplerName(name) ? VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL
                : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    }

    @Override
    public int getBinding() {
        return binding;
    }

    @Override
    public int getType() {
        return descriptorType;
    }

    @Override
    public int getStages() {
        return VK_SHADER_STAGE_ALL_GRAPHICS | VK_SHADER_STAGE_COMPUTE_BIT;
    }

    public void setLayout(int layout) {
        this.layout = layout;
        this.isReadOnlyLayout = layout == VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL
                || layout == VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL;
    }

    public int getLayout() {
        return storagePeers == null || storagePeers.length == 0 ? layout : getLayout(getImage());
    }

    /**
     * Resolves read-only layouts against the physical image format, including
     * color fallbacks and depth images bound under ordinary sampler names.
     */
    public int getLayout(VulkanImage image) {
        if (isStorageImage()) {
            return VK_IMAGE_LAYOUT_GENERAL;
        }
        if (storagePeers != null && image != null) {
            for (ImageDescriptor storage : storagePeers) {
                if (samePhysicalImage(image, storage.getImage())) {
                    return VK_IMAGE_LAYOUT_GENERAL;
                }
            }
        }
        if (image != null && (layout == VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL
                || layout == VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL)) {
            return VulkanImage.isDepthOrStencilFormat(image.format)
                    ? VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL
                    : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        }
        return layout;
    }

    public void setMipLevel(int mipLevel) {
        this.mipLevel = mipLevel;
    }

    public int getMipLevel() {
        return mipLevel;
    }

    public VulkanImage getImage() {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.TEXTURES);
        try {
        return this.boundImage != null ? this.boundImage : VTextureSelector.getImage(this.imageIdx);
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.TEXTURES, perfStart);
        }
    }

    public long getImageView(VulkanImage image) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.TARGETS);
        try {
        if (this.boundImage != null) return this.boundImageView;
        long view;

        VTextureSelector.SampledView sampledView = this.getSampledView();
        if (sampledView != null)
            view = sampledView.handle();
        else if (mipLevel == -1)
            view = !isStorageImage() && VulkanImage.isDepthOrStencilFormat(image.format)
                    ? image.getDepthSampleImageView() : image.getImageView();
        else
            view = image.getLevelImageView(mipLevel);

        return view;
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.TARGETS, perfStart);
        }
    }

    public long getSampler(VulkanImage image) {
        if (!useSampler) return 0L;
        if (this.boundImage != null) return this.boundSampler;
        return net.vulkanmod.integration.opengl.GlSamplerBindings.require(tryResolveSampler(image));
    }

    /** Returns zero after recording a GL error; custom prepare can preflight without throwing. */
    public long tryResolveSampler(VulkanImage image) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.SAMPLERS);
        try {
            var selectedView = getSampledView();
            long legacy = selectedView != null ? selectedView.sampler()
                    : this.qualifier.endsWith("Shadow") && VulkanImage.isDepthOrStencilFormat(image.format)
                    ? image.getDepthCompareSampler() : image.getSampler();
            var state = net.vulkanmod.vulkan.VRenderSystem.getCompatState();
            var source = VTextureSelector.getSamplingSource(this.imageIdx);
            int unit = source.glUnit();
            var objects = state.samplers();
            // Preserve legacy MC behavior exactly while no GL sampler overrides
            // this source unit; no device query or new sampler creation needed.
            if (!source.compatibilityProgram() && (unit == -1 || unit >= 0 && unit < objects.unitCount() && objects.binding(unit) == 0)) {
                return net.vulkanmod.integration.opengl.GlSamplerBindings.resolve(objects, unit, qualifier,
                        null, legacy, (parameters, info) -> 0L, state.errors()::record);
            }
            if (unit < 0 || unit >= objects.unitCount()) {
                state.errors().record(net.vulkanmod.integration.opengl.GlCompatErrors.GL_INVALID_OPERATION);
                return 0L;
            }
            var device = net.vulkanmod.vulkan.device.DeviceManager.physicalDevice;
            var properties = net.vulkanmod.vulkan.device.DeviceManager.deviceProperties;
            if (device == null || properties == null) {
                state.errors().record(net.vulkanmod.integration.opengl.GlCompatErrors.GL_INVALID_OPERATION);
                return 0L;
            }
            try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
                var format = org.lwjgl.vulkan.VkFormatProperties.calloc(stack);
                vkGetPhysicalDeviceFormatProperties(device, image.format, format);
                int count = selectedView != null ? selectedView.mipLevelCount()
                        : mipLevel == -1 ? image.mipLevels : 1;
                var info = new net.vulkanmod.integration.opengl.GlSamplerBindings.ImageInfo(
                        image.format, image.viewType, count, format.optimalTilingFeatures(),
                        selectedView == null || selectedView.identitySwizzle(),
                        image.arrayLayers,image.depth,state.cubeMapSeamless());
                float biasLimit = properties.limits().maxSamplerLodBias();
                net.vulkanmod.integration.opengl.GlSamplerBindings.SamplerFactory factory = (parameters, imageInfo) ->
                        net.vulkanmod.vulkan.texture.SamplerManager.getCompatSampler(parameters,
                                imageInfo.format(), imageInfo.mipLevels(),
                                net.vulkanmod.integration.opengl.GlSamplerBindings.isIntegerFormat(imageInfo.format()),
                                biasLimit, biasLimit, state.errors()::record);
                if (source.compatibilityProgram() && objects.binding(unit) == 0) {
                    return net.vulkanmod.integration.opengl.GlSamplerBindings.resolveParameters(
                            compatibilityTextureParameters,qualifier,info,factory,state.errors()::record);
                }
                return net.vulkanmod.integration.opengl.GlSamplerBindings.resolve(objects, unit, qualifier,
                        info, legacy, factory, state.errors()::record);
            }
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.SAMPLERS, perfStart);
        }
    }


    @org.jetbrains.annotations.Nullable
    public VTextureSelector.SampledView getSampledView() {
        return this.boundImage == null && this.mipLevel == -1 && this.useSampler
                ? VTextureSelector.getSampledView(this.imageIdx) : null;
    }

    public boolean isStorageImage() {
        return this.descriptorType == VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
    }

    public static AttachmentBindingDecision attachmentBindingDecision(int activeAttachmentLayout,
                                                                       boolean descriptorUsed) {
        if (activeAttachmentLayout == VK_IMAGE_LAYOUT_UNDEFINED) {
            return AttachmentBindingDecision.WRITE_DESCRIPTOR;
        }
        // An inactive alias of the current framebuffer attachment cannot be sampled by the
        // shader. Preserve the existing omission contract so it does not create a feedback loop.
        if (!descriptorUsed) {
            return AttachmentBindingDecision.OMIT_UNUSED_ALIAS;
        }
        return AttachmentBindingDecision.REJECT_FEEDBACK_LOOP;
    }

    /** Planned attachments are authoritative even before the render pass is bound.
     * Conservatively cover every mip: descriptor read transitions currently cover the whole image.
     */
    public static int intendedAttachmentLayout(Framebuffer framebuffer, VulkanImage image) {
        if (samePhysicalImage(image, framebuffer.getDepthAttachment())
                || samePhysicalImage(image, framebuffer.getStencilAttachment())) {
            return VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
        }
        for (int i = 0; i < framebuffer.getColorAttachmentCount(); i++) {
            if (samePhysicalImage(image, framebuffer.getColorAttachment(i))) {
                return VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
            }
        }
        return VK_IMAGE_LAYOUT_UNDEFINED;
    }

    private static boolean samePhysicalImage(VulkanImage image, VulkanImage attachment) {
        return image != null && attachment != null
                && (image == attachment || (image.getId() != VK_NULL_HANDLE && image.getId() == attachment.getId()));
    }

    public static void normalizeAliasedStorageLayouts(List<ImageDescriptor> descriptors) {
        // Capture descriptor references once; physical bindings can change on resize or per pass.
        ImageDescriptor[] storagePeers = descriptors.stream().filter(ImageDescriptor::isStorageImage)
                .toArray(ImageDescriptor[]::new);
        for (ImageDescriptor descriptor : descriptors) {
            if (!descriptor.isStorageImage()) {
                descriptor.storagePeers = storagePeers;
            }
        }
    }

    private static boolean isDepthSamplerName(String name) {
        return "DepthSampler".equals(name)
                || name.startsWith("depthtex")
                || name.startsWith("gdepth")
                || name.startsWith("shadowtex")
                || "shadow".equals(name)
                || "watershadow".equals(name);
    }

    public static class State {
        long imageView, sampler;
        int layout;
        boolean descriptorWritten;

        public State(long imageView, long sampler) {
            set(imageView, sampler, VK_IMAGE_LAYOUT_UNDEFINED, false);
        }

        public void set(long imageView, long sampler) {
            set(imageView, sampler, VK_IMAGE_LAYOUT_UNDEFINED, false);
        }

        public void set(long imageView, long sampler, int layout, boolean descriptorWritten) {
            this.imageView = imageView;
            this.sampler = sampler;
            this.layout = layout;
            this.descriptorWritten = descriptorWritten;
        }

        public boolean isCurrentState(long imageView, long sampler) {
            return this.imageView == imageView && this.sampler == sampler;
        }

        public boolean isCurrentState(long imageView, long sampler, int layout, boolean descriptorWritten) {
            return this.imageView == imageView && this.sampler == sampler
                    && this.layout == layout && this.descriptorWritten == descriptorWritten;
        }

    }
}
