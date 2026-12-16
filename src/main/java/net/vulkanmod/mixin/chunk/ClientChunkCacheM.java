package net.vulkanmod.mixin.chunk;

import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import net.vulkanmod.interfaces.biome.BiomeColorAccess;
import net.vulkanmod.render.chunk.ChunkStatusMap;
import net.vulkanmod.internal.terrain.TerrainSurfaceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

@Mixin(ClientChunkCache.class)
public class ClientChunkCacheM {
    @Shadow @Final private ClientLevel level;

    @Inject(method = "replaceBiomes", at = @At("RETURN"))
    private void vulkanmod$replaceBiomeColors(int x, int z, FriendlyByteBuf buffer, CallbackInfo ci) {
        ((BiomeColorAccess) level).vulkanmod$biomeColors().invalidateChunk(x, z);
    }

    // Changing the storage window can hide a chunk without a corresponding unload callback.
    @Inject(method = {"updateViewCenter", "updateViewRadius"}, at = @At("RETURN"))
    private void vulkanmod$invalidateBiomeWindow(CallbackInfo ci) {
        ((BiomeColorAccess) level).vulkanmod$biomeColors().invalidate();
    }

    @Inject(method = "replaceWithPacketData", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;onChunkLoaded(Lnet/minecraft/world/level/ChunkPos;)V"))
    private void setChunkStatus(int x, int z, FriendlyByteBuf friendlyByteBuf, CompoundTag compoundTag,
                                Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> consumer,
                                CallbackInfoReturnable<LevelChunk> cir) {
        ChunkStatusMap.INSTANCE.setChunkStatus(x, z, ChunkStatusMap.DATA_READY);
    }

    @Inject(method = "drop", at = @At("HEAD"))
    private void resetChunkStatus(int x, int z, CallbackInfo ci) {
        ChunkStatusMap.INSTANCE.resetChunkStatus(x, z, ChunkStatusMap.DATA_READY);
        TerrainSurfaceManager.INSTANCE.removeChunk(x, z);
    }
}
