package net.vulkanmod.gpu.vulkan;

import net.vulkanmod.gpu.AddressMode;
import net.vulkanmod.gpu.FilterMode;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.TextureFormat;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.texture.SamplerManager;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkFormatProperties;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.vulkan.VK10.*;

final class VkTexture extends GpuTexture {
    final VulkanImage image;
    private final VkDeviceBackend device;
    private final BitSet initialized = new BitSet();
    private final Map<MipRange, Long> views = new HashMap<>();
    private final boolean linearFiltering;
    /** Wraps an image owned elsewhere: sampled with the owner's view and sampler, never freed here. */
    private final boolean external;
    private boolean closed;

    VkTexture(VkDeviceBackend device, String label, int usage, TextureFormat format, int width, int height, int mipLevels) {
        this(device, label, usage, format, width, height, mipLevels, 1);
    }

    VkTexture(VkDeviceBackend device, String label, int usage, TextureFormat format, int width, int height,
              int mipLevels, int sampleCount) {
        super(label, usage, format, width, height, mipLevels, sampleCount);
        this.external = false;
        this.device = device;
        int vkFormat = format(format);
        this.image = VulkanImage.builder(width, height).setName(label).setFormat(vkFormat).setMipLevels(mipLevels)
                .setSamples(sampleCount).setUsage(usage(format, usage)).setClamp(true).createVulkanImage();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var properties = VkFormatProperties.calloc(stack);
            vkGetPhysicalDeviceFormatProperties(DeviceManager.physicalDevice, vkFormat, properties);
            this.linearFiltering = (properties.optimalTilingFeatures() & VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT) != 0;
        }
        this.applySampler();
    }

    /** See {@link VulkanTextures#wrap}. */
    VkTexture(VulkanImage image, String label) {
        super(label, externalUsage(image), facadeFormat(image.format), image.width, image.height,
                Math.max(1, image.mipLevels), image.samples);
        this.external = true;
        this.device = null;
        this.image = image;
        this.linearFiltering = true;
        this.initialized.set(0, this.mipLevels());
    }

    private static int externalUsage(VulkanImage image) {
        int usage = USAGE_TEXTURE_BINDING;
        if ((image.usage & (VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT)) != 0) {
            usage |= USAGE_RENDER_ATTACHMENT;
        }
        if ((image.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) != 0) usage |= USAGE_COPY_SRC;
        if ((image.usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) != 0) usage |= USAGE_COPY_DST;
        if ((image.usage & VK_IMAGE_USAGE_STORAGE_BIT) != 0) usage |= USAGE_STORAGE_IMAGE;
        return usage;
    }

    boolean external() {
        return this.external;
    }

    private static TextureFormat facadeFormat(int vkFormat) {
        return switch (vkFormat) {
            case VK_FORMAT_R8_UNORM -> TextureFormat.RED8;
            case VK_FORMAT_R16G16B16A16_SFLOAT -> TextureFormat.RGBA16F;
            case VK_FORMAT_R32G32B32A32_SFLOAT -> TextureFormat.RGBA32F;
            case VK_FORMAT_R16G16B16_SFLOAT -> TextureFormat.RGB16F;
            case VK_FORMAT_R16G16_SFLOAT -> TextureFormat.RG16F;
            case VK_FORMAT_R16_SFLOAT -> TextureFormat.R16F;
            case VK_FORMAT_B10G11R11_UFLOAT_PACK32 -> TextureFormat.R11F_G11F_B10F;
            case VK_FORMAT_D32_SFLOAT -> TextureFormat.DEPTH32F;
            // Other 4-byte colour formats (BGRA swapchain images) are reported as RGBA8; uploads and readbacks
            // move their bytes unchanged.
            default -> TextureFormat.RGBA8;
        };
    }

    static int format(TextureFormat format) {
        return switch (format) {
            case RGBA8 -> VK_FORMAT_R8G8B8A8_UNORM;
            case RED8 -> VK_FORMAT_R8_UNORM;
            case RGBA16F -> VK_FORMAT_R16G16B16A16_SFLOAT;
            case RGBA32F -> VK_FORMAT_R32G32B32A32_SFLOAT;
            case RGB16F -> VK_FORMAT_R16G16B16_SFLOAT;
            case RG16F -> VK_FORMAT_R16G16_SFLOAT;
            case R16F -> VK_FORMAT_R16_SFLOAT;
            case R11F_G11F_B10F -> VK_FORMAT_B10G11R11_UFLOAT_PACK32;
            case DEPTH32F -> VK_FORMAT_D32_SFLOAT;
        };
    }

    static int usage(TextureFormat format, int usage) {
        // Sampled usage also permits image views for transfer-only facade textures.
        int flags = VK_IMAGE_USAGE_SAMPLED_BIT;
        if ((usage & USAGE_RENDER_ATTACHMENT) != 0) {
            flags |= format.isDepth() ? VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT : VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
        }
        if ((usage & USAGE_COPY_SRC) != 0) flags |= VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        if ((usage & USAGE_COPY_DST) != 0) flags |= VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        if ((usage & USAGE_STORAGE_IMAGE) != 0) flags |= VK_IMAGE_USAGE_STORAGE_BIT;
        return flags;
    }

    @Override
    protected void validateFilter(FilterMode minFilter, FilterMode magFilter) {
        if (!this.linearFiltering && (minFilter == FilterMode.LINEAR || magFilter == FilterMode.LINEAR)) {
            throw new IllegalArgumentException("Vulkan does not support linear sampling for " + this.format());
        }
    }

    @Override
    protected void applySampler() {
        if (this.external) {
            throw new UnsupportedOperationException("Sampling of wrapped texture " + this.label() + " belongs to its owner");
        }
        if (this.sampleCount() > 1) return;
        this.image.setSampler(this.sampler(this.useMipmaps() ? this.mipLevels() : 1));
    }

    private long sampler(int count) {
        int minFilter = this.minFilter() == FilterMode.LINEAR ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        int magFilter = this.magFilter() == FilterMode.LINEAR ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        int mipMode = this.minFilter() == FilterMode.LINEAR ? VK_SAMPLER_MIPMAP_MODE_LINEAR : VK_SAMPLER_MIPMAP_MODE_NEAREST;
        return SamplerManager.getGpuSampler(address(this.addressModeU()), address(this.addressModeV()),
                minFilter, magFilter, mipMode, count - 1);
    }

    /** {@code null} samples the image's own default view and sampler (wrapped textures). */
    @org.jetbrains.annotations.Nullable
    VTextureSelector.SampledView samplingView(GpuTextureView view) {
        return this.samplingView(view, false);
    }

    @org.jetbrains.annotations.Nullable
    VTextureSelector.SampledView samplingView(GpuTextureView view, boolean forceMipmaps) {
        if (this.external) {
            return null;
        }
        if (this.sampleCount() > 1) {
            throw new IllegalStateException("Multisample texture must be resolved before sampling: " + this.label());
        }
        int base = view.baseMipLevel();
        int count = this.useMipmaps() || forceMipmaps ? view.mipLevelCount() : 1;
        long handle;
        if (base == 0 && count == this.mipLevels()) {
            handle = this.image.getImageView();
        } else if (count == 1) {
            handle = this.image.getLevelImageView(base);
        } else {
            handle = this.views.computeIfAbsent(new MipRange(base, count), range -> VulkanImage.createImageView(
                    this.image.getId(), VK_IMAGE_VIEW_TYPE_2D, this.image.format, this.image.aspect, 1,
                    range.base(), range.count()));
        }
        return new VTextureSelector.SampledView(handle, this.sampler(count), base, count);
    }

    private static int address(AddressMode mode) {
        return mode == AddressMode.REPEAT ? VK_SAMPLER_ADDRESS_MODE_REPEAT : VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    }

    boolean initialized(int level) {
        return this.initialized.get(level);
    }

    void markWritten(int level) {
        this.initialized.set(level);
    }

    @Override
    public boolean isClosed() {
        return this.closed;
    }

    @Override
    public void close() {
        if (!this.closed) {
            this.closed = true;
            if (this.external) {
                // The image stays with its owner; only render targets built on it go.
                VkDeviceBackend.onExternalTextureClosed(this);
                return;
            }
            this.device.onTextureClosed(this);
            for (long view : this.views.values()) {
                MemoryManager.getInstance().addGpuRetirementOp(() -> vkDestroyImageView(Vulkan.getVkDevice(), view, null));
            }
            this.views.clear();
            this.image.free();
        }
    }

    private record MipRange(int base, int count) {}
}
