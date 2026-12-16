package net.vulkanmod.baseline.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.vulkanmod.baseline.RendererTrial;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelStages {
    @Shadow private int ticks;
    private static final String WEATHER = "Lnet/minecraft/client/renderer/LevelRenderer;renderSnowAndRain(Lnet/minecraft/client/renderer/LightTexture;FDDD)V";
    private static final String PARTICLES = "Lnet/minecraft/client/particle/ParticleEngine;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;)V";
    private static final String CLOUDS = "Lnet/minecraft/client/renderer/LevelRenderer;renderClouds(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FDDD)V";

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = PARTICLES))
    private void beginParticles(CallbackInfo ci) { RendererTrial.PARTICLES.begin(); }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = PARTICLES, shift = At.Shift.AFTER))
    private void endParticles(CallbackInfo ci) { RendererTrial.PARTICLES.end(); }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = CLOUDS))
    private void beginClouds(CallbackInfo ci) { RendererTrial.CLOUDS.begin(); }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = CLOUDS, shift = At.Shift.AFTER))
    private void endClouds(CallbackInfo ci) { RendererTrial.CLOUDS.end(); }

    // Cancel the renderer's tick-based X drift without changing the idle eviction clock.
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE", target = CLOUDS), index = 3)
    private double fixedCloudX(double x) { return x + 3.0 - ticks * 0.03f; }

    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE", target = CLOUDS), index = 2)
    private float fixedCloudTime(float partialTick) { return 0; }

    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE", target = WEATHER), index = 1)
    private float fixedWeatherTime(float partialTick) { return 0; }
}
