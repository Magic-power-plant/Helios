import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.sky.BiomeColorSampler;
import net.vulkanmod.render.sky.BiomeColorCache;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BiomeColorSamplerTest {
    private static final class WorldColors extends BiomeColorCache {
        int reads;
        int tint;
        int failAt = -1;

        int sky(int x, int y, int z) {
            return tint ^ x * 73856093 ^ y * 19349663 ^ z * 83492791;
        }

        @Override
        protected long fetch(int x, int y, int z) {
            if (++reads == failAt) throw new IllegalStateException("Unavailable biome");
            int color = sky(x, y, z);
            return pack(color, ~color);
        }
    }

    @Test
    void sharesRawColorsAcrossDaylightAndSubQuartMovement() {
        var cache = new WorldColors();
        for (Vec3 position : new Vec3[]{new Vec3(-1, 0, 0), new Vec3(-0.01, 0.75, 0.999)}) {
            for (float light : new float[]{0, 0.26f, 1}) {
                float rg = light * 0.94F + 0.06F;
                float blue = light * 0.91F + 0.09F;
                IntFunction<Vec3> fog = rgb -> Vec3.fromRGB24(rgb).multiply(rg, rg, blue);
                assertEquals(CubicSampler.gaussianSampleVec3(position,
                        (x, y, z) -> fog.apply(~cache.sky(x, y, z))), cache.fog(position, fog));
                assertEquals(CubicSampler.gaussianSampleVec3(position,
                        (x, y, z) -> Vec3.fromRGB24(cache.sky(x, y, z))), cache.sky(position));
            }
        }
        assertEquals(216, cache.reads);
        cache.sky(Vec3.ZERO);
        cache.sky(new Vec3(0, 1, 0));
        cache.sky(new Vec3(0, 1, -0.01));
        assertEquals(4 * 216, cache.reads);
    }

    @Test
    void invalidatesOnlyIntersectingChunksAndNeverPublishesPartialRefills() {
        var cache = new WorldColors();
        Vec3 pos = new Vec3(-2.5, 0, 1.25);
        var first = cache.sky(pos);
        cache.invalidateChunk(-3, 0);
        cache.invalidateChunk(-1, 2);
        assertEquals(first, cache.sky(pos));
        assertEquals(216, cache.reads);
        for (int x = -2; x <= 0; x++) {
            for (int z = -1; z <= 1; z++) {
                cache.tint += 12345;
                cache.invalidateChunk(x, z);
                assertEquals(CubicSampler.gaussianSampleVec3(pos,
                        (a, b, c) -> Vec3.fromRGB24(cache.sky(a, b, c))), cache.sky(pos));
            }
        }
        assertEquals(10 * 216, cache.reads);
        cache.failAt = cache.reads + 50;
        assertThrows(IllegalStateException.class, () -> cache.sky(Vec3.ZERO));
        cache.tint = 0;
        assertEquals(first, cache.sky(pos));
        assertEquals(cache.failAt + 216, cache.reads);
        cache.tint = 0xabcdef;
        cache.invalidate();
        assertEquals(CubicSampler.gaussianSampleVec3(pos,
                (x, y, z) -> Vec3.fromRGB24(cache.sky(x, y, z))), cache.sky(pos));
        assertEquals(first, new WorldColors().sky(pos));
    }

    @Test
    void matchesVanillaAcrossBiomeBoundaries() {
        var random = new Random(171660);
        BiomeColorSampler.RgbFetcher colors = (x, y, z) -> x * 73856093 ^ y * 19349663 ^ (z >> 1) * 83492791;
        for (int i = 0; i < 64; i++) {
            Vec3 position = switch (i) {
                case 0 -> Vec3.ZERO;
                case 1 -> new Vec3(-1.00000001, -0.5, 0.99999999);
                case 2 -> new Vec3(7499999.25, 63.5, -7499999.75);
                default -> new Vec3(random.nextDouble(-1000, 1000), random.nextDouble(-20, 90), random.nextDouble(-1000, 1000));
            };
            compare(position, colors, Vec3::fromRGB24);
            // Exercise the built-in fog transforms without bootstrapping Forge's dimension registries.
            compare(position, colors, rgb -> Vec3.fromRGB24(rgb).scale(0.15F));
            float brightness = i < 2 ? i : random.nextFloat();
            float rg = brightness * 0.94F + 0.06F;
            float blue = brightness * 0.91F + 0.09F;
            compare(position, colors, rgb -> Vec3.fromRGB24(rgb).multiply(rg, rg, blue));
        }
    }

    private static void compare(Vec3 position, BiomeColorSampler.RgbFetcher colors, IntFunction<Vec3> decode) {
        Vec3 expected = CubicSampler.gaussianSampleVec3(position, (x, y, z) -> decode.apply(colors.fetch(x, y, z)));
        assertEquals(expected, BiomeColorSampler.sample(position, colors, decode));
    }

    @Test
    void reusesOnlyConsecutiveColorsWithinOneSample() {
        int[] decodes = {0};
        IntFunction<Vec3> decode = rgb -> {
            decodes[0]++;
            return Vec3.fromRGB24(rgb);
        };
        BiomeColorSampler.sample(Vec3.ZERO, (x, y, z) -> 0, decode);
        assertEquals(1, decodes[0]);
        BiomeColorSampler.sample(Vec3.ZERO, (x, y, z) -> x == 0 ? 0xffffff : 0, decode);
        assertEquals(4, decodes[0]);
    }
}
