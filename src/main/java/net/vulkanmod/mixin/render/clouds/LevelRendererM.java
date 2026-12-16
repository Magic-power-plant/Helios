package net.vulkanmod.mixin.render.clouds;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.vulkanmod.render.sky.CloudRenderer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererM {

    @Shadow private int ticks;
    @Shadow private @Nullable ClientLevel level;

    @Unique
    private CloudRenderer vulkanmod$cloudRenderer;

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void renderClouds(PoseStack poseStack, Matrix4f projectionMatrix, float partialTick, double camX, double camY, double camZ, CallbackInfo ci) {
        if (this.level == null) {
            return;
        }

        if (this.level.effects().renderClouds(this.level, this.ticks, partialTick, poseStack, camX, camY, camZ, projectionMatrix)) {
            ci.cancel();
            return;
        }

        float cloudHeight = this.level.effects().getCloudHeight();
        if (Float.isNaN(cloudHeight)) {
            ci.cancel();
            return;
        }

        if (this.vulkanmod$cloudRenderer == null) {
            this.vulkanmod$cloudRenderer = new CloudRenderer();
        }

        this.vulkanmod$cloudRenderer.renderClouds(this.level, this.ticks, partialTick, camX, camY, camZ);
        ci.cancel();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void vulkanmod$evictIdleClouds(CallbackInfo ci) {
        if (vulkanmod$cloudRenderer != null) vulkanmod$cloudRenderer.evictIdle(ticks);
    }

    @Inject(method = {"allChanged", "setLevel", "close"}, at = @At("HEAD"))
    private void onAllChanged(CallbackInfo ci) {
        if (this.vulkanmod$cloudRenderer != null) {
            this.vulkanmod$cloudRenderer.resetBuffer();
        }
    }

    @Inject(method = "onResourceManagerReload", at = @At("RETURN"))
    private void onReload(ResourceManager resourceManager, CallbackInfo ci) {
        if (this.vulkanmod$cloudRenderer != null) {
            this.vulkanmod$cloudRenderer.loadTexture();
        }
    }
}
