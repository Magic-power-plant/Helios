package net.vulkanmod.mixin.compatibility.modernui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.vulkanmod.integration.modernui.ModernUiBridge;
import net.vulkanmod.integration.modernui.ModernUiTextBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "icyllis.modernui.mc.text.TextRenderType", remap = false)
abstract class ModernUiTextRenderMixin {
    @Redirect(method = {"lambda$makeNormalType$0", "lambda$makeSDFFillType$2", "lambda$makeSDFStrokeType$4",
            "lambda$makeVanillaType$6", "lambda$makeSeeThroughType$8", "lambda$makePolygonOffsetType$10"},
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderTexture(II)V"))
    private static void vulkanmod$bindAtlas(int slot, int texture) {
        ModernUiTextBridge.bind(slot, texture);
    }

    @Redirect(method = {"lambda$makeSDFFillType$2", "lambda$makeSDFFillType$3",
            "lambda$makeSDFStrokeType$4", "lambda$makeSDFStrokeType$5"},
            at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL33C;glBindSampler(II)V"))
    private static void vulkanmod$bindSampler(int slot, int sampler) {
        ModernUiTextBridge.sampler(slot, sampler);
    }

    @WrapMethod(method = {"lambda$makeNormalType$1", "lambda$makeSDFFillType$3", "lambda$makeSDFStrokeType$5",
            "lambda$makeVanillaType$7", "lambda$makeSeeThroughType$9", "lambda$makePolygonOffsetType$11"})
    private static void vulkanmod$restoreTexture(Operation<Void> original) {
        try {
            original.call();
        } finally {
            ModernUiTextBridge.endText();
        }
    }

    @WrapMethod(method = "ensureLinearFontSampler")
    private static void vulkanmod$scopeSamplerCreation(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) { original.call(); }
    }

    @WrapMethod(method = "clear")
    private static void vulkanmod$scopeSamplerRelease(boolean cleanup, Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) { original.call(cleanup); }
    }
}
