package net.vulkanmod.mixin.render.biome;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.interfaces.biome.BiomeColorAccess;
import net.vulkanmod.render.sky.BiomeColorCache;
import net.vulkanmod.render.sky.BiomeQueryCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin implements BiomeColorAccess {
    @Unique private BiomeQueryCache vulkanmod$biomes;

    @Unique
    private BiomeQueryCache vulkanmod$biomeQueries() {
        if (vulkanmod$biomes == null) {
            vulkanmod$biomes = new BiomeQueryCache(((ClientLevel) (Object) this).getBiomeManager());
        }
        return vulkanmod$biomes;
    }

    @Override
    public BiomeColorCache vulkanmod$biomeColors() {
        return vulkanmod$biomeQueries().colors();
    }

    @Override
    public void vulkanmod$invalidateBiomeChunk(int chunkX, int chunkZ) {
        if (vulkanmod$biomes != null) vulkanmod$biomes.invalidateChunk(chunkX, chunkZ);
    }

    @Override
    public void vulkanmod$invalidateBiomeWindow() {
        if (vulkanmod$biomes != null) vulkanmod$biomes.invalidate();
    }

    @Inject(method = "onChunkLoaded", at = @At("HEAD"))
    private void vulkanmod$invalidateLoaded(ChunkPos pos, CallbackInfo ci) {
        vulkanmod$invalidateBiomeChunk(pos.x, pos.z);
    }

    @Inject(method = "unload", at = @At("HEAD"))
    private void vulkanmod$invalidateUnloaded(LevelChunk chunk, CallbackInfo ci) {
        vulkanmod$invalidateBiomeChunk(chunk.getPos().x, chunk.getPos().z);
    }

    @Inject(method = "clearTintCaches", at = @At("HEAD"))
    private void vulkanmod$clearBiomeColors(CallbackInfo ci) {
        vulkanmod$biomes = null;
    }

    @WrapOperation(method = "doAnimateTick", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"))
    private Holder<Biome> vulkanmod$ambientBiome(ClientLevel level, BlockPos pos, Operation<Holder<Biome>> original) {
        if (!RenderSystem.isOnRenderThread() || level.getClass() != ClientLevel.class
                || level.getBiomeManager().getClass() != BiomeManager.class) {
            return original.call(level, pos);
        }
        return vulkanmod$biomeQueries().getBiome(pos);
    }

    @Redirect(method = "getSkyColor", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 vulkanmod$sampleSkyColor(Vec3 position, CubicSampler.Vec3Fetcher fetcher) {
        if (!RenderSystem.isOnRenderThread()) return CubicSampler.gaussianSampleVec3(position, fetcher);
        return vulkanmod$biomeColors().sky(position);
    }
}
