package net.vulkanmod.mixin.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.vulkanmod.integration.render.RenderStateSnapshot;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ToastComponent.class)
public class ToastComponentM {
    @Shadow @Final private List<?> visible;
    @Shadow @Final Minecraft minecraft;
    @Unique private RenderStateSnapshot vulkanmod$previousGuiState;

    @Inject(method = "render", at = @At("HEAD"))
    private void vulkanmod$beginToastGuiPass(GuiGraphics guiGraphics, CallbackInfo ci) {
        // Vanilla promotes queued toasts after rendering the visible list.
        if (minecraft.options.hideGui || visible.isEmpty()) return;
        this.vulkanmod$previousGuiState = RenderStateSnapshot.capture(RenderStateSnapshot.Profile.GUI_ROOT);
        VRenderSystem.setGuiRenderPass(true);
        Renderer.clearAttachments(GL11.GL_DEPTH_BUFFER_BIT);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void vulkanmod$endToastGuiPass(GuiGraphics guiGraphics, CallbackInfo ci) {
        if (this.vulkanmod$previousGuiState != null) {
            guiGraphics.flush();
            this.vulkanmod$previousGuiState.restore();
            this.vulkanmod$previousGuiState = null;
        }
    }
}
