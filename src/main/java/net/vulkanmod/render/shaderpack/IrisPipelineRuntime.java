package net.vulkanmod.render.shaderpack;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.gpu.AddressMode;
import net.vulkanmod.gpu.BlendFunction;
import net.vulkanmod.gpu.CommandEncoder;
import net.vulkanmod.gpu.ComputeDispatch;
import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.DepthTestFunction;
import net.vulkanmod.gpu.DynamicTransforms;
import net.vulkanmod.gpu.FilterMode;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.gpu.LegacyPipelines;
import net.vulkanmod.gpu.GpuSampler;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.RenderPass;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.SamplerDescription;
import net.vulkanmod.gpu.ShaderSources;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.gpu.UniformValue;
import net.vulkanmod.render.RenderManager;
import net.vulkanmod.shaderpack.ShaderPack;
import net.vulkanmod.shaderpack.ShaderPackManager;
import net.vulkanmod.shaderpack.pipeline.IrisBufferSpec;
import net.vulkanmod.shaderpack.pipeline.IrisGraphicsProgram;
import net.vulkanmod.shaderpack.pipeline.IrisPass;
import net.vulkanmod.shaderpack.pipeline.IrisPipelineModel;
import net.vulkanmod.shaderpack.pipeline.IrisProgramId;
import net.vulkanmod.shaderpack.pipeline.IrisShaderReflection;
import net.vulkanmod.shaderpack.pipeline.ShaderPackComputeProgram;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;

/** Render-thread owner of the active Iris model, attachments, pipelines and per-world pass schedule. */
public final class IrisPipelineRuntime {
    private static final Logger LOGGER = LogManager.getLogger("HeliosIris");
    private static final IrisPipelineRuntime INSTANCE = new IrisPipelineRuntime();

    private volatile boolean active;
    private RuntimeState current;
    private ShaderPack observedPack;
    private ShaderPack.DimensionScope observedDimension;
    private ShaderPack failedPack;
    private ShaderPack.DimensionScope failedDimension;
    private int failedWidth;
    private int failedHeight;
    private IrisBufferProvider bufferProvider;
    private CommandEncoder encoder;
    private GpuDevice encoderDevice;
    private boolean worldActive;
    private boolean shadowActive;
    private boolean shadowRendered;
    private float partialTick;
    private float frameTimeCounter;
    private Matrix4f shadowModelView = new Matrix4f();
    private Matrix4f shadowProjection = new Matrix4f();
    private boolean shadowWarningLogged;
    private static volatile ShadowRenderer shadowRenderer;

    private IrisPipelineRuntime() {
        shadowRenderer = new IrisShadowRendererBridge();
        RenderManager.getInstance().addShutdownCallback(this::shutdown);
    }

    public static IrisPipelineRuntime getInstance() {
        return INSTANCE;
    }

    public static boolean isActive() {
        return INSTANCE.active;
    }

    public static boolean isEnabled() {
        return INSTANCE.active || ShaderPackManager.getActivePack() != null;
    }

    public static void setShadowRenderer(@Nullable ShadowRenderer renderer) {
        shadowRenderer = renderer;
    }

    /** Replaces the render-thread storage-buffer source and discards the active runtime. */
    public void setBufferProvider(@Nullable IrisBufferProvider provider) {
        RenderSystem.assertOnRenderThread();
        deactivate();
        this.bufferProvider = provider;
    }

    public boolean isWorldActive() {
        return worldActive;
    }

    public boolean isShadowActive() {
        return shadowActive;
    }

    /** Prepares the Iris depth attachment before vanilla renders the first-person hand. */
    public void beginHand() {
        RenderSystem.assertOnRenderThread();
        RuntimeState state = current;
        if (!worldActive || state == null) return;
        GpuTextureView depth = state.targets.depthView("depthtex0");
        if (depth != null) {
            encoder().createRenderPass(() -> "Iris clear hand depth", List.of(), List.of(), depth,
                    OptionalDouble.of(1.0)).close();
        }
    }

    public void beginWorld(float partialTick, PoseStack poseStack, Camera camera) {
        RenderSystem.assertOnRenderThread();
        this.partialTick = partialTick;
        worldActive = false;
        shadowActive = false;
        shadowRendered = false;
        ShaderPack pack = ShaderPackManager.getActivePack();
        int width = Minecraft.getInstance().getWindow().getWidth();
        int height = Minecraft.getInstance().getWindow().getHeight();
        if (pack == null) {
            deactivate();
            observedPack = null;
            observedDimension = null;
            failedPack = null;
            failedDimension = null;
            return;
        }
        ShaderPack.DimensionScope dimension = Minecraft.getInstance().level == null ? null
                : ShaderPack.DimensionScope.fromDimensionId(Minecraft.getInstance().level.dimension().location().toString())
                        .orElse(null);
        try {
            ensureRuntime(pack, dimension, width, height);
            RuntimeState state = current;
            if (state == null) return;
            encoder();
            state.targets.clear(encoder(), IrisTargetManager.Scope.WORLD);
            if (state.setupPending) {
                runSetup(state);
                state.setupPending = false;
            }
            runCategory(state, "begin");
            state.targets.clear(encoder(), IrisTargetManager.Scope.SHADOW);
            frameTimeCounter += 1.0F;
            worldActive = true;
            active = true;
        } catch (RuntimeException | Error failure) {
            LOGGER.error("Iris world setup failed; disabling the runtime and falling back to vanilla", failure);
            deactivate();
        }
    }

