import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.sky.BiomeColorSampler;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BiomeColorSamplerTest {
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
