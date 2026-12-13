package net.vulkanmod.mixin.compatibility.modernui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import icyllis.arc3d.engine.ImageViewProxy;
import icyllis.arc3d.engine.ImmediateContext;
import icyllis.arc3d.granite.Recording;
import icyllis.modernui.mc.UIManager;
import icyllis.modernui.mc.text.GlyphManager;
import net.minecraft.client.gui.GuiGraphics;
import net.vulkanmod.integration.modernui.ModernUiBridge;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Pseudo
@Mixin(targets = "icyllis.modernui.mc.UIManager", remap = false)
abstract class ModernUiManagerMixin {
    @Inject(method = "render", at = @At(value = "INVOKE_ASSIGN", target =
            "Licyllis/modernui/mc/UIManager$ViewRootImpl;swapFrameTask()Lorg/apache/commons/lang3/tuple/Pair;"),
            locals = LocalCapture.CAPTURE_FAILHARD, cancellable = true)
    private void vulkanmod$presentArc3dFrame(GuiGraphics graphics, int mouseX, int mouseY, float delta, CallbackInfo ci,
                                            int vao, int program, ImmediateContext context,
                                            Pair<Recording, ImageViewProxy> frame) {
        if (graphics != null) graphics.flush();
        ModernUiBridge.draw(context, frame);
        if (graphics != null) {
            ModernUiBridge.drawMinecraft((UIManager) (Object) this, graphics, mouseX, mouseY, delta);
        }
        ci.cancel();
    }

    @WrapOperation(method = "onRenderTick", at = @At(value = "INVOKE", target =
            "Licyllis/arc3d/engine/ImmediateContext;performDeferredCleanup(J)V"))
    private void vulkanmod$scopeContextMaintenance(ImmediateContext context, long age, Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            original.call(context, age);
        }
    }

    @WrapOperation(method = "onRenderTick", at = @At(value = "INVOKE", target =
            "Licyllis/modernui/mc/text/GlyphManager;compact()V"))
    private void vulkanmod$scopeGlyphMaintenance(GlyphManager manager, Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            original.call(manager);
        }
    }

    @WrapMethod(method = "takeScreenshot")
    private void vulkanmod$scopeScreenshot(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            original.call();
        }
    }

    @WrapMethod(method = "destroy")
    private static void vulkanmod$destroyOffscreenRenderer(Operation<Void> original) {
        try (var ignored = ModernUiBridge.useOpenGl()) {
            original.call();
        } finally {
            net.vulkanmod.integration.runtime.RenderIntegrations.closeUi();
        }
    }
}