    public void renderShadows(Camera camera) {
        RenderSystem.assertOnRenderThread();
        RuntimeState state = current;
        if (!worldActive || state == null || shadowRendered) return;
        try {
            runShadowComputes(state);
            if (state.model.resolveGraphics(IrisProgramId.Shadow).isPresent()) {
                renderShadow(null, camera);
            }
            state.targets.commitWrites(encoder(), state.shadowOutputs);
            state.targets.generateMipmaps(encoder(), state.shadowOutputs);
            state.shadowOutputs.clear();
            runCategory(state, "shadowcomp");
            runCategory(state, "prepare");
            shadowRendered = true;
        } catch (RuntimeException | Error failure) {
            LOGGER.error("Iris shadow rendering failed; disabling the runtime and falling back to vanilla", failure);
            deactivate();
        }
    }

    public void finishWorld(float partialTick) {
        RenderSystem.assertOnRenderThread();
        this.partialTick = partialTick;
        RuntimeState state = current;
        if (!worldActive || state == null) return;
        try {
            if (!shadowRendered) renderShadows(Minecraft.getInstance().gameRenderer.getMainCamera());
            if (current != state || !worldActive) return;
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
            state.targets.commitWrites(encoder(), state.gbufferOutputs);
            state.targets.generateMipmaps(encoder(), state.gbufferOutputs);
            state.gbufferOutputs.clear();
            runCategory(state, "deferred");
            runCategory(state, "composite");
            if (!runFinal(state)) {
                runFallbackFinal(state);
            }
        } catch (RuntimeException | Error failure) {
            LOGGER.error("Iris post processing failed; disabling the runtime and falling back to vanilla", failure);
            try {
                runFallbackFinal(state);
            } catch (RuntimeException | Error fallbackFailure) {
                LOGGER.error("Iris fallback final failed; leaving the vanilla main target unchanged", fallbackFailure);
            }
            deactivate();
        } finally {
            worldActive = false;
            shadowActive = false;
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        }
    }

    public void shutdown() {
        RenderSystem.assertOnRenderThreadOrInit();
        deactivate();
        observedPack = null;
        observedDimension = null;
        failedPack = null;
        failedDimension = null;
        if (bufferProvider != null && !bufferProvider.isClosed()) {
            try {
                bufferProvider.close();
            } catch (RuntimeException failure) {
                LOGGER.warn("Failed to close Iris storage buffer provider", failure);
            }
        }
        bufferProvider = null;
    }

    private void ensureRuntime(ShaderPack pack, ShaderPack.DimensionScope dimension, int width, int height) {
        if (current != null && observedPack == pack && observedDimension == dimension
                && current.width == width && current.height == height) return;
        if (failedPack == pack && failedDimension == dimension && failedWidth == width && failedHeight == height) return;
        RuntimeState candidate = null;
        try {
            GpuDevice device = GpuDevice.get();
            IrisBufferProvider provider = bufferProvider;
            if (provider == null || provider.isClosed()) {
                provider = new IrisStorageBufferProvider(device);
                bufferProvider = provider;
            }
            candidate = new RuntimeState(device, IrisPipelineModel.load(pack, dimension), width, height, provider);
        } catch (RuntimeException | Error failure) {
            if (candidate != null) candidate.closeQuietly();
            failedPack = pack;
            failedDimension = dimension;
            failedWidth = width;
            failedHeight = height;
            LOGGER.error("Failed to build Iris runtime for shaderpack '{}' dimension '{}'; {}", pack.name(),
                    dimension == null ? "root" : dimension.directoryName(),
                    current == null ? "using vanilla rendering" : "discarding the previous runtime", failure);
            if (current != null) {
                deactivate();
            }
            return;
        }
        RuntimeState previous = current;
        current = candidate;
        observedPack = pack;
        observedDimension = dimension;
        failedPack = null;
        failedDimension = null;
        active = true;
        if (previous != null) previous.closeQuietly();
        LOGGER.info("Iris runtime ready for shaderpack '{}' dimension '{}' ({} passes, {} buffers)", pack.name(),
                dimension == null ? "root" : dimension.directoryName(),
                candidate.model.passes().size(), candidate.targets.all().size());
    }

