package net.vulkanmod.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.integration.minecraft.client.renderer.fog.FogData;
import net.vulkanmod.render.sky.BiomeColorSampler;
import net.vulkanmod.vulkan.VRenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FogRenderer.class)
public class FogRendererMixin {

    @WrapOperation(method = "setupColor", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 vulkanmod$sampleFogColor(Vec3 position, CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original,
                                                @Local(argsOnly = true) ClientLevel level, @Local BiomeManager biomes,
                                                @Local(ordinal = 6) float brightness) {
        DimensionSpecialEffects effects = level.effects();
        // Custom effects can depend on state beyond the packed color and daylight.
        if (effects.getClass() != DimensionSpecialEffects.OverworldEffects.class
                && effects.getClass() != DimensionSpecialEffects.NetherEffects.class
                && effects.getClass() != DimensionSpecialEffects.EndEffects.class) {
            return original.call(position, fetcher);
        }
        return BiomeColorSampler.sample(position,
                (x, y, z) -> biomes.getNoiseBiomeAtQuart(x, y, z).value().getFogColor(),
                rgb -> effects.getBrightnessDependentFogColor(Vec3.fromRGB24(rgb), brightness));
    }

    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void onSetupFog(Camera camera, FogRenderer.FogMode fogMode, float renderDistance, boolean isFoggy, float partialTick, CallbackInfo ci) {
        FogData fogData = new FogData();
        fogData.renderDistanceStart = RenderSystem.getShaderFogStart();
        fogData.renderDistanceEnd = RenderSystem.getShaderFogEnd();
        fogData.environmentalStart = fogData.renderDistanceStart;
        fogData.environmentalEnd = fogData.renderDistanceEnd;
        fogData.skyEnd = fogMode == FogRenderer.FogMode.FOG_SKY ? fogData.renderDistanceEnd : 0.0f;
        fogData.cloudEnd = fogData.renderDistanceEnd;

        VRenderSystem.fogData = fogData;
        float[] fogColor = RenderSystem.getShaderFogColor();
        VRenderSystem.setShaderFogColor(fogColor[0], fogColor[1], fogColor[2], fogColor[3]);
    }
}
