package net.vulkanmod.mixin.compatibility;

import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.integration.embeddium.EmbeddiumCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * LittleTiles treats the presence of Embeddium as an active Rubidium renderer and loads its WorldSlice,
 * which requires Fabric API interfaces that are not available on Forge. VulkanMod disables Embeddium's
 * renderer, so keep LittleTiles on its Forge pipeline instead of initializing that optional integration.
 */
@Pseudo
@Mixin(targets = "team.creative.littletiles.client.mod.rubidium.RubidiumManager", remap = false)
abstract class LittleTilesRubidiumManagerMixin {
    @Inject(method = "installed()Z", at = @At("HEAD"), cancellable = true, remap = false)
    private static void vulkanmod$disableRubidiumWithInactiveEmbeddium(CallbackInfoReturnable<Boolean> cir) {
        if (BackendSelection.isVulkan() && EmbeddiumCompat.isLoaded()) {
            cir.setReturnValue(false);
        }
    }
}