    private void deactivate() {
        worldActive = false;
        shadowActive = false;
        shadowRendered = false;
        active = false;
        RuntimeState previous = current;
        current = null;
        if (previous != null) previous.closeQuietly();
        resetEncoder();
    }

    private void resetEncoder() {
        CommandEncoder previous = encoder;
        encoder = null;
        encoderDevice = null;
        if (previous != null) previous.close();
    }

    private CommandEncoder encoder() {
        GpuDevice device = GpuDevice.get();
        if (encoder == null || encoderDevice != device) {
            resetEncoder();
            encoder = device.createCommandEncoder();
            encoderDevice = device;
        }
        return encoder;
    }

    private void renderShadow(PoseStack poseStack, Camera camera) {
        ShadowRenderer renderer = shadowRenderer;
        if (renderer == null) {
            if (!shadowWarningLogged) {
                LOGGER.warn("Iris shadow geometry renderer is not installed; shadow targets are cleared and only "
                        + "shadow compute/shadowcomp will run. Register a ShadowRenderer to draw shadow geometry.");
                shadowWarningLogged = true;
            }
            return;
        }
        shadowActive = true;
        try {
            ShadowFrame frame = renderer.renderShadow(poseStack, camera, partialTick);
            if (frame != null) {
                shadowModelView = frame.modelView();
                shadowProjection = frame.projection();
            }
        } finally {
            shadowActive = false;
        }
    }

    private void runSetup(RuntimeState state) {
        for (ComputeEntry entry : state.setup) {
            if (entry.available) dispatchCompute(state, entry);
        }
    }

    private void runShadowComputes(RuntimeState state) {
        for (PassEntry pass : state.passes) {
            if (!pass.enabled || !pass.pass.shadow() || pass.pass.name().startsWith("shadowcomp")) continue;
            for (ComputeEntry compute : pass.compute) {
                if (compute.available) dispatchCompute(state, compute);
            }
        }
    }

    private void runCategory(RuntimeState state, String prefix) {
        for (PassEntry entry : state.passes) {
            if (!entry.enabled || !entry.pass.name().equals(prefix) && !entry.pass.name().startsWith(prefix)) continue;
            if (entry.pass.shadow() && !entry.pass.name().startsWith("shadowcomp")) continue;
            for (ComputeEntry compute : entry.compute) {
                if (compute.available) dispatchCompute(state, compute);
            }
            if (entry.pipeline != null) runGraphicsPass(state, entry);
        }
    }

    private boolean runFinal(RuntimeState state) {
        for (PassEntry entry : state.passes) {
            if (!entry.enabled || !entry.pass.finalPass() || entry.pipeline == null) continue;
            for (ComputeEntry compute : entry.compute) {
                if (compute.available) dispatchCompute(state, compute);
            }
            try (RenderPass pass = encoder().createRenderPass(() -> "Iris final")) {
                pass.setPipeline(entry.pipeline);
                state.bufferProvider.bindStorageBuffers(pass, entry.pipeline);
                bindSamplers(pass, entry.pipeline, Set.of(), false);
                IrisUniformBinder.bind(pass, entry.pipeline, null, null, partialTick, frameTimeCounter, state.targets,
                        shadowModelView, shadowProjection);
                pass.drawStreamed(IrisFullScreenTriangle.vertices(), 3, null, VertexFormat.IndexType.SHORT, 3);
            }
            return true;
        }
        return false;
    }

    private void runFallbackFinal(RuntimeState state) {
        GpuTextureView color = state.targets.sampleView("colortex0");
        if (color == null) throw new IllegalStateException("Iris fallback final requires colortex0");
        RenderPipeline pipeline = IrisFullScreenTriangle.fallbackPipeline();
        try (RenderPass pass = encoder().createRenderPass(() -> "Iris fallback final")) {
            pass.setPipeline(pipeline);
            pass.bindTexture("Sampler0", color);
            pass.drawStreamed(IrisFullScreenTriangle.vertices(), 3, null, VertexFormat.IndexType.SHORT, 3);
        }
    }

    private void runGraphicsPass(RuntimeState state, PassEntry entry) {
        List<GpuTextureView> outputs = new ArrayList<>(entry.outputs.size());
        for (String name : entry.outputs) outputs.add(state.targets.writeView(name));
        List<OptionalInt> clears = entry.outputs.stream().map(ignored -> OptionalInt.<Integer>empty()).toList();
        try (RenderPass pass = encoder().createRenderPass(() -> "Iris " + entry.pass.name(), outputs, clears,
                null, OptionalDouble.empty())) {
            pass.setPipeline(entry.pipeline);
            state.bufferProvider.bindStorageBuffers(pass, entry.pipeline);
            bindSamplers(pass, entry.pipeline, new HashSet<>(entry.outputs), false);
            IrisUniformBinder.bind(pass, entry.pipeline, null, null, partialTick, frameTimeCounter, state.targets,
                    shadowModelView, shadowProjection);
            pass.drawStreamed(IrisFullScreenTriangle.vertices(), 3, null, VertexFormat.IndexType.SHORT, 3);
        }
        state.targets.commitWrites(encoder(), entry.outputs);
        state.targets.generateMipmaps(encoder(), entry.outputs);
    }

