package net.vulkanmod.integration.frapi.api.renderer.v1.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.vulkanmod.integration.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.vulkanmod.render.chunk.build.frapi.VulkanModRenderer;

public final class VulkanBlockModelRenderer {
    private VulkanBlockModelRenderer() {
    }

    public static void render(PoseStack.Pose pose, BlockVertexConsumerProvider blockVertexConsumerProvider, BlockStateModel blockStateModel,
                              float red, float green, float blue, int light, int overlay, BlockAndTintGetter blockAndTintGetter,
                              BlockPos blockPos, BlockState blockState) {
        VulkanModRenderer.INSTANCE.render(pose, blockVertexConsumerProvider, blockStateModel, red, green, blue, light, overlay, blockAndTintGetter, blockPos, blockState);
    }

    public static void render(ModelBlockRenderer modelBlockRenderer, BlockAndTintGetter blockAndTintGetter,
                              BlockStateModel blockStateModel, BlockState blockState, BlockPos blockPos, PoseStack poseStack,
                              BlockVertexConsumerProvider blockVertexConsumerProvider, boolean cull, long seed, int overlay) {
        VulkanModRenderer.INSTANCE.render(modelBlockRenderer, blockAndTintGetter, blockStateModel, blockState, blockPos, poseStack, blockVertexConsumerProvider, cull, seed, overlay);
    }
}
