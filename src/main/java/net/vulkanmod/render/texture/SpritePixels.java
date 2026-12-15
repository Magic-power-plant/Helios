package net.vulkanmod.render.texture;

import org.lwjgl.system.MemoryUtil;

/** Reads two strided RGBA frames and writes one tightly packed frame with the first frame's alpha. */
final class SpritePixels {
    private SpritePixels() {}

    static void interpolate(long a, long b, long stride, long output, int width, int height, double weight) {
        int scale = (int) (weight * 256);
        boolean exact = scale == weight * 256;
        double nextWeight = 1.0 - weight;
        for (int row = 0; row < height; row++, a += stride, b += stride) {
            for (int i = 0; i < width * 4; i += 4) {
                int first = MemoryUtil.memGetInt(a + i);
                int second = MemoryUtil.memGetInt(b + i);
                int rgb;
                if (exact) {
                    // Each 16-bit lane holds at most 255 * 256. Red and blue can be mixed together.
                    int rb = (first & 0xff00ff) * scale + (second & 0xff00ff) * (256 - scale);
                    int g = (first & 0xff00) * scale + (second & 0xff00) * (256 - scale);
                    rgb = ((rb >>> 8) & 0xff00ff) | ((g >>> 8) & 0xff00);
                } else {
                    // Preserve vanilla's double rounding and truncation for non-dyadic weights.
                    int red = (int) (weight * (first & 255) + nextWeight * (second & 255));
                    int green = (int) (weight * ((first >>> 8) & 255) + nextWeight * ((second >>> 8) & 255));
                    int blue = (int) (weight * ((first >>> 16) & 255) + nextWeight * ((second >>> 16) & 255));
                    rgb = (blue << 16) | (green << 8) | red;
                }
                MemoryUtil.memPutInt(output, (first & 0xff000000) | rgb);
                output += 4;
            }
        }
    }
}
