package net.vulkanmod.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.vulkanmod.render.shaderpack.IrisPipelineRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class IrisGameRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void vulkanmod$beginIrisWorld(float partialTick, long finishTimeNano, PoseStack poseStack,
                                          CallbackInfo ci) {
        IrisPipelineRuntime.getInstance().beginWorld(partialTick, poseStack,
                Minecraft.getInstance().gameRenderer.getMainCamera());
    }

    @Inject(method = "renderItemInHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;F)V",
            at = @At("RETURN"))
    private void vulkanmod$finishIrisWorldAfterHand(PoseStack poseStack, Camera camera, float partialTick,
                                                   CallbackInfo ci) {
        vulkanmod$finishIrisWorldIfActive(partialTick);
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void vulkanmod$finishIrisWorldIfHandSkipped(float partialTick, long finishTimeNano, PoseStack poseStack,
                                                       CallbackInfo ci) {
        vulkanmod$finishIrisWorldIfActive(partialTick);
    }

    @Unique
    private static void vulkanmod$finishIrisWorldIfActive(float partialTick) {
        IrisPipelineRuntime runtime = IrisPipelineRuntime.getInstance();
        if (runtime.isWorldActive()) {
            runtime.finishWorld(partialTick);
        }
    }
}
