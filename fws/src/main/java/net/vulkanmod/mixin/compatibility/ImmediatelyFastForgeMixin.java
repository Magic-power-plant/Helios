package net.vulkanmod.mixin.compatibility;

import net.vulkanmod.integration.immediatelyfast.ImmediatelyFastApiBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.raphimc.immediatelyfast.forge.ImmediatelyFastForge", remap = false)
abstract class ImmediatelyFastForgeMixin {
    // Do not cancel mod construction: Forge must still load and register ImmediatelyFast normally.
    @Inject(method = "<init>", at = @At("TAIL"))
    private void vulkanmod$disableRenderingApi(CallbackInfo ci) {
        ImmediatelyFastApiBridge.install();
    }
}
