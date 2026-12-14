package net.vulkanmod.vulkan.texture;
public final class VTextureSelector {
    public static int getTextureIdx(String n) {
        return switch (n) {
            case "Sampler0" -> 0;
            case "Sampler2" -> 2;
            default -> -1;
        };
    }
}
