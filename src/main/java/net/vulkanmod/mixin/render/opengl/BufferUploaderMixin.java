package net.vulkanmod.mixin.render.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import net.vulkanmod.render.LegacyGpuRouting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BufferUploader.class)
public abstract class BufferUploaderMixin {
    @Inject(method = "_drawWithShader", at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$drawWithShader(BufferBuilder.RenderedBuffer renderedBuffer, CallbackInfo ci) {
        if (!LegacyGpuRouting.enabled()) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        try {
            LegacyGpuRouting.drawImmediate(renderedBuffer, true);
        } finally {
            renderedBuffer.release();
        }
        ci.cancel();
    }

    @Inject(method = "draw", at = @At("HEAD"), cancellable = true)
    private static void vulkanmod$draw(BufferBuilder.RenderedBuffer renderedBuffer, CallbackInfo ci) {
        if (!LegacyGpuRouting.enabled()) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        try {
            LegacyGpuRouting.drawImmediate(renderedBuffer, false);
        } finally {
            renderedBuffer.release();
        }
        ci.cancel();
    }
}
