package net.vulkanmod.mixin.compatibility;

import me.jellysquid.mods.sodium.client.gl.device.RenderDevice;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.gui.SodiumGameOptionPages", remap = false)
abstract class EmbeddiumVideoOptionsMixin {
    // This mixin only runs on Vulkan, where Embeddium's OpenGL context option does not apply.
    @Inject(method = "supportsNoErrorContext()Z", at = @At("HEAD"), cancellable = true, require = 0)
    private static void vulkanmod$disableNoErrorContextOption(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }

    // The advanced page normally initializes the OpenGL device just to test mapped staging support.
    @Group(name = "mappedStagingOption", min = 2, max = 2)
    @Redirect(method = "advanced", at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC, target =
            "Lme/jellysquid/mods/sodium/client/gl/device/RenderDevice;INSTANCE:Lme/jellysquid/mods/sodium/client/gl/device/RenderDevice;"),
            require = 0)
    private static RenderDevice vulkanmod$skipOpenGlDevice() {
        return null;
    }

    @Group(name = "mappedStagingOption")
    @Redirect(method = "advanced", at = @At(value = "INVOKE", target =
            "Lme/jellysquid/mods/sodium/client/gl/arena/staging/MappedStagingBuffer;isSupported(Lme/jellysquid/mods/sodium/client/gl/device/RenderDevice;)Z"),
            require = 0)
    private static boolean vulkanmod$disableMappedStagingOption(RenderDevice unused) {
        return false;
    }
}
