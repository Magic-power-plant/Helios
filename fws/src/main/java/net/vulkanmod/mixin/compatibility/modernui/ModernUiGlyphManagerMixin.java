package net.vulkanmod.mixin.compatibility.modernui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.vulkanmod.integration.modernui.ModernUiBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "icyllis.modernui.mc.text.GlyphManager", remap = false)
abstract class ModernUiGlyphManagerMixin {
    // Atlas uploads scope their own GL work; cached glyph lookups remain context-free.
    @WrapMethod(method = "getCurrentTexture(I)I")
    private int vulkanmod$scopeMipmaps(int format, Operation<Integer> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            return original.call(format);
        }
    }

    @WrapMethod(method = {"reload", "closeAtlases", "compact", "debug"})
    private void vulkanmod$scopeMaintenance(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            original.call();
        }
    }
}
