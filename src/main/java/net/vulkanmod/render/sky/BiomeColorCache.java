package net.vulkanmod.render.sky;

import net.minecraft.core.QuartPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.phys.Vec3;

import java.util.function.IntFunction;

/** One render-thread cube per ClientLevel. Both samplers visit the same quart positions. */
public abstract class BiomeColorCache {
    private static final int SIDE = 6;
    private static final long ALL_COLUMNS = (1L << (SIDE * SIDE)) - 1;

    private static final class Cube {
        final int[] sky = new int[SIDE * SIDE * SIDE];
        final int[] fog = new int[SIDE * SIDE * SIDE];
    }

    private Cube current = new Cube();
    private Cube next = new Cube();
    private int minX, minY, minZ;
    private long validColumns;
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
            skyColor = BiomeColorSampler.sampleCube(position, current.sky, Vec3::fromRGB24);
            skyPosition = position;
        }
        return skyColor;
    }

    public final Vec3 fog(Vec3 position, IntFunction<Vec3> decode) {
        prepare(position);
        // Dimension effects operate on each RGB before interpolation, even at a fixed camera.
        return BiomeColorSampler.sampleCube(position, current.fog, decode);
    }

    public final void invalidate() {
        validColumns = 0;
        skyPosition = null;
    }

    public final void invalidateChunk(int chunkX, int chunkZ) {
        int startX = QuartPos.fromSection(chunkX) - minX;
        int startZ = QuartPos.fromSection(chunkZ) - minZ;
        for (int x = Math.max(0, startX); x < Math.min(SIDE, startX + 4); x++) {
            for (int z = Math.max(0, startZ); z < Math.min(SIDE, startZ + 4); z++) {
                validColumns &= ~(1L << (x * SIDE + z));
            }
        }
    }

    private void prepare(Vec3 position) {
        int x = Mth.floor(position.x) - 2;
        int y = Mth.floor(position.y) - 2;
        int z = Mth.floor(position.z) - 2;
        if (validColumns == ALL_COLUMNS && minX == x && minY == y && minZ == z) return;

        // Reuse the intersection, keeping the previous cube intact if a fetch fails.
        for (int dx = 0; dx < SIDE; dx++) {
            int oldX = x + dx - minX;
            for (int dz = 0; dz < SIDE; dz++) {
                int oldZ = z + dz - minZ;
                boolean reuse = oldX >= 0 && oldX < SIDE && oldZ >= 0 && oldZ < SIDE
                        && (validColumns & (1L << (oldX * SIDE + oldZ))) != 0;
                for (int dy = 0; dy < SIDE; dy++) {
                    int index = (dx * SIDE + dy) * SIDE + dz;
                    int oldY = y + dy - minY;
                    if (reuse && oldY >= 0 && oldY < SIDE) {
                        int previous = (oldX * SIDE + oldY) * SIDE + oldZ;
                        next.sky[index] = current.sky[previous];
                        next.fog[index] = current.fog[previous];
                    } else {
                        long colors = fetch(x + dx, y + dy, z + dz);
                        next.sky[index] = (int) (colors >>> 32);
                        next.fog[index] = (int) colors;
                    }
                }
            }
        }
        Cube previous = current;
        current = next;
        next = previous;
        minX = x;
        minY = y;
        minZ = z;
        validColumns = ALL_COLUMNS;
        skyPosition = null;
    }
}
