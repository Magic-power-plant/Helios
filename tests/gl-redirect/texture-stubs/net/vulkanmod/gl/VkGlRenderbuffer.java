package net.vulkanmod.gl;

final class VkGlRenderbuffer {
    static int storageFormat(int format) {
        return GlUtil.vulkanFormat(format, 0);
    }
}
