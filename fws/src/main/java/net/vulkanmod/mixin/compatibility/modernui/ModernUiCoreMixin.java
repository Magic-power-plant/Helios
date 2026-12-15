package net.vulkanmod.mixin.compatibility.modernui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import icyllis.arc3d.engine.ContextOptions;
import net.vulkanmod.integration.modernui.ModernUiBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "icyllis.modernui.core.Core", remap = false)
abstract class ModernUiCoreMixin {
    @WrapMethod(method = "initOpenGL(Licyllis/arc3d/engine/ContextOptions;)Z")
    private static boolean vulkanmod$initializeOffscreenGl(ContextOptions options, Operation<Boolean> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            if (original.call(options)) return true;
            throw new IllegalStateException("Modern UI could not initialize its offscreen renderer");
        }
    }

    @WrapMethod(method = "glSetupDebugCallback")
    private static void vulkanmod$scopeDebugCallback(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            original.call();
        }
    }
}
