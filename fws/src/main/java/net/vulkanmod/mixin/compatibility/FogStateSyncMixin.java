package net.vulkanmod.mixin.compatibility;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.integration.minecraft.client.renderer.fog.FogData;
import net.vulkanmod.vulkan.VRenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps Helios fog uniforms current when another mod changes fog after FogRenderer.setupFog returns. */
@Mixin(RenderSystem.class)
public abstract class FogStateSyncMixin {
    @Inject(method = "setShaderFogStart(F)V", at = @At("RETURN"))
    private static void vulkanmod$syncFogStart(float start, CallbackInfo ci) {
        syncFog();
    }

    @Inject(method = "setShaderFogEnd(F)V", at = @At("RETURN"))
    private static void vulkanmod$syncFogEnd(float end, CallbackInfo ci) {
        syncFog();
    }

    private static void syncFog() {
        FogData fog = VRenderSystem.fogData;
        if (fog == null) return;
        float start = RenderSystem.getShaderFogStart();
        float end = RenderSystem.getShaderFogEnd();
        fog.renderDistanceStart = start;
        fog.renderDistanceEnd = end;
        fog.environmentalStart = start;
        fog.environmentalEnd = end;
        fog.cloudEnd = end;
        if (fog.skyTracksRenderDistance) {
            fog.skyEnd = end;
        }
    }
}
