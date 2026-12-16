package net.vulkanmod.render.sky;

import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.phys.Vec3;

import java.util.function.IntFunction;

/** One render-thread cube per ClientLevel. Both samplers visit the same quart positions. */
public abstract class BiomeColorCache {
    private static final int SIZE = 6 * 6 * 6;
    private final int[] sky = new int[SIZE];
    private final int[] fog = new int[SIZE];
    private int baseX, baseY, baseZ;
    private boolean valid;
    private Vec3 skyPosition;
    private Vec3 skyColor;

    public static BiomeColorCache create(BiomeManager biomes) {
        return new BiomeColorCache() {
            @Override
            protected long fetch(int x, int y, int z) {
                var biome = biomes.getNoiseBiomeAtQuart(x, y, z).value();
                return pack(biome.getSkyColor(), biome.getFogColor());
            }
        };
    }

    protected abstract long fetch(int x, int y, int z);

    protected static long pack(int sky, int fog) {
        return ((long) sky << 32) | Integer.toUnsignedLong(fog);
    }

    public final Vec3 sky(Vec3 position) {
        prepare(position);
        if (!position.equals(skyPosition)) {
            skyColor = BiomeColorSampler.sampleCube(position, sky, Vec3::fromRGB24);
            skyPosition = position;
        }
        return skyColor;
    }

    public final Vec3 fog(Vec3 position, IntFunction<Vec3> decode) {
        prepare(position);
        // Dimension effects operate on each RGB before interpolation, even at a fixed camera.
        return BiomeColorSampler.sampleCube(position, fog, decode);
    }

    public final void invalidate() {
        valid = false;
        skyPosition = null;
    }

    public final void invalidateChunk(int chunkX, int chunkZ) {
        // Four quarts per chunk, including the halo on either side of the sample.
        if (valid && chunkX >= ((baseX - 2) >> 2) && chunkX <= ((baseX + 3) >> 2)
                && chunkZ >= ((baseZ - 2) >> 2) && chunkZ <= ((baseZ + 3) >> 2)) {
            invalidate();
        }
    }

    private void prepare(Vec3 position) {
        int x = Mth.floor(position.x);
        int y = Mth.floor(position.y);
        int z = Mth.floor(position.z);
        if (valid && baseX == x && baseY == y && baseZ == z) return;

        invalidate();
        int index = 0;
        for (int dx = -2; dx <= 3; dx++) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -2; dz <= 3; dz++) {
                    long colors = fetch(x + dx, y + dy, z + dz);
                    sky[index] = (int) (colors >>> 32);
                    fog[index++] = (int) colors;
                }
            }
        }
        baseX = x;
        baseY = y;
        baseZ = z;
        valid = true;
    }
}
