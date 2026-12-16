package net.vulkanmod.baseline;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.nio.ByteBuffer;

/** One immutable fixture, one material, full light. Never captures arbitrary world renderers. */
final class ChestTrial implements MultiBufferSource {
    private final ChestBlockEntity chest = new ChestBlockEntity(BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
    private final Matrix4f pose = new Matrix4f();
    private final Matrix3f normal = new Matrix3f();
    private final BufferBuilder builder = new BufferBuilder(256 * 1024);
    private BlockEntityRenderer<ChestBlockEntity> renderer;
    private RenderType material;
    private ByteBuffer vertices;

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        if (material == null) {
            builder.begin(type.mode(), type.format());
            material = type;
        }
        if (type != material) throw new IllegalStateException("Unexpected multi-material chest fixture");
        return builder;
    }

    void render(PoseStack stack, MultiBufferSource buffers) {
        var current = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(chest);
        if (current == null) throw new IllegalStateException("Missing chest renderer");
        var trial = RendererTrial.CHESTS;
        if (trial.measuring()) trial.work += 64;
        if (!RendererTrial.CANDIDATE) {
            drawGrid(stack, buffers, current);
            return;
        }
        if (vertices == null || renderer != current || !pose.equals(stack.last().pose()) || !normal.equals(stack.last().normal())) {
            invalidate();
            drawGrid(stack, this, current);
            var mesh = builder.end();
            try {
                ByteBuffer data = mesh.vertexBuffer();
                vertices = ByteBuffer.allocate(data.remaining()).put(data).flip();
                renderer = current;
                pose.set(stack.last().pose());
                normal.set(stack.last().normal());
            } finally {
                mesh.release();
            }
        } else if (trial.measuring()) {
            trial.hits++;
        }
        // The trial owns an immediate BufferSource, and the upload copies these bytes.
        ((BufferBuilder) buffers.getBuffer(material)).putBulkData(vertices.rewind());
    }

    void invalidate() {
        renderer = null;
        material = null;
        vertices = null;
    }

    private void drawGrid(PoseStack stack, MultiBufferSource buffers, BlockEntityRenderer<ChestBlockEntity> current) {
        for (int i = 0; i < 64; i++) {
            stack.pushPose();
            try {
                stack.translate(i % 16 - 8, -2 + i / 16, 10);
                current.render(chest, 0, stack, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            } finally {
                stack.popPose();
            }
        }
    }
}
