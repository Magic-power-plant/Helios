package net.vulkanmod.baseline.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.vulkanmod.baseline.GlGpuTimerProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GameRenderer.class, remap = false)
abstract class GameRendererGpuTiming {
    @Unique private int embeddiumBaseline$gpuSlot = -1;

    @Inject(method = "render", at = @At("HEAD"))
    private void embeddiumBaseline$beginGpuTimer(CallbackInfo ci) {
        embeddiumBaseline$gpuSlot = GlGpuTimerProbe.beginFrame();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void embeddiumBaseline$endGpuTimer(CallbackInfo ci) {
        GlGpuTimerProbe.endFrame(embeddiumBaseline$gpuSlot);
        embeddiumBaseline$gpuSlot = -1;
    }
}
