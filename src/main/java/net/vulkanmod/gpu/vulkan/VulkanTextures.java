package net.vulkanmod.gpu.vulkan;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.jetbrains.annotations.Nullable;

/** Vulkan-only bridge for renderer code that holds VulkanMod images and draws through the GPU API. */
public final class VulkanTextures {
    private VulkanTextures() {
    }

    /**
     * A view of {@code image} for binding to a sampler. The image stays owned by its caller: it is sampled with its
     * own view and sampler, closing the view does not free it, and it must outlive the draws that use it.
     */
    public static GpuTextureView wrap(VulkanImage image, String label) {
        return GpuDevice.get().createTextureView(texture(image));
    }

    /** Borrow the current block atlas without binding it into RenderSystem or a legacy selector. */
    public static @Nullable GpuTextureView worldBlockAtlas() {
        RenderSystem.assertOnRenderThread();
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        var atlas = minecraft.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS);
        return wrapTextureId(atlas.getId(), "World block atlas");
    }

    /** Borrow the actual world lightmap, not whatever a GUI draw left in shader sampler 2. */
    public static @Nullable GpuTextureView worldLightmap() {
        RenderSystem.assertOnRenderThread();
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        if (minecraft.level == null || minecraft.gameRenderer == null) return null;
        var owner = minecraft.gameRenderer.lightTexture();
        if (owner == null) return null;
        var texture = ((net.vulkanmod.mixin.texture.update.LightTextureAccessor) owner).vulkanmod$getLightTexture();
        return texture == null ? null : wrapTextureId(texture.getId(), "World lightmap");
    }

    private static @Nullable GpuTextureView wrapTextureId(int id, String label) {
        var texture = net.vulkanmod.gl.VkGlTexture.getTexture(id);
        VulkanImage image = texture == null ? null : texture.getVulkanImage();
        return image == null || !supports(image) ? null : wrap(image, label);
    }

    /** Whether {@link #texture} reports {@code image}'s format faithfully (its own or a byte-compatible one). */
    public static boolean supports(VulkanImage image) {
        return switch (image.format) {
            case org.lwjgl.vulkan.VK10.VK_FORMAT_R8_UNORM, org.lwjgl.vulkan.VK10.VK_FORMAT_R8G8B8A8_UNORM,
                 org.lwjgl.vulkan.VK10.VK_FORMAT_B8G8R8A8_UNORM, org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16B16A16_SFLOAT,
                 org.lwjgl.vulkan.VK10.VK_FORMAT_R32G32B32A32_SFLOAT,
                 org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16B16_SFLOAT,
                 org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16_SFLOAT, org.lwjgl.vulkan.VK10.VK_FORMAT_R16_SFLOAT,
                 org.lwjgl.vulkan.VK10.VK_FORMAT_B10G11R11_UFLOAT_PACK32,
                 org.lwjgl.vulkan.VK10.VK_FORMAT_D32_SFLOAT -> true;
            default -> false;
        };
    }

    public static VulkanImage image(GpuTexture texture) {
        return ((VkTexture) texture).image;
    }

    /** Removes cached framebuffers before the owner queues the image for reclamation. */
    public static void closeWrapper(VulkanImage image) {
        if (image.gpuTexture() instanceof VkTexture wrapper) {
            image.setGpuTexture(null);
            wrapper.close();
        }
    }

    /** Reuses the API framebuffer and load pass for compatible GL attachments. */
    public static @Nullable VkTarget compatibilityTarget(@Nullable VulkanImage color, @Nullable VulkanImage depth) {
        if (!RenderSystem.isOnRenderThread() || (color == null && depth == null) || (color != null && depth != null
                && (color.width != depth.width || color.height != depth.height))) {
            return null;
        }
        VkTexture colorTexture = attachment(color, false);
        VkTexture depthTexture = attachment(depth, true);
        if ((color != null && colorTexture == null) || (depth != null && depthTexture == null)) {
            return null;
        }
        GpuDevice.get();
        return VkDeviceBackend.compatibilityTarget(colorTexture, depthTexture);
    }

    private static @Nullable VkTexture attachment(@Nullable VulkanImage image, boolean depth) {
        if (image == null || !supports(image)) return null;
        VkTexture texture = (VkTexture) texture(image);
        return (texture.usage() & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0 && texture.format().isDepth() == depth
                ? texture : null;
    }

    /**
     * The cached API wrapper borrows the image and its sampler. Closing it drops the framebuffers it references.
     */
    public static GpuTexture texture(VulkanImage image) {
        if (image.gpuTexture() instanceof VkTexture texture && !texture.isClosed()) {
            return texture;
        }
        VkTexture texture = new VkTexture(image, "Wrapped " + image.name);
        image.setGpuTexture(texture);
        return texture;
    }
}
