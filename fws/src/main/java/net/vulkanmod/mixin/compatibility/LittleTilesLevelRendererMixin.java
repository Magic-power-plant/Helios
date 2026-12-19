package net.vulkanmod.mixin.compatibility;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.vulkanmod.integration.littletiles.LittleTilesCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelRenderer.class, priority = 1600)
public abstract class LittleTilesLevelRendererMixin {
    @Inject(method = "setupRender", at = @At("TAIL"))
    private void vulkanmod$compileLittleTiles(Camera camera, Frustum frustum, boolean capturedFrustum,
                                              boolean spectator, CallbackInfo ci) {
        LittleTilesCompat.compileChunks(camera);
    }
}
