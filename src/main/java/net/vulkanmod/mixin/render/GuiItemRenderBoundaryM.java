package net.vulkanmod.mixin.render;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.vulkanmod.integration.render.GuiItemRenderState;
import net.vulkanmod.integration.render.ItemRenderContextPolicy;
import org.spongepowered.asm.mixin.Mixin;

/** Applied after the model overwrites; deliberately independent of renderer selection. */
@Mixin(value = ItemRenderer.class, priority = 900)
public class GuiItemRenderBoundaryM {
    @WrapMethod(method = "render(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V")
    private void vulkanmod$scopeGuiItem(ItemStack stack, ItemDisplayContext context, boolean leftHand,
                                       PoseStack poses, MultiBufferSource buffers, int light, int overlay,
                                       BakedModel model, Operation<Void> original) {
        if (stack.isEmpty() || !ItemRenderContextPolicy.usesGuiRenderState(context)) {
            original.call(stack, context, leftHand, poses, buffers, light, overlay, model);
            return;
        }
        var callerPose = poses.last();
        try (var boundary = GuiItemRenderState.begin(model.isGui3d())) {
            try {
                original.call(stack, context, leftHand, poses, buffers, light, overlay, model);
            } catch (RuntimeException | Error failure) {
                boundary.failed();
                throw failure;
            } finally {
                while (poses.last() != callerPose && !poses.clear()) poses.popPose();
            }
        }
    }
}
