package net.vulkanmod.mixin.compatibility.acceleratedrendering;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Accelerated Rendering's own master switch. Its feature gate (CoreFeature) and compute shader
 * reload listener (ComputeShaderProgramLoader) both consult it, so returning false keeps the mod
 * loaded but inert. It also avoids the original probe, which calls GL.createCapabilities() and has
 * no GL context to query under the Vulkan backend.
 */
@Pseudo
@Mixin(targets = "com.github.argon4w.acceleratedrendering.core.utils.AvailabilityUtils", remap = false)
abstract class AcceleratedRenderingAvailabilityMixin {
    @Unique
    private static boolean vulkanmod$logged;

    @Inject(method = "isAvailable", at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$unavailableOnVulkan(CallbackInfoReturnable<Boolean> cir) {
        if (!vulkanmod$logged) {
            vulkanmod$logged = true;
            net.vulkanmod.Initializer.LOGGER.info(
                    "Accelerated Rendering remains loaded; its GL compute acceleration is disabled for the Vulkan backend");
        }
        cir.setReturnValue(false);
    }
}
