package net.vulkanmod.gl;

import net.vulkanmod.vulkan.texture.VTextureSelector.SampledView;
import net.vulkanmod.vulkan.texture.VulkanImage;
import java.util.HashMap;
import java.util.Map;

public class VkGlTexture {
    public static final Map<Integer, VkGlTexture> textures = new HashMap<>();
    private final VulkanImage image;
    public VkGlTexture(VulkanImage image) { this.image = image; }
    public static VkGlTexture getTexture(int id) { return textures.get(id); }
    public VulkanImage getVulkanImage() { return image; }
    public boolean hasIdentitySwizzle() { return true; }
    public SampledView resolveSampledView() { throw new AssertionError("Unexpected view for identity texture"); }
}