    private void dispatchCompute(RuntimeState state, ComputeEntry entry) {
        ShaderPackComputeProgram program = entry.program;
        int groupsX = Math.max(1, Math.round(program.workGroupsX() * program.workGroupsScaleX()));
        int groupsY = Math.max(1, Math.round(program.workGroupsY() * program.workGroupsScaleY()));
        int groupsZ = Math.max(1, program.workGroupsZ());
        Map<String, UniformValue> uniforms = new HashMap<>();
        entry.pipeline.uniforms().forEach((name, type) -> uniforms.put(name,
                IrisUniformBinder.computeValue(name, type, partialTick, frameTimeCounter, state.targets,
                        shadowModelView, shadowProjection)));
        Map<String, GpuTextureView> samplers = new HashMap<>();
        for (String name : entry.pipeline.samplerBases()) {
            GpuTextureView view = state.targets.sampleView(name);
            if (view == null) {
                view = state.targets.fallbackView();
                LOGGER.warn("Iris compute sampler '{}' in {} has no managed attachment; binding fallback white", name, program.name());
            }
            List<String> elements = entry.pipeline.samplerElements(name);
            for (int index = 0; index < elements.size(); index++) {
                GpuTextureView elementView = view;
                if (elements.size() > 1) {
                    GpuTextureView managed = state.targets.sampleView(name + "[" + index + "]");
                    if (managed == null) managed = state.targets.sampleView(name + index);
                    if (managed != null) elementView = managed;
                }
                samplers.put(elements.get(index), elementView);
            }
        }
        Map<String, GpuTextureView> images = new HashMap<>();
        for (String name : entry.pipeline.storageImages()) images.put(name, state.targets.writeView(name));
        Map<String, net.vulkanmod.gpu.GpuBufferSlice> storageBuffers = state.bufferProvider.resolveStorageBuffers(entry.pipeline);
        encoder().dispatch(new ComputeDispatch(entry.pipeline, groupsX, groupsY, groupsZ,
                uniforms, samplers, storageBuffers, images));
        state.targets.commitWrites(encoder(), entry.pipeline.storageImages());
        state.targets.generateMipmaps(encoder(), entry.pipeline.storageImages());
    }

    private void bindSamplers(RenderPass pass, RenderPipeline pipeline, Set<String> outputs, boolean depthBound) {
        for (String name : pipeline.samplerBases()) {
            int length = pipeline.samplerArrayLengths().getOrDefault(name, 1);
            if (length == 1 && (name.equals("gtexture") || name.equals("lightmap")
                    || RenderPipeline.numberedSamplerSlot(name) >= 0)) continue;
            GpuTextureView view = targetsView(name, outputs, depthBound);
            if (view == null) {
                view = passFallbackView();
                if (view == null) continue;
            }
            List<String> elements = pipeline.samplerElements(name);
            for (int index = 0; index < elements.size(); index++) {
                GpuTextureView elementView = view;
                if (elements.size() > 1) {
                    RuntimeState state = current;
                    GpuTextureView managed = state == null ? null : state.targets.sampleView(name + "[" + index + "]");
                    if (managed == null && state != null) managed = state.targets.sampleView(name + index);
                    if (managed != null) elementView = managed;
                }
                boolean mipmapped = elementView.texture().useMipmaps();
                RuntimeState state = current;
                boolean shadowSampler = state != null && state.isShadowSampler(pipeline, name);
                GpuSampler sampler = shadowSampler ? compareSampler()
                        : elementView.texture().format().isDepth() ? nearestSampler()
                        : mipmapped ? mipSampler() : linearSampler();
                if (GpuDevice.get().supportsIndependentSamplers()) pass.bindTexture(elements.get(index), elementView, sampler);
                else pass.bindTexture(elements.get(index), elementView);
            }
        }
    }

    private @Nullable GpuTextureView targetsView(String name, Set<String> outputs, boolean depthBound) {
        RuntimeState state = current;
        if (state == null) return null;
        if (depthBound && (name.equals("depthtex0") || name.equals("shadowtex0"))) return null;
        GpuTextureView view = state.targets.sampleView(name);
        if (view == null && !outputs.contains(name)) {
            LOGGER.warn("Iris sampler '{}' is not a managed attachment; binding fallback white", name);
            return state.targets.fallbackView();
        }
        return view;
    }

