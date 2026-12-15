package net.vulkanmod.mixin.compatibility.asyncparticles;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AsyncParticles' GPU acceleration is a GL transform-feedback/compute path. The async CPU tick and
 * normal MC particle rendering stay enabled; only the GPU options read as off, whatever the config says.
 */
@Pseudo
@Mixin(targets = "forge.fun.qu_an.minecraft.asyncparticles.client.config.ConfigHelper", remap = false)
abstract class AsyncParticlesGpuAccelerationMixin {
    @Inject(method = {"isGpuParticles", "isGpuOnlyAsyncParticleTick"}, at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$noGpuAcceleration(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
