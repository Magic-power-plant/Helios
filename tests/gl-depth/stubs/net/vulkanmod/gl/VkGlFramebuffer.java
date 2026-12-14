package net.vulkanmod.gl;

import net.vulkanmod.vulkan.texture.VulkanImage;

public final class VkGlFramebuffer {
    public static boolean readUsesGlRows() { return false; }
    public static VulkanImage getReadDepthAttachment() {
        VulkanImage image = new VulkanImage();
        image.width = 854;
        image.height = 480;
        image.format = 126;
        return image;
    }
    public static void bindFramebuffer(int target, int id) {
        throw new AssertionError("CPU test must not bind GPU");
    }
}
