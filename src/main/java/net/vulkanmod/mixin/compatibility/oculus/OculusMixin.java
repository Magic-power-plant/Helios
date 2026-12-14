package net.vulkanmod.mixin.compatibility.oculus;

import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandles;
import java.nio.file.Path;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.Iris", remap = false)
abstract class OculusMixin {
    // Other mods query Iris even before onEarlyInitialize. Publish its real config with
    // the class, without running Oculus' GL startup or loading the user's shader settings.
    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void vulkanmod$initializeDisabledConfig(CallbackInfo ci) throws ReflectiveOperationException {
        // This handler runs inside Iris, so the lookup can access its private static field.
        var field = MethodHandles.lookup().lookupClass().getDeclaredField("irisConfig");
        var configType = field.getType();
        var config = configType.getConstructor(Path.class).newInstance(FMLPaths.CONFIGDIR.get().resolve("oculus.properties"));
        configType.getMethod("setShadersEnabled", boolean.class).invoke(config, false);
        field.set(null, config);
    }

    @Inject(method = {"onEarlyInitialize", "onRenderSystemInit", "duringRenderSystemInit", "onLoadingComplete",
            "loadShaderpackWhenPossible", "loadShaderpack", "reload"},
            at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$disableShaderLoading(CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = {"handleKeybinds", "toggleShaders"}, at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$disableShaderShortcuts(CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "onKeyRegister", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$hideShaderShortcuts(RegisterKeyMappingsEvent event, CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "isPackInUseQuick", at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$reportShadersDisabled(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