    private @Nullable GpuTextureView passFallbackView() {
        return current == null ? null : current.targets.fallbackView();
    }

    private @Nullable GpuSampler nearestSampler() { return current == null ? null : current.nearestSampler; }
    private @Nullable GpuSampler linearSampler() { return current == null ? null : current.linearSampler; }
    private @Nullable GpuSampler mipSampler() { return current == null ? null : current.mipSampler; }
    private @Nullable GpuSampler compareSampler() { return current == null ? null : current.compareSampler; }

    public boolean drawStreamed(ByteBuffer vertices, int vertexCount, @Nullable ByteBuffer indices,
                                VertexFormat.IndexType indexType, int indexCount, VertexFormat format,
                                VertexFormat.Mode mode, @Nullable ShaderInstance shader,
                                @Nullable Matrix4fc modelView, @Nullable Matrix4fc projection) {
        return draw(format, mode, shader, modelView, projection, pass -> pass.drawStreamed(
                vertices, vertexCount, indices, indexType, indexCount));
    }

    public boolean drawBuffered(GpuBuffer vertices, @Nullable GpuBuffer indices, VertexFormat.IndexType indexType,
                                int vertexCount, int indexCount, VertexFormat format, VertexFormat.Mode mode,
                                @Nullable ShaderInstance shader, @Nullable Matrix4fc modelView,
                                @Nullable Matrix4fc projection) {
        return draw(format, mode, shader, modelView, projection, pass -> {
            pass.setVertexBuffer(vertices);
            if (indices != null) {
                pass.setIndexBuffer(indices, indexType);
                pass.drawIndexed(0, 0, indexCount, 1);
            } else {
                pass.draw(0, vertexCount, 1);
            }
        });
    }

    private boolean draw(VertexFormat format, VertexFormat.Mode mode, @Nullable ShaderInstance shader,
                         @Nullable Matrix4fc modelView, @Nullable Matrix4fc projection, DrawAction action) {
        RuntimeState state = current;
        if ((!worldActive && !shadowActive) || state == null) return false;
        String programName = IrisProgramMapper.programName(shader == null ? null : shader.getName(), format);
        IrisProgramId id;
        RenderPipeline pipeline = null;
        IrisGraphicsProgram program = null;
        String debugName = "vanilla fallback";
        try {
            id = programName == null ? null : IrisProgramId.valueOf(programName);
        } catch (IllegalArgumentException ignored) {
            id = null;
        }
        if (id != null) {
            if (shadowActive) {
                id = switch (id) {
                    case Terrain, TerrainSolid, TerrainCutout, DamagedBlock, Block, BlockTrans, Water -> IrisProgramId.ShadowSolid;
                    case Entities, EntitiesTrans, EntitiesGlowing, Item, Hand, HandWater -> IrisProgramId.ShadowEntities;
                    default -> IrisProgramId.Shadow;
                };
            }
            program = state.model.resolveGraphics(id).orElse(null);
            if (program != null) {
                debugName = program.program().name();
                pipeline = state.gbufferPipeline(program, format, mode);
            }
        }
        if (pipeline == null) {
            pipeline = shader == null ? LegacyPipelines.bound(format, mode) : LegacyPipelines.of(shader, format, mode);
        }
        List<String> outputs = program == null || !pipeline.isCustom()
                ? List.of(shadowActive ? "shadowcolor0" : "colortex0")
                : state.outputNames(program.drawBuffers(), shadowActive);
        try {
            state.targets.validateOutputs(outputs);
            List<GpuTextureView> colorViews = new ArrayList<>(outputs.size());
            for (String name : outputs) colorViews.add(state.targets.writeView(name));
            List<OptionalInt> clears = outputs.stream().map(ignored -> OptionalInt.<Integer>empty()).toList();
            String depthName = shadowActive ? "shadowtex0" : "depthtex0";
            String depthSnapshotName = shadowActive ? "shadowtex1" : "depthtex1";
            boolean depthSampled = pipeline.samplerBases().contains(depthName);
            GpuTextureView depth = null;
            IrisTargetManager.Target depthTarget = state.targets.get(depthName);
            IrisTargetManager.Target first = state.targets.get(outputs.get(0));
            if (depthTarget != null && first != null && depthTarget.width() == first.width()
                    && depthTarget.height() == first.height()) {
                depth = state.targets.depthView(depthName);
            }
            if (depthSampled) {
                state.targets.copyCurrent(encoder(), depthName, depthSnapshotName);
            }
            DynamicTransforms currentTransforms = DynamicTransforms.fromRenderSystem();
            DynamicTransforms transforms = new DynamicTransforms(modelView == null ? currentTransforms.modelView() : modelView,
                    currentTransforms.colorModulator(), currentTransforms.modelOffset(), currentTransforms.textureMatrix(),
                    currentTransforms.lineWidth());
            final String passLabel = "Iris " + debugName;
            try (RenderPass pass = encoder().createRenderPass(() -> passLabel, colorViews,
                    clears, depth, OptionalDouble.empty())) {
                pass.setPipeline(pipeline);
                if (projection != null) pass.setProjection(projection);
                if (pipeline.isCustom()) {
                    state.bufferProvider.bindStorageBuffers(pass, pipeline);
                    bindSamplers(pass, pipeline, new HashSet<>(outputs), depth != null);
                    if (depthSampled) {
                        GpuTextureView snapshot = state.targets.sampleView(depthSnapshotName);
                        if (snapshot != null) {
                            for (String element : pipeline.samplerElements(depthName)) {
                                pass.bindTexture(element, snapshot, state.isShadowSampler(pipeline, depthName)
                                        ? compareSampler() : nearestSampler());
                            }
                        }
                    }
                    IrisUniformBinder.bind(pass, pipeline, transforms, projection, partialTick, frameTimeCounter, state.targets,
                            shadowModelView, shadowProjection);
                } else {
                    pass.setTransforms(transforms);
                }
                action.draw(pass);
            }
            (shadowActive ? state.shadowOutputs : state.gbufferOutputs).addAll(outputs);
            return true;
        } catch (RuntimeException | Error failure) {
            LOGGER.error("Iris draw '{}' failed; disabling the runtime and falling back to vanilla",
                    debugName, failure);
            deactivate();
            return false;
        }
    }

