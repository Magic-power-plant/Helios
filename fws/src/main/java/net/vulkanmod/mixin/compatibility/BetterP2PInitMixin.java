package net.vulkanmod.mixin.compatibility;

import net.vulkanmod.integration.betterp2p.BetterP2PCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "appeng.core.definitions.AEParts", remap = false)
public abstract class BetterP2PInitMixin {
    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void vulkanmod$initializeBetterP2PTunnels(CallbackInfo ci) {
        BetterP2PCompat.initTunnels();
    }
}
