package net.vulkanmod.mixin.compatibility.sdmcore;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import imgui.ImDrawData;
import imgui.gl3.ImGuiImplGl3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.sixik.sdm_core.modules.imgui.IRenderable;
import net.vulkanmod.integration.sdmcore.SdmCoreBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.sixik.sdm_core.modules.imgui.init.ImGuiHandler", remap = false)
abstract class SdmImGuiHandlerMixin {
    @Shadow private boolean isInitialized;
    @Shadow public abstract void onGlfwInit(long window);

    @WrapOperation(method = "onGlfwInit(J)V", at = @At(value = "INVOKE", target = "Limgui/gl3/ImGuiImplGl3;init(Ljava/lang/String;)Z"))
    private boolean vulkanmod$initRenderer(ImGuiImplGl3 originalBackend, String version, Operation<Boolean> original) {
        RenderSystem.assertOnRenderThread();
        return SdmCoreBridge.initialize(version);
    }

    @WrapOperation(method = {"drawFrame", "drawFrames"}, at = @At(value = "INVOKE", target = "Limgui/gl3/ImGuiImplGl3;newFrame()V"))
    private void vulkanmod$newFrame(ImGuiImplGl3 originalBackend, Operation<Void> original) {
        SdmCoreBridge.newFrame();
    }

    @WrapOperation(method = "endFrame()V", at = @At(value = "INVOKE", target = "Limgui/gl3/ImGuiImplGl3;renderDrawData(Limgui/ImDrawData;)V"))
    private void vulkanmod$render(ImGuiImplGl3 originalBackend, ImDrawData data, Operation<Void> original) {
        SdmCoreBridge.render(data);
    }

    @WrapOperation(method = "drawFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapInterval(I)V"))
    private void vulkanmod$noGlSwapInterval(int interval, Operation<Void> original) {
        // The Vulkan presentation mode owns swap cadence. There is deliberately no current GL context.
    }

    @Inject(method = "drawFrame", at = @At("HEAD"))
    private void vulkanmod$ensureInitialized(int id, IRenderable renderable, GuiGraphics graphics,
                                            int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!isInitialized) onGlfwInit(Minecraft.getInstance().getWindow().getWindow());
    }
}
