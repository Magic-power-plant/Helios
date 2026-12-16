package net.vulkanmod.gpu.opengl;

import org.lwjgl.system.MemoryUtil;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL14;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.vulkanmod.gpu.BlendFunction;
import net.vulkanmod.gpu.DepthTestFunction;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuSampler;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.VanillaShaders;
import net.vulkanmod.gpu.backend.DrawUniforms;
import net.vulkanmod.gpu.backend.RenderPassBackend;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.List;

final class GlRenderPass implements RenderPassBackend {
    private FixedState savedState;
    private final GlDeviceBackend device;
    private final boolean targeted;
    private final int previousFramebuffer;
    private final int[] previousViewport = new int[4];
    private int[] previousScissor;
    private boolean previousScissorEnabled;
    private final GpuTextureView[] textures = new GpuTextureView[12];
    private final GpuSampler[] samplers = new GpuSampler[12];
    private final List<GlTexture> colorTextures;
    private final GlTexture depthTexture;
    private RenderPipeline pipeline;
    private GlBuffer vertexBuffer;
    private GlBuffer indexBuffer;
    private VertexFormat.IndexType indexType;

    GlRenderPass(GlDeviceBackend device, List<GpuTextureView> colors, List<OptionalInt> clearColors,
                 @Nullable GpuTextureView depth, OptionalDouble clearDepth) {
        this.device = device;
        this.colorTextures = colors.stream().map(view -> (GlTexture) view.texture()).toList();
        this.depthTexture = depth == null ? null : (GlTexture) depth.texture();
        this.targeted = !colors.isEmpty() || depth != null;
        if (!this.targeted) {
            this.previousFramebuffer = 0;
            return;
        }

        this.previousFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, this.previousViewport);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, device.framebuffer(colors, depth));
        this.disableScissor();
        GpuTextureView extent = !colors.isEmpty() ? colors.get(0) : depth;
        GlStateManager._viewport(0, 0, extent.width(), extent.height());

        for (int index = 0; index < clearColors.size(); index++) {
            OptionalInt clearColor = clearColors.get(index);
            if (clearColor.isEmpty()) continue;
            int argb = clearColor.getAsInt();
            try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                GL30.glClearBufferfv(GL11.GL_COLOR, index, stack.floats(
                        ((argb >> 16) & 0xFF) / 255.0F, ((argb >> 8) & 0xFF) / 255.0F,
                        (argb & 0xFF) / 255.0F, (argb >>> 24) / 255.0F));
            }
        }
        if (clearDepth.isPresent()) {
            try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                GL30.glClearBufferfv(GL11.GL_DEPTH, 0, stack.floats((float) clearDepth.getAsDouble()));
            }
        }
    }

    private void saveScissor() {
        if (this.previousScissor == null) {
            this.previousScissorEnabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            this.previousScissor = new int[4];
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, this.previousScissor);
        }
    }

    @Override
    public void enableScissor(int x, int y, int width, int height) {
        this.saveScissor();
        RenderSystem.enableScissor(x, y, width, height);
    }

    @Override
    public void disableScissor() {
        this.saveScissor();
        RenderSystem.disableScissor();
    }

    @Override
    public void setPipeline(RenderPipeline pipeline) {
        this.pipeline = pipeline;
    }

    @Override
    public void bindTexture(int samplerIndex, GpuTextureView view, GpuSampler sampler) {
        this.textures[samplerIndex] = view;
        this.samplers[samplerIndex] = sampler;
    }

    @Override
    public void setVertexBuffer(GpuBuffer buffer) {
        this.vertexBuffer = (GlBuffer) buffer;
    }

    @Override
    public void setIndexBuffer(GpuBuffer buffer, VertexFormat.IndexType indexType) {
        this.indexBuffer = (GlBuffer) buffer;
        this.indexType = indexType;
    }

    @Override
    public void draw(int firstVertex, int vertexCount, int instanceCount, DrawUniforms uniforms) {
        VertexFormat.Mode mode = this.pipeline.vertexFormatMode();
        int indexCount = mode.indexCount(vertexCount);
        RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(mode);
        this.draw(uniforms, () -> {
            indices.bind(indexCount);
            if (instanceCount == 1) {
                GL32.glDrawElementsBaseVertex(mode.asGLMode, indexCount, indices.type().asGLType, 0L, firstVertex);
            } else {
                GL32.glDrawElementsInstancedBaseVertex(mode.asGLMode, indexCount, indices.type().asGLType, 0L,
                        instanceCount, firstVertex);
            }
        });
    }

    @Override
    public void drawIndexed(int baseVertex, int firstIndex, int indexCount, int instanceCount, DrawUniforms uniforms) {
        this.draw(uniforms, () -> {
            GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, this.indexBuffer.id);
            int glMode = this.pipeline.vertexFormatMode().asGLMode;
            long offset = (long) firstIndex * this.indexType.bytes;
            if (instanceCount == 1) {
                GL32.glDrawElementsBaseVertex(glMode, indexCount, this.indexType.asGLType, offset, baseVertex);
            } else {
                GL32.glDrawElementsInstancedBaseVertex(glMode, indexCount, this.indexType.asGLType, offset,
                        instanceCount, baseVertex);
            }
        });
    }

    @Override
    public void drawStreamed(ByteBuffer vertices, int vertexCount, @Nullable ByteBuffer indices,
                             VertexFormat.IndexType indexType, int indexCount, DrawUniforms uniforms) {
        VertexFormat.Mode mode = this.pipeline.vertexFormatMode();
        int vertexId = GlStateManager._glGenBuffers();
        int indexId = indices != null ? GlStateManager._glGenBuffers() : 0;
        try {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, vertexId);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER,
                    MemoryUtil.memSlice(vertices, 0, vertexCount * this.pipeline.vertexFormat().getVertexSize()),
                    GL15.GL_STREAM_DRAW);
            this.draw(uniforms, vertexId, () -> {
                if (indices != null) {
                    GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexId);
                    GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER,
                            MemoryUtil.memSlice(indices, 0, indexCount * indexType.bytes), GL15.GL_STREAM_DRAW);
                    GL32.glDrawElementsBaseVertex(mode.asGLMode, indexCount, indexType.asGLType, 0L, 0);
                } else {
                    int count = mode.indexCount(vertexCount);
                    RenderSystem.AutoStorageIndexBuffer sequential = RenderSystem.getSequentialBuffer(mode);
                    sequential.bind(count);
                    GL32.glDrawElementsBaseVertex(mode.asGLMode, count, sequential.type().asGLType, 0L, 0);
                }
            });
        } finally {
            GlStateManager._glDeleteBuffers(vertexId);
            if (indexId != 0) {
                GlStateManager._glDeleteBuffers(indexId);
            }
        }
    }

    private void draw(DrawUniforms uniforms, Runnable commands) {
        this.draw(uniforms, this.vertexBuffer.id, commands);
    }

    private void draw(DrawUniforms uniforms, int vertexId, Runnable commands) {
        RenderPipeline pipeline = this.pipeline;
        if (pipeline.isLegacy()) {
            // OpenGL mode keeps vanilla's own draw entry points; nothing adapts them here.
            throw new UnsupportedOperationException("Legacy pipelines are not used with the OpenGL backend");
        }
        GlProgram program = pipeline.isCustom() ? this.device.program(pipeline) : null;
        if (pipeline.isCustom() && program == null) {
            return; // failed to compile, already reported
        }
        int[] textureIds = new int[this.textures.length];
        int[] samplerIds = new int[this.samplers.length];
        for (int i = 0; i < this.textures.length; i++) {
            GpuTextureView view = this.textures[i];
            if (view != null) {
                textureIds[i] = ((GlTexture) view.texture()).samplingId(view);
            }
            if (this.samplers[i] != null) {
                samplerIds[i] = this.device.samplerId(this.samplers[i]);
            }
        }
        if (this.savedState == null) {
            this.savedState = FixedState.capture();
        }
        applyState(pipeline);
        try {
            if (pipeline.isCustom()) {
                program.draw(uniforms.custom(), textureIds, samplerIds, uniforms.storageBuffers(), () -> this.drawVertices(vertexId, commands));
            } else {
                ShaderInstance shader = VanillaShaders.resolve(pipeline);
                VanillaShaders.applyStandardUniforms(shader, pipeline.vertexFormatMode(), uniforms.projection(), uniforms.transforms());
                VanillaShaders.applyRenderSystemSamplers(shader);
                for (int i = 0; i < textureIds.length; i++) {
                    if (textureIds[i] != 0) {
                        shader.setSampler(VanillaShaders.samplerName(i), textureIds[i]);
                    }
                }
                int[] previousSamplers = bindSamplerOverrides(samplerIds);
                try {
                    shader.apply();
                    this.drawVertices(vertexId, commands);
                } finally {
                    restoreSamplerOverrides(samplerIds, previousSamplers);
                    shader.clear();
                    VanillaShaders.resetChunkOffset(shader);
                    VanillaShaders.applyRenderSystemSamplers(shader);
                }
            }
        } finally {
            // Vanilla tracks the bound vertex array; make it rebind on its next draw.
            BufferUploader.invalidate();
            GlStateManager._glBindVertexArray(0);
        }
    }

    private static int[] bindSamplerOverrides(int[] samplerIds) {
        int[] previous = new int[samplerIds.length];
        for (int unit = 0; unit < samplerIds.length; unit++) {
            if (samplerIds[unit] != 0) {
                previous[unit] = org.lwjgl.opengl.GL30.glGetIntegeri(org.lwjgl.opengl.GL33.GL_SAMPLER_BINDING, unit);
                org.lwjgl.opengl.GL33.glBindSampler(unit, samplerIds[unit]);
            }
        }
        return previous;
    }

    private static void restoreSamplerOverrides(int[] samplerIds, int[] previous) {
        for (int unit = 0; unit < samplerIds.length; unit++) {
            if (samplerIds[unit] != 0) {
                org.lwjgl.opengl.GL33.glBindSampler(unit, previous[unit]);
            }
        }
    }

    private void drawVertices(int vertexId, Runnable commands) {
        VertexFormat format = this.pipeline.vertexFormat();
        GlStateManager._glBindVertexArray(this.device.vertexArray(format));
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, vertexId);
        format.setupBufferState();
        commands.run();
    }

    /** Fixed-function state before this pass's first draw; restored on close. */
    private record FixedState(boolean blend, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha,
                              boolean depthTest, int depthFunc, boolean depthMask,
                              boolean red, boolean green, boolean blue, boolean alpha, boolean cull, int equationRgb, int equationAlpha) {
        static FixedState capture() {
            boolean[] mask = new boolean[4];
            try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                var values = stack.malloc(4);
                GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, values);
                for (int i = 0; i < 4; i++) {
                    mask[i] = values.get(i) != 0;
                }
            }
            return new FixedState(GL11.glIsEnabled(GL11.GL_BLEND),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST), GL11.glGetInteger(GL11.GL_DEPTH_FUNC),
                    GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK), mask[0], mask[1], mask[2], mask[3],
                    GL11.glIsEnabled(GL11.GL_CULL_FACE), GL11.glGetInteger(org.lwjgl.opengl.GL20.GL_BLEND_EQUATION_RGB),
                    GL11.glGetInteger(org.lwjgl.opengl.GL20.GL_BLEND_EQUATION_ALPHA));
        }

        /** Through GlStateManager, so its cache matches the restored values. */
        void restore() {
            if (this.blend) GlStateManager._enableBlend(); else GlStateManager._disableBlend();
            GlStateManager._blendFuncSeparate(this.srcRgb, this.dstRgb, this.srcAlpha, this.dstAlpha);
            org.lwjgl.opengl.GL20.glBlendEquationSeparate(this.equationRgb, this.equationAlpha);
            if (this.depthTest) GlStateManager._enableDepthTest(); else GlStateManager._disableDepthTest();
            GlStateManager._depthFunc(this.depthFunc);
            GlStateManager._depthMask(this.depthMask);
            GlStateManager._colorMask(this.red, this.green, this.blue, this.alpha);
            if (this.cull) GlStateManager._enableCull(); else GlStateManager._disableCull();
        }
    }

    private static void applyState(RenderPipeline pipeline) {
        if (pipeline.blendFunction().isPresent()) {
            BlendFunction blend = pipeline.blendFunction().get();
            RenderSystem.enableBlend();
            if (blend.operation() != BlendFunction.Operation.INHERIT) {
                GlStateManager._blendEquation(blend.operation().glValue());
            }
            RenderSystem.blendFuncSeparate(blend.sourceColor(), blend.destColor(), blend.sourceAlpha(), blend.destAlpha());
        } else {
            RenderSystem.disableBlend();
        }

        if (pipeline.depthTestFunction() == DepthTestFunction.NO_DEPTH_TEST) {
            RenderSystem.disableDepthTest();
        } else {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(pipeline.depthTestFunction().glFunction());
        }
        RenderSystem.depthMask(pipeline.writeDepth());
        RenderSystem.colorMask(pipeline.writeColor(), pipeline.writeColor(), pipeline.writeColor(), pipeline.writeAlpha());

        if (pipeline.cull()) {
            RenderSystem.enableCull();
        } else {
            RenderSystem.disableCull();
        }
    }

    @Override
    public void close() {
        if (this.savedState != null) {
            this.savedState.restore();
            this.savedState = null;
        }
        this.colorTextures.forEach(GlTexture::markWritten);
        if (this.depthTexture != null) {
            this.depthTexture.markWritten();
        }
        if (this.previousScissor != null) {
            int[] box = this.previousScissor;
            GlStateManager._scissorBox(box[0], box[1], box[2], box[3]);
            if (this.previousScissorEnabled) {
                GlStateManager._enableScissorTest();
            } else {
                RenderSystem.disableScissor();
            }
        }
        if (this.targeted) {
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, this.previousFramebuffer);
            GlStateManager._viewport(this.previousViewport[0], this.previousViewport[1], this.previousViewport[2], this.previousViewport[3]);
        }
    }
}
