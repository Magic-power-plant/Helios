package net.vulkanmod.interfaces.biome;

import net.vulkanmod.render.sky.BiomeColorCache;

public interface BiomeColorAccess {
    BiomeColorCache vulkanmod$biomeColors();

    void vulkanmod$invalidateBiomeChunk(int chunkX, int chunkZ);

    void vulkanmod$invalidateBiomeWindow();
}
