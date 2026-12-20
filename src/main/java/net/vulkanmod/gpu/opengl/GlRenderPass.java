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
import net.vulkanmod.gpu.CommandEncoder;
import net.vulkanmod.gpu.DepthTestFunction;
import net.vulkanmod.gpu.DynamicTransforms;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuSampler;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.VanillaShaders;
import net.vulkanmod.gpu.backend.DrawUniforms;
import net.vulkanmod.gpu.backend.RenderPassBackend;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.util.OptionalDouble;
import java.util.Optional;
import java.util.List;

final class GlRenderPass implements RenderPassBackend {
    private FixedState savedState;
    private final GlDeviceBackend device;
    private final boolean targeted;
    private final int previousFramebuffer;
    private final int[] previousViewport = new int[4];
    private int[] previousScissor;
    private boolean previousScissorEnabled;
    private final GpuTextureView[] textures = new GpuTextureView[RenderPipeline.MAX_CUSTOM_SAMPLERS];
    private final GpuSampler[] samplers = new GpuSampler[RenderPipeline.MAX_CUSTOM_SAMPLERS];
    private final List<GlTexture> colorTextures;
    private final GlTexture depthTexture;
    private RenderPipeline pipeline;
    private GlBuffer vertexBuffer;
    private GlBuffer indexBuffer;
    private VertexFormat.IndexType indexType;

    GlRenderPass(GlDeviceBackend device, List<GpuTextureView> colors,
                 List<Optional<CommandEncoder.ClearColor>> clearColors,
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
        this.saveScissor();
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, device.framebuffer(colors, depth));
            this.disableScissor();
            GpuTextureView extent = !colors.isEmpty() ? colors.get(0) : depth;
            GlStateManager._viewport(0, 0, extent.width(), extent.height());

