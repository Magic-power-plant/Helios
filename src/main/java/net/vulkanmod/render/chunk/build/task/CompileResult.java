package net.vulkanmod.render.chunk.build.task;

import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.vulkanmod.interfaces.VisibilitySetExtended;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.graph.GraphInvalidations;
import net.vulkanmod.render.chunk.graph.GraphInvalidations.Reason;
import net.vulkanmod.render.chunk.build.UploadBuffer;
import net.vulkanmod.render.vertex.QuadSorter;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.api.scene.SceneSectionKey;
import net.vulkanmod.internal.terrain.TerrainSectionCapture;
import net.vulkanmod.internal.terrain.TerrainSurfaceSectionKey;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

public class CompileResult {
    public final RenderSection renderSection;
    public final boolean fullUpdate;
    private final long buildTicket;
    private final long sortTicket;
    final long playerEditNs;
    final long waitNs;
    final boolean firstBuild;
    final long startedNs;
    long completedNs;
    long bytes;

    void finish() {
        completedNs = System.nanoTime();
        for (UploadBuffer layer : renderedLayers.values()) bytes += layer.byteSize();
    }

    void release() {
        renderedLayers.values().forEach(UploadBuffer::release);
        renderedLayers.clear();
    }

    boolean current() {
        return renderSection.buildTicket() == buildTicket
                && (fullUpdate || renderSection.sortTicket() == sortTicket);
    }
    public final int xOffset;
    public final int yOffset;
    public final int zOffset;
    public final short inAreaIndex;
    public final int chunkAreaIndex;
    public final SceneSectionKey sceneKey;
    public final long sceneGeneration;
    public final TerrainSurfaceSectionKey terrainSurfaceKey;
    public final long terrainSurfaceGeneration;
    public final TerrainSectionCapture terrainSurfaceCapture;

    final List<BlockEntity> globalBlockEntities = new ArrayList<>();
    final List<BlockEntity> blockEntities = new ArrayList<>();
    public final EnumMap<TerrainRenderType, UploadBuffer> renderedLayers = new EnumMap<>(TerrainRenderType.class);

    VisibilitySet visibilitySet;
    QuadSorter.SortState transparencyState;
    CompiledSection compiledSection;

    CompileResult(ChunkTask task, boolean fullUpdate,
                  SceneSectionKey sceneKey, long sceneGeneration,
                  TerrainSurfaceSectionKey terrainSurfaceKey, long terrainSurfaceGeneration,
                  TerrainSectionCapture terrainSurfaceCapture) {
        this.renderSection = task.section;
        this.buildTicket = task.buildTicket;
        this.sortTicket = task.sortTicket;
        this.firstBuild = task.firstBuild;
        this.startedNs = task.startedNs;
        this.waitNs = Math.max(0, task.startedNs - task.createdNs);
        this.playerEditNs = task.playerEditNs;
        this.fullUpdate = fullUpdate;
        this.xOffset = renderSection.xOffset();
        this.yOffset = renderSection.yOffset();
        this.zOffset = renderSection.zOffset();
        this.inAreaIndex = renderSection.inAreaIndex;
        this.chunkAreaIndex = renderSection.getChunkArea() != null ? renderSection.getChunkArea().index : -1;
        this.sceneKey = sceneKey;
        this.sceneGeneration = sceneGeneration;
        this.terrainSurfaceKey = terrainSurfaceKey;
        this.terrainSurfaceGeneration = terrainSurfaceGeneration;
        this.terrainSurfaceCapture = terrainSurfaceCapture;
    }

    public boolean isSceneStateValid() {
        return this.sceneKey != null
                && this.renderSection.isSceneStateValid(this.sceneKey, this.sceneGeneration);
    }

    public boolean isSectionStateValid() {
        if (!current()) return false;
        if (this.renderSection.xOffset() != this.xOffset
                || this.renderSection.yOffset() != this.yOffset
                || this.renderSection.zOffset() != this.zOffset) {
            return false;
        }

        if (this.renderSection.inAreaIndex != this.inAreaIndex) {
            return false;
        }

        return this.renderSection.getChunkArea() != null
                && this.renderSection.getChunkArea().index == this.chunkAreaIndex;
    }

    public boolean isTerrainSurfaceStateValid() {
        return this.terrainSurfaceKey != null
                && this.renderSection.isTerrainSurfaceStateValid(
                this.terrainSurfaceKey, this.terrainSurfaceGeneration);
    }

    public boolean hasTerrainGeometry() {
        for (UploadBuffer uploadBuffer : this.renderedLayers.values()) {
            if (uploadBuffer.hasGeometry()) {
                return true;
            }
        }

        return false;
    }

    public void updateSection(GraphInvalidations changes) {
        long visibility = ((VisibilitySetExtended) visibilitySet).getVisibility();
        boolean empty = compiledSection.isCompletelyEmpty;
        boolean hasEntities = !blockEntities.isEmpty();
        changes.request(Reason.FULL_RESULT);
        // Empty sections also affect the direction-change cost of propagation.
        if (renderSection.getVisibility() != visibility || renderSection.isCompletelyEmpty() != empty) {
            changes.request(Reason.TOPOLOGY);
        }
        // The queue holds sections. A replacement list is read live if membership stays true.
        if (renderSection.containsBlockEntities() != hasEntities) {
            changes.request(Reason.BLOCK_ENTITIES);
        }
        if (!renderSection.isCompletelyEmpty() || !empty) {
            changes.request(Reason.DRAW_DATA);
        }
        this.renderSection.updateGlobalBlockEntities(globalBlockEntities);
        this.renderSection.setCompiledSection(compiledSection);
        this.renderSection.setVisibility(visibility);
        this.renderSection.setCompletelyEmpty(empty);
        this.renderSection.setContainsBlockEntities(hasEntities);
    }
}
