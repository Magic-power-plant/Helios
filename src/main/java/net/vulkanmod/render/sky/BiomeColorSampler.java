package net.vulkanmod.render.sky;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.function.IntFunction;

public final class BiomeColorSampler {
    private static final double[] KERNEL = {0, 1, 4, 6, 4, 1, 0};

    private BiomeColorSampler() {}

    @FunctionalInterface
    public interface RgbFetcher {
        int fetch(int quartX, int quartY, int quartZ);
    }

    public static Vec3 sample(Vec3 position, RgbFetcher colors, IntFunction<Vec3> decode) {
        return sample(position, colors, null, decode);
    }

    static Vec3 sampleCube(Vec3 position, int[] cube, IntFunction<Vec3> decode) {
        return sample(position, null, cube, decode);
    }

    private static Vec3 sample(Vec3 position, RgbFetcher colors, int[] cube, IntFunction<Vec3> decode) {
        int baseX = Mth.floor(position.x);
        int baseY = Mth.floor(position.y);
        int baseZ = Mth.floor(position.z);
        double dx = position.x - baseX;
        double dy = position.y - baseY;
        double dz = position.z - baseZ;
        double red = 0, green = 0, blue = 0, totalWeight = 0;

        // Decoded fog colors are only valid for this sample's daylight and dimension.
        int index = 0;
        int lastRgb = 0;
        Vec3 color = null;
        for (int x = 0; x < 6; x++) {
            double weightX = Mth.lerp(dx, KERNEL[x + 1], KERNEL[x]);
            for (int y = 0; y < 6; y++) {
                double weightXY = weightX * Mth.lerp(dy, KERNEL[y + 1], KERNEL[y]);
                for (int z = 0; z < 6; z++) {
                    double weight = weightXY * Mth.lerp(dz, KERNEL[z + 1], KERNEL[z]);
                    int rgb = cube != null ? cube[index++] : colors.fetch(baseX - 2 + x, baseY - 2 + y, baseZ - 2 + z);
                    if (color == null || rgb != lastRgb) {
                        color = decode.apply(rgb);
                        lastRgb = rgb;
                    }
                    // Preserve CubicSampler's order of operations, including normalization.
                    totalWeight += weight;
                    red += color.x * weight;
                    green += color.y * weight;
                    blue += color.z * weight;
                }
            }
        }
        double scale = 1.0 / totalWeight;
        return new Vec3(red * scale, green * scale, blue * scale);
    }
}