            boolean hasClear = clearDepth.isPresent() || clearColors.stream().anyMatch(Optional::isPresent);
            if (hasClear) {
                boolean[] colorMask = colorMask();
                boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
                try {
                    GlStateManager._colorMask(true, true, true, true);
                    GlStateManager._depthMask(true);
                    for (int index = 0; index < clearColors.size(); index++) {
                        Optional<CommandEncoder.ClearColor> clearColor = clearColors.get(index);
                        if (clearColor.isEmpty()) continue;
                        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                            GL30.glClearBufferfv(GL11.GL_COLOR, index, stack.floats(clearColor.get().rgba()));
                        }
                    }
                    if (clearDepth.isPresent()) {
                        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                            GL30.glClearBufferfv(GL11.GL_DEPTH, 0, stack.floats((float) clearDepth.getAsDouble()));
                        }
                    }
                } finally {
                    try {
                        GlStateManager._depthMask(depthMask);
                    } finally {
                        GlStateManager._colorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
                    }
                }
            }
        } catch (RuntimeException | Error failure) {
            try {
                this.restoreTargetState();
            } catch (RuntimeException | Error restoreFailure) {
                failure.addSuppressed(restoreFailure);
            }
            throw failure;
        }
    }

    private void saveScissor() {
        if (this.previousScissor == null) {
            this.previousScissorEnabled = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            this.previousScissor = new int[4];
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, this.previousScissor);
        }
    }

    private static boolean[] colorMask() {
        boolean[] mask = new boolean[4];
        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
            var values = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, values);
            for (int i = 0; i < mask.length; i++) {
                mask[i] = values.get(i) != 0;
            }
        }
        return mask;
    }

    private void restoreTargetState() {
        try {
            if (this.previousScissor != null) {
                int[] box = this.previousScissor;
                try {
                    GlStateManager._scissorBox(box[0], box[1], box[2], box[3]);
                } finally {
                    if (this.previousScissorEnabled) {
                        GlStateManager._enableScissorTest();
                    } else {
                        RenderSystem.disableScissor();
                    }
                }
                this.previousScissor = null;
            }
        } finally {
            if (this.targeted) {
                try {
                    GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, this.previousFramebuffer);
                } finally {
                    GlStateManager._viewport(this.previousViewport[0], this.previousViewport[1],
                            this.previousViewport[2], this.previousViewport[3]);
                }
            }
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
        if (pipeline.isLegacy()) {
            if (pipeline.legacy() == RenderPipeline.Legacy.BOUND) {
                SamplerBindingState previousBindings = SamplerBindingState.capture(this.device.supportsIndependentSamplers());
                try {
                    this.applyBoundTextureOverrides(textureIds, samplerIds, previousBindings.independentSamplers);
                    this.drawVertices(vertexId, commands);
                } finally {
                    this.finallyBindings(previousBindings);
                }
                return;
            }

            ShaderInstance shader = VanillaShaders.resolve(pipeline);
            SamplerBindingState previousBindings = SamplerBindingState.capture(this.device.supportsIndependentSamplers());
            try {
                if (previousBindings.independentSamplers) {
                    bindSamplerOverrides(new int[this.samplers.length]);
                }
                VanillaShaders.applyRenderSystemSamplers(shader);
                for (int i = 0; i < VanillaShaders.VANILLA_SAMPLER_COUNT; i++) {
                    if (textureIds[i] != 0) {
                        shader.setSampler(VanillaShaders.samplerName(i), textureIds[i]);
                    }
                }
                if (previousBindings.independentSamplers) {
                    bindSamplerOverrides(samplerIds);
                }
                VanillaShaders.applyRenderSystemUniforms(shader);
                applyLegacyOverrides(shader, pipeline.vertexFormatMode(), uniforms);
                shader.apply();
                this.drawVertices(vertexId, commands);
            } finally {
                try {
                    shader.clear();
                } finally {
                    try {
                        VanillaShaders.resetChunkOffset(shader);
                        VanillaShaders.applyRenderSystemSamplers(shader);
                    } finally {
                        finallyBindings(previousBindings);
                    }
                }
            }
            return;
        }
        GlProgram program = pipeline.isCustom() ? this.device.program(pipeline) : null;
        if (pipeline.isCustom() && program == null) {
            return; // failed to compile, already reported
        }
        if (this.savedState == null) {
            this.savedState = FixedState.capture();
        }
        applyState(pipeline);
        SamplerBindingState previousBindings = SamplerBindingState.capture(this.device.supportsIndependentSamplers());
        try {
            if (pipeline.isCustom()) {
                int fallbackTexture = pipeline.samplers().isEmpty() ? 0 : this.device.fallbackTextureId();
                program.draw(uniforms.custom(), textureIds, samplerIds, fallbackTexture, uniforms.storageBuffers(),
                        () -> this.drawVertices(vertexId, commands));
            } else {
                ShaderInstance shader = VanillaShaders.resolve(pipeline);
                try {
                    VanillaShaders.applyStandardUniforms(shader, pipeline.vertexFormatMode(), uniforms.projection(), uniforms.transforms());
                    VanillaShaders.applyRenderSystemSamplers(shader);
                    for (int i = 0; i < VanillaShaders.VANILLA_SAMPLER_COUNT; i++) {
                        if (textureIds[i] != 0) {
                            shader.setSampler(VanillaShaders.samplerName(i), textureIds[i]);
                        }
                    }
                    if (previousBindings.independentSamplers) {
                        bindSamplerOverrides(samplerIds);
                    }
                    shader.apply();
                    this.drawVertices(vertexId, commands);
                } finally {
                    try {
                        shader.clear();
                    } finally {
                        VanillaShaders.resetChunkOffset(shader);
                        VanillaShaders.applyRenderSystemSamplers(shader);
                    }
                }
            }
        } finally {
            finallyBindings(previousBindings);
        }
    }

    private void finallyBindings(SamplerBindingState previousBindings) {
        try {
            previousBindings.restore();
        } finally {
            this.finishDraw();
        }
    }

    private void finishDraw() {
        // Vanilla tracks the bound vertex array; make it rebind on its next draw.
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(0);
    }

    private static void applyLegacyOverrides(ShaderInstance shader, VertexFormat.Mode mode, DrawUniforms uniforms) {
        Matrix4fc projection = uniforms.projection();
        if (projection != null && shader.PROJECTION_MATRIX != null) {
            shader.PROJECTION_MATRIX.set(new org.joml.Matrix4f(projection));
        }
        DynamicTransforms transforms = uniforms.transforms();
        if (transforms == null) {
            return;
        }
        if (shader.MODEL_VIEW_MATRIX != null) shader.MODEL_VIEW_MATRIX.set(new org.joml.Matrix4f(transforms.modelView()));
        if (shader.TEXTURE_MATRIX != null) shader.TEXTURE_MATRIX.set(new org.joml.Matrix4f(transforms.textureMatrix()));
        if (shader.COLOR_MODULATOR != null) {
            shader.COLOR_MODULATOR.set(transforms.colorModulator().x(), transforms.colorModulator().y(),
                    transforms.colorModulator().z(), transforms.colorModulator().w());
        }
        if (shader.CHUNK_OFFSET != null) {
            shader.CHUNK_OFFSET.set(transforms.modelOffset().x(), transforms.modelOffset().y(), transforms.modelOffset().z());
        }
        if (shader.LINE_WIDTH != null && (mode == VertexFormat.Mode.LINES || mode == VertexFormat.Mode.LINE_STRIP)) {
            shader.LINE_WIDTH.set(transforms.lineWidth());
        }
    }

    private static void bindSamplerOverrides(int[] samplerIds) {
        for (int unit = 0; unit < samplerIds.length; unit++) {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
            GL33.glBindSampler(unit, samplerIds[unit]);
        }
    }

    private void applyBoundTextureOverrides(int[] textureIds, int[] samplerIds, boolean independentSamplers) {
        for (int unit = 0; unit < textureIds.length; unit++) {
            if (textureIds[unit] == 0 && samplerIds[unit] == 0) {
                continue;
            }
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
            if (textureIds[unit] != 0) {
                GlStateManager._bindTexture(textureIds[unit]);
            }
            if (independentSamplers) {
                GL33.glBindSampler(unit, samplerIds[unit]);
            }
        }
    }

    private static final class SamplerBindingState {
        private final int activeTexture;
        private final int[] textures;
        private final int[] samplers;
        private final boolean independentSamplers;

        private SamplerBindingState(int activeTexture, int[] textures, int[] samplers, boolean independentSamplers) {
            this.activeTexture = activeTexture;
            this.textures = textures;
            this.samplers = samplers;
            this.independentSamplers = independentSamplers;
        }

        static SamplerBindingState capture(boolean independentSamplers) {
            int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            int[] textures = new int[RenderPipeline.MAX_CUSTOM_SAMPLERS];
            int[] samplers = new int[RenderPipeline.MAX_CUSTOM_SAMPLERS];
            try {
                for (int unit = 0; unit < textures.length; unit++) {
                    GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                    textures[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                    if (independentSamplers) {
                        samplers[unit] = GL30.glGetIntegeri(GL33.GL_SAMPLER_BINDING, unit);
                    }
                }
            } finally {
                GlStateManager._activeTexture(activeTexture);
            }
            return new SamplerBindingState(activeTexture, textures, samplers, independentSamplers);
        }

        void restore() {
            try {
                for (int unit = 0; unit < this.textures.length; unit++) {
                    GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                    GlStateManager._bindTexture(this.textures[unit]);
                    if (this.independentSamplers) {
                        GL33.glBindSampler(unit, this.samplers[unit]);
                    }
                }
            } finally {
                GlStateManager._activeTexture(this.activeTexture);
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
            boolean[] mask = colorMask();
            return new FixedState(GL11.glIsEnabled(GL11.GL_BLEND),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST), GL11.glGetInteger(GL11.GL_DEPTH_FUNC),
                    GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK), mask[0], mask[1], mask[2], mask[3],
                    GL11.glIsEnabled(GL11.GL_CULL_FACE), GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),
                    GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA));
        }

        /** Through GlStateManager, so its cache matches the restored values. */
        void restore() {
            if (this.blend) GlStateManager._enableBlend(); else GlStateManager._disableBlend();
            GlStateManager._blendFuncSeparate(this.srcRgb, this.dstRgb, this.srcAlpha, this.dstAlpha);
            GL20.glBlendEquationSeparate(this.equationRgb, this.equationAlpha);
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
        this.restoreTargetState();
    }
}
