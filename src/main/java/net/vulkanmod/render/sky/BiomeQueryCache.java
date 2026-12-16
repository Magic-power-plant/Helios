package net.vulkanmod.render.sky;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;

import java.util.Arrays;

/** Bounded render-thread cache shared by ambient particles and sky/fog sampling in one level. */
public final class BiomeQueryCache implements BiomeManager.NoiseBiomeSource {
    // animateTick reaches +/-31 blocks: at most 17 quart cells plus their far corner.
    private static final int SIDE = 18;
    private static final int SIZE = SIDE * SIDE * SIDE;
    private static final byte UNKNOWN = 0, UNIFORM = 1, MIXED = 2;

    private final BiomeManager source;
    private final BiomeManager cached;
    private final BiomeColorCache colors;
    private final int[] xs = new int[SIZE];
    private final int[] ys = new int[SIZE];
    private final int[] zs = new int[SIZE];
    @SuppressWarnings("unchecked")
    private final Holder<Biome>[] biomes = (Holder<Biome>[]) new Holder<?>[SIZE];
    private final byte[] cells = new byte[SIZE];

    public BiomeQueryCache(BiomeManager source) {
        this.source = source;
        this.cached = source.withDifferentSource(this);
        this.colors = BiomeColorCache.create(cached);
    }

    public BiomeColorCache colors() {
        return colors;
    }

    @Override
    public Holder<Biome> getNoiseBiome(int x, int y, int z) {
        int slot = index(x, y, z);
        Holder<Biome> biome = biomes[slot];
        if (biome == null || xs[slot] != x || ys[slot] != y || zs[slot] != z) {
            biome = source.getNoiseBiomeAtQuart(x, y, z);
            xs[slot] = x;
            ys[slot] = y;
            zs[slot] = z;
            biomes[slot] = biome;
            cells[slot] = UNKNOWN;
        }
        return biome;
    }

    public Holder<Biome> getBiome(BlockPos pos) {
        // BiomeManager chooses one of the eight corners around (pos - 2) / 4.
        int x = QuartPos.fromBlock(pos.getX() - 2);
        int y = QuartPos.fromBlock(pos.getY() - 2);
        int z = QuartPos.fromBlock(pos.getZ() - 2);
        int slot = index(x, y, z);
        Holder<Biome> origin = getNoiseBiome(x, y, z);
        if (cells[slot] == UNKNOWN) {
            cells[slot] = isUniform(x, y, z, origin) ? UNIFORM : MIXED;
        }
        // Keep vanilla's seeded distance calculation and tie breaking at boundaries.
        return cells[slot] == UNIFORM ? origin : cached.getBiome(pos);
    }

    private boolean isUniform(int x, int y, int z, Holder<Biome> origin) {
        for (int corner = 1; corner < 8; corner++) {
            if (getNoiseBiome(x + (corner >> 2), y + ((corner >> 1) & 1), z + (corner & 1)) != origin) {
                return false;
            }
        }
        return true;
    }

    private static int index(int x, int y, int z) {
        int column = Math.floorMod(x, SIDE) * SIDE + Math.floorMod(z, SIDE);
        return column * SIDE + Math.floorMod(y, SIDE);
    }

    public void invalidateChunk(int chunkX, int chunkZ) {
        colors.invalidateChunk(chunkX, chunkZ);
        int startX = QuartPos.fromSection(chunkX);
        int startZ = QuartPos.fromSection(chunkZ);
        // Cells just west/north can also select a corner inside the changed chunk.
        for (int x = startX - 1; x < startX + 4; x++) {
            for (int z = startZ - 1; z < startZ + 4; z++) {
                int column = index(x, 0, z);
                for (int slot = column; slot < column + SIDE; slot++) {
                    if (xs[slot] != x || zs[slot] != z) continue;
                    cells[slot] = UNKNOWN;
                    if (x >= startX && z >= startZ) biomes[slot] = null;
                }
            }
        }
    }

    public void invalidate() {
        colors.invalidate();
        // Refilling a slot also resets its cell classification.
        Arrays.fill(biomes, null);
    }
}
