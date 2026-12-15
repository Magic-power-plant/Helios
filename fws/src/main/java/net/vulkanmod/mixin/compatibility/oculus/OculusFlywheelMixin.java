package net.vulkanmod.mixin.compatibility.oculus;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "top.leonx.irisflw.IrisFlw", remap = false)
abstract class OculusFlywheelMixin {
    @Inject(method = "init", at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$disableOculusPipelines(CallbackInfo ci) {
        ci.cancel();
    }
}
