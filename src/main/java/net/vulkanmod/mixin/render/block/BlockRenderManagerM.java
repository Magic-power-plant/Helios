package net.vulkanmod.mixin.render.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.vulkanmod.integration.frapi.api.renderer.v1.render.VulkanBlockModelRenderer;
import net.vulkanmod.integration.frapi.api.renderer.v1.render.RenderLayerHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.vulkanmod.integration.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockRenderDispatcher.class)
abstract class BlockRenderManagerM {

    @Shadow @Final private BlockModelShaper blockModelShaper;
    @Shadow @Final private ModelBlockRenderer modelRenderer;
    @Shadow @Final private BlockEntityWithoutLevelRenderer blockEntityRenderer;
    @Shadow @Final private BlockColors blockColors;

    @Shadow public abstract BakedModel getBlockModel(BlockState state);

    @Inject(method = "renderBreakingTexture(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraftforge/client/model/data/ModelData;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void renderBreakingTexture(BlockState blockState, BlockPos blockPos, BlockAndTintGetter world,
                                            PoseStack poseStack, VertexConsumer vertexConsumer,
                                            net.minecraftforge.client.model.data.ModelData modelData, CallbackInfo ci) {
        if (blockState.getRenderShape() != RenderShape.MODEL) {
            return;
        }

        BakedModel bakedModel = this.blockModelShaper.getBlockModel(blockState);
        if (bakedModel instanceof BlockStateModel blockStateModel) {
            VulkanBlockModelRenderer.render(
                    this.modelRenderer,
                    world,
                    blockStateModel,
                    blockState,
                    blockPos,
                    poseStack,
                    layer -> vertexConsumer,
                    true,
                    blockState.getSeed(blockPos),
                    OverlayTexture.NO_OVERLAY
            );
            ci.cancel();
            return;
        }

        this.modelRenderer.tesselateBlock(world, bakedModel, blockState, blockPos, poseStack, vertexConsumer, true,
                RandomSource.create(), blockState.getSeed(blockPos), OverlayTexture.NO_OVERLAY, modelData, null);
        ci.cancel();
    }

    @Inject(method = "renderSingleBlock(Lnet/minecraft/world/level/block/state/BlockState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void renderSingleBlock(BlockState blockState, PoseStack poseStack, MultiBufferSource buffers, int light,
                                        int overlay, net.minecraftforge.client.model.data.ModelData modelData,
                                        RenderType renderType, CallbackInfo ci) {
        RenderShape renderShape = blockState.getRenderShape();
        if (renderShape == RenderShape.INVISIBLE) {
            ci.cancel();
            return;
        }

        if (renderShape == RenderShape.MODEL) {
            BakedModel bakedModel = this.getBlockModel(blockState);
            int tint = this.blockColors.getColor(blockState, null, null, 0);
            float red = (float) (tint >> 16 & 255) / 255.0F;
            float green = (float) (tint >> 8 & 255) / 255.0F;
            float blue = (float) (tint & 255) / 255.0F;
            if (bakedModel instanceof BlockStateModel blockStateModel) {
                BlockAndTintGetter blockView = Minecraft.getInstance().level != null ? Minecraft.getInstance().level : DummyBlockAndTintGetter.INSTANCE;

                VulkanBlockModelRenderer.render(
                        poseStack.last(),
                        layer -> buffers.getBuffer(renderType != null ? renderType : RenderLayerHelper.getEntityBlockLayer(layer)),
                        blockStateModel,
                        red,
                        green,
                        blue,
                        light,
                        overlay,
                        blockView,
                        BlockPos.ZERO,
                        blockState
                );
            } else {
                for (RenderType rt : bakedModel.getRenderTypes(blockState, RandomSource.create(42), modelData)) {
                    this.modelRenderer.renderModel(
                            poseStack.last(),
                            buffers.getBuffer(renderType != null ? renderType : net.minecraftforge.client.RenderTypeHelper.getEntityRenderType(rt, false)),
                            blockState,
                            bakedModel,
                            red,
                            green,
                            blue,
                            light,
                            overlay,
                            modelData,
                            rt
                    );
                }
            }
        } else if (renderShape == RenderShape.ENTITYBLOCK_ANIMATED) {
            this.blockEntityRenderer.renderByItem(new ItemStack(blockState.getBlock()), ItemDisplayContext.NONE, poseStack, buffers, light, overlay);
        }
        ci.cancel();
    }
}
