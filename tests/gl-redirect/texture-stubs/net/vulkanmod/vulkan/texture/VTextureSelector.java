package net.vulkanmod.vulkan.texture;
public final class VTextureSelector {
    public record SampledView(long handle, long sampler, int baseMipLevel, int mipLevelCount, boolean identitySwizzle) {}
    public static final VulkanImage[] bound = new VulkanImage[96];
    public static void bindTexture(int i, VulkanImage v) { bound[i] = v; }
    public static VulkanImage getBoundTexture(int i) { return bound[i]; }
    public static void setActiveTexture(int i) {}
}

