package net.vulkanmod.gpu;

import net.minecraft.client.Minecraft;
import net.vulkanmod.gpu.backend.DrawUniforms;
import net.vulkanmod.gpu.backend.GpuDeviceBackend;
import net.vulkanmod.gpu.backend.RenderPassBackend;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Supplier;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A sequence of draws into one framebuffer. Each draw uses the full state of the current {@link RenderPipeline};
 * the fixed-function state legacy rendering last set (blend, depth, colour mask, cull) is back in place once the
 * pass closes, since vanilla code assumes values such as its LEQUAL depth test persist.
 * <p>
 * Shader values: the projection ({@link #setProjection}) and the {@link DynamicTransforms} belong to the pass and
 * are not shared with legacy rendering. Unset, a draw takes them from RenderSystem as it is at that draw.
 */
public final class RenderPass implements AutoCloseable {
    private static final java.util.regex.Pattern STORAGE_BUFFER_NAME =
            java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private final RenderPassBackend backend;
    private final Runnable onClose;
    private final GpuDeviceBackend device;
    private final DebugGroups.Scope debugGroups = new DebugGroups.Scope();
    private RenderPipeline pipeline;
    private GpuBuffer vertexBuffer;
    private GpuBuffer indexBuffer;
    private VertexFormat.IndexType indexType;
    @Nullable private Matrix4fc projection;
    @Nullable private DynamicTransforms transforms;
    private final Map<String, GpuTextureView> textureBindings = new HashMap<>();
    private final Map<String, GpuSampler> samplerBindings = new HashMap<>();
    private final String[] samplerNames = new String[RenderPipeline.MAX_CUSTOM_SAMPLERS];
    private final Map<String, UniformValue> uniformOverrides = new HashMap<>();
    private final Map<String, GpuBufferSlice> storageBuffers = new HashMap<>();
    private final Set<GpuTexture> attachmentTextures;
    private boolean closed;

    RenderPass(RenderPassBackend backend, GpuDeviceBackend device, Runnable onClose,
               List<GpuTextureView> colorTextures, @Nullable GpuTextureView depthTexture) {
        this.backend = backend;
        this.device = device;
        this.onClose = onClose;
        Set<GpuTexture> attachments = Collections.newSetFromMap(new IdentityHashMap<>());
        for (GpuTextureView color : colorTextures) {
            attachments.add(color.texture());
        }
        if (depthTexture != null) {
            attachments.add(depthTexture.texture());
        }
        this.attachmentTextures = Collections.unmodifiableSet(attachments);
    }

    /**
     * Clips subsequent draws to a rectangle in target pixels, measured from the lower left.
     * A zero width or height clips all draws.
     */
    public void enableScissor(int x, int y, int width, int height) {
        this.checkOpen();
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("Scissor dimensions must be nonnegative");
        }
        this.backend.enableScissor(x, y, width, height);
    }

    /** Draws across the full target until another scissor is set. */
    public void disableScissor() {
        this.checkOpen();
        this.backend.disableScissor();
    }

    public void pushDebugGroup(Supplier<String> label) {
        this.checkOpen();
        this.debugGroups.push(this.device, DebugGroups.label(label));
    }

    public void popDebugGroup() {
        this.checkOpen();
        this.debugGroups.pop();
    }

    public void setPipeline(RenderPipeline pipeline) {
        this.checkOpen();
        Objects.requireNonNull(pipeline, "pipeline");
        for (String name : this.textureBindings.keySet()) {
            checkSamplerDeclaration(pipeline, name);
        }
        for (String name : this.samplerBindings.keySet()) {
            checkSamplerDeclaration(pipeline, name);
        }
        for (String name : this.storageBuffers.keySet()) {
            checkStorageBufferDeclaration(pipeline, name);
        }
        this.pipeline = pipeline;
        this.backend.setPipeline(pipeline);
        for (int slot = 0; slot < this.samplerNames.length; slot++) {
            this.samplerNames[slot] = VanillaShaders.samplerName(slot);
        }
        if (pipeline.isCustom()) {
            for (String sampler : pipeline.samplers()) {
                this.samplerNames[pipeline.samplerSlot(sampler)] = sampler;
            }
        }
        for (int slot = 0; slot < this.samplerNames.length; slot++) {
            String name = this.samplerNames[slot];
            this.backend.bindTexture(slot, this.textureBindings.get(name), this.samplerBindings.get(name));
        }
    }

    /**
     * Binds a numbered sampler or a name declared by a custom pipeline. A null view clears this pass's override.
     * Numbered samplers otherwise read from RenderSystem.
     */
    public void bindTexture(String samplerName, @Nullable GpuTextureView view) {
        this.bindTexture(samplerName, view, null);
    }

    /** Binds a texture with an optional sampler override. A null sampler uses the texture's default state. */
    public void bindTexture(String samplerName, @Nullable GpuTextureView view, @Nullable GpuSampler sampler) {
        this.checkOpen();
        RenderPipeline.validateSamplerName(samplerName);
        if (this.pipeline != null) {
            checkSamplerDeclaration(this.pipeline, samplerName);
        }
        if (view != null) {
            if (view.isClosed()) {
                throw new IllegalArgumentException("Texture is closed: " + view.texture().label());
            }
            if ((view.texture().usage() & GpuTexture.USAGE_TEXTURE_BINDING) == 0) {
                throw new IllegalArgumentException("Texture was not created with USAGE_TEXTURE_BINDING: " + view.texture().label());
            }
            checkSamplerView(view);
        }
        if (sampler != null) {
            sampler.checkOpen();
            if (!GpuDevice.get().supportsIndependentSamplers()) {
                throw new UnsupportedOperationException(GpuDevice.get().getBackendName()
                        + " does not support independent samplers");
            }
        }
        if (view == null) {
            this.textureBindings.remove(samplerName);
        } else {
            this.textureBindings.put(samplerName, view);
        }
        if (sampler == null) {
            this.samplerBindings.remove(samplerName);
        } else {
            this.samplerBindings.put(samplerName, sampler);
        }
        for (int slot = 0; slot < this.samplerNames.length; slot++) {
            if (samplerName.equals(this.samplerNames[slot])) {
                this.backend.bindTexture(slot, view, sampler);
                break;
            }
        }
    }

    /**
     * Binds a buffer to one of the pipeline's storage blocks ({@link RenderPipeline.Builder#withStorageBuffer}) for
     * later draws in this pass; {@code null} unbinds it. Writing the buffer later is safe: draws recorded before
     * keep the earlier contents.
     */
    public void bindStorageBuffer(String name, @Nullable GpuBuffer buffer) {
        this.bindStorageBuffer(name, buffer == null ? null : buffer.slice(0, buffer.size()));
    }

    /** Binds a range of a buffer to one of the pipeline's storage blocks. */
    public void bindStorageBuffer(String name, @Nullable GpuBufferSlice slice) {
        this.checkOpen();
        Objects.requireNonNull(name, "name");
        if (!STORAGE_BUFFER_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid storage buffer name: " + name);
        }
        if (this.pipeline != null) {
            checkStorageBufferDeclaration(this.pipeline, name);
        }
        if (slice == null) {
            this.storageBuffers.remove(name);
            return;
        }
        slice.validateOpen();
        checkDrawBuffer(slice.buffer(), GpuBuffer.USAGE_STORAGE, "STORAGE");
        long alignment = Math.max(1L, GpuDevice.get().storageBufferOffsetAlignment());
        if (slice.offset() % alignment != 0) {
            throw new IllegalArgumentException("Storage buffer offset " + slice.offset()
                    + " is not aligned to " + alignment + " bytes");
        }
        this.storageBuffers.put(name, slice);
    }

    /** Overrides a custom uniform for subsequent draws in this pass. Matrix components are column-major. */
    public void setUniform(String name, float... values) {
        this.checkOpen();
        this.uniformOverrides.put(Objects.requireNonNull(name, "name"), UniformValue.of(values));
    }

    public void setUniform(String name, int value) {
        this.checkOpen();
        this.uniformOverrides.put(Objects.requireNonNull(name, "name"), UniformValue.of(value));
    }

    public void setUniform(String name, Matrix4fc value) {
        this.checkOpen();
        this.uniformOverrides.put(Objects.requireNonNull(name, "name"), UniformValue.of(value));
    }

    /** Projection for later draws in this pass ({@code ProjMat}); {@code null} goes back to RenderSystem's. */
    public void setProjection(@Nullable Matrix4fc projection) {
        this.checkOpen();
        this.projection = projection == null ? null : new Matrix4f(projection);
    }

    /** Per-draw values for later draws in this pass; {@code null} goes back to RenderSystem's. */
    public void setTransforms(@Nullable DynamicTransforms transforms) {
        this.checkOpen();
        this.transforms = transforms;
    }

    public void setVertexBuffer(GpuBuffer buffer) {
        this.checkOpen();
        checkDrawBuffer(buffer, GpuBuffer.USAGE_VERTEX, "VERTEX");
        this.backend.setVertexBuffer(buffer);
        this.vertexBuffer = buffer;
    }

    /** Index buffer for {@link #drawIndexed}. */
    public void setIndexBuffer(GpuBuffer buffer, VertexFormat.IndexType indexType) {
        this.checkOpen();
        Objects.requireNonNull(indexType, "indexType");
        checkDrawBuffer(buffer, GpuBuffer.USAGE_INDEX, "INDEX");
        this.backend.setIndexBuffer(buffer, indexType);
        this.indexBuffer = buffer;
        this.indexType = indexType;
    }

    private static void checkDrawBuffer(GpuBuffer buffer, int usage, String label) {
        if (buffer.isClosed()) {
            throw new IllegalArgumentException(label + " buffer is closed");
        }
        if ((buffer.usage() & usage) == 0) {
            throw new IllegalArgumentException("Buffer was not created with USAGE_" + label);
        }
    }

    /**
     * Draws {@code indexCount} indices from {@code firstIndex}, each offset by {@code baseVertex}. Indices address
     * the primitives the mode is drawn as ({@code QUADS} draw as triangles, like vanilla's own index buffers).
     */
    public void drawIndexed(int baseVertex, int firstIndex, int indexCount) {
        this.drawIndexed(baseVertex, firstIndex, indexCount, 1);
    }

    /**
     * Draws the index range {@code instanceCount} times. Shaders tell instances apart with {@code gl_InstanceID},
     * counted from 0 in every draw, and usually read per-instance data from a storage buffer.
     */
    public void drawIndexed(int baseVertex, int firstIndex, int indexCount, int instanceCount) {
        this.checkDrawable();
        this.checkDrawBindings();
        checkInstanceCount(instanceCount);
        if (this.indexBuffer == null || this.indexBuffer.isClosed()) {
            throw new IllegalStateException("No usable index buffer set");
        }
        checkIndexRange(this.indexBuffer, this.indexType, baseVertex, firstIndex, indexCount);
        this.backend.drawIndexed(baseVertex, firstIndex, indexCount, instanceCount,
                this.drawUniforms(this.transforms, Map.of()));
    }

    private static void checkInstanceCount(int instanceCount) {
        if (instanceCount <= 0) {
            throw new IllegalArgumentException("Instance count must be positive, got " + instanceCount);
        }
    }

    /**
     * Draws each entry in order with the current pipeline and textures. Entry transforms and custom uniform
     * overrides apply only to their draw. The pass's buffer bindings are restored afterwards.
     */
    public void drawMultipleIndexed(List<IndexedDraw> draws) {
        this.checkPipeline();
        List<IndexedDraw> entries = List.copyOf(draws);
        if (entries.isEmpty()) {
            return;
        }
        this.checkDrawBindings();
        List<DrawUniforms> uniformValues = new ArrayList<>(entries.size());
        for (IndexedDraw draw : entries) {
            checkDrawBuffer(draw.vertexBuffer(), GpuBuffer.USAGE_VERTEX, "VERTEX");
            checkDrawBuffer(draw.indexBuffer(), GpuBuffer.USAGE_INDEX, "INDEX");
            checkIndexRange(draw.indexBuffer(), draw.indexType(), draw.baseVertex(), draw.firstIndex(), draw.indexCount());
            uniformValues.add(this.drawUniforms(draw.transforms() == null ? this.transforms : draw.transforms(),
                    this.pipeline.isCustom() ? draw.uniforms() : Map.of()));
        }
        try {
            for (int i = 0; i < entries.size(); i++) {
                IndexedDraw draw = entries.get(i);
                this.backend.setVertexBuffer(draw.vertexBuffer());
                this.backend.setIndexBuffer(draw.indexBuffer(), draw.indexType());
                this.backend.drawIndexed(draw.baseVertex(), draw.firstIndex(), draw.indexCount(), 1, uniformValues.get(i));
            }
        } finally {
            this.backend.setVertexBuffer(this.vertexBuffer);
            this.backend.setIndexBuffer(this.indexBuffer, this.indexType);
        }
    }

    private static void checkIndexRange(GpuBuffer buffer, VertexFormat.IndexType indexType, int baseVertex,
                                        int firstIndex, int indexCount) {
        long end = ((long) firstIndex + indexCount) * indexType.bytes;
        if (baseVertex < 0 || firstIndex < 0 || indexCount <= 0 || end > buffer.size()) {
            throw new IllegalArgumentException("Index range " + firstIndex + "+" + indexCount + " is outside the index buffer");
        }
    }

    private void checkPipeline() {
        this.checkOpen();
        if (this.pipeline == null) {
            throw new IllegalStateException("No pipeline set");
        }
    }

    private void checkDrawable() {
        this.checkPipeline();
        if (this.vertexBuffer == null || this.vertexBuffer.isClosed()) {
            throw new IllegalStateException("No usable vertex buffer set");
        }
    }

    private Matrix4fc projection() {
        return this.projection != null ? this.projection : new Matrix4f(RenderSystem.getProjectionMatrix());
    }

    /** Draws vertices in order; modes without a native primitive (quads...) use generated indices. */
    public void draw(int firstVertex, int vertexCount) {
        this.draw(firstVertex, vertexCount, 1);
    }

    /** Draws the vertex range {@code instanceCount} times; see {@link #drawIndexed(int, int, int, int)}. */
    public void draw(int firstVertex, int vertexCount, int instanceCount) {
        this.checkDrawable();
        this.checkDrawBindings();
        checkInstanceCount(instanceCount);
        long end = ((long) firstVertex + vertexCount) * this.pipeline.vertexFormat().getVertexSize();
        if (firstVertex < 0 || vertexCount <= 0 || end > this.vertexBuffer.size()) {
            throw new IllegalArgumentException("Draw range " + firstVertex + "+" + vertexCount + " is outside the vertex buffer");
        }
        this.backend.draw(firstVertex, vertexCount, instanceCount, this.drawUniforms(this.transforms, Map.of()));
    }

    /**
     * Draws data used up before returning (vanilla's immediate draws): {@code vertexCount} vertices of the
     * pipeline's format, and {@code indexCount} indices from {@code indices}, or generated ones for the pipeline's
     * mode when {@code indices} is null.
     */
    public void drawStreamed(ByteBuffer vertices, int vertexCount, @Nullable ByteBuffer indices,
                             VertexFormat.IndexType indexType, int indexCount) {
        this.checkPipeline();
        if (vertexCount <= 0 || (long) vertexCount * this.pipeline.vertexFormat().getVertexSize() > vertices.remaining()) {
            throw new IllegalArgumentException("Streamed draw of " + vertexCount + " vertices exceeds its data");
        }
        if (indices != null && (indexCount <= 0 || (long) indexCount * indexType.bytes > indices.remaining())) {
            throw new IllegalArgumentException("Streamed draw of " + indexCount + " indices exceeds its data");
        }
        this.checkDrawBindings();
        vertices = GpuDevice.directBuffer(vertices);
        if (indices != null) {
            indices = GpuDevice.directBuffer(indices);
        }
        this.backend.drawStreamed(vertices, vertexCount, indices, indexType, indexCount,
                this.drawUniforms(this.transforms, Map.of()));
    }

    private void checkDrawBindings() {
        for (String name : this.textureBindings.keySet()) {
            checkSamplerDeclaration(this.pipeline, name);
        }
        for (String name : this.samplerBindings.keySet()) {
            checkSamplerDeclaration(this.pipeline, name);
        }
        for (String name : this.storageBuffers.keySet()) {
            checkStorageBufferDeclaration(this.pipeline, name);
        }
        for (GpuTextureView view : this.textureBindings.values()) {
            checkSamplerView(view);
        }
    }

    private static void checkSamplerDeclaration(RenderPipeline pipeline, String name) {
        if (pipeline.isCustom() ? !pipeline.samplers().contains(name) : RenderPipeline.numberedSamplerSlot(name) < 0) {
            throw new IllegalArgumentException("Undeclared sampler '" + name + "' for pipeline " + pipeline.location());
        }
    }

    private static void checkStorageBufferDeclaration(RenderPipeline pipeline, String name) {
        if (!pipeline.storageBuffers().contains(name)) {
            throw new IllegalArgumentException("Undeclared storage buffer '" + name + "' for pipeline " + pipeline.location());
        }
    }

    private void checkSamplerView(GpuTextureView view) {
        if (view.isClosed()) {
            throw new IllegalArgumentException("Texture is closed: " + view.texture().label());
        }
        if (this.attachmentTextures.contains(view.texture())) {
            throw new IllegalArgumentException("Texture is an attachment of the current render pass and cannot be sampled: "
                    + view.texture().label());
        }
    }

    private DrawUniforms drawUniforms(DynamicTransforms transforms, Map<String, UniformValue> overrides) {
        if (this.pipeline.isLegacy()) {
            // Legacy uniforms stay as legacy code set them; only explicit pass values override (null otherwise).
            return new DrawUniforms(this.projection, transforms, Map.of(), List.of());
        }
        DynamicTransforms resolvedTransforms = transforms != null ? transforms : DynamicTransforms.fromRenderSystem();
        Matrix4fc projection = this.projection();
        for (String name : overrides.keySet()) {
            if (!this.pipeline.uniforms().containsKey(name)) {
                throw new IllegalArgumentException("Undeclared draw uniform '" + name + "' for " + this.pipeline.location());
            }
        }
        List<GpuBufferSlice> storage = this.resolveStorageBuffers();
        if (this.pipeline.uniforms().isEmpty()) {
            return new DrawUniforms(projection, resolvedTransforms, Map.of(), storage);
        }
        Map<String, UniformValue> resolved = new HashMap<>();
        this.pipeline.uniforms().forEach((name, type) -> {
            UniformValue value = overrides.getOrDefault(name, this.uniformOverrides.get(name));
            if (value == null) {
                value = standardUniform(name, projection, resolvedTransforms);
            }
            String label = "Uniform '" + name + "' for pipeline " + this.pipeline.location();
            if (value == null) {
                throw new IllegalStateException(label + " has no value; call setUniform before drawing");
            }
            if (value.type() != type) {
                throw new IllegalStateException(label + " expects " + type + ", got " + value.type());
            }
            resolved.put(name, value);
        });
        return new DrawUniforms(projection, resolvedTransforms, Map.copyOf(resolved), storage);
    }

    private List<GpuBufferSlice> resolveStorageBuffers() {
        List<String> names = this.pipeline.storageBuffers();
        if (names.isEmpty()) {
            return List.of();
        }
        List<GpuBufferSlice> buffers = new ArrayList<>(names.size());
        for (String name : names) {
            GpuBufferSlice slice = this.storageBuffers.get(name);
            if (slice == null || slice.buffer().isClosed()) {
                throw new IllegalStateException("Storage buffer '" + name + "' for pipeline " + this.pipeline.location()
                        + " is not bound; call bindStorageBuffer before drawing");
            }
            buffers.add(slice);
        }
        return List.copyOf(buffers);
    }

    private static UniformValue standardUniform(String name, Matrix4fc projection, DynamicTransforms transforms) {
        return switch (name) {
            case "ProjMat" -> UniformValue.of(projection);
            case "ModelViewMat" -> UniformValue.of(transforms.modelView());
            case "TextureMat" -> UniformValue.of(transforms.textureMatrix());
            case "ColorModulator" -> {
                var color = transforms.colorModulator();
                yield UniformValue.of(color.x(), color.y(), color.z(), color.w());
            }
            case "ChunkOffset", "ModelOffset" -> {
                var offset = transforms.modelOffset();
                yield UniformValue.of(offset.x(), offset.y(), offset.z());
            }
            case "LineWidth" -> UniformValue.of(transforms.lineWidth());
            case "GameTime" -> UniformValue.of(RenderSystem.getShaderGameTime());
            case "FogStart" -> UniformValue.of(RenderSystem.getShaderFogStart());
            case "FogEnd" -> UniformValue.of(RenderSystem.getShaderFogEnd());
            case "GlintAlpha" -> UniformValue.of(RenderSystem.getShaderGlintAlpha());
            case "FogColor" -> UniformValue.of(RenderSystem.getShaderFogColor());
            case "FogShape" -> UniformValue.of(RenderSystem.getShaderFogShape().getIndex());
            case "ScreenSize" -> {
                var window = Minecraft.getInstance().getWindow();
                yield UniformValue.of((float) window.getWidth(), (float) window.getHeight());
            }
            default -> null;
        };
    }

    private void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException("Render pass is closed");
        }
    }

    @Override
    public void close() {
        if (!this.closed) {
            this.closed = true;
            boolean balanced = this.debugGroups.isEmpty();
            try {
                try {
                    this.debugGroups.close();
                } finally {
                    this.backend.close();
                }
            } finally {
                this.onClose.run();
            }
            if (!balanced) {
                throw new IllegalStateException("Render pass closed with unpopped debug groups");
            }
        }
    }
}
