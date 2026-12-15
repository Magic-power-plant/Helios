package net.vulkanmod.gpu.vulkan;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.gpu.BlendFunction;
import net.vulkanmod.gpu.DepthTestFunction;
import net.vulkanmod.gpu.DynamicTransforms;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuSampler;
import net.vulkanmod.gpu.SamplerDescription;
import net.vulkanmod.gpu.AddressMode;
import net.vulkanmod.gpu.FilterMode;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.VanillaShaders;
import net.vulkanmod.gpu.backend.DrawUniforms;
import net.vulkanmod.gpu.backend.RenderPassBackend;
import net.vulkanmod.vulkan.DrawState;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.interfaces.ShaderMixed;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.vulkan.DrawRecorder;
import net.vulkanmod.vulkan.DrawRecorder.Textures;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import net.vulkanmod.render.vertex.ShaderEntityVertices;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.vulkanmod.vulkan.memory.buffer.index.AutoIndexBuffer;
import java.util.function.Consumer;
import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;

import static org.lwjgl.vulkan.VK10.*;

final class VkRenderPassBackend implements RenderPassBackend {
    private final VkDeviceBackend device;
    @Nullable private final VkTarget target;
    @Nullable private final VkGlFramebuffer previousFramebuffer;
    /** False when no frame is being recorded (e.g. minimised): draws are dropped, as VulkanMod does. */
    private final boolean active;
    private final GpuTextureView[] textures = new GpuTextureView[12];
    private final GpuSampler[] samplers = new GpuSampler[12];
    @Nullable private Renderer.Scissor previousScissor;
    private RenderPipeline pipeline;
    private VkGpuBuffer vertexBuffer;
    private VkGpuBuffer indexBuffer;
    private VertexFormat.IndexType indexType;

    /** A pass into the framebuffer VulkanMod currently renders to. */
    VkRenderPassBackend(VkDeviceBackend device) {
        this.device = device;
        this.target = null;
        this.previousFramebuffer = null;
        this.active = Renderer.isRecording();
    }

    /** A pass into our own textures; the previous target is resumed when it closes. */
    VkRenderPassBackend(VkDeviceBackend device, VkTarget target, OptionalInt clearColor, OptionalDouble clearDepth) {
        this.device = device;
        this.target = target;
        this.previousFramebuffer = VkGlFramebuffer.getBoundFramebuffer();

        this.previousScissor = Renderer.getScissor();
        Renderer renderer = Renderer.getInstance();
        this.active = renderer.beginRenderPass(target.pass(), target.framebuffer);
        if (!this.active) {
            return;
        }
        int width = target.framebuffer.getWidth();
        int height = target.framebuffer.getHeight();
        // Same orientation as VulkanMod's GL framebuffers, so sampled results match the OpenGL backend.
        Renderer.setInvertedViewport(0, 0, width, height);
        Renderer.setScissor(0, 0, width, height);

        if (clearColor.isPresent()) {
            float[] previous = new float[4];
            VRenderSystem.clearColor.get(0, previous);
            int argb = clearColor.getAsInt();
            VRenderSystem.setClearColor((argb >> 16 & 0xFF) / 255.0F, (argb >> 8 & 0xFF) / 255.0F, (argb & 0xFF) / 255.0F, (argb >>> 24) / 255.0F);
            Renderer.clearAttachments(GL11.GL_COLOR_BUFFER_BIT, width, height);
            VRenderSystem.setClearColor(previous[0], previous[1], previous[2], previous[3]);
        }
        if (clearDepth.isPresent()) {
            double previous = VRenderSystem.getCompatState().clearDepth();
            VRenderSystem.clearDepth(clearDepth.getAsDouble());
            Renderer.clearAttachments(GL11.GL_DEPTH_BUFFER_BIT, width, height);
            VRenderSystem.clearDepth(previous);
        }
    }

    private void saveScissor() {
        if (this.target == null && this.previousScissor == null) {
            this.previousScissor = Renderer.getScissor();
        }
    }

