package net.vulkanmod.mixin.compatibility;

import me.jellysquid.mods.sodium.client.gui.options.OptionPage;
import net.vulkanmod.integration.embeddium.EmbeddiumCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Retain addon pages while their OpenGL-only controls are unavailable on Vulkan. */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.gui.options.OptionPage", remap = false)
abstract class EmbeddiumAddonOptionsMixin {
    @Inject(method = "<init>(Lorg/embeddedt/embeddium/client/gui/options/OptionIdentifier;Lnet/minecraft/network/chat/Component;Lcom/google/common/collect/ImmutableList;)V",
            at = @At("RETURN"))
    private void vulkanmod$disableOpenGlAddonOptions(CallbackInfo ci) {
        EmbeddiumCompat.disableAddonOptions((OptionPage) (Object) this);
    }
}
