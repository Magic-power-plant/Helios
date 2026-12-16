package net.vulkanmod.vulkan.framebuffer;

import net.vulkanmod.vulkan.texture.VulkanImage;

public final class Framebuffer {
    public VulkanImage getDepthAttachment() { return null; }
    public VulkanImage getStencilAttachment() { return null; }
    public int getColorAttachmentCount() { return 0; }
    public VulkanImage getColorAttachment(int index) { throw new IndexOutOfBoundsException(index); }
}