    @Override
    public void enableScissor(int x, int y, int width, int height) {
        Framebuffer framebuffer = Renderer.getInstance().getBoundFramebuffer();
        if (!this.active || framebuffer == null) {
            return;
        }
        this.saveScissor();
        int left = (int) Math.max(0L, Math.min((long) x, framebuffer.getWidth()));
        int bottom = (int) Math.max(0L, Math.min((long) y, framebuffer.getHeight()));
        int right = (int) Math.max(0L, Math.min((long) x + width, framebuffer.getWidth()));
        int top = (int) Math.max(0L, Math.min((long) y + height, framebuffer.getHeight()));
        int rendererY = Renderer.hasInvertedViewport() ? framebuffer.getHeight() - top : bottom;
        Renderer.setScissor(left, rendererY, right - left, top - bottom);
    }

    @Override
    public void disableScissor() {
        if (this.active) {
            this.saveScissor();
            Renderer.resetScissor();
        }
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
        this.vertexBuffer = (VkGpuBuffer) buffer;
    }

    @Override
    public void setIndexBuffer(GpuBuffer buffer, VertexFormat.IndexType indexType) {
        this.indexBuffer = (VkGpuBuffer) buffer;
        this.indexType = indexType;
    }

    @Override
    public void draw(int firstVertex, int vertexCount, int instanceCount, DrawUniforms uniforms) {
        if (this.pipeline.isLegacy()) {
            this.drawLegacyBuffer(false, firstVertex, 0, vertexCount, instanceCount, uniforms);
            return;
        }
        this.record(uniforms, graphicsPipeline -> {
            VertexFormat format = this.pipeline.vertexFormat();
            VertexFormat.Mode mode = this.pipeline.vertexFormatMode();
            if (ShaderEntityVertices.extended(graphicsPipeline.getVertexFormat())) {
                if (instanceCount != 1) {
                    throw new UnsupportedOperationException("Instanced draws with pipeline " + graphicsPipeline.name
                            + " (generated entity tangents) are not supported");
                }
                // Pipelines with generated tangents need VulkanMod's vertex expansion, done on its streamed path.
                int stride = format.getVertexSize();
                Renderer.getDrawer().draw(this.vertexBuffer.slice(firstVertex * stride, vertexCount * stride), mode, format, vertexCount);
                return;
            }
            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
            bindVertexBuffer(commandBuffer, this.vertexBuffer.deviceBuffer());
            AutoIndexBuffer autoIndices = Renderer.getDrawer().getAutoIndexBuffer(mode, vertexCount);
            if (autoIndices != null) {
                autoIndices.checkCapacity(vertexCount);
                IndexBuffer indices = autoIndices.getIndexBuffer();
                vkCmdBindIndexBuffer(commandBuffer, indices.getId(), indices.getOffset(), indices.indexType.value);
                if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, autoIndices.getIndexCount(vertexCount), instanceCount, 0, firstVertex, 0);
            } else {
                if (Renderer.isDrawReady()) vkCmdDraw(commandBuffer, vertexCount, instanceCount, firstVertex, 0);
            }
        });
    }

    @Override
    public void drawIndexed(int baseVertex, int firstIndex, int indexCount, int instanceCount, DrawUniforms uniforms) {
        if (this.pipeline.isLegacy()) {
            this.drawLegacyBuffer(true, baseVertex, firstIndex, indexCount, instanceCount, uniforms);
            return;
        }
        this.record(uniforms, graphicsPipeline -> {
            if (ShaderEntityVertices.extended(graphicsPipeline.getVertexFormat())) {
                throw new UnsupportedOperationException("Indexed draws with pipeline " + graphicsPipeline.name
                        + " (generated entity tangents) are not supported yet");
            }
            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
            bindVertexBuffer(commandBuffer, this.vertexBuffer.deviceBuffer());
            vkCmdBindIndexBuffer(commandBuffer, this.indexBuffer.deviceBuffer().getId(), 0,
                    this.indexType == VertexFormat.IndexType.SHORT ? VK_INDEX_TYPE_UINT16 : VK_INDEX_TYPE_UINT32);
            if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, indexCount, instanceCount, firstIndex, baseVertex, 0);
        });
    }

    @Override
    public void drawStreamed(ByteBuffer vertices, int vertexCount, @Nullable ByteBuffer indices,
                             VertexFormat.IndexType indexType, int indexCount, DrawUniforms uniforms) {
        Consumer<GraphicsPipeline> commands = graphicsPipeline -> Renderer.getDrawer().draw(vertices, indices,
                this.pipeline.vertexFormatMode(), this.pipeline.vertexFormat(), vertexCount, indexCount, indexType);
        if (this.pipeline.isLegacy()) {
            this.recordLegacy(uniforms, true, commands);
        } else {
            this.record(uniforms, commands);
        }
    }

    /** A vertex-buffer draw with a legacy pipeline: VulkanMod's VBO routing, including tangent expansion. */
    private void drawLegacyBuffer(boolean indexed, int base, int first, int count, int instanceCount, DrawUniforms uniforms) {
        if (instanceCount != 1) {
            throw new UnsupportedOperationException("Legacy pipelines do not draw instanced");
        }
        this.recordLegacy(uniforms, false, graphicsPipeline -> {
            VertexFormat format = this.pipeline.vertexFormat();
            VertexFormat.Mode mode = this.pipeline.vertexFormatMode();
            Buffer vertices = ShaderEntityVertices.extended(graphicsPipeline.getVertexFormat())
                    ? this.vertexBuffer.expanded(mode, format) : this.vertexBuffer.deviceBuffer();
            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
            bindVertexBuffer(commandBuffer, vertices);
            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
            if (indexed) {
                vkCmdBindIndexBuffer(commandBuffer, this.indexBuffer.deviceBuffer().getId(), 0,
                        this.indexType == VertexFormat.IndexType.SHORT ? VK_INDEX_TYPE_UINT16 : VK_INDEX_TYPE_UINT32);
                if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, count, 1, first, base, 0);
                return;
            }
            AutoIndexBuffer autoIndices = Renderer.getDrawer().getAutoIndexBuffer(mode, count);
            if (autoIndices != null) {
                autoIndices.checkCapacity(count);
                IndexBuffer generated = autoIndices.getIndexBuffer();
                vkCmdBindIndexBuffer(commandBuffer, generated.getId(), generated.getOffset(), generated.indexType.value);
                if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, autoIndices.getIndexCount(count), 1, 0, base, 0);
            } else {
                if (Renderer.isDrawReady()) vkCmdDraw(commandBuffer, count, 1, base, 0);
            }
        });
    }

    /**
     * Records one draw for a {@link RenderPipeline.Legacy} pipeline exactly as VulkanMod's immediate and VBO paths
     * do: the legacy fixed-function state, uniforms and texture bindings are used as they are, nothing is captured
     * or restored except the matrices an explicit pass projection or transforms replace.
     *
     * @param streamed immediate data: falls back to the generic pipeline for the vertex format, as vanilla's
     *                 immediate draws did, instead of VBO-style format routing
     */
    private void recordLegacy(DrawUniforms uniforms, boolean streamed, Consumer<GraphicsPipeline> drawCommands) {
        if (!this.active) {
            return;
        }
        RenderPipeline pipeline = this.pipeline;
        Renderer renderer = Renderer.getInstance();
        if (pipeline.legacy() == RenderPipeline.Legacy.BOUND) {
            GraphicsPipeline bound = renderer.getBoundPipeline() instanceof GraphicsPipeline graphics ? graphics : null;
            ShaderInstance current = RenderSystem.getShader();
            GraphicsPipeline requested = bound;
            if (!streamed && requested == null && current != null) {
                requested = ShaderMixed.of(current).getPipeline();
            }
            GraphicsPipeline graphicsPipeline = streamed ? requested : routeVertexFormat(requested);
            if (graphicsPipeline == null) return;
            DrawRecorder.prepare(graphicsPipeline, pipeline.vertexFormatMode(),
                    graphicsPipeline == requested ? Textures.PREPARED : Textures.SHADER_SLOTS);
            drawCommands.accept(graphicsPipeline);
            return;
        }

        ShaderInstance shader = pipeline.shaderInstance();
        VanillaShaders.applyRenderSystemSamplers(shader);
        VanillaShaders.applyRenderSystemUniforms(shader);
        shader.apply();
        boolean explicit = uniforms.projection() != null || uniforms.transforms() != null;
        try {
            GraphicsPipeline requested = ShaderMixed.of(shader).getPipeline();
            if (requested == null && net.vulkanmod.gl.VkGlProgram.getBoundProgram() != null
                    && net.vulkanmod.gl.VkGlProgram.getBoundProgram().getPipeline() instanceof GraphicsPipeline program) {
                requested = program;
            }
            if (requested == null && streamed) {
                requested = PipelineManager.getImmediatePipeline(pipeline.vertexFormat());
            }
            GraphicsPipeline graphicsPipeline = streamed ? requested : routeVertexFormat(requested);
            if (graphicsPipeline == null) {
                return;
            }
            Matrix4f modelView = uniforms.transforms() != null ? new Matrix4f(uniforms.transforms().modelView())
                    : RenderSystem.getModelViewMatrix();
            Matrix4f projection = uniforms.projection() != null ? new Matrix4f(uniforms.projection())
                    : RenderSystem.getProjectionMatrix();
            if (explicit) {
                // After apply(), which refills these from RenderSystem.
                if (shader.MODEL_VIEW_MATRIX != null) shader.MODEL_VIEW_MATRIX.set(modelView);
                if (shader.PROJECTION_MATRIX != null) shader.PROJECTION_MATRIX.set(projection);
            }
            VRenderSystem.applyMVP(modelView, projection);
            if (streamed) {
                net.vulkanmod.dev.GuiFinalAudit.draw(shader.getName(), graphicsPipeline);
            }
            DrawRecorder.prepare(graphicsPipeline, pipeline.vertexFormatMode(),
                    graphicsPipeline == ShaderMixed.of(shader).getPipeline() ? Textures.PREPARED : Textures.SHADER_SLOTS);
            drawCommands.accept(graphicsPipeline);
        } finally {
            if (explicit) {
                VRenderSystem.applyMVP(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix());
            }
            shader.clear();
        }
    }

    /**
     * VulkanMod's VBO routing for a pipeline whose vertex format differs from the buffer's: entity data feeds
     * tangent pipelines through expanded vertices; otherwise the generic pipeline for the buffer's format is used,
     * or the draw is skipped.
     */
    @Nullable
    private GraphicsPipeline routeVertexFormat(@Nullable GraphicsPipeline requested) {
        VertexFormat source = this.pipeline.vertexFormat();
        boolean entitySource = source == com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY
                || source == com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK;
        net.vulkanmod.render.VboRouteDiagnostics.Route route;
        GraphicsPipeline selected;
        if (requested == null) {
            selected = null;
            route = net.vulkanmod.render.VboRouteDiagnostics.Route.SKIPPED;
        } else if (requested.getVertexFormat() == source) {
            selected = requested;
            route = net.vulkanmod.render.VboRouteDiagnostics.Route.EXACT_NATIVE;
        } else if (ShaderEntityVertices.extended(requested.getVertexFormat()) && entitySource) {
            selected = requested;
            route = net.vulkanmod.render.VboRouteDiagnostics.Route.EXPANDED_NATIVE;
        } else {
            GraphicsPipeline fallback = PipelineManager.getImmediatePipeline(source);
            boolean usable = fallback != null && (fallback.getVertexFormat() == source
                    || (ShaderEntityVertices.extended(fallback.getVertexFormat()) && entitySource));
            selected = usable ? fallback : null;
            route = usable ? net.vulkanmod.render.VboRouteDiagnostics.Route.STOCK_FALLBACK
                    : net.vulkanmod.render.VboRouteDiagnostics.Route.SKIPPED;
        }
        net.vulkanmod.render.VboRouteDiagnostics.record("STOCK", "<none>", source.toString(),
                requested == null ? "<none>" : requested.name,
                requested == null || requested.getVertexFormat() == null ? "<none>" : requested.getVertexFormat().toString(),
                route, -1, -1);
        return selected;
    }

    private static void bindVertexBuffer(VkCommandBuffer commandBuffer, Buffer buffer) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            vkCmdBindVertexBuffers(commandBuffer, 0, stack.longs(buffer.getId()), stack.longs(0L));
        }
    }

    /** Binds pipeline, textures and uniforms for one draw, then restores the shared bindings. */
    private void record(DrawUniforms uniforms, Consumer<GraphicsPipeline> drawCommands) {
        if (!this.active) {
            return;
        }
        RenderPipeline pipeline = this.pipeline;
        VertexFormat.Mode mode = pipeline.vertexFormatMode();
        VkCustomPipeline custom = pipeline.isCustom() ? this.device.customPipeline(pipeline) : null;
        if (pipeline.isCustom() && custom == null) {
            return; // failed to compile, already reported
        }
        ShaderInstance shader = custom == null ? VanillaShaders.resolve(pipeline) : null;
        // VRenderSystem is written directly, behind GlStateManager's cache: vanilla would never undo our values.
        DrawState previousState = DrawState.capture();
        Renderer renderer = Renderer.getInstance();
        var previousPipeline = renderer.getBoundPipeline();
        int[] previousShaderTextures = shader == null ? null : new int[this.textures.length];
        if (previousShaderTextures != null) {
            for (int i = 0; i < previousShaderTextures.length; i++) {
                previousShaderTextures[i] = RenderSystem.getShaderTexture(i);
            }
        }
        VkDrawUniforms savedUniforms = null;
        Map<Integer, VTextureSelector.TextureBinding> previousBindings = new HashMap<>();
        try {
            GraphicsPipeline shaderPipeline = shader == null ? null : ShaderMixed.of(shader).getPipeline();
            GraphicsPipeline graphicsPipeline = custom != null ? custom.graphicsPipeline : shaderPipeline;
            if (graphicsPipeline == null) {
                graphicsPipeline = PipelineManager.getImmediatePipeline(pipeline.vertexFormat());
            }
            if (graphicsPipeline == null) {
                throw new IllegalStateException("No Vulkan pipeline for shader '" + pipeline.shader() + "'");
            }
            // apply() now prepares selectors too; capture the entry bindings
            // before it runs, not after we have overwritten the caller's images.
            for (ImageDescriptor sampler : graphicsPipeline.getImageDescriptors()) {
                previousBindings.computeIfAbsent(sampler.imageIdx, VTextureSelector::captureBinding);
            }
            applyState(pipeline);
            if (custom != null) {
                custom.writeUniforms(uniforms.custom());
                custom.bindStorageBuffers(uniforms.storageBuffers());
            } else {
                shader.apply();
                VanillaShaders.applyStandardUniforms(shader, mode, uniforms.projection(), uniforms.transforms());
                savedUniforms = VkDrawUniforms.apply(uniforms.projection(), uniforms.transforms());
            }

            if (custom == null) {
                if (graphicsPipeline != shaderPipeline) {
                    VTextureSelector.bindShaderTextures(graphicsPipeline);
                }
            } else {
                for (ImageDescriptor sampler : graphicsPipeline.getImageDescriptors()) {
                    if (RenderPipeline.numberedSamplerSlot(sampler.name) >= 0) {
                        VTextureSelector.bindRenderSystemTexture(sampler.imageIdx);
                    } else {
                        VTextureSelector.bindTexture(sampler.imageIdx, VTextureSelector.getWhiteTexture());
                    }
                }
            }
            for (int slot = 0; slot < this.textures.length; slot++) {
                GpuTextureView view = this.textures[slot];
                if (view != null) {
                    previousBindings.computeIfAbsent(slot, VTextureSelector::captureBinding);
                    VkTexture texture = (VkTexture) view.texture();
                    GpuSampler sampler = this.samplers[slot];
                    VTextureSelector.SampledView sampled = texture.samplingView(view,
                            sampler != null && sampler.description().mipmapped());
                    if (sampler != null) {
                        long handle = samplerHandle(sampler.description(), view.mipLevelCount());
                        long imageView = sampled != null ? sampled.handle() : texture.image.getImageView();
                        int baseMip = sampled != null ? sampled.baseMipLevel() : view.baseMipLevel();
                        int mipCount = sampled != null ? sampled.mipLevelCount() : view.mipLevelCount();
                        VTextureSelector.bindSampledView(slot, texture.image,
                                new VTextureSelector.SampledView(imageView, handle, baseMip, mipCount,
                                        sampled == null || sampled.identitySwizzle()));
                    } else if (sampled != null) {
                        VTextureSelector.bindSampledView(slot, texture.image, sampled);
                    } else {
                        VTextureSelector.bindTexture(slot, texture.image);
                    }
                }
            }
            DrawRecorder.prepare(graphicsPipeline, mode, Textures.PREPARED);
            drawCommands.accept(graphicsPipeline);
        } finally {
            try {
                try {
                    if (savedUniforms != null) {
                        savedUniforms.restore();
                    }
                } finally {
                    if (shader != null) {
                        try {
                            for (int i = 0; i < previousShaderTextures.length; i++) {
                                if (RenderSystem.getShaderTexture(i) != previousShaderTextures[i]) {
                                    RenderSystem.setShaderTexture(i, previousShaderTextures[i]);
                                }
                            }
                            VanillaShaders.applyStandardUniforms(shader, mode, new Matrix4f(RenderSystem.getProjectionMatrix()),
                                    DynamicTransforms.fromRenderSystem());
                            VanillaShaders.resetChunkOffset(shader);
                        } finally {
                            shader.clear();
                        }
                    }
                }
            } finally {
                try {
                    previousBindings.forEach((slot, binding) -> binding.restore(slot));
                } finally {
                    try {
                        previousState.restore();
                    } finally {
                        // Non-legacy passes own their bindings. BOUND legacy draws must not inherit
                        // the temporary custom pipeline (nor its incompatible descriptor layout).
                        renderer.restoreGraphicsPipeline(previousPipeline);
                    }
                }
            }
        }
    }

    private static long samplerHandle(SamplerDescription description, int mipLevels) {
        int addressU = description.addressU() == AddressMode.REPEAT ? VK_SAMPLER_ADDRESS_MODE_REPEAT : VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        int addressV = description.addressV() == AddressMode.REPEAT ? VK_SAMPLER_ADDRESS_MODE_REPEAT : VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        int min = description.minFilter() == FilterMode.LINEAR ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        int mag = description.magFilter() == FilterMode.LINEAR ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        int mip = description.minFilter() == FilterMode.LINEAR ? VK_SAMPLER_MIPMAP_MODE_LINEAR : VK_SAMPLER_MIPMAP_MODE_NEAREST;
        int maxLod = description.mipmapped() ? Math.max(0, mipLevels - 1) : 0;
        return net.vulkanmod.vulkan.texture.SamplerManager.getGpuSampler(addressU, addressV, min, mag, mip, maxLod);
    }

    private static void applyState(RenderPipeline pipeline) {
        if (pipeline.blendFunction().isPresent()) {
            BlendFunction blend = pipeline.blendFunction().get();
            VRenderSystem.enableBlend();
            if (blend.operation() != BlendFunction.Operation.INHERIT) {
                VRenderSystem.blendOp(blend.operation().glValue());
            }
            VRenderSystem.blendFuncSeparate(blend.sourceColor().value, blend.destColor().value,
                    blend.sourceAlpha().value, blend.destAlpha().value);
        } else {
            VRenderSystem.disableBlend();
        }

        if (pipeline.depthTestFunction() == DepthTestFunction.NO_DEPTH_TEST) {
            VRenderSystem.disableDepthTest();
        } else {
            VRenderSystem.enableDepthTest();
            VRenderSystem.depthFunc(pipeline.depthTestFunction().glFunction());
        }
        VRenderSystem.depthMask(pipeline.writeDepth());
        VRenderSystem.colorMask(pipeline.writeColor(), pipeline.writeColor(), pipeline.writeColor(), pipeline.writeAlpha());

        if (pipeline.cull()) {
            VRenderSystem.enableCull();
        } else {
            VRenderSystem.disableCull();
        }
    }

    @Override
    public void close() {
        if (!this.active) {
            return;
        }
        if (this.target == null) {
            Renderer.restoreScissor(this.previousScissor);
            return;
        }
        this.target.color.markWritten(this.target.mipLevel);
        if (this.target.depth != null) {
            this.target.depth.markWritten(this.target.mipLevel);
        }
        Renderer.getInstance().endRenderPass();
        resume(this.previousFramebuffer);
        Renderer.restoreScissor(this.previousScissor);
    }

    /** Goes back to the GL framebuffer VulkanMod was rendering to, or to its main target. */
    static void resume(@Nullable VkGlFramebuffer previous) {
        if (previous != null) {
            boolean cull = VRenderSystem.getCompatState().cullEnabled();
            try {
                VkGlFramebuffer.beginRendering(previous);
            } finally {
                if (cull) {
                    VRenderSystem.enableCull();
                }
            }
        } else if (Renderer.isRecording()) {
            Renderer.getInstance().getMainPass().rebindMainTarget();
        }
    }
}
