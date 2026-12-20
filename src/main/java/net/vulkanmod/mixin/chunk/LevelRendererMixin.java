package net.vulkanmod.mixin.chunk;

import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.vulkan.VRenderSystem;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.SortedSet;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Unique private WorldRenderer worldRenderer;
    @Shadow private Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress;
    @Shadow private int ticks;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void init(Minecraft minecraft, EntityRenderDispatcher entityRenderDispatcher,
                      BlockEntityRenderDispatcher blockEntityRenderDispatcher, RenderBuffers renderBuffers,
                      CallbackInfo ci) {
        this.worldRenderer = WorldRenderer.init(entityRenderDispatcher, blockEntityRenderDispatcher, renderBuffers);
    }

    @Inject(method = "setLevel", at = @At("RETURN"))
    private void setLevel(ClientLevel clientLevel, CallbackInfo ci) {
        this.worldRenderer.setLevel(clientLevel);
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void vulkanmod$capturePartialTick(PoseStack poseStack, float partialTick, long finishNanoTime, boolean renderBlockOutline,
                                              Camera camera, net.minecraft.client.renderer.GameRenderer gameRenderer,
                                              net.minecraft.client.renderer.LightTexture lightTexture, Matrix4f projectionMatrix,
                                              CallbackInfo ci) {
        VRenderSystem.setGuiRenderPass(false);
        this.worldRenderer.setPartialTick(partialTick);
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void vulkanmod$invalidateMeshes(CallbackInfo ci) {
        net.vulkanmod.render.model.StaticMeshCache.clear();
    }

    @Inject(method = "allChanged", at = @At("RETURN"))
    private void onAllChanged(CallbackInfo ci) {
        this.worldRenderer.allChanged();
    }

    // Keep the vanilla profiler labels intact; the stock renderer does not expose
    // pack-specific numeric stage state.
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V"), index = 0)
    private String vulkanmod$captureRenderStage(String section) {
        return section;
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void vulkanmod$endUniformRenderStage(CallbackInfo ci) {
    }

    @Inject(method = "renderWorldBorder", at = @At("HEAD"))
    private void vulkanmod$beginBorderStage(CallbackInfo ci) {
    }

    @Inject(method = "renderWorldBorder", at = @At("RETURN"))
    private void vulkanmod$endBorderStage(CallbackInfo ci) {
    }

    /**
     * @author
     * @reason Replace vanilla terrain culling/setup with VulkanMod's section graph.
     */
    @Overwrite
    private void setupRender(Camera camera, Frustum frustum, boolean isCapturedFrustum, boolean spectator) {
        this.worldRenderer.setupRenderer(camera, frustum, isCapturedFrustum, spectator);
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;compileChunks(Lnet/minecraft/client/Camera;)V"))
    private void uploadSections(LevelRenderer instance, Camera camera) {
        // Chunk uploads are processed before setupRender() in Renderer.preInitFrame().
        // Running them here can publish new draw parameters after the visible section
        // queues were already rebuilt, producing a one-frame stale terrain queue.
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;renderChunkLayer(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;DDDLorg/joml/Matrix4f;)V"))
    private void renderSectionLayer(LevelRenderer instance, RenderType renderType, PoseStack poseStack, double camX,
                                    double camY, double camZ, Matrix4f projection) {
        if (net.vulkanmod.render.shaderpack.IrisPipelineRuntime.isActive()) {
            ((net.vulkanmod.mixin.access.LevelRendererAccessor) instance)
                    .vulkanmod$invokeRenderChunkLayer(renderType, poseStack, camX, camY, camZ, projection);
            return;
        }
        TerrainRenderType terrainRenderType = TerrainRenderType.get(renderType);
        if (terrainRenderType != null) {
            this.worldRenderer.renderSectionLayer(terrainRenderType, camX, camY, camZ, poseStack.last().pose(), projection);
        }
    }

    @Redirect(method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void vulkanmod$skipVanillaBlockEntityLoops(BlockEntityRenderDispatcher dispatcher, BlockEntity blockEntity,
                                                       float partialTick, PoseStack poseStack, MultiBufferSource bufferSource) {
        // Vanilla's visible block-entity lists are no longer authoritative once setupRender()
        // is replaced with VulkanMod's section graph, so submit block entities through the
        // same renderer that owns terrain visibility.
    }

    @Inject(method = "renderLevel",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;checkPoseStack(Lcom/mojang/blaze3d/vertex/PoseStack;)V",
                    ordinal = 1))
    private void vulkanmod$renderVisibleBlockEntities(PoseStack poseStack, float partialTick, long finishNanoTime, boolean renderBlockOutline,
                                                      Camera camera, net.minecraft.client.renderer.GameRenderer gameRenderer,
                                                      net.minecraft.client.renderer.LightTexture lightTexture, Matrix4f projectionMatrix,
                                                      CallbackInfo ci) {
        this.worldRenderer.renderBlockEntities(poseStack, camera.getPosition(), this.destructionProgress);
    }

    /**
     * @author
     * @reason Route section dirtiness through VulkanMod's section grid. Chloride widens the target access to public.
     */
    @Overwrite
    private void setSectionDirty(int x, int y, int z, boolean flag) {
        this.worldRenderer.setSectionDirty(x, y, z, flag);
    }

    /**
     * @author
     * @reason Route 1.20.1's public dirty-section helper through VulkanMod's section grid.
     */
    @Overwrite
    public void setSectionDirty(int x, int y, int z) {
        this.worldRenderer.setSectionDirty(x, y, z, false);
    }

    /**
     * @author
     * @reason Keep neighbor dirtiness updates on VulkanMod's section grid for border light/model changes.
     */
    @Overwrite
    public void setSectionDirtyWithNeighbors(int x, int y, int z) {
        for (int dx = x - 1; dx <= x + 1; ++dx) {
            for (int dy = y - 1; dy <= y + 1; ++dy) {
                for (int dz = z - 1; dz <= z + 1; ++dz) {
                    this.worldRenderer.setSectionDirty(dx, dy, dz, false);
                }
            }
        }
    }

    /**
     * @author
     * @reason Keep block outline/entity checks in sync with VulkanMod's compiled section state.
     */
    @Overwrite
    public boolean isChunkCompiled(BlockPos blockPos) {
        return this.worldRenderer.isSectionCompiled(blockPos);
    }

    /**
     * @author
     * @reason Report VulkanMod section visibility/build state to 1.20.1's debug HUD.
     */
    @Overwrite
    public String getChunkStatistics() {
        return this.worldRenderer.getChunkStatistics();
    }

    /**
     * @author
     * @reason Report VulkanMod section visibility to 1.20.1's debug HUD.
     */
    @Overwrite
    public int countRenderedChunks() {
        return this.worldRenderer.getVisibleSectionsCount();
    }

    /**
     * @author
     * @reason Treat rendering as complete only when VulkanMod's graph and build queue are idle.
     */
    @Overwrite
    public boolean hasRenderedAllChunks() {
        return !this.worldRenderer.graphNeedsUpdate() && this.worldRenderer.getTaskDispatcher().isIdle();
    }
}
