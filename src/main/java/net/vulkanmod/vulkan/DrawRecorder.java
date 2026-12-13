package net.vulkanmod.vulkan;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.texture.VTextureSelector;

/** Records into the active pass. The caller owns shader selection and input lifetime. */
public final class DrawRecorder {
    private DrawRecorder() {}

    public enum Textures {
        PREPARED, SHADER_SLOTS, SCOPED_GL_UNITS
    }

    public static void prepare(GraphicsPipeline pipeline, VertexFormat.Mode mode, Textures textures) {
        VRenderSystem.setPrimitiveTopologyGL(mode.asGLMode);
        bind(pipeline, textures);
    }

    /** GL packets may have selected a converted topology before preparing their vertex layout. */
    public static void bind(GraphicsPipeline pipeline, Textures textures) {
        Renderer renderer = Renderer.getInstance();
        renderer.bindGraphicsPipeline(pipeline);
        if (textures == Textures.SHADER_SLOTS) VTextureSelector.bindShaderTextures(pipeline);
        if (textures == Textures.SCOPED_GL_UNITS) {
            renderer.uploadAndBindUBOsScoped(pipeline);
        } else {
            renderer.uploadAndBindUBOs(pipeline);
        }
    }

    public static void drawImmediate(BufferBuilder.RenderedBuffer buffer, BufferBuilder.DrawState state) {
        var indices = state.sequentialIndex() || state.indexOnly() ? null : buffer.indexBuffer();
        Renderer.getDrawer().draw(buffer.vertexBuffer(), indices, state.mode(), state.format(),
                state.vertexCount(), state.indexCount(), state.indexType());
    }
}
