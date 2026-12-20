package net.vulkanmod.render.chunk;

import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.dev.GraphParity;
import com.google.common.collect.Sets;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.Initializer;
import net.vulkanmod.dev.TerrainSurfaceSmokeHarness;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.mixin.access.LevelRendererAccessor;
import net.vulkanmod.mixin.texture.update.LightTextureAccessor;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.render.RenderManager;
import net.vulkanmod.render.chunk.buffer.DrawBuffers;
import net.vulkanmod.render.chunk.buffer.UploadManager;
import net.vulkanmod.interfaces.FrustumMixed;
import net.vulkanmod.render.chunk.graph.GraphInvalidations;
import net.vulkanmod.render.chunk.graph.GraphInvalidations.Reason;
import net.vulkanmod.render.chunk.build.RenderRegionBuilder;
import net.vulkanmod.render.chunk.build.task.TaskDispatcher;
import net.vulkanmod.render.chunk.build.task.ChunkTask;
import net.vulkanmod.render.chunk.graph.SectionGraph;
import net.vulkanmod.render.chunk.cull.ChunkCuller;
import net.vulkanmod.render.chunk.cull.TerrainView;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.model.StaticMeshCache;
import net.vulkanmod.config.SharedRenderSettings;
import net.vulkanmod.vulkan.VulkanChunkCuller;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.render.invalidation.ExternalVisualInvalidationService;
import net.vulkanmod.render.profiling.BuildTimeProfiler;
import net.vulkanmod.render.profiling.Profiler;
import net.vulkanmod.render.shaderpack.IrisPipelineRuntime;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.internal.scene.SceneManager;
import net.vulkanmod.internal.terrain.TerrainSurfaceCandidate;
import net.vulkanmod.internal.terrain.TerrainSurfaceManager;
import net.vulkanmod.internal.terrain.TerrainSurfaceSemantics;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.memory.buffer.IndirectBuffer;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.uniform.TerrainUniformScope;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

@SuppressWarnings({"all", "deprecation"})
public class WorldRenderer {
    private static WorldRenderer INSTANCE;
    private static final List<RenderType> SHADOW_TERRAIN_LAYERS = ShadowTerrainLayerPlan.names().stream()
            .map(WorldRenderer::shadowTerrainRenderType)
            .toList();

    public static WorldRenderer init(EntityRenderDispatcher entityRenderDispatcher,
                                     BlockEntityRenderDispatcher blockEntityRenderDispatcher,
                                     RenderBuffers renderBuffers) {
        if (INSTANCE != null) {
            return INSTANCE;
        }
        else {
            WorldRenderer renderer = new WorldRenderer(entityRenderDispatcher, blockEntityRenderDispatcher, renderBuffers);
            INSTANCE = renderer;
            SceneManager.INSTANCE.setFirstSubscriberCallback(renderer::requestSceneCapture);
            TerrainSurfaceManager.INSTANCE.setFirstSubscriberCallback(renderer::requestSceneCapture);
            return renderer;
        }
    }

    private final Minecraft minecraft;
    private ClientLevel level;
    private int renderDistance;
    private final RenderBuffers renderBuffers;

    private final EntityRenderDispatcher entityRenderDispatcher;
    private final BlockEntityRenderDispatcher blockEntityRenderDispatcher;

    private float partialTick;
    private Vec3 cameraPos;
    private int lastCameraSectionX;
    private int lastCameraSectionY;
    private int lastCameraSectionZ;
    private double lastCameraX;
    private double lastCameraY;
    private double lastCameraZ;
    private float lastCamRotX;
    private float lastCamRotY;

    private SectionGrid sectionGrid;

    private SectionGraph sectionGraph;
    private final TerrainView terrainView = new TerrainView();
    private static final boolean FOG_OCCLUSION = Boolean.parseBoolean(System.getProperty("vulkanmod.fogOcclusion", "true"));
    private static final boolean REUSE_GRAPH = Boolean.parseBoolean(System.getProperty("vulkanmod.sectionGraphReuse", "true"));
    private static final boolean GRAPH_PROJECTION = Boolean.parseBoolean(System.getProperty("vulkanmod.graphProjection", "true"));
    private static final boolean EXACT_VIEW = Boolean.getBoolean("vulkanmod.exactTerrainView");
    private final Matrix4f lastViewProjection = new Matrix4f();
    private final GraphInvalidations graphChanges = new GraphInvalidations(REUSE_GRAPH);
    private final Matrix4f lastProjection = new Matrix4f();
    private boolean lastSmartCull;
    private int lastCullingLimit;

    private final Set<BlockEntity> globalBlockEntities = Sets.newHashSet();

    private final TaskDispatcher taskDispatcher;
    private int directDrawFrames;

    private double xTransparentOld;
    private double yTransparentOld;
    private double zTransparentOld;

    private static final boolean CPU_INDIRECT = Boolean.getBoolean("vulkanmod.cpuIndirect");
    private int submittedLayers;
    private long indirectFrame = -1;
    IndirectBuffer[] indirectBuffers;
    private ChunkCuller chunkCuller;
    private boolean capturedFrustum;

    public RenderRegionBuilder renderRegionCache;

    private final List<Runnable> onAllChangedCallbacks = new ObjectArrayList<>();

    private WorldRenderer(EntityRenderDispatcher entityRenderDispatcher,
                          BlockEntityRenderDispatcher blockEntityRenderDispatcher,
                          RenderBuffers renderBuffers)
    {
        this.minecraft = Minecraft.getInstance();
        this.renderBuffers = renderBuffers;
        this.entityRenderDispatcher = entityRenderDispatcher;
        this.blockEntityRenderDispatcher = blockEntityRenderDispatcher;

        this.renderRegionCache = new RenderRegionBuilder();
        this.taskDispatcher = new TaskDispatcher();
        TerrainSurfaceManager.INSTANCE.setColumnProbe(this::probeTerrainColumn);

        ChunkTask.setTaskDispatcher(this.taskDispatcher);
        allocateIndirectBuffers();
        TerrainRenderType.updateMapping();

        RenderManager.getInstance().addResizeCallback(() -> {
            if (this.indirectBuffers.length != Renderer.getFramesNum())
                allocateIndirectBuffers();
        });
    }

