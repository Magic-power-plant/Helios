package net.vulkanmod.gpu;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.vulkanmod.gpu.backend.CommandEncoderBackend;
import net.vulkanmod.gpu.backend.DrawUniforms;
import net.vulkanmod.gpu.backend.GpuDeviceBackend;
import net.vulkanmod.gpu.backend.RenderPassBackend;
import net.vulkanmod.gpu.backend.ShaderPipelineCache;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class GpuContractTest {
    @Test
    void legacyPipelinePreparationDoesNotConsultCustomProgramCache() throws Exception {
        FakeDeviceBackend backend = new FakeDeviceBackend();
        GpuDevice device = device(backend);

        assertTrue(device.preparePipeline(legacyPipeline()));
        assertEquals(0, backend.prepareCalls);
    }

    @Test
    void createBufferCopiesHeapInputWithoutAdvancingCaller() throws Exception {
        FakeDeviceBackend backend = new FakeDeviceBackend();
        GpuDevice device = device(backend);
        ByteBuffer input = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN);
        input.put((byte) 99).putInt(7).putInt(9).flip();
        input.position(1);

        device.createBuffer(null, GpuBuffer.USAGE_COPY_DST, input);

        assertTrue(backend.bufferData.isDirect());
        assertEquals(8, backend.bufferData.remaining());
        assertEquals(7, backend.bufferData.getInt(0));
        assertEquals(9, backend.bufferData.getInt(4));
        assertEquals(1, input.position());
    }

    @Test
    void encoderCopiesHeapTextureAndBufferInputs() throws Exception {
        FakeDeviceBackend backend = new FakeDeviceBackend();
        CommandEncoder encoder = new CommandEncoder(backend, backend.encoder());
        TestTexture texture = new TestTexture(GpuTexture.USAGE_COPY_DST);
        ByteBuffer pixels = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN);
        pixels.put((byte) 99).putInt(11).putInt(12).flip();
        pixels.position(1);

        encoder.writeToTexture(texture, pixels, 0, 0, 2, 1);

        assertTrue(backend.textureData.isDirect());
        ByteBuffer textureBytes = backend.textureData.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(11, textureBytes.getInt(0));
        assertEquals(12, textureBytes.getInt(4));
        assertEquals(1, pixels.position());

        ByteBuffer data = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        data.putInt(33).flip();
        encoder.writeToBuffer(new TestBuffer(GpuBuffer.USAGE_COPY_DST, 4), 0, data);

        assertTrue(backend.writtenBufferData.isDirect());
        assertEquals(33, backend.writtenBufferData.getInt(0));
        assertEquals(0, data.position());
    }

    @Test
    void readTextureCopiesHeapDestinationAndRejectsReadOnlyBuffers() throws Exception {
        FakeDeviceBackend backend = new FakeDeviceBackend();
        CommandEncoder encoder = new CommandEncoder(backend, backend.encoder());
        TestTexture source = new TestTexture(GpuTexture.USAGE_COPY_SRC);
        ByteBuffer destination = ByteBuffer.allocate(10);
        destination.position(2);

        encoder.readTexture(source, 0, 0, 0, 2, 1, destination);

        assertTrue(backend.readDestination.isDirect());
        assertEquals(10, destination.position());
        for (int index = 0; index < 8; index++) {
            assertEquals((byte) index, destination.get(2 + index));
        }

        int reads = backend.readCalls;
        assertThrows(IllegalArgumentException.class,
                () -> encoder.readTexture(source, 0, 0, 0, 2, 1, ByteBuffer.allocateDirect(8).asReadOnlyBuffer()));
        assertThrows(IllegalArgumentException.class,
                () -> encoder.readTexture(source, 0, 0, 0, 2, 1, ByteBuffer.allocate(8).asReadOnlyBuffer()));
        assertEquals(reads, backend.readCalls);
    }

    @Test
    void streamedDrawCopiesHeapBuffersAndKeepsDirectInputsUnchanged() throws Exception {
        FakeRenderPassBackend backend = new FakeRenderPassBackend();
        RenderPass pass = pass(backend, List.of(), null);
        pass.setPipeline(legacyPipeline());
        int vertexSize = DefaultVertexFormat.POSITION_TEX.getVertexSize();
        ByteBuffer vertices = ByteBuffer.allocate(vertexSize);
        ByteBuffer indices = ByteBuffer.allocate(6);

        pass.drawStreamed(vertices, 1, indices, VertexFormat.IndexType.SHORT, 3);

        assertTrue(backend.streamedVertices.isDirect());
        assertTrue(backend.streamedIndices.isDirect());
        assertEquals(0, vertices.position());
        assertEquals(0, indices.position());

        ByteBuffer direct = ByteBuffer.allocateDirect(vertexSize);
        pass.drawStreamed(direct, 1, null, VertexFormat.IndexType.SHORT, 0);
        assertSame(direct, backend.streamedVertices);
    }

    @Test
    void samplerAndStorageBufferNamesMustBeDeclared() throws Exception {
        FakeRenderPassBackend backend = new FakeRenderPassBackend();
        RenderPass pass = pass(backend, List.of(), null);
        TestTexture texture = new TestTexture(GpuTexture.USAGE_TEXTURE_BINDING);
        GpuTextureView view = new GpuTextureView(texture, 0, 1);
        pass.setPipeline(customPipeline(Set.of("DeclaredSampler"), List.of("DeclaredStorage")));
        backend.textureBindCalls = 0;

        assertThrows(IllegalArgumentException.class, () -> pass.bindTexture("MissingSampler", view));
        assertThrows(IllegalArgumentException.class,
                () -> pass.bindStorageBuffer("MissingStorage", new TestBuffer(GpuBuffer.USAGE_STORAGE, 16)));
        assertEquals(0, backend.textureBindCalls);

        RenderPass corePass = pass(new FakeRenderPassBackend(), List.of(), null);
        corePass.setPipeline(RenderPipeline.builder(ResourceLocation.fromNamespaceAndPath("test", "core"))
                .withShader("position_tex")
                .withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.TRIANGLES)
                .build());
        assertThrows(IllegalArgumentException.class, () -> corePass.bindTexture("DiffuseSampler", view));
    }

    @Test
    void customPipelinesAcceptThirtyTwoSamplersAndMapIrisVanillaNames() {
        RenderPipeline.Builder builder = RenderPipeline.builder(ResourceLocation.fromNamespaceAndPath("test", "many_samplers"))
                .withVertexShader(ResourceLocation.fromNamespaceAndPath("test", "many_samplers"))
                .withFragmentShader(ResourceLocation.fromNamespaceAndPath("test", "many_samplers"))
                .withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.TRIANGLES);
        for (int index = 0; index < RenderPipeline.MAX_CUSTOM_SAMPLERS; index++) {
            builder.withSampler("Sampler" + index);
        }
        RenderPipeline pipeline = builder.build();

        assertEquals(31, pipeline.samplerSlot("Sampler31"));
        assertEquals(2, VanillaShaders.vanillaSamplerSlot("lightmap"));
        assertEquals(0, VanillaShaders.vanillaSamplerSlot("gtexture"));
    }

    @Test
    void computeDispatchValidatesResourcesAndReachesBackend() {
        FakeDeviceBackend device = new FakeDeviceBackend();
        AtomicInteger dispatches = new AtomicInteger();
        CommandEncoderBackend backend = new CommandEncoderBackend() {
            @Override
            public RenderPassBackend createRenderPass(List<GpuTextureView> colors, List<OptionalInt> clearColors,
                                                       GpuTextureView depth, OptionalDouble clearDepth) {
                return new FakeRenderPassBackend();
            }

            @Override
            public void dispatch(ComputeDispatch dispatch) {
                dispatches.incrementAndGet();
            }
        };
        CommandEncoder encoder = new CommandEncoder(device, backend);
        ComputePipeline pipeline = ComputePipeline.builder(ResourceLocation.fromNamespaceAndPath("test", "compute"))
                .withShader(ResourceLocation.fromNamespaceAndPath("test", "compute"))
                .withUniform("Time", UniformType.FLOAT)
                .withSampler("Sampler0")
                .withStorageBuffer("Data")
                .withStorageImage("Output")
                .build();
        GpuTextureView sampler = new GpuTextureView(new TestTexture(GpuTexture.USAGE_TEXTURE_BINDING), 0, 1);
        GpuTextureView image = new GpuTextureView(new TestTexture(GpuTexture.USAGE_STORAGE_IMAGE), 0, 1);
        GpuBufferSlice buffer = new TestBuffer(GpuBuffer.USAGE_STORAGE, 16).slice(0, 16);
        Map<String, UniformValue> uniforms = new LinkedHashMap<>();
        uniforms.put("Time", UniformValue.of(1.0F));
        Map<String, GpuTextureView> samplers = new LinkedHashMap<>();
        samplers.put("Sampler0", sampler);
        Map<String, GpuBufferSlice> buffers = new LinkedHashMap<>();
        buffers.put("Data", buffer);
        Map<String, GpuTextureView> images = new LinkedHashMap<>();
        images.put("Output", image);

        encoder.dispatch(new ComputeDispatch(pipeline, 8, 4, 2, uniforms, samplers, buffers, images));
        assertEquals(1, dispatches.get());

        assertThrows(IllegalArgumentException.class,
                () -> encoder.dispatch(new ComputeDispatch(pipeline, 0, 4, 2, uniforms, samplers, buffers, images)));
        assertThrows(IllegalArgumentException.class,
                () -> encoder.dispatch(new ComputeDispatch(pipeline, 8, 4, 2, Map.of(), samplers, buffers, images)));
        assertThrows(IllegalArgumentException.class,
                () -> encoder.dispatch(new ComputeDispatch(pipeline, 8, 4, 2, uniforms, Map.of(), buffers, images)));
    }

    @Test
    void floatClearColorsReachBackendWithoutQuantisationAndLegacyArgbStillWorks() {
        FakeDeviceBackend device = new FakeDeviceBackend();
        CommandEncoder encoder = new CommandEncoder(device, device.encoder());
        GpuTextureView first = new GpuTextureView(new TestTexture(GpuTexture.USAGE_RENDER_ATTACHMENT), 0, 1);
        GpuTextureView second = new GpuTextureView(new TestTexture(GpuTexture.USAGE_RENDER_ATTACHMENT), 0, 1);
        CommandEncoder.ClearColor hdr = new CommandEncoder.ClearColor(-2.0F, 8.0F, 0.25F, 4.0F);
        List<Optional<CommandEncoder.ClearColor>> clears = List.of(Optional.of(hdr), Optional.empty());

        encoder.createRenderPassWithFloatColors(() -> "HDR", List.of(first, second), clears, null, OptionalDouble.empty()).close();

        assertEquals(clears, device.lastClearColors);
        assertArrayEquals(new float[] {-2.0F, 8.0F, 0.25F, 4.0F}, device.lastClearColors.get(0).orElseThrow().rgba());

        encoder.createRenderPass(() -> "HDR single", first, Optional.of(hdr)).close();
        assertArrayEquals(hdr.rgba(), device.lastClearColors.get(0).orElseThrow().rgba());

        encoder.createRenderPass(() -> "Legacy", first, OptionalInt.of(0x80402010)).close();
        CommandEncoder.ClearColor argb = device.lastClearColors.get(0).orElseThrow();
        assertArrayEquals(new float[] {64.0F / 255.0F, 32.0F / 255.0F, 16.0F / 255.0F, 128.0F / 255.0F}, argb.rgba());
    }

    @Test
    void mipmapGenerationDispatchesTextureAndRejectsInvalidState() {
        FakeDeviceBackend device = new FakeDeviceBackend();
        CommandEncoder encoder = new CommandEncoder(device, device.encoder());
        TestTexture texture = new TestTexture(GpuTexture.USAGE_COPY_DST, 4);

        encoder.generateMipmaps(texture);

        assertSame(texture, device.generatedMipmaps);
        encoder.generateMipmaps(new TestTexture(GpuTexture.USAGE_TEXTURE_BINDING, 1));
        assertSame(texture, device.generatedMipmaps);
        assertThrows(IllegalArgumentException.class,
                () -> encoder.generateMipmaps(new TestTexture(GpuTexture.USAGE_TEXTURE_BINDING, 4)));
        RenderPass pass = encoder.createRenderPass(() -> "Active",
                new GpuTextureView(new TestTexture(GpuTexture.USAGE_RENDER_ATTACHMENT), 0, 1), OptionalInt.empty());
        assertThrows(IllegalStateException.class, () -> encoder.generateMipmaps(texture));
        pass.close();
        texture.close();
        assertThrows(IllegalArgumentException.class, () -> encoder.generateMipmaps(texture));
    }

    @Test
    void multisampleResolveDispatchesAndRejectsMismatchedTextures() {
        FakeDeviceBackend device = new FakeDeviceBackend();
        CommandEncoder encoder = new CommandEncoder(device, device.encoder());
        TestTexture source = new TestTexture(GpuTexture.USAGE_COPY_SRC, 1, 4);
        TestTexture destination = new TestTexture(GpuTexture.USAGE_COPY_DST, 1, 1);

        encoder.resolveTexture(source, destination);

        assertSame(source, device.resolvedSource);
        assertSame(destination, device.resolvedDestination);
        assertThrows(IllegalArgumentException.class,
                () -> encoder.resolveTexture(destination, source));
        assertThrows(IllegalArgumentException.class,
                () -> encoder.resolveTexture(source, source));
    }

    @Test
    void drawRechecksClosedSamplerViewsAndRejectsAttachmentFeedback() throws Exception {
        FakeRenderPassBackend backend = new FakeRenderPassBackend();
        RenderPass pass = pass(backend, List.of(), null);
        pass.setPipeline(legacyPipeline());
        TestTexture texture = new TestTexture(GpuTexture.USAGE_TEXTURE_BINDING);
        pass.bindTexture("Sampler0", new GpuTextureView(texture, 0, 1));
        texture.close();

        ByteBuffer vertices = ByteBuffer.allocateDirect(DefaultVertexFormat.POSITION_TEX.getVertexSize());
        assertThrows(IllegalArgumentException.class,
                () -> pass.drawStreamed(vertices, 1, null, VertexFormat.IndexType.SHORT, 0));
        assertEquals(0, backend.streamedCalls);

        TestTexture attachment = new TestTexture(GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING);
        GpuTextureView attachmentView = new GpuTextureView(attachment, 0, 1);
        FakeRenderPassBackend attachmentBackend = new FakeRenderPassBackend();
        RenderPass attachmentPass = pass(attachmentBackend, List.of(attachmentView), null);
        attachmentPass.setPipeline(legacyPipeline());
        attachmentBackend.textureBindCalls = 0;

        assertThrows(IllegalArgumentException.class, () -> attachmentPass.bindTexture("Sampler0", attachmentView));
        assertEquals(0, attachmentBackend.textureBindCalls);
    }

    @Test
    void legacyMultipleDrawUsesPerDrawTransforms() throws Exception {
        FakeRenderPassBackend backend = new FakeRenderPassBackend();
        RenderPass pass = pass(backend, List.of(), null);
        pass.setPipeline(legacyPipeline());
        DynamicTransforms passTransforms = DynamicTransforms.of(new Matrix4f().translate(9, 0, 0));
        DynamicTransforms first = DynamicTransforms.of(new Matrix4f().translate(1, 0, 0));
        DynamicTransforms second = DynamicTransforms.of(new Matrix4f().translate(2, 0, 0));
        pass.setTransforms(passTransforms);
        TestBuffer vertices = new TestBuffer(GpuBuffer.USAGE_VERTEX, 64);
        TestBuffer indices = new TestBuffer(GpuBuffer.USAGE_INDEX, 64);

        pass.drawMultipleIndexed(List.of(
                new IndexedDraw(vertices, indices, VertexFormat.IndexType.SHORT, 0, 0, 3, first, Map.of()),
                new IndexedDraw(vertices, indices, VertexFormat.IndexType.SHORT, 0, 0, 3, second, Map.of()),
                new IndexedDraw(vertices, indices, VertexFormat.IndexType.SHORT, 0, 0, 3, null, Map.of())));

        assertEquals(3, backend.uniforms.size());
        assertSame(first, backend.uniforms.get(0).transforms());
        assertSame(second, backend.uniforms.get(1).transforms());
        assertSame(passTransforms, backend.uniforms.get(2).transforms());
    }

    @Test
    @SuppressWarnings("unchecked")
    void reloadRetriesAnUnchangedSourceThatPreviouslyFailedToCompile() throws Exception {
        ResourceLocation shader = ResourceLocation.fromNamespaceAndPath("test", "reload_contract");
        RenderPipeline pipeline = RenderPipeline.builder(ResourceLocation.fromNamespaceAndPath("test", "reload_contract"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.TRIANGLES)
                .build();
        ResourceProvider resources = shaderResources(Map.of(
                "test:shaders/reload_contract.vsh", """
                        #version 150 core
                        in vec3 Position;
                        in vec2 UV0;
                        void main() { gl_Position = vec4(Position, 1.0); }
                        """,
                "test:shaders/reload_contract.fsh", """
                        #version 150 core
                        out vec4 fragColor;
                        void main() { fragColor = vec4(1.0); }
                        """));
        ShaderSources sources = ShaderSources.load(pipeline, resources);
        AtomicInteger compiles = new AtomicInteger();
        ShaderPipelineCache<String> cache = new ShaderPipelineCache<>(
                (ignoredPipeline, ignoredSources) -> "compiled-" + compiles.incrementAndGet(),
                ignored -> {}, ignored -> {});

        Class<?> entryType = Class.forName("net.vulkanmod.gpu.backend.ShaderPipelineCache$Entry");
        Constructor<?> entryConstructor = entryType.getDeclaredConstructor(RenderPipeline.class, ShaderSources.class, Object.class);
        entryConstructor.setAccessible(true);
        Object failedEntry = entryConstructor.newInstance(pipeline, sources, null);
        Field entriesField = ShaderPipelineCache.class.getDeclaredField("entries");
        entriesField.setAccessible(true);
        ((Map<ResourceLocation, Object>) entriesField.get(cache)).put(pipeline.location(), failedEntry);

        cache.reload(resources);

        assertEquals(1, compiles.get());
        assertEquals("compiled-1", cache.get(pipeline));
    }

    private static ResourceProvider shaderResources(Map<String, String> sources) {
        return new ResourceProvider() {
            @Override
            public Optional<Resource> getResource(ResourceLocation location) {
                return Optional.empty();
            }

            @Override
            public BufferedReader openAsReader(ResourceLocation location) throws IOException {
                String source = sources.get(location.toString());
                if (source == null) {
                    throw new IOException("Missing " + location);
                }
                return new BufferedReader(new StringReader(source));
            }
        };
    }

    private static RenderPass pass(RenderPassBackend backend, List<GpuTextureView> colors, GpuTextureView depth) {
        return new RenderPass(backend, new FakeDeviceBackend(), () -> {}, colors, depth);
    }

    private static RenderPipeline customPipeline(Set<String> samplers, List<String> storageBuffers) {
        ResourceLocation shader = ResourceLocation.fromNamespaceAndPath("test", "contract");
        RenderPipeline.Builder builder = RenderPipeline.builder(ResourceLocation.fromNamespaceAndPath("test", "custom"))
                .withVertexShader(shader).withFragmentShader(shader)
                .withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.TRIANGLES);
        samplers.forEach(builder::withSampler);
        storageBuffers.forEach(builder::withStorageBuffer);
        return builder.build();
    }

    private static GpuDevice device(GpuDeviceBackend backend) throws Exception {
        Constructor<GpuDevice> constructor = GpuDevice.class.getDeclaredConstructor(GpuDeviceBackend.class);
        constructor.setAccessible(true);
        return constructor.newInstance(backend);
    }

    private static RenderPipeline legacyPipeline() {
        return RenderPipeline.legacyBound(ResourceLocation.fromNamespaceAndPath("test", "legacy"),
                DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.TRIANGLES);
    }

    private static final class FakeDeviceBackend implements GpuDeviceBackend {
        private ByteBuffer bufferData;
        private ByteBuffer textureData;
        private ByteBuffer writtenBufferData;
        private ByteBuffer readDestination;
        private int prepareCalls;
        private int readCalls;
        private List<Optional<CommandEncoder.ClearColor>> lastClearColors;
        private GpuTexture generatedMipmaps;
        private GpuTexture resolvedSource;
        private GpuTexture resolvedDestination;

        private CommandEncoderBackend encoder() {
            return new CommandEncoderBackend() {
                @Override
                public RenderPassBackend createRenderPass(List<GpuTextureView> colors,
                        List<OptionalInt> clearColors, GpuTextureView depth, OptionalDouble clearDepth) {
                    lastClearColors = CommandEncoderBackend.toFloatClears(clearColors);
                    return new FakeRenderPassBackend();
                }

                @Override
                public RenderPassBackend createRenderPassWithFloatColors(List<GpuTextureView> colors,
                        List<Optional<CommandEncoder.ClearColor>> clearColors, GpuTextureView depth,
                        OptionalDouble clearDepth) {
                    lastClearColors = clearColors;
                    return new FakeRenderPassBackend();
                }

                @Override
                public void generateMipmaps(GpuTexture texture) {
                    generatedMipmaps = texture;
                }

                @Override
                public void resolveTexture(GpuTexture source, GpuTexture destination) {
                    resolvedSource = source;
                    resolvedDestination = destination;
                }
            };
        }

        @Override
        public String getBackendName() {
            return "Fake";
        }

        @Override
        public GpuDeviceInfo getDeviceInfo() {
            return null;
        }

        @Override
        public CommandEncoderBackend createCommandEncoder() {
            return encoder();
        }

        @Override
        public void reloadShaders(ResourceProvider resources) {
        }

        @Override
        public boolean preparePipeline(RenderPipeline pipeline) {
            this.prepareCalls++;
            return false;
        }

        @Override
        public void discardPipeline(RenderPipeline pipeline) {
        }

        @Override
        public boolean supportsTexture(TextureFormat format, int usage, int width, int height, int mipLevels) {
            return true;
        }

        @Override
        public GpuTexture createTexture(String label, int usage, TextureFormat format, int width, int height, int mipLevels) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean supportsDebugGroups() {
            return false;
        }

        @Override
        public boolean supportsStorageBuffers() {
            return true;
        }

        @Override
        public boolean supportsIndependentSamplers() {
            return true;
        }

        @Override
        public int maxColorAttachments() {
            return 8;
        }

        @Override
        public long storageBufferOffsetAlignment() {
            return 16;
        }

        @Override
        public Runnable beginDebugGroup(String label) {
            return () -> {};
        }

        @Override
        public GpuBuffer createBuffer(Supplier<String> label, int usage, ByteBuffer data) {
            this.bufferData = data;
            return new TestBuffer(usage, data.remaining());
        }

        @Override
        public void writeToTexture(GpuTexture texture, ByteBuffer pixels, int mipLevel, int x, int y,
                                   int width, int height, int rowLength) {
            this.textureData = pixels;
        }

        @Override
        public void readTexture(GpuTexture source, int mipLevel, int x, int y, int width, int height,
                                ByteBuffer destination) {
            this.readCalls++;
            this.readDestination = destination;
            int bytes = width * height * source.format().bytesPerPixel();
            for (int index = 0; index < bytes; index++) {
                destination.put(index, (byte) index);
            }
        }

        @Override
        public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int sourceMipLevel,
                                         int destinationMipLevel, int srcX, int srcY, int dstX, int dstY,
                                         int width, int height) {
        }

        @Override
        public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable onDone,
                                        Runnable onCancel, int mipLevel, int x, int y, int width, int height) {
        }

        @Override
        public void writeToBuffer(GpuBuffer buffer, long offset, ByteBuffer data) {
            this.writtenBufferData = data;
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeRenderPassBackend implements RenderPassBackend {
        private final List<DrawUniforms> uniforms = new ArrayList<>();
        private ByteBuffer streamedVertices;
        private ByteBuffer streamedIndices;
        private int streamedCalls;
        private int textureBindCalls;

        @Override
        public void enableScissor(int x, int y, int width, int height) {
        }

        @Override
        public void disableScissor() {
        }

        @Override
        public void setPipeline(RenderPipeline pipeline) {
        }

        @Override
        public void setVertexBuffer(GpuBuffer buffer) {
        }

        @Override
        public void bindTexture(int samplerIndex, GpuTextureView view, GpuSampler sampler) {
            this.textureBindCalls++;
        }

        @Override
        public void draw(int firstVertex, int vertexCount, int instanceCount, DrawUniforms uniforms) {
            this.uniforms.add(uniforms);
        }

        @Override
        public void setIndexBuffer(GpuBuffer buffer, VertexFormat.IndexType indexType) {
        }

        @Override
        public void drawIndexed(int baseVertex, int firstIndex, int indexCount, int instanceCount, DrawUniforms uniforms) {
            this.uniforms.add(uniforms);
        }

        @Override
        public void drawStreamed(ByteBuffer vertices, int vertexCount, ByteBuffer indices,
                                 VertexFormat.IndexType indexType, int indexCount, DrawUniforms uniforms) {
            this.streamedCalls++;
            this.streamedVertices = vertices;
            this.streamedIndices = indices;
            this.uniforms.add(uniforms);
        }

        @Override
        public void close() {
        }
    }

    private static class TestBuffer extends GpuBuffer {
        private boolean closed;

        private TestBuffer(int usage, long size) {
            super(usage, size);
        }

        @Override
        public boolean isClosed() {
            return this.closed;
        }

        @Override
        public void close() {
            this.closed = true;
        }
    }

    private static final class TestTexture extends GpuTexture {
        private boolean closed;

        private TestTexture(int usage) {
            this(usage, 1);
        }

        private TestTexture(int usage, int mipLevels) {
            this(usage, mipLevels, 1);
        }

        private TestTexture(int usage, int mipLevels, int sampleCount) {
            super("test", usage, TextureFormat.RGBA8, 2, 2, mipLevels, sampleCount);
        }

        @Override
        protected void applySampler() {
        }

        @Override
        public boolean isClosed() {
            return this.closed;
        }

        @Override
        public void close() {
            this.closed = true;
        }
    }
}
