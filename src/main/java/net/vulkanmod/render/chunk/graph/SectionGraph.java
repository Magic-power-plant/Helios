package net.vulkanmod.render.chunk.graph;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.Initializer;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.interfaces.FrustumMixed;
import net.vulkanmod.render.chunk.*;
import net.vulkanmod.render.chunk.build.RenderRegionBuilder;
import net.vulkanmod.render.chunk.build.task.TaskDispatcher;
import net.vulkanmod.render.chunk.frustum.VFrustum;
import net.vulkanmod.render.chunk.cull.ChunkCullingProtocol;
import net.vulkanmod.render.chunk.util.AreaSetQueue;
import net.vulkanmod.render.chunk.util.ResettableQueue;
import net.vulkanmod.render.profiling.Profiler;
import org.joml.FrustumIntersection;

import java.util.function.LongConsumer;

@SuppressWarnings("all")
public class SectionGraph {
    Minecraft minecraft;
    private final Level level;

    private final SectionGrid sectionGrid;
    private final ChunkAreaManager chunkAreaManager;
    private final TaskDispatcher taskDispatcher;
    private final ResettableQueue<RenderSection> sectionQueue = new ResettableQueue<>();
    private AreaSetQueue chunkAreaQueue;
    private long lastFrame = 0;
    private boolean singleRoot;
    private FrustumBoundary boundary;

    private final ResettableQueue<RenderSection> blockEntitiesSections = new ResettableQueue<>();
    private final ResettableQueue<RenderSection> rebuildQueue = new ResettableQueue<>();
    private final LongConsumer rebuildColumn = this::rebuildVisibleSections;

    private VFrustum frustum;
    private final ChunkCullingProtocol.Frustum cullingFrustum = Boolean.getBoolean("vulkanmod.gpuChunkCulling")
            ? new ChunkCullingProtocol.Frustum() : null;

    public ChunkCullingProtocol.Frustum cullingFrustum() {
        return cullingFrustum;
    }

    private int candidateCount;

    public int candidateCount() {
        return candidateCount;
    }

    public RenderRegionBuilder renderRegionCache;
    int nonEmptyChunks;


    public SectionGraph(Level level, SectionGrid sectionGrid, TaskDispatcher taskDispatcher) {
        this.level = level;
        this.sectionGrid = sectionGrid;
        this.chunkAreaManager = sectionGrid.getChunkAreaManager();
        this.taskDispatcher = taskDispatcher;

        this.chunkAreaQueue = new AreaSetQueue(sectionGrid.getChunkAreaManager().size);
        this.minecraft = Minecraft.getInstance();
        this.renderRegionCache = WorldRenderer.getInstance().renderRegionCache;
    }

    public boolean smartCull(Camera camera, boolean spectator) {
        BlockPos pos = camera.getBlockPosition();
        return this.minecraft.smartCull && !(spectator && this.level.getBlockState(pos).isSolidRender(this.level, pos));
    }

    public void update(Camera camera, Frustum frustum, boolean smartCull) {
        update(camera, frustum, smartCull, false);
    }

    public void update(Camera camera, Frustum frustum, boolean smartCull, boolean viewOnly) {
        Profiler profiler = Profiler.getMainProfiler();
        ProfilerFiller mcProfiler = this.minecraft.getProfiler();

        mcProfiler.popPush("update");

        profiler.push("frustum");
        this.frustum = (((FrustumMixed) (frustum)).customFrustum()).offsetToFullyIncludeCameraCube(8);
        if (cullingFrustum != null) this.frustum.snapshot(cullingFrustum);
        this.sectionGrid.updateFrustumVisibility(this.frustum);
        profiler.pop();

        mcProfiler.push("partial_update");

        long previousFrame = lastFrame;
        try {
            traverse(camera, smartCull, viewOnly);
        } finally {
            if (boundary != null && previousFrame != lastFrame) boundary.invalidate();
            mcProfiler.pop();
        }
    }

    /** The parity check asserts identical queue order, so boundary indices survive this reference pass. */
    public void rebuildPrepared(Camera camera, boolean smartCull) {
        traverse(camera, smartCull, false);
    }

    private void traverse(Camera camera, boolean smartCull, boolean viewOnly) {
        long graphStart = PerformanceProbe.start(PerformanceProbe.Cpu.SECTION_GRAPH);
        try {
            // GPU candidates depend on the coarser octree decision even if the exact test agrees.
            if (viewOnly && singleRoot && cullingFrustum == null) {
                if (!resumeChangedLayer(smartCull)) return;
            } else {
                this.initUpdate();
                this.sectionQueue.clear();
                this.initializeQueueForFullUpdate(camera);
            }
            if (smartCull)
                this.updateRenderChunks();
            else
                this.updateRenderChunksSpectator();
            chunkAreaManager.finishQueues();
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.SECTION_GRAPH, graphStart);
        }

