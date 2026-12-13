package net.vulkanmod.vulkan.texture;

import net.vulkanmod.vulkan.shader.GraphicsPipeline;

public final class VTextureSelector {
    public static void bindShaderTextures(GraphicsPipeline pipeline) {
        throw new AssertionError("GL programs use their own texture units");
    }
}
