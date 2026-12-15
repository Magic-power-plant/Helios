package net.vulkanmod.mixin.compatibility;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = {
        "me.srrapero720.chloride.impl.Borderless",
        "me.srrapero720.chloride.impl.FastBlocks",
        "me.srrapero720.chloride.impl.FastBlocks$ModEvents",
        "me.srrapero720.chloride.impl.HideNametag",
        "me.srrapero720.chloride.impl.Overlay",
        "me.srrapero720.chloride.impl.Zoom",
        "me.srrapero720.chloride.impl.Zoom$ModEvents"
}, remap = false)
abstract class ChlorideEventsMixin {
    // Forge still invokes these event callbacks and the fullscreen setter during client setup.
    @Group(name = "chlorideEvents", min = 1)
    @Inject(method = {
            "setFullScreenMode", "reloadFullscreenMode",
            "onChestSettingUpdateEvent", "onBedSettingUpdateEvent", "registerResourcePacks",
            "onRenderNameTagEvent", "onRenderOverlay", "onMouseScrolling", "onGetFovEvent", "registerKeys"
    }, at = @At("HEAD"), cancellable = true, require = 0)
    private static void vulkanmod$disableOpenGlFeatures(CallbackInfo ci) {
        ci.cancel();
    }
}
