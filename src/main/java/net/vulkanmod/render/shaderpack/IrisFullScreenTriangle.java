package net.vulkanmod.render.shaderpack;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.gpu.DepthTestFunction;
import net.vulkanmod.gpu.RenderPipeline;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Shared three-vertex fullscreen triangle used by Iris post passes and the missing-final fallback. */
public final class IrisFullScreenTriangle {
    public static final ResourceLocation FALLBACK_LOCATION = ResourceLocation.fromNamespaceAndPath("vulkanmod", "iris/fallback_final");
    private static final RenderPipeline FALLBACK_PIPELINE = RenderPipeline.builder(FALLBACK_LOCATION)
            .withShader("position_tex")
            .withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.TRIANGLES)
            .withoutBlend()
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withCull(false)
            .build();

    private IrisFullScreenTriangle() {
    }

    public static ByteBuffer vertices() {
        ByteBuffer vertices = ByteBuffer.allocateDirect(3 * DefaultVertexFormat.POSITION_TEX.getVertexSize())
                .order(ByteOrder.nativeOrder());
        vertices.asFloatBuffer().put(new float[] {
                -1.0F, -1.0F, 0.0F, 0.0F, 0.0F,
                 3.0F, -1.0F, 0.0F, 2.0F, 0.0F,
                -1.0F,  3.0F, 0.0F, 0.0F, 2.0F
        });
        return vertices;
    }

    /** Vanilla texturing pipeline for packs that do not provide a final program. */
    public static RenderPipeline fallbackPipeline() {
        return FALLBACK_PIPELINE;
    }
}
