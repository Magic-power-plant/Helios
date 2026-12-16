import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.sky.BiomeColorCache;
import net.vulkanmod.render.sky.BiomeColorSampler;
import net.vulkanmod.render.sky.BiomeQueryCache;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BiomeColorSamplerTest {
    private static final class WorldColors extends BiomeColorCache {
        final Map<Long, Integer> chunkTints = new HashMap<>();
        int reads;
        int tint;
        int failAt = -1;

        int sky(int x, int y, int z) {
            int localTint = chunkTints.getOrDefault(ChunkPos.asLong(x >> 2, z >> 2), 0);
            return tint ^ localTint ^ x * 73856093 ^ y * 19349663 ^ z * 83492791;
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
        assertEquals(216 + 3 * 36, cache.reads);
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
                cache.chunkTints.put(ChunkPos.asLong(x, z), 12345);
                cache.invalidateChunk(x, z);
                cache.invalidateChunk(x, z);
                assertEquals(CubicSampler.gaussianSampleVec3(pos,
                        (a, b, c) -> Vec3.fromRGB24(cache.sky(a, b, c))), cache.sky(pos));
            }
        }
        // Nine chunks partition the cube. Each point should be read exactly once more.
        assertEquals(2 * 216, cache.reads);
        var updated = cache.sky(pos);
        cache.failAt = cache.reads + 50;
        assertThrows(IllegalStateException.class, () -> cache.sky(Vec3.ZERO));
        assertSame(updated, cache.sky(pos));
        assertEquals(cache.failAt, cache.reads);
        cache.chunkTints.clear();
        cache.tint = 0xabcdef;
        cache.invalidate();
        assertEquals(CubicSampler.gaussianSampleVec3(pos,
                (x, y, z) -> Vec3.fromRGB24(cache.sky(x, y, z))), cache.sky(pos));
        assertEquals(first, new WorldColors().sky(pos));
    }

    @Test
    void slidesBothColorChannelsAcrossDirtyColumnsAndTeleports() {
        var cache = new WorldColors();
        var random = new Random(7291);
        Vec3 pos = Vec3.ZERO;
        for (int i = 0; i < 120; i++) {
            int chunkX = ((int) Math.floor(pos.x) + random.nextInt(-2, 4)) >> 2;
            int chunkZ = ((int) Math.floor(pos.z) + random.nextInt(-2, 4)) >> 2;
            cache.chunkTints.put(ChunkPos.asLong(chunkX, chunkZ), random.nextInt());
            cache.invalidateChunk(chunkX, chunkZ);
            pos = i % 15 == 0 ? new Vec3(random.nextInt(-500, 500), 30, random.nextInt(-500, 500))
                    : pos.add(random.nextDouble(-2, 2), random.nextDouble(-2, 2), random.nextDouble(-2, 2));
            assertEquals(CubicSampler.gaussianSampleVec3(pos,
                    (x, y, z) -> Vec3.fromRGB24(~cache.sky(x, y, z))), cache.fog(pos, Vec3::fromRGB24));
            assertEquals(CubicSampler.gaussianSampleVec3(pos,
                    (x, y, z) -> Vec3.fromRGB24(cache.sky(x, y, z))), cache.sky(pos));
        }
    }

    @Test
    void ambientSamplingMatchesVanillaAcrossMixedCellsAndSlotCollisions() {
        // Only holder identity is observed. No Forge biome registry is needed.
        Holder<Biome> a = Holder.direct(null);
        Holder<Biome> b = Holder.direct(null);
        var pos = new BlockPos.MutableBlockPos();
        var random = new Random(93461);
        for (long seed : new long[]{0, -343522682L, Long.MAX_VALUE}) {
            var vanilla = new BiomeManager((x, y, z) -> Math.floorMod(x * 3 + y * 11 + z * 5, 19) < 8 ? a : b, seed);
            var cache = new BiomeQueryCache(vanilla);
            for (int i = 0; i < 10000; i++) {
                pos.set(random.nextInt(-40, 40), random.nextInt(-40, 40), random.nextInt(-40, 40));
                assertSame(vanilla.getBiome(pos), cache.getBiome(pos));
            }
        }
    }

    @Test
    void stationaryAnimationRangeKeepsAllCandidateCornersResident() {
        Holder<Biome> biome = Holder.direct(null);
        int[] reads = {0};
        var cache = new BiomeQueryCache(new BiomeManager((x, y, z) -> {
            reads[0]++;
            return biome;
        }, 0));
        var pos = new BlockPos.MutableBlockPos();
        // With a player at zero, offsets -31..31 span cells -9..7 and corners -9..8.
        for (int pass = 0; pass < 2; pass++) {
            for (int x = -9; x <= 7; x++) {
                for (int y = -9; y <= 7; y++) {
                    for (int z = -9; z <= 7; z++) {
                        pos.set(Math.max(-31, 4 * x + 2), Math.max(-31, 4 * y + 2), Math.max(-31, 4 * z + 2));
                        assertSame(biome, cache.getBiome(pos));
                    }
                }
            }
            assertEquals(18 * 18 * 18, reads[0]);
        }
    }

    @Test
    void invalidatesRawQuartsAndDependentCellsAcrossChunkCorners() {
        Holder<Biome> a = Holder.direct(null);
        Holder<Biome> b = Holder.direct(null);
        int[] reads = {0};
        boolean[] changed = {false};
        BiomeManager.NoiseBiomeSource world = (x, y, z) -> changed[0] && (x >> 2) == 0 && (z >> 2) == 0 ? b : a;
        var vanilla = new BiomeManager(world, 9821L);
        var cache = new BiomeQueryCache(new BiomeManager((x, y, z) -> {
            reads[0]++;
            return world.getNoiseBiome(x, y, z);
        }, 9821L));
        var pos = new BlockPos.MutableBlockPos();
        for (int pass = 0; pass < 3; pass++) {
            changed[0] = pass == 1;
            if (pass > 0) cache.invalidateChunk(0, 0);
            for (int x = -2; x < 2; x++) {
                for (int z = -2; z < 2; z++) {
                    for (int y = 2; y < 6; y++) {
                        pos.set(x, y, z);
                        assertSame(vanilla.getBiome(pos), cache.getBiome(pos));
                    }
                }
            }
            assertEquals(8 + pass * 2, reads[0]);
        }
        cache.invalidateChunk(9, 9);
        cache.getBiome(pos);
        assertEquals(12, reads[0]);
        cache.invalidate();
        cache.getBiome(pos);
        assertEquals(20, reads[0]);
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