    @FunctionalInterface
    private interface DrawAction {
        void draw(RenderPass pass);
    }

    private static final class RuntimeState implements AutoCloseable {
        private final GpuDevice device;
        private final IrisPipelineModel model;
        private final int width;
        private final int height;
        private final IrisTargetManager targets;
        private final IrisBufferProvider bufferProvider;
        private final Map<IrisProgramId, IrisGraphicsProgram> graphics = new EnumMap<>(IrisProgramId.class);
        private final List<PassEntry> passes = new ArrayList<>();
        private final List<ComputeEntry> setup = new ArrayList<>();
        private final Set<RenderPipeline> renderPipelines = new HashSet<>();
        private final Set<ComputePipeline> computePipelines = new HashSet<>();
        private final Map<PipelineKey, RenderPipeline> gbufferPipelines = new HashMap<>();
        private final Map<ResourceLocation, Set<String>> shadowSamplers = new HashMap<>();
        private final Set<String> gbufferOutputs = new HashSet<>();
        private final Set<String> shadowOutputs = new HashSet<>();
        private final GpuSampler nearestSampler;
        private final GpuSampler linearSampler;
        private final GpuSampler mipSampler;
        private final GpuSampler compareSampler;
        private boolean setupPending = true;

        private RuntimeState(GpuDevice device, IrisPipelineModel model, int width, int height,
                             IrisBufferProvider bufferProvider) {
            this.device = device;
            this.model = model;
            this.width = width;
            this.height = height;
            this.bufferProvider = bufferProvider;
            for (IrisProgramId id : IrisProgramId.values()) {
                model.resolveGraphics(id).ifPresent(program -> graphics.put(id, program));
            }
            this.nearestSampler = device.createSampler(SamplerDescription.nearestClamp());
            this.linearSampler = device.createSampler(new SamplerDescription(FilterMode.LINEAR, FilterMode.LINEAR,
                    false, AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE));
            this.mipSampler = device.createSampler(new SamplerDescription(FilterMode.LINEAR, FilterMode.LINEAR,
                    true, AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE));
            this.compareSampler = device.createSampler(SamplerDescription.nearestCompare());
            try {
                Set<String> storageImages = new HashSet<>();
                for (ShaderPackComputeProgram program : model.setupPrograms()) {
                    ComputeEntry entry = prepareCompute(program);
                    if (entry.available) {
                        setup.add(entry);
                        storageImages.addAll(entry.pipeline.storageImages());
                    }
                }
                List<PassEntry> pendingPasses = new ArrayList<>();
                for (IrisPass pass : model.passes()) {
                    List<ComputeEntry> compute = new ArrayList<>();
                    boolean computeAvailable = true;
                    for (ShaderPackComputeProgram program : pass.compute()) {
                        ComputeEntry entry = prepareCompute(program);
                        compute.add(entry);
                        if (!entry.available) computeAvailable = false;
                        else storageImages.addAll(entry.pipeline.storageImages());
                    }
                    pendingPasses.add(new PassEntry(pass, compute, computeAvailable));
                }
                List<IrisBufferSpec> usedSpecs = model.usedBufferNames().stream()
                        .map(model::buffer)
                        .filter(java.util.Objects::nonNull)
                        .toList();
                targets = IrisTargetManager.create(device, usedSpecs, width, height, storageImages,
                        configuredMsaaSamples());
                for (PassEntry entry : pendingPasses) buildPass(entry);
            } catch (RuntimeException | Error failure) {
                closeQuietly();
                throw failure;
            }
        }

