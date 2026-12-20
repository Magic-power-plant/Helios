package net.vulkanmod.gpu;

public enum TextureFormat {
    RGBA8(false, 4),
    DEPTH32F(true, 4),
    RED8(false, 1),
    RGBA16F(false, 8),
    RGBA32F(false, 16),
    RGB16F(false, 6),
    RG16F(false, 4),
    R16F(false, 2),
    R11F_G11F_B10F(false, 4);

    private final boolean depth;

    private final int bytesPerPixel;

    TextureFormat(boolean depth, int bytesPerPixel) {
        this.depth = depth;
        this.bytesPerPixel = bytesPerPixel;
    }

    public int bytesPerPixel() {
        return this.bytesPerPixel;
    }

    public boolean isDepth() {
        return this.depth;
    }
}
