package net.vulkanmod.mixin.compatibility;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.vulkanmod.integration.embeddium.EmbeddiumCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Window.class)
abstract class EmbeddiumWindowMixin {
    @Inject(method = "getFramerateLimit", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$useEmbeddiumFramerateLimit(CallbackInfoReturnable<Integer> cir) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.options != null && EmbeddiumCompat.isLoaded()) {
            cir.setReturnValue(minecraft.options.framerateLimit().get());
        }
    }
}
