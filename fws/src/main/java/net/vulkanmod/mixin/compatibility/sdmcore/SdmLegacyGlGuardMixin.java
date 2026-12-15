package net.vulkanmod.mixin.compatibility.sdmcore;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Legacy fixed-function helper is not the ImGui renderer. Never let it silently fall through to native GL. */
@Pseudo
@Mixin(targets = "net.sixik.sdm_core.modules.imgui.ImGuiExtension", remap = false)
abstract class SdmLegacyGlGuardMixin {
    @Inject(method = "drawOpenGL", at = @At("HEAD"))
    private static void vulkanmod$rejectFixedFunctionGl(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci) {
        throw new UnsupportedOperationException("SDM Core ImGuiExtension.drawOpenGL fixed-function helper is not supported by Vulkan; ImGui command rendering is supported separately");
    }
}
