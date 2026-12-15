package net.vulkanmod.mixin.compatibility.modernui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import icyllis.arc3d.opengl.GLTexture;
import net.vulkanmod.integration.modernui.ModernUiBridge;
import net.vulkanmod.integration.modernui.ModernUiTextBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Underline, strikethrough and text background quads use MUI's separate white texture. */
@Pseudo
@Mixin(targets = "icyllis.modernui.mc.text.EffectRenderType", remap = false)
abstract class ModernUiTextEffectMixin {
    @Shadow private static GLTexture WHITE;

    @WrapMethod(method = "makeWhiteTexture")
    private static void vulkanmod$createEffectTexture(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            original.call();
            ModernUiTextBridge.changed(WHITE, false);
        }
    }

    @Redirect(method = {"lambda$static$0", "lambda$static$2", "lambda$static$4"},
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderTexture(II)V"))
    private static void vulkanmod$bindEffectTexture(int slot, int texture) {
        ModernUiTextBridge.bind(slot, texture);
    }

    @WrapMethod(method = {"lambda$static$1", "lambda$static$3", "lambda$static$5"})
    private static void vulkanmod$restoreTexture(Operation<Void> original) {
        try {
            original.call();
        } finally {
            ModernUiTextBridge.endText();
        }
    }

    @WrapMethod(method = "clear")
    private static void vulkanmod$releaseEffectTexture(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            ModernUiTextBridge.release(WHITE);
            original.call();
        }
    }
}
