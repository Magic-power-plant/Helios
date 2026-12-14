package net.vulkanmod.gl;

import net.vulkanmod.vulkan.texture.VTextureSelector.SampledView;
import net.vulkanmod.vulkan.texture.VulkanImage;
import java.util.HashMap;
import java.util.Map;

public final class VkGlTexture {
    private static final Map<Integer, VkGlTexture> map = new HashMap<>();
    private final VulkanImage image;
    public SampledView swizzledView;

    public VkGlTexture(int id, VulkanImage image) {
        this.image = image;
        map.put(id, this);
    }

    public static VkGlTexture getTexture(int id) { return map.get(id); }
    public VulkanImage getVulkanImage() { return image; }
    public boolean hasIdentitySwizzle() { return swizzledView == null; }
    public SampledView resolveSampledView() { return swizzledView; }
}
