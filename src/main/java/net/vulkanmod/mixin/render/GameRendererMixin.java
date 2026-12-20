package net.vulkanmod.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.world.level.material.FogType;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.dev.StencilRuntimeProbe;
import net.vulkanmod.dev.RasterStateRuntimeProbe;
import net.vulkanmod.dev.GlProviderDataRuntimeProbe;
import net.vulkanmod.dev.ExternalVisualInvalidationRuntimeProbe;
import net.vulkanmod.internal.extension.ExtensionBootstrap;
import net.vulkanmod.internal.gpu.WorldCompositorManager;
import net.vulkanmod.internal.gpu.RayTracingManager;
import net.vulkanmod.render.shaderpack.IrisPipelineRuntime;
import org.lwjgl.opengl.GL11;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void vulkanmod$stencilRuntimeProbe(float partialTick, long finishTimeNano, PoseStack poseStack,
                                                CallbackInfo ci) {
        StencilRuntimeProbe.tick();
        RasterStateRuntimeProbe.tick();
        GlProviderDataRuntimeProbe.tick();
        ExternalVisualInvalidationRuntimeProbe.tick();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V"))
    private void vulkanmod$finalizeWorldBeforeHandClear(float partialTick, long finishTimeNano, PoseStack poseStack, CallbackInfo ci) {
        Renderer.getInstance().getMainPass().prepareFirstPersonHand();
        RayTracingManager.executeWorldWork();
        WorldCompositorManager.INSTANCE.composeWorld();
        RayTracingManager.restoreWorldRenderPassIfNeeded();
        ExtensionBootstrap.fireFinalComposite(Renderer.getInstance().getFrameSerial(), partialTick);
    }

    @Shadow @Nullable private static ShaderInstance positionColorShader;
    @Shadow @Nullable private static ShaderInstance positionColorTexShader;
    @Shadow @Nullable private static ShaderInstance rendertypeGuiShader;
    @Shadow @Nullable private static ShaderInstance rendertypeGuiOverlayShader;
    @Shadow @Nullable private static ShaderInstance rendertypeGuiTextHighlightShader;
    @Shadow @Nullable private static ShaderInstance rendertypeGuiGhostRecipeOverlayShader;
    @Shadow @Nullable private static ShaderInstance rendertypeEntityShadowShader;

    @Inject(method = "reloadShaders", at = @At("RETURN"))
    private void vulkanmod$restoreGuiShaderAliases(ResourceProvider resourceProvider, CallbackInfo ci) {
        vulkanmod$bindGuiShaders();
    }

    @Inject(method = "preloadUiShader", at = @At("RETURN"))
    private void vulkanmod$restorePreloadedGuiShaderAliases(ResourceProvider resourceProvider, CallbackInfo ci) {
        vulkanmod$bindGuiShaders();
    }

    @Inject(method = "renderItemInHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;F)V", at = @At("HEAD"))
    private void vulkanmod$clearDepthBeforeFirstPersonHand(PoseStack poseStack, Camera camera, float partialTick, CallbackInfo ci) {
        IrisPipelineRuntime.getInstance().beginHand();
        net.vulkanmod.dev.GuiFinalAudit.trace("hand_begin");
        Renderer.getInstance().getMainPass().prepareFirstPersonHand();
        Renderer.getInstance().getMainPass().captureDepthBeforeHand();
        VRenderSystem.clearDepth(1.0D);
        Renderer.clearAttachments(GL11.GL_DEPTH_BUFFER_BIT);
    }

    @Inject(method = "renderItemInHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;F)V", at = @At("RETURN"))
    private void vulkanmod$endFirstPersonHand(PoseStack poseStack, Camera camera, float partialTick, CallbackInfo ci) {
        net.vulkanmod.dev.GuiFinalAudit.trace("hand_end");
    }

    @Unique
    private static void vulkanmod$bindGuiShaders() {
        if (rendertypeGuiShader == null && positionColorShader != null) {
            rendertypeGuiShader = positionColorShader;
        }

        if (rendertypeGuiOverlayShader == null && positionColorShader != null) {
            rendertypeGuiOverlayShader = positionColorShader;
        }

        if (rendertypeGuiTextHighlightShader == null && positionColorShader != null) {
            rendertypeGuiTextHighlightShader = positionColorShader;
        }

        if (rendertypeGuiGhostRecipeOverlayShader == null && positionColorShader != null) {
            rendertypeGuiGhostRecipeOverlayShader = positionColorShader;
        }

        if (rendertypeEntityShadowShader == null && positionColorTexShader != null) {
            // Entity shadows use the same vertex layout and uniform set as position_color_tex.
            rendertypeEntityShadowShader = positionColorTexShader;
        }
    }

    /**
     * @author
     * @reason
     */
    @Overwrite
    public float getDepthFar() {
        return Float.POSITIVE_INFINITY;
    }
}
