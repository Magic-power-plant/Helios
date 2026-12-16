package net.vulkanmod.mixin.render.biome;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.interfaces.biome.BiomeColorAccess;
import net.vulkanmod.render.sky.BiomeColorCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin implements BiomeColorAccess {
    @Unique private BiomeColorCache vulkanmod$colors;

    @Override
    public BiomeColorCache vulkanmod$biomeColors() {
        if (vulkanmod$colors == null) {
            vulkanmod$colors = BiomeColorCache.create(((ClientLevel) (Object) this).getBiomeManager());
        }
        return vulkanmod$colors;
    }

    @Inject(method = "onChunkLoaded", at = @At("HEAD"))
    private void vulkanmod$invalidateLoaded(ChunkPos pos, CallbackInfo ci) {
        if (vulkanmod$colors != null) vulkanmod$colors.invalidateChunk(pos.x, pos.z);
    }

    @Inject(method = "unload", at = @At("HEAD"))
    private void vulkanmod$invalidateUnloaded(LevelChunk chunk, CallbackInfo ci) {
        if (vulkanmod$colors != null) vulkanmod$colors.invalidateChunk(chunk.getPos().x, chunk.getPos().z);
    }

    @Inject(method = "clearTintCaches", at = @At("HEAD"))
    private void vulkanmod$clearBiomeColors(CallbackInfo ci) {
        vulkanmod$colors = null;
    }

    @Redirect(method = "getSkyColor", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 vulkanmod$sampleSkyColor(Vec3 position, CubicSampler.Vec3Fetcher fetcher) {
        if (!RenderSystem.isOnRenderThread()) return CubicSampler.gaussianSampleVec3(position, fetcher);
        return vulkanmod$biomeColors().sky(position);
    }
}
