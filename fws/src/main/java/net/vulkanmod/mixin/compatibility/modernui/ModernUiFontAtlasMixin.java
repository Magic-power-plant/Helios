package net.vulkanmod.mixin.compatibility.modernui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import icyllis.modernui.mc.text.GLBakedGlyph;
import icyllis.modernui.mc.text.GLFontAtlas;
import net.vulkanmod.integration.modernui.ModernUiBridge;
import net.vulkanmod.integration.modernui.ModernUiTextBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "icyllis.modernui.mc.text.GLFontAtlas", remap = false)
abstract class ModernUiFontAtlasMixin {
    @WrapMethod(method = "stitch")
    private boolean vulkanmod$trackGlyphUpload(GLBakedGlyph glyph, long pixels, Operation<Boolean> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            boolean result = original.call(glyph, pixels);
            ModernUiTextBridge.changed((GLFontAtlas) (Object) this);
            return result;
        }
    }

    @WrapMethod(method = {"resize", "compact"})
    private boolean vulkanmod$trackAtlasChange(Operation<Boolean> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            var atlas = (GLFontAtlas) (Object) this;
            var previous = atlas.getTexture();
            boolean result = original.call();
            if (previous != atlas.getTexture()) ModernUiTextBridge.release(previous);
            if (result) ModernUiTextBridge.changed(atlas);
            return result;
        }
    }

    @WrapMethod(method = "close")
    private void vulkanmod$closeAtlas(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            ModernUiTextBridge.release(((GLFontAtlas) (Object) this).getTexture());
            original.call();
        }
    }
}
