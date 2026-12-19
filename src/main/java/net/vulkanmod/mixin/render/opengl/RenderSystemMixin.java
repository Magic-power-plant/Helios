package net.vulkanmod.mixin.render.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.backend.RenderBackend;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.render.LegacyGpuRouting;
import net.vulkanmod.render.RenderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSystem.class)
public abstract class RenderSystemMixin {
    @Inject(method = "initRenderer", at = @At("RETURN"))
    private static void vulkanmod$initGpuDevice(int debugVerbosity, boolean debugSync, CallbackInfo ci) {
        RenderManager.getInstance().initialize(RenderBackend.OPENGL, () -> {
            GpuDevice.get();
            LegacyGpuRouting.reset();
        }, RenderManager.FrameHooks.none());
    }

    @Inject(method = "flipFrame", at = @At("RETURN"))
    private static void vulkanmod$endFrame(long window, CallbackInfo ci) {
        RenderManager.getInstance().endFrame();
    }
}