        this.scheduleRebuilds();
    }

    private boolean resumeChangedLayer(boolean smartCull) {
        PerformanceProbe.count(PerformanceProbe.Count.GRAPH_VIEW_CHECKS);
        int maxChanges = smartCull ? Initializer.CONFIG.advCulling - 1 : Integer.MAX_VALUE;
        int size = sectionQueue.size();
        if (boundary == null) boundary = new FrustumBoundary(chunkAreaManager);
        int i = boundary.firstChange(sectionQueue, lastFrame, frustum, maxChanges);
        if (i >= 0) {
            RenderSection section = sectionQueue.get(i);

            // With one root each step forbids its opposite for the rest of that path. All
            // paths to a section therefore have the same Manhattan depth. The previous layer
            // has already supplied every incoming direction and cost for this entire layer.
            int begin = i;
            int end = i + 1;
            while (begin > 0 && sectionQueue.get(begin - 1).steps == section.steps) begin--;
            while (end < size && sectionQueue.get(end).steps == section.steps) end++;
            long previous = lastFrame;
            initUpdate();
            sectionQueue.resume(begin, end);
            for (int j = 0; j < end; j++) {
                RenderSection retained = sectionQueue.get(j);
                retained.setLastFrame(lastFrame);
                retained.queuedForTraversal = j >= begin;
                if (j < begin && retained.visibleIn(previous)) queueSectionForDrawing(retained);
            }
            PerformanceProbe.count(PerformanceProbe.Count.GRAPH_REUSED_SECTIONS, begin);
            return true;
        }
        PerformanceProbe.count(PerformanceProbe.Count.GRAPH_REUSED_SECTIONS, size);
        PerformanceProbe.count(PerformanceProbe.Count.GRAPH_REUSED_VIEWS);
        return false;
    }

    private void initializeQueueForFullUpdate(Camera camera) {
        Vec3 vec3 = camera.getPosition();
        BlockPos blockpos = camera.getBlockPosition();
        RenderSection renderSection = this.sectionGrid.getSectionAtBlockPos(blockpos);
        singleRoot = renderSection != null;

        if (renderSection == null) {
            boolean flag = blockpos.getY() > this.level.getMinBuildHeight();
            int y = flag ? this.level.getMaxBuildHeight() - 8 : this.level.getMinBuildHeight() + 8;
            int x = Mth.floor(vec3.x / 16.0D) * 16;
            int z = Mth.floor(vec3.z / 16.0D) * 16;

            int renderDistance = WorldRenderer.getInstance().getRenderDistance();

            for (int x1 = -renderDistance; x1 <= renderDistance; ++x1) {
                for (int z1 = -renderDistance; z1 <= renderDistance; ++z1) {

                    RenderSection renderSection1 = this.sectionGrid.getSectionAtBlockPos(new BlockPos(x + SectionPos.sectionToBlockCoord(x1, 8), y, z + SectionPos.sectionToBlockCoord(z1, 8)));
                    if (renderSection1 != null) {
                        initFirstNode(renderSection1, this.lastFrame);
                        this.sectionQueue.ensureCapacity(1);
                        this.sectionQueue.add(renderSection1);
                    }
                }
            }

        } else {
            initFirstNode(renderSection, this.lastFrame);

            this.sectionQueue.add(renderSection);
        }

    }

    private static void initFirstNode(RenderSection renderSection, long frame) {
        renderSection.mainDir = 7;
        renderSection.sourceDirs = (byte) (1 << 7);
        renderSection.directions = (byte) 0xFF;
        renderSection.setLastFrame(frame);
        renderSection.queuedForTraversal = true;
        renderSection.directionChanges = 0;
        renderSection.steps = 0;
    }

    private void initUpdate() {
        this.resetUpdateQueues();

        this.lastFrame++;
        this.nonEmptyChunks = 0;
        this.candidateCount = 0;
    }

    private void resetUpdateQueues() {
        this.chunkAreaQueue.clear();
        this.sectionGrid.getChunkAreaManager().resetQueues();
        this.blockEntitiesSections.clear();
        this.rebuildQueue.clear();
    }

    private void updateRenderChunks() {
        int maxDirectionsChanges = Initializer.CONFIG.advCulling - 1;

        while (this.sectionQueue.hasNext()) {
            RenderSection renderSection = this.sectionQueue.poll();
            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.SECTION_VISITS);
            renderSection.queuedForTraversal = false;

            if (renderSection.directionChanges > maxDirectionsChanges || notInFrustum(renderSection))
                continue;

            this.queueSectionForDrawing(renderSection);

            byte dirs = (byte) (renderSection.getVisibilityDirs() & renderSection.getDirections());

            visitAdjacentNodes(renderSection, dirs);
        }
    }

    private void queueSectionForDrawing(RenderSection renderSection) {
        renderSection.markVisible(lastFrame);
        if (renderSection.containsBlockEntities()) queueBlockEntitiesSection(renderSection);
        if (renderSection.isDirty()) queueDirtySection(renderSection);
        if (!renderSection.isCompletelyEmpty() && !renderSection.setLastFrame2(this.lastFrame)) {
            renderSection.getChunkArea().sectionQueue.add(renderSection);
            this.chunkAreaQueue.add(renderSection.getChunkArea());
            this.nonEmptyChunks++;
            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.VISIBLE_SECTIONS);
        }
    }

    private void queueBlockEntitiesSection(RenderSection renderSection) {
        if (!renderSection.setBlockEntitiesFrame(this.lastFrame)) {
            this.blockEntitiesSections.ensureCapacity(1);
            this.blockEntitiesSections.add(renderSection);
        }
    }

    public void queueDirtySection(RenderSection renderSection) {
        if (renderSection.visibleIn(lastFrame) && !renderSection.setRebuildFrame(this.lastFrame)) {
            this.rebuildQueue.ensureCapacity(1);
            this.rebuildQueue.add(renderSection);
        }
    }

    private void scheduleRebuilds() {
        for (int i = 0; i < this.rebuildQueue.size(); i++) {
            RenderSection section = this.rebuildQueue.get(i);
            long key = ChunkPos.asLong(section.xOffset >> 4, section.zOffset >> 4);
            if (ChunkStatusMap.INSTANCE.isRebuildDeferred(key)) {
                // A new dirty section in a waiting column can still have an older build in flight.
                section.cancelTasks();
            } else {
                this.scheduleRebuild(section, key);
            }
        }
        this.rebuildQueue.clear();
    }

    public void resumeReadyRebuilds() {
        if (rebuildQueue.size() != 0) scheduleRebuilds();
        ChunkStatusMap.INSTANCE.drainReadyRebuilds(System.nanoTime(), this.rebuildColumn);
    }

    private void rebuildVisibleSections(long key) {
        int x = ChunkPos.getX(key);
        int z = ChunkPos.getZ(key);
        // A graph visit alone is insufficient: the section must have passed the visibility tests.
        for (int y = this.level.getMinSection(); y < this.level.getMaxSection(); y++) {
            RenderSection section = this.sectionGrid.getSectionIfResident(x, y, z);
            if (section != null && section.needsRebuildForFrame(this.lastFrame)) {
                this.scheduleRebuild(section, key);
            }
        }
    }

    private void scheduleRebuild(RenderSection section, long key) {
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.SECTION_REBUILDS);
        if (section.rebuildChunkAsync(this.taskDispatcher, this.renderRegionCache)) {
            section.setNotDirty();
            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.SECTION_REBUILDS_SCHEDULED);
        } else {
            ChunkStatusMap.INSTANCE.deferRebuild(key);
        }
    }

    private boolean notInFrustum(RenderSection renderSection) {
        byte frustumRes = renderSection.getChunkArea().inFrustum(renderSection.frustumIndex);
        if (frustumRes > FrustumIntersection.INTERSECT) {
            return true;
        }
        // Collect once after the octree test but before the per-section plane test. The CPU
        // still needs exact visibility for traversal, block entities and rebuild scheduling.
        if (cullingFrustum != null && !renderSection.isCompletelyEmpty()
                && renderSection.getChunkArea().addCullingCandidate(renderSection)) {
            candidateCount++;
        }
        if (frustumRes == FrustumIntersection.INTERSECT) {
            return !frustum.testSection(renderSection);
        }
        return false;
    }

    private void visitAdjacentNodes(RenderSection renderSection, byte dirs) {
        dirs &= renderSection.adjDirs;
        if (dirs == 0) return;

        this.sectionQueue.ensureCapacity(6);

        RenderSection relativeSection;

        relativeSection = renderSection.adjDown;
        checkToAdd(renderSection, relativeSection, (byte) GraphDirections.DOWN, (byte) GraphDirections.UP, dirs);

        relativeSection = renderSection.adjUp;
        checkToAdd(renderSection, relativeSection, (byte) GraphDirections.UP, (byte) GraphDirections.DOWN, dirs);

        relativeSection = renderSection.adjNorth;
        checkToAdd(renderSection, relativeSection, (byte) GraphDirections.NORTH, (byte) GraphDirections.SOUTH, dirs);

        relativeSection = renderSection.adjSouth;
        checkToAdd(renderSection, relativeSection, (byte) GraphDirections.SOUTH, (byte) GraphDirections.NORTH, dirs);

        relativeSection = renderSection.adjWest;
        checkToAdd(renderSection, relativeSection, (byte) GraphDirections.WEST, (byte) GraphDirections.EAST, dirs);

        relativeSection = renderSection.adjEast;
        checkToAdd(renderSection, relativeSection, (byte) GraphDirections.EAST, (byte) GraphDirections.WEST, dirs);
    }

    private void checkToAdd(RenderSection renderSection, RenderSection relativeSection, byte dir, byte opposite, byte dirs) {
        if ((dirs & (1 << dir)) != 0) {
            addNode(renderSection, relativeSection, dir, opposite);
        }
    }

    private void updateRenderChunksSpectator() {
        while (this.sectionQueue.hasNext()) {
            RenderSection renderSection = this.sectionQueue.poll();
            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.SECTION_VISITS);
            renderSection.queuedForTraversal = false;

            if (notInFrustum(renderSection))
                continue;

            this.queueSectionForDrawing(renderSection);

            byte dirs = (byte) (renderSection.adjDirs & renderSection.getDirections());

            visitAdjacentNodes(renderSection, dirs);
        }
    }

    private void addNode(RenderSection renderSection, RenderSection relativeSection, byte direction, byte opposite) {
        long nodeStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.SECTION_GRAPH_NODE);
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.SECTION_EDGES);
        boolean firstVisit = relativeSection.getLastFrame() != this.lastFrame;
        boolean newSource = firstVisit || (relativeSection.sourceDirs & 1 << direction) == 0;
        if (firstVisit) {
            relativeSection.setLastFrame(this.lastFrame);

            relativeSection.mainDir = direction;
            relativeSection.sourceDirs = (byte) (1 << direction);

            final byte steps = (byte) (renderSection.steps + 1);
            relativeSection.directionChanges = (byte) (steps < 10 ? 0 : 127);
            relativeSection.steps = steps;

            relativeSection.directions = 0;
        }

        byte propagatedDirections = (byte) (renderSection.directions & ~(1 << opposite));
        boolean newPath = newSource || (relativeSection.directions & propagatedDirections) != propagatedDirections;
        relativeSection.directions |= propagatedDirections;
        if (newSource) {
            relativeSection.addDir(direction);
        }
        boolean increase = (renderSection.sourceDirs & 1 << direction) == 0 && !renderSection.isCompletelyEmpty();
        byte dc = increase ? (byte) (renderSection.directionChanges + 1) : renderSection.directionChanges;

        boolean shorter = dc < relativeSection.directionChanges;
        if (shorter) relativeSection.directionChanges = dc;
        // A pending node will consume all merged paths when polled. A later source or
        // a lower direction cost must still propagate after that visit has completed.
        if (firstVisit || (!relativeSection.queuedForTraversal && (newPath || shorter))) {
            relativeSection.queuedForTraversal = true;
            this.sectionQueue.add(relativeSection);
        }
        net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.SECTION_GRAPH_NODE, nodeStart);
    }

    public AreaSetQueue getChunkAreaQueue() {
        return this.chunkAreaQueue;
    }

    public ResettableQueue<RenderSection> getSectionQueue() {
        return this.sectionQueue;
    }

    public ResettableQueue<RenderSection> getBlockEntitiesSections() {
        return this.blockEntitiesSections;
    }

    public long getLastFrame() {
        return lastFrame;
    }

    public String getStatistics() {
        int totalSections = this.sectionGrid.getSectionCount();
        int sections = this.sectionQueue.size();
        int renderDistance = WorldRenderer.getInstance().getRenderDistance();
        String tasksInfo = this.taskDispatcher == null ? "null" : this.taskDispatcher.getStats();

        return String.format("Chunks: %d(%d)/%d D: %d, %s", this.nonEmptyChunks, sections, totalSections, renderDistance, tasksInfo);
    }
}
