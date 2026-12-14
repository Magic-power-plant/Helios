package net.vulkanmod.vulkan.texture;

import java.nio.ByteBuffer;

public final class ImageUtil {
    public static ByteBuffer downloadDepthPixel(VulkanImage image, int x, int y) {
        throw new AssertionError("CPU test must not call GPU copy");
    }
}
