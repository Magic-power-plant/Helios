package net.vulkanmod.mixin.screen;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.world.item.ItemStack;
import net.vulkanmod.vulkan.Renderer;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AdvancementToast.class)
public abstract class AdvancementToastM {
    /**
     * Flush the icon before vanilla submits the toast text so Vulkan item rendering cannot obscure the font layer.
     * Keeping the vanilla render body intact also preserves field-based mixin targets such as Aether's sound override.
     */
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;renderFakeItem(Lnet/minecraft/world/item/ItemStack;II)V"))
    private void vulkanmod$flushAfterToastIcon(GuiGraphics guiGraphics, ItemStack icon, int x, int y,
                                               Operation<Void> original) {
        original.call(guiGraphics, icon, x, y);
        guiGraphics.flush();
        Renderer.clearAttachments(GL11.GL_DEPTH_BUFFER_BIT);
    }
}