        private ComputeEntry prepareCompute(ShaderPackComputeProgram program) {
            ComputePipeline pipeline = null;
            try {
                pipeline = IrisComputePipelineFactory.create(program, model.shaderPackView());
                bufferProvider.resolveStorageBuffers(pipeline);
                if (!device.prepareComputePipeline(pipeline)) {
                    LOGGER.warn("Iris compute {} is unavailable on {}; disabling its pass", program.name(), device.getBackendName());
                    GpuDevice.discardComputePipeline(pipeline);
                    return new ComputeEntry(program, pipeline, false);
                }
                computePipelines.add(pipeline);
                return new ComputeEntry(program, pipeline, true);
            } catch (UnsupportedOperationException unsupported) {
                LOGGER.warn("Iris compute {} is unsupported on {}; disabling its pass: {}",
                        program.name(), device.getBackendName(), unsupported.getMessage());
                if (pipeline != null) GpuDevice.discardComputePipeline(pipeline);
                return new ComputeEntry(program, pipeline, false);
            } catch (RuntimeException | Error failure) {
                LOGGER.warn("Failed to prepare Iris compute {}; disabling its pass", program.name(), failure);
                if (pipeline != null) GpuDevice.discardComputePipeline(pipeline);
                return new ComputeEntry(program, pipeline, false);
            }
        }

        private void buildPass(PassEntry entry) {
            IrisPass pass = entry.pass;
            if (!entry.enabled) {
                entry.enabled = false;
                LOGGER.warn("Disabling Iris pass {} because its compute stage is unavailable", pass.name());
                return;
            }
            if (pass.graphics() == null || pass.shadow() && !pass.name().startsWith("shadowcomp")) return;
            try {
                if (!pass.finalPass()) entry.outputs = targets.validateOutputs(outputNames(pass.drawBuffers()));
                entry.pipeline = buildGraphicsPipeline(pass.graphics(),
                        com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX,
                        VertexFormat.Mode.TRIANGLES, false);
            } catch (RuntimeException | Error failure) {
                entry.enabled = false;
                LOGGER.warn("Disabling Iris pass {}: {}", pass.name(), failure.getMessage());
            }
        }

        private RenderPipeline gbufferPipeline(IrisGraphicsProgram program, VertexFormat format, VertexFormat.Mode mode) {
            PipelineKey key = new PipelineKey(program.program().name(), format, mode);
            RenderPipeline cached = gbufferPipelines.get(key);
            if (cached != null) return cached;
            try {
                RenderPipeline pipeline = buildGraphicsPipeline(program, format, mode, true);
                gbufferPipelines.put(key, pipeline);
                return pipeline;
            } catch (RuntimeException | Error failure) {
                LOGGER.error("Failed to prepare Iris gbuffer program {} for {}; using vanilla fallback",
                        program.program().name(), format, failure);
                return null;
            }
        }

        private RenderPipeline buildGraphicsPipeline(IrisGraphicsProgram program, VertexFormat format,
                                                     VertexFormat.Mode mode, boolean world) {
            String name = program.program().name();
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath("vulkanmod", "iris/" + name);
            ResourceLocation shader = ResourceLocation.fromNamespaceAndPath("minecraft", name);
            RenderPipeline shell = RenderPipeline.builder(location)
                    .withVertexShader(shader).withFragmentShader(shader)
                    .withVertexFormat(format, mode).build();
            ShaderSources sources = ShaderSources.load(shell, model.shaderPackView());
            List<String> extraSources = new ArrayList<>();
            if (sources.geometry() != null) extraSources.add(sources.geometry());
            if (sources.tessellationControl() != null) extraSources.add(sources.tessellationControl());
            if (sources.tessellationEvaluation() != null) extraSources.add(sources.tessellationEvaluation());
            IrisShaderReflection.Reflection reflection = IrisShaderReflection.reflect(sources.vertex(), sources.fragment(),
                    extraSources.toArray(String[]::new));
            Set<String> shadow = new HashSet<>();
            reflection.samplerTypes().forEach((samplerName, samplerType) -> {
                if (samplerType.endsWith("Shadow")) shadow.add(samplerName);
            });
            if (!shadow.isEmpty()) shadowSamplers.put(location, Set.copyOf(shadow));
            boolean translucent = world && (name.contains("entities_translucent")
                    || name.contains("particles_translucent") || name.contains("block_translucent")
                    || name.contains("water"));
            RenderPipeline.Builder builder = RenderPipeline.builder(location)
                    .withVertexShader(shader).withFragmentShader(shader)
                    .withVertexFormat(format, mode)
                    .withDepthTestFunction(world ? DepthTestFunction.LEQUAL_DEPTH_TEST : DepthTestFunction.NO_DEPTH_TEST)
                    .withDepthWrite(world && !translucent)
                    .withCull(world && !translucent && !name.contains("line") && !name.contains("sky") && !name.contains("cloud")
                            && !name.contains("particle") && !name.contains("weather"));
            if (sources.geometry() != null) builder.withGeometryShader(shader);
            if (sources.tessellationControl() != null) builder.withTessellationControlShader(shader);
            if (sources.tessellationEvaluation() != null) builder.withTessellationEvaluationShader(shader);
            reflection.uniforms().forEach((uniformName, type) -> {
                int length = reflection.uniformArrayLengths().getOrDefault(uniformName, 1);
                if (length > 1) builder.withUniformArray(uniformName, uniformType(type), length);
                else builder.withUniform(uniformName, uniformType(type));
            });
            reflection.samplers().forEach(sampler -> builder.withSampler(sampler,
                    reflection.samplerTypes().get(sampler), reflection.samplerArrayLengths().getOrDefault(sampler, 1)));
            reflection.storageBuffers().forEach(builder::withStorageBuffer);
            if (translucent) {
                builder.withBlend(new BlendFunction(GlStateManager.SourceFactor.SRC_ALPHA,
                        GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA));
            }
            RenderPipeline pipeline = builder.build();
            if (!device.preparePipeline(pipeline)) {
                GpuDevice.discardPipeline(pipeline);
                throw new IllegalStateException(device.getBackendName() + " rejected Iris pipeline " + location);
            }
            renderPipelines.add(pipeline);
            return pipeline;
        }

