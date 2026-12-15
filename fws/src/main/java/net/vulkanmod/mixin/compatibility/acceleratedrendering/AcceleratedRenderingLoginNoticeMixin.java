package net.vulkanmod.mixin.compatibility.acceleratedrendering;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With availability forced off, the original handler would post a red "unsupported GPU" chat line on every login. */
@Pseudo
@Mixin(targets = "com.github.argon4w.acceleratedrendering.core.CoreGameEvents", remap = false)
abstract class AcceleratedRenderingLoginNoticeMixin {
    @Inject(method = "onClientPlayerLoggedIn", at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$skipUnsupportedNotice(CallbackInfo ci) {
        ci.cancel();
    }
}
