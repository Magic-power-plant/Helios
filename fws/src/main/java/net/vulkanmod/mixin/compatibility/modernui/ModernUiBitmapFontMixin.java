package net.vulkanmod.mixin.compatibility.modernui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import icyllis.arc3d.opengl.GLTexture;
import net.vulkanmod.integration.modernui.ModernUiBridge;
import net.vulkanmod.integration.modernui.ModernUiTextBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "icyllis.modernui.mc.text.BitmapFont", remap = false)
abstract class ModernUiBitmapFontMixin {
    @Shadow private GLTexture mTexture;

    @WrapMethod(method = "createTexture")
    private void vulkanmod$trackDedicatedTexture(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            original.call();
            ModernUiTextBridge.changed(mTexture, false);
        }
    }

    @WrapMethod(method = "close")
    private void vulkanmod$releaseDedicatedTexture(Operation<Void> original) {
        ModernUiTextBridge.release(mTexture);
        if (com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
            try (var ignored = ModernUiBridge.useOpenGl()) {
                original.call();
            }
        } else {
            // Arc3D queues native disposal when resources are released by a worker.
            original.call();
        }
    }
}