        private List<String> outputNames(List<Integer> drawBuffers) {
            return outputNames(drawBuffers, false);
        }

        private List<String> outputNames(List<Integer> drawBuffers, boolean shadow) {
            List<String> names = new ArrayList<>(drawBuffers.size());
            for (int index : drawBuffers) names.add((shadow ? "shadowcolor" : "colortex") + index);
            return names;
        }

        private static UniformType uniformType(String type) {
            return switch (type) {
                case "float" -> UniformType.FLOAT;
                case "int", "bool" -> UniformType.INT;
                case "vec2" -> UniformType.VEC2;
                case "vec3" -> UniformType.VEC3;
                case "vec4" -> UniformType.VEC4;
                case "mat4" -> UniformType.MAT4;
                default -> throw new IllegalArgumentException("Unsupported Iris uniform type " + type);
            };
        }

        @Override
        public void close() {
            RuntimeException failure = null;
            for (RenderPipeline pipeline : renderPipelines) {
                try { GpuDevice.discardPipeline(pipeline); } catch (RuntimeException exception) { failure = exception; }
            }
            for (ComputePipeline pipeline : computePipelines) {
                try { GpuDevice.discardComputePipeline(pipeline); } catch (RuntimeException exception) { failure = exception; }
            }
            try { bufferProvider.close(); } catch (RuntimeException exception) { failure = exception; }
            try { targets.close(); } catch (RuntimeException exception) { failure = exception; }
            nearestSampler.close();
            linearSampler.close();
            mipSampler.close();
            compareSampler.close();
            if (failure != null) throw failure;
        }

        private void closeQuietly() {
            try { close(); } catch (RuntimeException | Error failure) {
                LOGGER.warn("Failed to close Iris runtime resources", failure);
            }
        }

        private boolean isShadowSampler(RenderPipeline pipeline, String samplerName) {
            return shadowSamplers.getOrDefault(pipeline.location(), Set.of())
                    .contains(pipeline.samplerBaseName(samplerName));
        }

        private static int configuredMsaaSamples() {
            int samples = Integer.getInteger("vulkanmod.iris.msaa", 1);
            if (samples <= 0 || Integer.bitCount(samples) != 1) {
                LOGGER.warn("Invalid vulkanmod.iris.msaa={}; using single sample", samples);
                return 1;
            }
            return samples;
        }
    }

    private static final class PassEntry {
        private final IrisPass pass;
        private final List<ComputeEntry> compute;
        private boolean enabled = true;
        private List<String> outputs = List.of();
        private @Nullable RenderPipeline pipeline;

        private PassEntry(IrisPass pass, List<ComputeEntry> compute, boolean computeAvailable) {
            this.pass = pass;
            this.compute = List.copyOf(compute);
            this.enabled = computeAvailable;
        }
    }

    private static final class ComputeEntry {
        private final ShaderPackComputeProgram program;
        private final @Nullable ComputePipeline pipeline;
        private final boolean available;

        private ComputeEntry(ShaderPackComputeProgram program, @Nullable ComputePipeline pipeline, boolean available) {
            this.program = program;
            this.pipeline = pipeline;
            this.available = available;
        }
    }

    private record PipelineKey(String program, VertexFormat format, VertexFormat.Mode mode) {
    }
}
