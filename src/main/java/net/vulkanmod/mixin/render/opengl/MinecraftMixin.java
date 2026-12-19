package net.vulkanmod.mixin.render.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.render.LegacyGpuRouting;
import net.vulkanmod.render.RenderManager;
import org.apache.logging.log4j.LogManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Redirect(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V"))
    private void vulkanmod$beginFrame(int mask, boolean getError) {
        RenderSystem.clear(mask, getError);
        RenderManager.getInstance().beginFrame();
    }

    @Inject(method = "close", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/VirtualScreen;close()V"))
    private void vulkanmod$shutdownGpuDevice(CallbackInfo ci) {
        shutdownQuietly(LegacyGpuRouting::reset);
        shutdownQuietly(() -> RenderManager.getInstance().shutdown());
        shutdownQuietly(GpuDevice::shutdown);
    }

    private static void shutdownQuietly(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | Error failure) {
            LogManager.getLogger("Helios").warn("OpenGL GPU shutdown failed; continuing window cleanup", failure);
        }
    }
}
