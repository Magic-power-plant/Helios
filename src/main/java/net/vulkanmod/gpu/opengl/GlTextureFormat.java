package net.vulkanmod.gpu.opengl;

import net.vulkanmod.gpu.TextureFormat;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

record GlTextureFormat(int internalFormat, int pixelFormat, int pixelType, int attachmentPoint, boolean requiresGl30,
                       boolean linearFiltering) {
    private static final GlTextureFormat RGBA8 = new GlTextureFormat(GL11.GL_RGBA8, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE,
            GL30.GL_COLOR_ATTACHMENT0, true, true);
    private static final GlTextureFormat RED8 = new GlTextureFormat(GL30.GL_R8, GL11.GL_RED, GL11.GL_UNSIGNED_BYTE,
            GL30.GL_COLOR_ATTACHMENT0, true, true);
    private static final GlTextureFormat RGBA16F = new GlTextureFormat(GL30.GL_RGBA16F, GL11.GL_RGBA, GL30.GL_HALF_FLOAT,
            GL30.GL_COLOR_ATTACHMENT0, true, true);
    private static final GlTextureFormat RGBA32F = new GlTextureFormat(GL30.GL_RGBA32F, GL11.GL_RGBA, GL11.GL_FLOAT,
            GL30.GL_COLOR_ATTACHMENT0, true, true);
    private static final GlTextureFormat RGB16F = new GlTextureFormat(GL30.GL_RGB16F, GL11.GL_RGB, GL30.GL_HALF_FLOAT,
            GL30.GL_COLOR_ATTACHMENT0, true, true);
    private static final GlTextureFormat RG16F = new GlTextureFormat(GL30.GL_RG16F, GL30.GL_RG, GL30.GL_HALF_FLOAT,
            GL30.GL_COLOR_ATTACHMENT0, true, true);
    private static final GlTextureFormat R16F = new GlTextureFormat(GL30.GL_R16F, GL11.GL_RED, GL30.GL_HALF_FLOAT,
            GL30.GL_COLOR_ATTACHMENT0, true, true);
    private static final GlTextureFormat R11F_G11F_B10F = new GlTextureFormat(GL30.GL_R11F_G11F_B10F, GL11.GL_RGB,
            GL30.GL_UNSIGNED_INT_10F_11F_11F_REV, GL30.GL_COLOR_ATTACHMENT0, true, true);
    private static final GlTextureFormat DEPTH32F = new GlTextureFormat(GL30.GL_DEPTH_COMPONENT32F,
            GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, GL30.GL_DEPTH_ATTACHMENT, true, true);

    static GlTextureFormat of(TextureFormat format) {
        return switch (format) {
            case RGBA8 -> RGBA8;
            case RED8 -> RED8;
            case RGBA16F -> RGBA16F;
            case RGBA32F -> RGBA32F;
            case RGB16F -> RGB16F;
            case RG16F -> RG16F;
            case R16F -> R16F;
            case R11F_G11F_B10F -> R11F_G11F_B10F;
            case DEPTH32F -> DEPTH32F;
        };
    }
}