    private void allocateIndirectBuffers() {
        if (chunkCuller != null) chunkCuller.close();
        if (Boolean.getBoolean("vulkanmod.gpuChunkCulling")) chunkCuller = new VulkanChunkCuller();
        if (this.indirectBuffers != null)
            Arrays.stream(this.indirectBuffers).forEach(Buffer::scheduleFree);

        indirectFrame = -1;
        this.indirectBuffers = new IndirectBuffer[Renderer.getFramesNum()];

        for (int i = 0; i < this.indirectBuffers.length; ++i) {
            this.indirectBuffers[i] = new IndirectBuffer(1000000, MemoryTypes.HOST_MEM);
        }
    }

    private void benchCallback() {
        BuildTimeProfiler.runBench(this.graphNeedsUpdate() || !this.taskDispatcher.isIdle());
    }

    public void setupRenderer(Camera camera, Frustum frustum, boolean isCapturedFrustum, boolean spectator) {
        if (this.capturedFrustum && !isCapturedFrustum) this.scheduleGraphUpdate();
        this.capturedFrustum = isCapturedFrustum;
        Profiler profiler = Profiler.getMainProfiler();
        profiler.push("Setup_Renderer");

        ProfilerFiller mcProfiler = this.minecraft.getProfiler();

        benchCallback();

        this.cameraPos = camera.getPosition();
        if (this.minecraft.options.getEffectiveRenderDistance() != this.renderDistance) {
            this.allChanged();
        }

        mcProfiler.push("camera");
        double cameraX = cameraPos.x();
        double cameraY = cameraPos.y();
        double cameraZ = cameraPos.z();
        int sectionX = SectionPos.posToSectionCoord(cameraX);
        int sectionY = SectionPos.posToSectionCoord(cameraY);
        int sectionZ = SectionPos.posToSectionCoord(cameraZ);

        profiler.push("reposition");
        if (this.lastCameraSectionX != sectionX || this.lastCameraSectionY != sectionY || this.lastCameraSectionZ != sectionZ) {
            graphChanges.request(Reason.CAMERA_SECTION);
            this.lastCameraSectionX = sectionX;
            this.lastCameraSectionY = sectionY;
            this.lastCameraSectionZ = sectionZ;
            this.taskDispatcher.moveCamera(sectionX, sectionY, sectionZ);
            this.sectionGrid.repositionCamera(cameraX, cameraZ);
        }
        profiler.pop();

        ExternalVisualInvalidationService.drain(this);
        double entityDistanceScaling = this.minecraft.options.entityDistanceScaling().get();
        Entity.setViewScale(Mth.clamp((double) this.renderDistance / 8.0D, 1.0D, 2.5D) * entityDistanceScaling);

        if (PerformanceProbe.active()) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    RenderSection near = sectionGrid.getSectionIfResident(sectionX + dx, sectionY, sectionZ + dz);
                    if (near != null && near.visibleIn(sectionGraph.getLastFrame()) && !near.isCompiled()) {
                        PerformanceProbe.count(PerformanceProbe.Count.NEAR_UNCOMPILED);
                    }
                }
            }
        }
        mcProfiler.popPush("cull");

        mcProfiler.popPush("update");

        float d_xRot = Math.abs(camera.getXRot() - this.lastCamRotX);
        float d_yRot = Math.abs(camera.getYRot() - this.lastCamRotY);
        if (!EXACT_VIEW && (d_xRot > 2.0f || d_yRot > 2.0f)) graphChanges.request(Reason.ROTATION);
        if (cameraX != lastCameraX || cameraY != lastCameraY || cameraZ != lastCameraZ) {
            graphChanges.request(Reason.TRANSLATION);
        }

        if (!isCapturedFrustum) {
            var viewFrustum = ((FrustumMixed) frustum).customFrustum();
            var projection = viewFrustum.projection();
            if (!lastProjection.equals(projection)) graphChanges.request(Reason.PROJECTION);
            if (EXACT_VIEW && !lastViewProjection.equals(viewFrustum.viewProjection())) {
                graphChanges.request(Reason.ROTATION);
            }
            boolean smartCull = sectionGraph.smartCull(camera, spectator);
            if (smartCull != lastSmartCull || lastCullingLimit != Initializer.CONFIG.advCulling) {
                graphChanges.request(Reason.CULL_MODE);
            }
            boolean traverse = graphChanges.needsTraversal();
            // During a continuous turn the frontier changes near the root. Keep the normal
            // rotation threshold and full traversal unless measuring exact per-view updates.
            boolean resume = GRAPH_PROJECTION && graphChanges.canResume(EXACT_VIEW);
            graphChanges.consume();
            if (traverse) {
                lastProjection.set(projection);
                if (EXACT_VIEW) lastViewProjection.set(viewFrustum.viewProjection());
                lastSmartCull = smartCull;
                lastCullingLimit = Initializer.CONFIG.advCulling;
                this.lastCameraX = cameraX;
                this.lastCameraY = cameraY;
                this.lastCameraZ = cameraZ;
                this.lastCamRotX = camera.getXRot();
                this.lastCamRotY = camera.getYRot();

                this.sectionGraph.update(camera, frustum, smartCull, resume);
                this.directDrawFrames = Math.max(this.directDrawFrames, 3);
                if (GraphParity.ENABLED && resume) GraphParity.verifyPrepared(sectionGraph, camera, smartCull);
            } else if (GraphParity.ENABLED) {
                GraphParity.verify(sectionGraph, camera, frustum, smartCull);
            }
            this.sectionGraph.resumeReadyRebuilds();
        }

        // Multiple views can record into the same frame slot. Append until its fence retires.
        long frame = Renderer.getInstance().getFrameSerial();
        if (indirectFrame != frame) {
            indirectFrame = frame;
            submittedLayers = 0;
        }
        if (this.directDrawFrames > 0) {
            this.directDrawFrames--;
        }

        mcProfiler.pop();
        profiler.pop();
    }

    public void uploadSections() {
        ProfilerFiller mcProfiler = this.minecraft.getProfiler();
        mcProfiler.push("upload");

        Profiler profiler = Profiler.getMainProfiler();
        profiler.push("Uploads");

        try {
            applySectionUpdates(this.taskDispatcher);
        } catch (Exception e) {
            Initializer.LOGGER.error(e.getMessage());
            allChanged();
        }

        TerrainSurfaceSmokeHarness.onUploadFrame(Renderer.getInstance().getFrameSerial());

        profiler.pop();

        mcProfiler.pop();
    }

    void applySectionUpdates(TaskDispatcher dispatcher) {
        dispatcher.updateSections(graphChanges);
        if (graphChanges.has(Reason.DRAW_DATA)) {
            this.directDrawFrames = Math.max(this.directDrawFrames, 3);
        }
    }

    public boolean isSectionCompiled(BlockPos blockPos) {
        RenderSection renderSection = this.sectionGrid.getSectionAtBlockPos(blockPos);
        return renderSection != null && renderSection.isCompiled();
    }

    public void allChanged() {
        StaticMeshCache.clear();
        if (this.level != null) {
            this.taskDispatcher.endGeneration();
            this.level.clearTintCaches();

            this.renderRegionCache.clear();
            net.vulkanmod.integration.runtime.RenderIntegrations.worldChanged(true);
            this.taskDispatcher.createThreads(net.vulkanmod.config.SharedRenderSettings.builderThreads());

            this.graphChanges.reset();
            this.directDrawFrames = Math.max(this.directDrawFrames, 3);

            this.renderDistance = this.minecraft.options.getEffectiveRenderDistance();
            ChunkStatusMap.INSTANCE.updateDistance(this.renderDistance);
            if (this.sectionGrid != null) {
                for (RenderSection section : this.sectionGrid.sections) {
                    section.cancelTasks();
                    SceneManager.INSTANCE.invalidate(section.sceneKey(), section.sceneGeneration());
                }
                this.sectionGrid.freeAllBuffers();
            }

            synchronized (this.globalBlockEntities) {
                this.globalBlockEntities.clear();
            }

            this.sectionGrid = new SectionGrid(this.level, this.renderDistance);
            this.sectionGraph = new SectionGraph(this.level, this.sectionGrid, this.taskDispatcher);

            this.onAllChangedCallbacks.forEach(Runnable::run);

            Entity entity = this.minecraft.getCameraEntity();
            if (entity != null) {
                this.sectionGrid.repositionCamera(entity.getX(), entity.getZ());
            }

        }
    }

    private void requestSceneCapture() {
        if (this.level == null) {
            return;
        }
        this.minecraft.execute(() -> {
            if (this.level != null) {
                this.allChanged();
            }
        });
    }

    public void setLevel(@Nullable ClientLevel level) {
        StaticMeshCache.clear();
        this.taskDispatcher.endGeneration();
        this.lastCameraX = Float.MIN_VALUE;
        this.lastCameraY = Float.MIN_VALUE;
        this.lastCameraZ = Float.MIN_VALUE;
        this.lastCameraSectionX = Integer.MIN_VALUE;
        this.lastCameraSectionY = Integer.MIN_VALUE;
        this.lastCameraSectionZ = Integer.MIN_VALUE;

//        this.entityRenderDispatcher.setLevel(level);
        this.level = level;
        if (level == null) net.vulkanmod.integration.runtime.RenderIntegrations.worldChanged(false);
        TerrainSurfaceManager.INSTANCE.setColumnProbe(this::probeTerrainColumn);
        ExternalVisualInvalidationService.onWorldChanged(level);
        ChunkStatusMap.createInstance(renderDistance);
        if (level != null) {
            TerrainSurfaceManager.INSTANCE.beginWorld(level.dimension().location().toString());
            TerrainSurfaceSmokeHarness.install();
            SceneManager.INSTANCE.beginWorld(level.dimension().location().toString());
            this.allChanged();
        } else {
            TerrainSurfaceManager.INSTANCE.resetWorld();
            TerrainSurfaceSmokeHarness.shutdown();
            SceneManager.INSTANCE.resetWorld();
            if (this.sectionGrid != null) {
                for (RenderSection section : this.sectionGrid.sections) {
                    section.cancelTasks();
                    SceneManager.INSTANCE.invalidate(section.sceneKey(), section.sceneGeneration());
                }
                this.sectionGrid.freeAllBuffers();
                this.sectionGrid = null;
                this.sectionGraph = null;
            }

            this.graphChanges.reset();
            this.directDrawFrames = Math.max(this.directDrawFrames, 3);
        }

    }

    public void addOnAllChangedCallback(Runnable runnable) {
        this.onAllChangedCallbacks.add(runnable);
    }

    public void clearOnAllChangedCallbacks() {
        this.onAllChangedCallbacks.clear();
    }

    public void updateGlobalBlockEntities(Collection<BlockEntity> toRemove, Collection<BlockEntity> toAdd) {
        synchronized (this.globalBlockEntities) {
            this.globalBlockEntities.removeAll(toRemove);
            this.globalBlockEntities.addAll(toAdd);
        }
    }

    public void renderSectionLayer(TerrainRenderType renderType, double camX, double camY, double camZ, Matrix4f modelView, Matrix4f projection) {
        renderSectionLayer(renderType, camX, camY, camZ, modelView, projection, PipelineManager::getTerrainShader, true);
    }

    public void renderSectionLayer(TerrainRenderType renderType, double camX, double camY, double camZ,
                                   Matrix4f modelView, Matrix4f projection,
                                   Function<TerrainRenderType, GraphicsPipeline> shaderGetter,
                                   boolean rebindMainTarget) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.TERRAIN_SETUP);
        int perfGpu = PerformanceProbe.ENABLED ? PerformanceProbe.gpuStart("terrain_" + renderType) : -1;
        try {

        if (rebindMainTarget) {
            Renderer.getInstance().getMainPass().rebindMainTarget();
        }

        this.sortTranslucentSections(camX, camY, camZ);

        // Match the view used by the area origin push constants, including secondary views.
        Vec3 view = cameraPos != null && cameraPos.x == camX && cameraPos.y == camY && cameraPos.z == camZ
                ? cameraPos : new Vec3(camX, camY, camZ);

        ProfilerFiller mcProfiler = this.minecraft.getProfiler();
        mcProfiler.push("render_" + renderType);

        final boolean isTranslucent = renderType == TerrainRenderType.TRANSLUCENT
                || renderType == TerrainRenderType.WATER;
        final boolean indirectDraw = this.shouldUseIndirectDraw();
        final boolean directional = !isTranslucent && SharedRenderSettings.backFaceCulling();
        Set<TerrainRenderType> allowedRenderTypes = Initializer.CONFIG.uniqueOpaqueLayer
                ? TerrainRenderType.COMPACT_RENDER_TYPES : TerrainRenderType.SEMI_COMPACT_RENDER_TYPES;
        ChunkCuller.Batch gpuBatch = null;
        int layerBit = 1 << renderType.ordinal();
        boolean mainOpaque = rebindMainTarget && !capturedFrustum && !isTranslucent
                && allowedRenderTypes.contains(renderType) && !net.vulkanmod.dev.IceWaterProbe.ACTIVE;
        boolean firstView = mainOpaque && (submittedLayers & layerBit) == 0;
        if (mainOpaque) submittedLayers |= layerBit;
        if (mainOpaque && !firstView) PerformanceProbe.count(PerformanceProbe.Count.INDIRECT_VIEW);
        boolean cpuTrial = CPU_INDIRECT && firstView && chunkCuller == null && Initializer.CONFIG.indirectDraw
                && DeviceManager.device.isDrawIndirectSupported() && indirectFrame == Renderer.getInstance().getFrameSerial();
        if (chunkCuller != null && Initializer.CONFIG.indirectDraw && firstView) {
            gpuBatch = chunkCuller.prepare(sectionGraph, view, renderType, directional);
        }

        if (!isTranslucent) {
            GlStateManager._disableBlend();
        } else {
            GlStateManager._enableBlend();
            VRenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }

        GraphicsPipeline pipeline = shaderGetter.apply(renderType);
        if (!PipelineManager.terrainEncoding().format().equals(pipeline.getVertexFormat())) {
            throw new IllegalStateException("Terrain pipeline input differs from the startup layout");
        }
        VRenderSystem.enableCull();
        VRenderSystem.depthFunc(GL11.GL_LEQUAL);

        GlStateManager._enableDepthTest();
        boolean depthWrite = !isTranslucent;
        GlStateManager._depthMask(depthWrite);

        GlStateManager._colorMask(true, true, true, true);
        GlStateManager._disablePolygonOffset();
        VRenderSystem.setPolygonModeGL(GL11.GL_FILL);

        VRenderSystem.applyMVP(modelView, projection);
        VRenderSystem.setPrimitiveTopologyGL(GL11.GL_TRIANGLES);

        // Merged layers still delimit uploads and restore the GL state above. They have
        // no geometry or descriptor consumers in the built-in renderer.
        if (!allowedRenderTypes.contains(renderType) && PipelineManager.isBuiltinTerrainShader(pipeline)) {
            if (renderType == TerrainRenderType.CUTOUT || renderType == TerrainRenderType.TRIPWIRE) {
                indirectBuffers[Renderer.getCurrentFrame()].submitUploads();
            }
            mcProfiler.pop();
            return;
        }

        Renderer renderer = Renderer.getInstance();
        renderer.bindGraphicsPipeline(pipeline);

        TextureManager textureManager = Minecraft.getInstance().getTextureManager();
        AbstractTexture blockAtlasTexture = textureManager.getTexture(TextureAtlas.LOCATION_BLOCKS);
        blockAtlasTexture.setFilter(false, true);
        RenderSystem.setShaderTexture(0, blockAtlasTexture.getId());
        VkGlTexture atlasTexture = VkGlTexture.getTexture(blockAtlasTexture.getId());
        if (atlasTexture != null && atlasTexture.getVulkanImage() != null) {
            VTextureSelector.bindTexture(0, atlasTexture.getVulkanImage());
        }

        var lightTexture = Minecraft.getInstance().gameRenderer.lightTexture();
        lightTexture.turnOnLightLayer();
        DynamicTexture dynamicLightTexture = ((LightTextureAccessor) lightTexture).vulkanmod$getLightTexture();
        if (dynamicLightTexture != null) {
            VkGlTexture vkLightTexture = VkGlTexture.getTexture(dynamicLightTexture.getId());
            if (vkLightTexture != null && vkLightTexture.getVulkanImage() != null) {
                VTextureSelector.bindTexture(2, vkLightTexture.getVulkanImage());
            }
        }

        VTextureSelector.bindShaderTextures(pipeline);

        int currentFrame = Renderer.getCurrentFrame();
        if (allowedRenderTypes.contains(renderType)) {
            renderType.setCutoutUniform();

            boolean builtin = PipelineManager.isBuiltinTerrainShader(pipeline);
            boolean filterDraws = builtin && rebindMainTarget && !capturedFrustum && chunkCuller == null
                    && PipelineManager.terrainEncoding() == TerrainGeometryEncoding.COMPACT_SHORT_XYZ
                    && !net.vulkanmod.dev.IceWaterProbe.ACTIVE;
            if (filterDraws) terrainView.update(modelView, projection, view, terrainFogRadius());
            boolean layerConstants = builtin && pipeline.getBuffers().isEmpty();
            boolean layerBound = false;
            boolean reuseUniforms = builtin && !layerConstants;
            boolean measureCutout = PerformanceProbe.ENABLED && firstView && renderType == TerrainRenderType.CUTOUT_MIPPED;
            if (measureCutout) PerformanceProbe.beginCutout();
            if (reuseUniforms) TerrainUniformScope.begin();
            try {
                for (Iterator<ChunkArea> iterator = this.sectionGraph.getChunkAreaQueue().iterator(isTranslucent); iterator.hasNext(); ) {
                    ChunkArea chunkArea = iterator.next();
                    var queue = chunkArea.sectionQueue;
                    DrawBuffers drawBuffers = chunkArea.drawBuffers;
                    if (drawBuffers.getAreaBuffer(renderType) == null || queue.size() == 0) continue;
                    if (filterDraws) {
                        queue = drawBuffers.visibleSections(queue, renderType, terrainView);
                        if (queue.size() == 0) continue;
                    }

                    boolean useSides = drawBuffers.usesSideIndices(renderType, directional);
                    if (useSides && gpuBatch == null) drawBuffers.prepareSideDraws(queue, view);
                    if (layerConstants && !layerBound) {
                        renderer.uploadAndBindUBOs(pipeline);
                        renderer.pushConstants(pipeline);
                        layerBound = true;
                    }
                    drawBuffers.bindBuffers(Renderer.getCommandBuffer(), pipeline, renderType, camX, camY, camZ, useSides);
                    if (!layerConstants) renderer.uploadAndBindUBOs(pipeline);

                    if (gpuBatch != null && drawBuffers.opaqueBindingMatches(renderType))
                        gpuBatch.draw(chunkArea.index);
                    else if (cpuTrial) {
                        if (!drawBuffers.tryReadyIndirect(view, indirectBuffers[currentFrame], queue, renderType)) {
                            drawBuffers.buildDrawBatchesDirect(view, queue, renderType);
                        }
                    } else if (indirectDraw)
                        drawBuffers.buildDrawBatchesIndirect(view, indirectBuffers[currentFrame], queue, renderType);
                    else
                        drawBuffers.buildDrawBatchesDirect(view, queue, renderType);
                }
            } finally {
                if (measureCutout) PerformanceProbe.endCutout(false);
                if (reuseUniforms) TerrainUniformScope.end();
            }
        }

        if (renderType == TerrainRenderType.CUTOUT || renderType == TerrainRenderType.TRIPWIRE) {
            indirectBuffers[currentFrame].submitUploads();
//            uniformBuffers.submitUploads();
        }

        // Need to reset push constants in case the pipeline will still be used for rendering
        if (!indirectDraw && gpuBatch == null) {
            VRenderSystem.setModelOffset(0, 0, 0);
            renderer.pushConstants(pipeline);
        }

        mcProfiler.pop();
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.TERRAIN_SETUP, perfStart);
            PerformanceProbe.gpuStop(perfGpu);
        }
    }

    private static float terrainFogRadius() {
        var fog = VRenderSystem.getFogData();
        if (!FOG_OCCLUSION || fog == null || VRenderSystem.isGuiRenderPass()
                || VRenderSystem.getShaderFogColor().getFloat(12) != 1.0f
                || !(fog.renderDistanceEnd > fog.renderDistanceStart) || !(fog.renderDistanceEnd > 0)) {
            return Float.POSITIVE_INFINITY;
        }
        return fog.renderDistanceEnd + 0.5f;
    }

    private boolean shouldUseIndirectDraw() {
        PerformanceProbe.Count reason;
        if (!Initializer.CONFIG.indirectDraw) reason = PerformanceProbe.Count.INDIRECT_DISABLED;
        else if (!DeviceManager.device.isDrawIndirectSupported()) reason = PerformanceProbe.Count.INDIRECT_UNSUPPORTED;
        else if (this.directDrawFrames > 0) reason = PerformanceProbe.Count.INDIRECT_COOLDOWN;
        else if (this.graphNeedsUpdate()) reason = PerformanceProbe.Count.INDIRECT_GRAPH;
        else if (UploadManager.INSTANCE.hasPendingUploads()) reason = PerformanceProbe.Count.INDIRECT_UPLOAD;
        else if (this.taskDispatcher.hasPendingWork()) reason = PerformanceProbe.Count.INDIRECT_TASKS;
        else return true;
        PerformanceProbe.count(reason);
        return false;
    }

    private void sortTranslucentSections(double camX, double camY, double camZ) {
        ProfilerFiller mcProfiler = this.minecraft.getProfiler();
        mcProfiler.push("translucent_sort");
        double d0 = camX - this.xTransparentOld;
        double d1 = camY - this.yTransparentOld;
        double d2 = camZ - this.zTransparentOld;
        if (d0 * d0 + d1 * d1 + d2 * d2 > 2.0D) {
            this.xTransparentOld = camX;
            this.yTransparentOld = camY;
            this.zTransparentOld = camZ;
            int j = 0;

            Iterator<RenderSection> iterator = this.sectionGraph.getSectionQueue().iterator(false);

            while (iterator.hasNext() && j < 200) {
                RenderSection section = iterator.next();
                section.resortTransparency(this.taskDispatcher);

                if (!section.isCompletelyEmpty()) {
                    ++j;
                }
            }
        }

        mcProfiler.pop();
    }

    static List<RenderType> shadowTerrainLayers() {
        return SHADOW_TERRAIN_LAYERS;
    }

    private static RenderType shadowTerrainRenderType(String name) {
        return switch (name) {
            case "solid" -> RenderType.solid();
            case "cutout_mipped" -> RenderType.cutoutMipped();
            case "cutout" -> RenderType.cutout();
            default -> throw new IllegalArgumentException("Unknown shadow terrain layer " + name);
        };
    }

    /**
     * Replays vanilla's visible opaque terrain while Iris routes the vertex-buffer draws into the shadow target.
     * Translucent terrain and tripwire are deliberately excluded.
     */
    public boolean renderShadowTerrain(Matrix4f modelView, Matrix4f projection,
                                       double camX, double camY, double camZ) {
        if (this.level == null || this.sectionGraph == null
                || this.sectionGraph.getSectionQueue().size() == 0
                || !IrisPipelineRuntime.getInstance().isShadowActive()) {
            return false;
        }
        if (!(this.minecraft.levelRenderer instanceof LevelRendererAccessor levelRenderer)) {
            return false;
        }

        PoseStack poseStack = new PoseStack();
        poseStack.last().pose().set(modelView);
        poseStack.last().normal().identity();

        ShaderInstance previousShader = RenderSystem.getShader();
        Matrix4f previousModelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        Matrix4f previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting previousSorting = RenderSystem.getVertexSorting();
        PoseStack renderSystemModelView = RenderSystem.getModelViewStack();
        renderSystemModelView.pushPose();
        renderSystemModelView.last().pose().set(modelView);
        renderSystemModelView.last().normal().identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f(projection), VertexSorting.ORTHOGRAPHIC_Z);
        VRenderSystem.applyMVP(modelView, projection);

        boolean submitted = false;
        try {
            for (RenderType renderType : SHADOW_TERRAIN_LAYERS) {
                if (!IrisPipelineRuntime.getInstance().isShadowActive()) {
                    break;
                }
                RenderSystem.setShader(() -> shadowTerrainShader(renderType));
                levelRenderer.vulkanmod$invokeRenderChunkLayer(renderType, poseStack, camX, camY, camZ, projection);
                submitted = true;
            }
            return submitted;
        } finally {
            RenderSystem.setShader(() -> previousShader);
            renderSystemModelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, previousSorting);
            VRenderSystem.applyMVP(previousModelView, previousProjection);
        }
    }

    private static ShaderInstance shadowTerrainShader(RenderType renderType) {
        if (renderType == RenderType.solid()) {
            return GameRenderer.getRendertypeSolidShader();
        }
        if (renderType == RenderType.cutoutMipped()) {
            return GameRenderer.getRendertypeCutoutMippedShader();
        }
        return GameRenderer.getRendertypeCutoutShader();
    }

    /** Render the entity category of a renderer-owned shadow depth pass. */
    public void renderShadowEntities(double camX, double camY, double camZ,
                                     Matrix4f modelView, Matrix4f projection,
                                     boolean playerOnly,
                                     float renderDistanceMultiplier,
                                     float entityShadowDistanceMultiplier,
                                     float shadowDistance) {
        if (this.level == null) {
            return;
        }

        MultiBufferSource.BufferSource bufferSource = this.renderBuffers.bufferSource();
        Frustum shadowFrustum = new Frustum(new Matrix4f(modelView), new Matrix4f(projection));
        shadowFrustum.prepare(camX, camY, camZ);
        boolean useTerrainShadowFrustum = entityShadowDistanceMultiplier == 1.0f
                || entityShadowDistanceMultiplier < 0.0f;
        if (!useTerrainShadowFrustum) {
            shadowFrustum = new EntityShadowCullingFrustum(
                    shadowDistance, renderDistanceMultiplier * entityShadowDistanceMultiplier);
            shadowFrustum.prepare(camX, camY, camZ);
        }
        PoseStack poseStack = new PoseStack();
        poseStack.last().pose().set(modelView);

        Matrix4f previousModelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        Matrix4f previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting previousSorting = RenderSystem.getVertexSorting();
        PoseStack renderSystemModelView = RenderSystem.getModelViewStack();
        renderSystemModelView.pushPose();
        renderSystemModelView.last().pose().set(modelView);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f(projection), VertexSorting.ORTHOGRAPHIC_Z);
        VRenderSystem.applyMVP(modelView, projection);

        try {
            List<Entity> entities = new ArrayList<>();
            if (playerOnly) {
                Entity player = this.minecraft.player;
                if (player != null && !player.isSpectator()
                        && this.entityRenderDispatcher.shouldRender(player, shadowFrustum, camX, camY, camZ)) {
                    entities.addAll(player.getPassengers());
                    if (player.getVehicle() != null) {
                        entities.add(player.getVehicle());
                    }
                    entities.add(player);
                }
            } else {
                for (Entity entity : this.level.entitiesForRendering()) {
                    if (entity.isSpectator()
                            || !this.entityRenderDispatcher.shouldRender(entity, shadowFrustum, camX, camY, camZ)) {
                        continue;
                    }
                    entities.add(entity);
                }
            }
            entities.sort(Comparator.comparingInt(entity -> entity.getType().hashCode()));
            int rendered = 0;
            for (Entity entity : entities) {
                this.entityRenderDispatcher.render(entity, camX, camY, camZ, entity.getYRot(), this.partialTick,
                        poseStack, bufferSource, 0x00F000F0);
                rendered++;
            }
        } finally {
            renderSystemModelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, previousSorting);
            VRenderSystem.applyMVP(previousModelView, previousProjection);
        }
    }

    /** Render visible block entities into a renderer-owned shadow depth pass. */
    public void renderShadowBlockEntities(double camX, double camY, double camZ,
                                          boolean allBlockEntities,
                                          Matrix4f modelView, Matrix4f projection,
                                          float renderDistanceMultiplier,
                                          float entityShadowDistanceMultiplier,
                                          float shadowDistance) {
        if (this.level == null || this.sectionGraph == null) {
            return;
        }

        MultiBufferSource.BufferSource bufferSource = this.renderBuffers.bufferSource();
        Frustum shadowFrustum = new Frustum(new Matrix4f(modelView), new Matrix4f(projection));
        shadowFrustum.prepare(camX, camY, camZ);
        boolean useTerrainShadowFrustum = entityShadowDistanceMultiplier == 1.0f
                || entityShadowDistanceMultiplier < 0.0f;
        if (!useTerrainShadowFrustum) {
            shadowFrustum = new EntityShadowCullingFrustum(
                    shadowDistance, renderDistanceMultiplier * entityShadowDistanceMultiplier);
            shadowFrustum.prepare(camX, camY, camZ);
        }
        PoseStack poseStack = new PoseStack();
        poseStack.last().pose().set(modelView);

        Matrix4f previousModelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        Matrix4f previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting previousSorting = RenderSystem.getVertexSorting();
        PoseStack renderSystemModelView = RenderSystem.getModelViewStack();
        renderSystemModelView.pushPose();
        renderSystemModelView.last().pose().set(modelView);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f(projection), VertexSorting.ORTHOGRAPHIC_Z);
        VRenderSystem.applyMVP(modelView, projection);

        try {
            Set<BlockEntity> candidates = Collections.newSetFromMap(new IdentityHashMap<>());
            for (RenderSection renderSection : this.sectionGraph.getBlockEntitiesSections()) {
                candidates.addAll(renderSection.getCompiledSection().getBlockEntities());
            }
            synchronized (this.globalBlockEntities) {
                candidates.addAll(this.globalBlockEntities);
            }
            int rendered = 0;
            for (BlockEntity blockEntity : candidates) {
                if (blockEntity.isRemoved() || !allBlockEntities
                        && blockEntity.getBlockState().getLightEmission() == 0) {
                    continue;
                }
                BlockPos blockPos = blockEntity.getBlockPos();
                if (this.level.getBlockEntity(blockPos) != blockEntity
                        || !shadowFrustum.isVisible(new AABB(blockPos))) {
                    continue;
                }

                poseStack.pushPose();
                poseStack.translate(blockPos.getX() - camX, blockPos.getY() - camY, blockPos.getZ() - camZ);
                try {
                    this.blockEntityRenderDispatcher.render(blockEntity, this.partialTick, poseStack, bufferSource);
                    rendered++;
                } finally {
                    poseStack.popPose();
                }
            }
        } finally {
            renderSystemModelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, previousSorting);
            VRenderSystem.applyMVP(previousModelView, previousProjection);
        }
    }

    public void flushShadowBuffers() {
        this.renderBuffers.bufferSource().endBatch();
    }

    private static final class EntityShadowCullingFrustum extends Frustum {
        private final double maxDistanceSquared;
        private double camX;
        private double camY;
        private double camZ;

        private EntityShadowCullingFrustum(float shadowDistance, float renderDistanceMultiplier) {
            super(new Matrix4f(), new Matrix4f());
            this.maxDistanceSquared = renderDistanceMultiplier < 0.0f
                    ? -1.0 : Math.pow(shadowDistance * renderDistanceMultiplier, 2.0);
        }

        @Override
        public void prepare(double camX, double camY, double camZ) {
            this.camX = camX;
            this.camY = camY;
            this.camZ = camZ;
        }

        @Override
        public boolean isVisible(AABB bounds) {
            if (this.maxDistanceSquared < 0.0) {
                return true;
            }
            double dx = Math.max(bounds.minX - this.camX, Math.max(0.0, this.camX - bounds.maxX));
            double dy = Math.max(bounds.minY - this.camY, Math.max(0.0, this.camY - bounds.maxY));
            double dz = Math.max(bounds.minZ - this.camZ, Math.max(0.0, this.camZ - bounds.maxZ));
            return dx * dx + dy * dy + dz * dz <= this.maxDistanceSquared;
        }
    }

    public void renderBlockEntities(PoseStack poseStack, Vec3 cameraPos,
                                    Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress) {
        Profiler profiler = Profiler.getMainProfiler();
        profiler.pop();
        profiler.push("Block-entities");

        double camX = cameraPos.x();
        double camY = cameraPos.y();
        double camZ = cameraPos.z();
        MultiBufferSource.BufferSource bufferSource = this.renderBuffers.bufferSource();
        boolean cullEnabled = VRenderSystem.cull;

        net.vulkanmod.integration.runtime.RenderIntegrations.firstFrame();
        long entityStart = PerformanceProbe.start(PerformanceProbe.Cpu.STATIC_MESH_DRAW);
        try {
            VRenderSystem.disableCull();

            for (RenderSection renderSection : this.sectionGraph.getBlockEntitiesSections()) {
                List<BlockEntity> list = renderSection.getCompiledSection().getBlockEntities();
                if (!list.isEmpty()) {
                    for (BlockEntity blockEntity : list) {
                        BlockPos blockPos = blockEntity.getBlockPos();
                        BlockEntity currentBlockEntity = this.level.getBlockEntity(blockPos);
                        boolean currentIdentityMatch = currentBlockEntity == blockEntity;
                        if (blockEntity.isRemoved() || !currentIdentityMatch) {
                            ExternalVisualInvalidationService.recordStaleBlockEntityRenderAttempt(
                                    this.level, blockEntity, currentIdentityMatch);
                            continue;
                        }
                        poseStack.pushPose();
                        poseStack.translate(blockPos.getX() - camX, blockPos.getY() - camY, blockPos.getZ() - camZ);
                        try {
                            if (StaticMeshCache.ENABLED) {
                                StaticMeshCache.begin(blockEntityRenderDispatcher.getRenderer(blockEntity), blockEntity,
                                        destructionProgress.containsKey(blockPos.asLong()));
                            }
                            this.blockEntityRenderDispatcher.render(blockEntity, this.partialTick, poseStack, bufferSource);
                        } finally {
                            if (StaticMeshCache.ENABLED) StaticMeshCache.end();
                            poseStack.popPose();
                        }
                    }
                }
            }

            Iterator<BlockEntity> iterator = this.globalBlockEntities.iterator();

            while (iterator.hasNext()) {
                BlockEntity blockEntity2 = iterator.next();
                BlockPos blockPos = blockEntity2.getBlockPos();
                BlockEntity currentBlockEntity = this.level.getBlockEntity(blockPos);
                if (blockEntity2.isRemoved() || currentBlockEntity != blockEntity2) {
                    if (!blockEntity2.isRemoved()) {
                        ExternalVisualInvalidationService.recordStaleBlockEntityRenderAttempt(
                                this.level, blockEntity2, currentBlockEntity == blockEntity2);
                    }
                    iterator.remove();
                } else {
                    poseStack.pushPose();
                    poseStack.translate(blockPos.getX() - camX, blockPos.getY() - camY, blockPos.getZ() - camZ);
                    try {
                        this.blockEntityRenderDispatcher.render(blockEntity2, this.partialTick, poseStack, bufferSource);
                    } finally {
                        poseStack.popPose();
                    }
                }
            }
            bufferSource.endBatch();
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.STATIC_MESH_DRAW, entityStart);
            if (cullEnabled) VRenderSystem.enableCull(); else VRenderSystem.disableCull();
        }
    }

    public void setPartialTick(float partialTick) {
        this.partialTick = partialTick;
    }

    public void scheduleGraphUpdate() {
        graphChanges.request(Reason.EXTERNAL);
    }

    void sectionDirtied(RenderSection section) {
        graphChanges.request(Reason.DIRTY);
        if (REUSE_GRAPH && sectionGraph != null) sectionGraph.queueDirtySection(section);
    }

    public boolean graphNeedsUpdate() {
        return graphChanges.needsTraversal() || graphChanges.has(Reason.DIRTY);
    }

    public int getVisibleSectionsCount() {
        return this.sectionGraph == null ? 0 : this.sectionGraph.getSectionQueue().size();
    }

    public void setSectionDirty(int x, int y, int z, boolean flag) {
        if (this.sectionGrid != null) {
            this.sectionGrid.setDirty(x, y, z, flag);
            this.renderRegionCache.remove(x, z);
            this.taskDispatcher.removeRegionCache(x, z);
        }
    }

    public boolean setSectionDirtyIfResident(int x, int y, int z, boolean flag) {
        if (this.sectionGrid == null) {
            return false;
        }
        RenderSection target = this.sectionGrid.getSectionIfResident(x, y, z);
        if (target == null) {
            return false;
        }
        target.setDirty(flag);
        this.scheduleGraphUpdate();
        this.renderRegionCache.remove(x, z);
        this.taskDispatcher.removeRegionCache(x, z);
        return true;
    }

    public SectionGrid getSectionGrid() {
        return this.sectionGrid;
    }

    public ChunkAreaManager getChunkAreaManager() {
        if (this.sectionGrid == null)
            return null;
        return this.sectionGrid.chunkAreaManager;
    }

    public TaskDispatcher getTaskDispatcher() {
        return taskDispatcher;
    }

    public long getLastFrame() {
        return this.sectionGraph.getLastFrame();
    }

    public int getRenderDistance() {
        return this.renderDistance;
    }

    public String getChunkStatistics() {
        if (this.sectionGraph == null) {
            return null;
        }

        return this.sectionGraph.getStatistics();
    }

    public void retireChunkCulling(int slot) {
        if (chunkCuller != null) chunkCuller.retire(slot);
        indirectBuffers[slot].reset();
    }

    public void cleanUp() {
        StaticMeshCache.clear();
        if (chunkCuller != null) chunkCuller.close();
        TerrainSurfaceSmokeHarness.shutdown();
        TerrainSurfaceManager.INSTANCE.resetWorld();
        SceneManager.INSTANCE.resetWorld();
        if (indirectBuffers != null)
            Arrays.stream(indirectBuffers).forEach(Buffer::scheduleFree);
    }

    public static WorldRenderer getInstance() {
        return INSTANCE;
    }

    public static ClientLevel getLevel() {
        return INSTANCE.level;
    }

    public static Vec3 getCameraPos() {
        return INSTANCE.cameraPos;
    }

    private TerrainSurfaceCandidate probeTerrainColumn(
            net.vulkanmod.api.terrain.TerrainSurfaceChunkKey chunk,
            int localX, int localZ, int maxYExclusive) {
        ClientLevel activeLevel = this.level;
        if (activeLevel == null
                || !activeLevel.dimension().location().toString().equals(chunk.dimensionId())) {
            return TerrainSurfaceCandidate.EMPTY;
        }

        int blockX = (chunk.chunkX() << 4) + localX;
        int blockZ = (chunk.chunkZ() << 4) + localZ;
        int probes = 0;
        int startY = Math.min(maxYExclusive - 1, activeLevel.getMaxBuildHeight() - 1);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(blockX, startY, blockZ);
        for (int y = startY; y >= activeLevel.getMinBuildHeight(); y--) {
            pos.setY(y);
            BlockState state = activeLevel.getBlockState(pos);
            FluidState fluid = state.getFluidState();
            probes++;
            if (!TerrainSurfaceSemantics.isCandidate(state, fluid)) {
                continue;
            }
            int biomeId = activeLevel.registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                    .getId(activeLevel.getBiome(pos).value());
            return TerrainSurfaceCandidate.present(
                    y,
                    net.minecraft.world.level.block.Block.getId(state),
                    biomeId,
                    TerrainSurfaceSemantics.packedLight(activeLevel, pos),
                    TerrainSurfaceSemantics.flags(state, fluid),
                    y >> 4,
                    probes);
        }
        return TerrainSurfaceCandidate.empty(probes);
    }

}
