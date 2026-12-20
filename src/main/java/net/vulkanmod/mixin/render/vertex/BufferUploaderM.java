package net.vulkanmod.mixin.render.vertex;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import net.minecraft.client.renderer.ShaderInstance;
import net.vulkanmod.gl.VkGlProgram;
import net.vulkanmod.interfaces.ShaderMixed;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.vulkan.DrawRecorder;
import net.vulkanmod.vulkan.DrawRecorder.Textures;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

@Mixin(BufferUploader.class)
public class BufferUploaderM {
    /**
     * @author
     * @reason Emulate upstream transient immediate uploads on 1.20.1 without allocating a new VertexBuffer-backed Vulkan buffer for every draw.
     */
    @Overwrite
    public static void drawWithShader(BufferBuilder.RenderedBuffer renderedBuffer) {
        RenderSystem.assertOnRenderThread();

        if (net.vulkanmod.render.LegacyGpuRouting.enabled()) {
            try {
                net.vulkanmod.render.LegacyGpuRouting.drawImmediate(renderedBuffer, true);
            } finally {
                renderedBuffer.release();
            }
            return;
        }

        try {
            BufferBuilder.DrawState drawState = renderedBuffer.drawState();
            if (drawState.vertexCount() <= 0) {
                return;
            }

            ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) {
                return;
            }

            net.vulkanmod.gpu.VanillaShaders.applyRenderSystemSamplers(shader);
            net.vulkanmod.gpu.VanillaShaders.applyRenderSystemUniforms(shader);
            shader.apply();

            GraphicsPipeline pipeline = ShaderMixed.of(shader).getPipeline();
            VkGlProgram program = VkGlProgram.getBoundProgram();
            if (pipeline == null && program != null && program.getPipeline() instanceof GraphicsPipeline graphicsPipeline) {
                pipeline = graphicsPipeline;
            }

            if (pipeline == null) {
                pipeline = PipelineManager.getImmediatePipeline(drawState.format());
            }

            if (pipeline == null) {
                shader.clear();
                return;
            }

            VRenderSystem.applyModelViewMatrix(RenderSystem.getModelViewMatrix());
            VRenderSystem.applyProjectionMatrix(RenderSystem.getProjectionMatrix());
            VRenderSystem.calculateMVP();
            net.vulkanmod.dev.GuiFinalAudit.draw(shader.getName(), pipeline);
            try {
                DrawRecorder.prepare(pipeline, drawState.mode(),
                        pipeline == ShaderMixed.of(shader).getPipeline() ? Textures.PREPARED : Textures.SHADER_SLOTS);
                DrawRecorder.drawImmediate(renderedBuffer, drawState);
            } finally {
                shader.clear();
            }
        }
        finally {
            renderedBuffer.release();
        }
    }

    /**
     * @author
     * @reason Keep immediate non-shader draws transient on 1.20.1 instead of allocating throwaway VertexBuffer-backed Vulkan buffers.
     */
    @Overwrite
    public static void draw(BufferBuilder.RenderedBuffer renderedBuffer) {
        RenderSystem.assertOnRenderThread();

        try {
            if (net.vulkanmod.integration.opengl.GlProgramRuntime.drawIfSelected(renderedBuffer)) {
                renderedBuffer.release();
                return;
            }
        } catch (RuntimeException | Error failure) {
            renderedBuffer.release();
            throw failure;
        }

        if (net.vulkanmod.render.LegacyGpuRouting.enabled()) {
            try {
                net.vulkanmod.render.LegacyGpuRouting.drawImmediate(renderedBuffer, false);
            } finally {
                renderedBuffer.release();
            }
            return;
        }

        try {
            BufferBuilder.DrawState drawState = renderedBuffer.drawState();
            if (drawState.vertexCount() <= 0) {
                return;
            }

            Renderer renderer = Renderer.getInstance();
            if (!(renderer.getBoundPipeline() instanceof GraphicsPipeline pipeline)) {
                return;
            }

            // Explicit ShaderInstance.apply() (or a direct pipeline bind) selects
            // the program. Do not guess from RenderSystem.getShader() or apply it
            // again: framebuffer callers own their matrices, color and alpha.
            DrawRecorder.prepare(pipeline, drawState.mode(), Textures.PREPARED);
            DrawRecorder.drawImmediate(renderedBuffer, drawState);
        } finally {
            renderedBuffer.release();
        }
    }
}
