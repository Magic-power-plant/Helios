package net.vulkanmod.mixin.compatibility;

import net.minecraft.client.renderer.RenderType;
import net.vulkanmod.integration.littletiles.LittleTilesCompat;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.vertex.TerrainRenderType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = WorldRenderer.class, remap = false)
public abstract class LittleTilesWorldRendererMixin {
    @Inject(method = "renderSectionLayer(Lnet/vulkanmod/render/vertex/TerrainRenderType;DDDLorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V",
            at = @At("HEAD"))
    private void vulkanmod$resortLittleTilesTransparency(TerrainRenderType renderType, double camX, double camY,
                                                         double camZ, Matrix4f modelView, Matrix4f projection,
                                                         CallbackInfo ci) {
        if (renderType == TerrainRenderType.TRANSLUCENT) {
            LittleTilesCompat.resortTransparency(RenderType.translucent(), camX, camY, camZ);
        }
    }
}
