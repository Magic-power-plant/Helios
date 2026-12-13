package net.vulkanmod.mixin.render.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.MatrixUtil;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.renderer.ItemModelShaper;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.vulkanmod.integration.render.ItemRenderContextPolicy;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

// Low priority on purpose: Mixin rejects injectors whose priority is below that of the mixin that merged (overwrote)
// the target method. ModernFix's faster_item_rendering @ModifyArg on render -> renderModelLists runs at 600; the
// overwrite keeps that call site, so a priority at or below theirs lets such injectors apply instead of crashing.
@Mixin(value = ItemRenderer.class, priority = 500)
abstract class ItemRendererM {
    @Shadow @Final private ItemModelShaper itemModelShaper;
    @Shadow @Final private static ModelResourceLocation TRIDENT_MODEL;
    @Shadow @Final private static ModelResourceLocation SPYGLASS_MODEL;

    @Shadow
    public abstract void renderModelLists(BakedModel model, ItemStack itemStack, int light, int overlay, PoseStack poseStack, VertexConsumer vertexConsumer);

    @Shadow
    private static boolean hasAnimatedTexture(ItemStack itemStack) {
        throw new AssertionError();
    }

    /**
     * @author
     * @reason Preserve Forge item render passes and foil buffers on the Vulkan backend.
     */
    @Overwrite
    public void render(ItemStack itemStack, ItemDisplayContext displayContext, boolean leftHand, PoseStack poseStack,
                       MultiBufferSource bufferSource, int light, int overlay, BakedModel bakedModel) {
        if (itemStack.isEmpty()) {
            return;
        }

        poseStack.pushPose();
        boolean guiLike = ItemRenderContextPolicy.isGuiLikeForModelSelection(displayContext);
        try {
            if (guiLike) {
                if (itemStack.is(Items.TRIDENT)) {
                    bakedModel = this.itemModelShaper.getModelManager().getModel(TRIDENT_MODEL);
                } else if (itemStack.is(Items.SPYGLASS)) {
                    bakedModel = this.itemModelShaper.getModelManager().getModel(SPYGLASS_MODEL);
                }
            }

            bakedModel = net.minecraftforge.client.ForgeHooksClient.handleCameraTransforms(poseStack, bakedModel, displayContext, leftHand);
            poseStack.translate(-0.5F, -0.5F, -0.5F);
            if (!bakedModel.isCustomRenderer() && (!itemStack.is(Items.TRIDENT) || guiLike)) {
                boolean direct;
                if (displayContext != ItemDisplayContext.GUI && !displayContext.firstPerson() && itemStack.getItem() instanceof BlockItem blockItem) {
                    direct = !(blockItem.getBlock() instanceof HalfTransparentBlock) && !(blockItem.getBlock() instanceof StainedGlassPaneBlock);
                } else {
                    direct = true;
                }

                for (var modelPass : bakedModel.getRenderPasses(itemStack, direct)) {
                    for (var renderType : modelPass.getRenderTypes(itemStack, direct)) {
                        VertexConsumer vertexConsumer;
                        if (hasAnimatedTexture(itemStack) && itemStack.hasFoil()) {
                            poseStack.pushPose();
                            try {
                                PoseStack.Pose pose = poseStack.last();
                                if (displayContext == ItemDisplayContext.GUI) {
                                    MatrixUtil.mulComponentWise(pose.pose(), 0.5F);
                                } else if (displayContext.firstPerson()) {
                                    MatrixUtil.mulComponentWise(pose.pose(), 0.75F);
                                }
                                vertexConsumer = direct
                                        ? ItemRenderer.getCompassFoilBufferDirect(bufferSource, renderType, pose)
                                        : ItemRenderer.getCompassFoilBuffer(bufferSource, renderType, pose);
                            } finally {
                                poseStack.popPose();
                            }
                        } else if (direct) {
                            vertexConsumer = ItemRenderer.getFoilBufferDirect(bufferSource, renderType, true, itemStack.hasFoil());
                        } else {
                            vertexConsumer = ItemRenderer.getFoilBuffer(bufferSource, renderType, true, itemStack.hasFoil());
                        }

                        this.renderModelLists(modelPass, itemStack, light, overlay, poseStack, vertexConsumer);
                    }
                }
            } else {
                IClientItemExtensions.of(itemStack).getCustomRenderer().renderByItem(itemStack, displayContext, poseStack, bufferSource, light, overlay);
            }
        } finally {
            poseStack.popPose();
        }
    }
}
