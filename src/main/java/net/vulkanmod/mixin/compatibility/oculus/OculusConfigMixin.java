package net.vulkanmod.mixin.compatibility.oculus;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep the disabled Vulkan configuration in memory, including calls from the Iris API. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.config.IrisConfig", remap = false)
abstract class OculusConfigMixin {
    @Inject(method = {"initialize", "load", "save"}, at = @At("HEAD"), cancellable = true)
    private void vulkanmod$skipConfigIO(CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "setShadersEnabled", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$preventShaderActivation(boolean enabled, CallbackInfo ci) {
        if (enabled) ci.cancel();
    }
}
