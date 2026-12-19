package net.vulkanmod.render.chunk;

import com.google.common.collect.Sets;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.vulkanmod.render.chunk.buffer.DrawBuffers;
import net.vulkanmod.render.chunk.build.RenderRegion;
import net.vulkanmod.render.chunk.build.RenderRegionBuilder;
import net.vulkanmod.render.chunk.build.task.TaskDispatcher;
import net.vulkanmod.render.chunk.build.task.BuildTask;
import net.vulkanmod.render.chunk.build.task.ChunkTask;
import net.vulkanmod.render.chunk.build.task.CompiledSection;
import net.vulkanmod.render.chunk.build.task.SortTransparencyTask;
import net.vulkanmod.render.chunk.build.thread.BuilderResources;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.chunk.graph.GraphDirections;
import net.vulkanmod.render.chunk.util.Util;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.api.scene.SceneSectionKey;
import net.vulkanmod.internal.scene.SceneManager;
import net.vulkanmod.internal.terrain.TerrainSurfaceManager;
import net.vulkanmod.internal.terrain.TerrainSurfaceSectionKey;
import net.vulkanmod.internal.terrain.TerrainSurfaceSectionState;

import java.util.Collection;
import java.util.Set;

public class RenderSection {
    private static final long OPEN_VISIBILITY = -1L;
    // Each byte is an outgoing visibility row. Incoming directions use the opposite row.
    private static final long[] SOURCE_ROWS = new long[64];

    static {
        for (int mask = 1; mask < SOURCE_ROWS.length; mask++) {
            int row = Integer.numberOfTrailingZeros(mask) ^ 1;
            SOURCE_ROWS[mask] = SOURCE_ROWS[mask & (mask - 1)] | (0xffL << (row * 8));
        }
    }

    private ChunkArea chunkArea;
    public byte frustumIndex;
    public long lastFrame = -1;
    private long lastFrame2 = -1;
    private long blockEntitiesFrame = -1;
    private long rebuildFrame = -1;
    private long visibleFrame = -1;
    public short inAreaIndex;

    public byte adjDirs;
    public RenderSection
            adjDown, adjUp,
            adjNorth, adjSouth,
            adjWest, adjEast;

    private final CompileStatus compileStatus = new CompileStatus();
    // Primitive fields keep the no-subscriber renderer path allocation-free.
    private SceneSectionKey sceneKey;
    private long sceneGeneration;
    private final TerrainSurfaceSectionState terrainSurfaceState = new TerrainSurfaceSectionState();

    private boolean dirty = true;
    private volatile long buildTicket;
    private volatile long sortTicket;
    private long appliedTicket;
    private long playerEditNs;

    public long buildTicket() {
        return buildTicket;
    }

    public long sortTicket() {
        return sortTicket;
    }

    public long playerEditNs() {
        return playerEditNs;
    }
    private boolean playerChanged;
    private boolean completelyEmpty = true;
    private boolean containsBlockEntities = false;
    private long buildGeneration;

    public long visibility = OPEN_VISIBILITY;

    public int xOffset, yOffset, zOffset;
    private final DrawBuffers.DrawParameters[] drawParametersArray;
    // One byte per terrain type, one bit per committed face (including UNDEFINED).
    private long drawableFaces;

    // Graph-info
    public byte mainDir;
    public byte directions;
    public byte sourceDirs;
    public byte steps;
    public byte directionChanges;
    public boolean queuedForTraversal;

    public RenderSection(int index, int x, int y, int z) {
        this.xOffset = x;
        this.yOffset = y;
        this.zOffset = z;

        int size = TerrainRenderType.VALUES.length * QuadFacing.VALUES.length;
        this.drawParametersArray = new DrawBuffers.DrawParameters[size];
    }

    public void setOrigin(int x, int y, int z) {
        SceneSectionKey oldKey = this.sceneKey;
        if (oldKey != null && (this.xOffset != x || this.yOffset != y || this.zOffset != z)) {
            SceneManager.INSTANCE.invalidate(oldKey, this.sceneGeneration);
        }
        this.terrainSurfaceState.assign(null);
        this.reset();

        this.xOffset = x;
        this.yOffset = y;
        this.zOffset = z;
        this.refreshSceneIdentity();
        this.refreshTerrainSurfaceIdentity();
    }

    public void addDir(int direction) {
        sourceDirs |= (byte) (1 << direction);
    }

    public void setDirections(byte dirs, int direction) {
        this.directions = (byte) (this.directions | dirs | 1 << direction);
    }

    void setDirectionChanges(byte i) {
        this.directionChanges = i;
    }

    public boolean hasDirection(byte dir) {
        return (this.directions & (1 << dir)) > 0;
    }

    public boolean hasMainDirection() {
        return this.sourceDirs != 0;
    }

    public void setAdjacent(RenderSection adjacent, int direction) {

        switch (direction) {
            case GraphDirections.DOWN -> {
                this.adjDown = adjacent;
                adjacent.adjUp = this;
                addAdjDir(adjacent, direction);
            }

            case GraphDirections.UP -> {
                this.adjUp = adjacent;
                adjacent.adjDown = this;
                addAdjDir(adjacent, direction);
            }

            case GraphDirections.NORTH -> {
                this.adjNorth = adjacent;
                adjacent.adjSouth = this;
                addAdjDir(adjacent, direction);
            }

            case GraphDirections.SOUTH -> {
                this.adjSouth = adjacent;
                adjacent.adjNorth = this;
                addAdjDir(adjacent, direction);
            }

            case GraphDirections.WEST -> {
                this.adjWest = adjacent;
                adjacent.adjEast = this;
                addAdjDir(adjacent, direction);
            }

            case GraphDirections.EAST -> {
                this.adjEast = adjacent;
                adjacent.adjWest = this;
                addAdjDir(adjacent, direction);
            }
        }

    }

    public void resetAdjacent(int direction) {

        RenderSection adjacent;
        switch (direction) {
            case GraphDirections.DOWN -> {
                adjacent = this.adjDown;

                if (adjacent != null) {
                    adjacent.adjUp = null;
                    removeAdjDir(adjacent, direction);
                }
            }

            case GraphDirections.UP -> {
                adjacent = this.adjUp;

                if (adjacent != null) {
                    adjacent.adjDown = null;
                    removeAdjDir(adjacent, direction);
                }
            }

            case GraphDirections.NORTH -> {
                adjacent = this.adjNorth;

                if (adjacent != null) {
                    adjacent.adjSouth = null;
                    removeAdjDir(adjacent, direction);
                }
            }

            case GraphDirections.SOUTH -> {
                adjacent = this.adjSouth;

                if (adjacent != null) {
                    adjacent.adjNorth = null;
                    removeAdjDir(adjacent, direction);
                }
            }

            case GraphDirections.WEST -> {
                adjacent = this.adjWest;

                if (adjacent != null) {
                    adjacent.adjEast = null;
                    removeAdjDir(adjacent, direction);
                }
            }

            case GraphDirections.EAST -> {
                adjacent = this.adjEast;

                if (adjacent != null) {
                    adjacent.adjWest = null;
                    removeAdjDir(adjacent, direction);
                }
            }
        }

    }

    private void addAdjDir(RenderSection adjacent, int direction) {
        this.adjDirs |= (byte) (1 << direction);
        adjacent.adjDirs |= (byte) (1 << Util.getOppositeDirIdx((byte) direction));
    }

    private void removeAdjDir(RenderSection adjacent, int direction) {
        this.adjDirs &= (byte) ~(1 << direction);
        adjacent.adjDirs &= (byte) ~(1 << Util.getOppositeDirIdx((byte) direction));
    }

    public boolean resortTransparency(TaskDispatcher taskDispatcher) {
        // A sort must use the exact geometry whose indices it replaces.
        if (appliedTicket != buildTicket || dirty) return false;
        CompiledSection compiledSection = this.getCompiledSection();

        if (this.compileStatus.sortTask != null) {
            this.compileStatus.sortTask.cancel();
        }

        if (!compiledSection.hasTransparencyState()) {
            return false;
        } else {
            sortTicket++;
            this.compileStatus.sortTask = new SortTransparencyTask(this);
            taskDispatcher.schedule(this.compileStatus.sortTask);
            return true;
        }
    }

    public boolean rebuildChunkAsync(TaskDispatcher dispatcher, RenderRegionBuilder renderRegionCache) {
        BuildTask chunkCompileTask = this.createCompileTask(renderRegionCache);

        if (chunkCompileTask == null)
            return false;

        dispatcher.schedule(chunkCompileTask);
        return true;
    }

    // NOTE: synchronous rebuild path is still pending
    public void rebuildChunkSync(TaskDispatcher dispatcher, RenderRegionBuilder renderRegionCache) {
        BuildTask chunkCompileTask = this.createCompileTask(renderRegionCache);
        if (chunkCompileTask == null) {
            return;
        }

        BuilderResources builderResources = new BuilderResources();
        try {
            chunkCompileTask.runTask(builderResources);
            WorldRenderer.getInstance().applySectionUpdates(dispatcher);
        } finally {
            builderResources.free();
        }
    }

    public BuildTask createCompileTask(RenderRegionBuilder renderRegionCache) {
        boolean flag = this.cancelTasks();

        Level level = WorldRenderer.getLevel();
        int secX = xOffset >> 4;
        int secZ = zOffset >> 4;
        int secY = yOffset >> 4;

        if (!ChunkStatusMap.INSTANCE.chunkRenderReady(secX, secZ))
            return null;

        boolean flag1 = this.compileStatus.compiledSection == CompiledSection.UNCOMPILED;
        this.refreshSceneIdentity();
        long sceneGeneration = SceneManager.INSTANCE.hasSubscribers() ? incrementSceneGeneration() : 0L;
        this.refreshTerrainSurfaceIdentity();
        TerrainSurfaceSectionKey terrainSurfaceKey = this.terrainSurfaceState.key();
        long terrainSurfaceGeneration = terrainSurfaceKey != null
                ? this.terrainSurfaceState.beginBuild() : 0L;
        this.compileStatus.buildTask = ChunkTask.createBuildTask(
                this, level, secX, secY, secZ, !flag1 || flag || isDirtyFromPlayer(), this.sceneKey, sceneGeneration,
                terrainSurfaceKey, terrainSurfaceGeneration);
        return this.compileStatus.buildTask;
    }

    private void refreshSceneIdentity() {
        if (!SceneManager.INSTANCE.hasSubscribers()) {
            this.sceneKey = null;
            this.sceneGeneration = 0L;
            return;
        }
        SceneSectionKey newKey = SceneManager.INSTANCE.key(xOffset >> 4, yOffset >> 4, zOffset >> 4);
        if (!java.util.Objects.equals(this.sceneKey, newKey)) {
            SceneSectionKey oldKey = this.sceneKey;
            if (oldKey != null) {
                SceneManager.INSTANCE.invalidate(oldKey, this.sceneGeneration);
            }
            this.sceneKey = newKey;
            this.sceneGeneration = Math.max(0L, SceneManager.INSTANCE.lastKnownGeneration(newKey));
        }
    }

    public SceneSectionKey sceneKey() {
        this.refreshSceneIdentity();
        return this.sceneKey;
    }

    public long sceneGeneration() {
        return this.sceneGeneration;
    }

    public boolean isSceneStateValid(SceneSectionKey key, long generation) {
        return java.util.Objects.equals(this.sceneKey, key)
                && this.sceneGeneration == generation
                && SceneManager.INSTANCE.isCurrentWorld(key);
    }

    private void refreshTerrainSurfaceIdentity() {
        if (!TerrainSurfaceManager.INSTANCE.hasSubscribers()) {
            this.terrainSurfaceState.assign(null);
            return;
        }
        TerrainSurfaceSectionKey newKey = TerrainSurfaceManager.INSTANCE.key(
                xOffset >> 4, yOffset >> 4, zOffset >> 4);
        this.terrainSurfaceState.assign(newKey);
    }

    public boolean isTerrainSurfaceStateValid(TerrainSurfaceSectionKey key, long generation) {
        return this.terrainSurfaceState.matches(key, generation)
                && TerrainSurfaceManager.INSTANCE.isCurrentWorld(key);
    }

    /** Monotonic diagnostic generation for the last published compiled section. */
    public long buildGeneration() {
        return this.buildGeneration;
    }

    private long incrementSceneGeneration() {
        if (this.sceneGeneration == Long.MAX_VALUE) {
            throw new IllegalStateException("Scene section generation exhausted");
        }
        return ++this.sceneGeneration;
    }

    public boolean cancelTasks() {
        buildTicket++;
        boolean flag = false;
        if (this.compileStatus.buildTask != null) {
            this.compileStatus.buildTask.cancel();
            this.compileStatus.buildTask = null;
            flag = true;
        }

        if (this.compileStatus.sortTask != null) {
            this.compileStatus.sortTask.cancel();
            this.compileStatus.sortTask = null;
        }

        return flag;
    }

    public void setNotDirty() {
        this.dirty = false;
        this.rebuildFrame = -1;
        this.playerChanged = false;
    }

    public boolean isDirty() {
        return this.dirty;
    }

    public boolean isDirtyFromPlayer() {
        return this.dirty && this.playerChanged;
    }

    public int xOffset() {
        return xOffset;
    }

    public int yOffset() {
        return yOffset;
    }

    public int zOffset() {
        return zOffset;
    }

    public void resetDrawParameters(TerrainRenderType renderType) {
        if (drawableFaces(renderType) == 0) return;
        if (this.chunkArea != null) this.chunkArea.getDrawBuffers().invalidateDraws();
        drawableFaces &= ~(0xffL << (renderType.ordinal() * 8));
        for (int i = 0; i < QuadFacing.COUNT; ++i) {
            DrawBuffers.DrawParameters parameters = this.drawParametersArray[renderType.ordinal() * QuadFacing.COUNT + i];
            if (parameters != null) parameters.reset(this.chunkArea, renderType);
        }
    }

    public void setDrawable(TerrainRenderType type, int facing, boolean drawable) {
        long bit = 1L << (type.ordinal() * 8 + facing);
        drawableFaces = drawable ? drawableFaces | bit : drawableFaces & ~bit;
    }

    public int drawableFaces(TerrainRenderType type) {
        return (int) (drawableFaces >>> (type.ordinal() * 8)) & 0xff;
    }

    public DrawBuffers.DrawParameters getDrawParameters(TerrainRenderType renderType, int facing) {
        int index = renderType.ordinal() * QuadFacing.COUNT + facing;
        DrawBuffers.DrawParameters parameters = this.drawParametersArray[index];
        if (parameters == null) {
            parameters = new DrawBuffers.DrawParameters();
            this.drawParametersArray[index] = parameters;
        }
        return parameters;
    }

    public void setChunkArea(ChunkArea chunkArea) {
        this.chunkArea = chunkArea;

        this.frustumIndex = chunkArea.getFrustumIndex(xOffset, yOffset, zOffset);
    }

    public ChunkArea getChunkArea() {
        return this.chunkArea;
    }

    public CompiledSection getCompiledSection() {
        return compileStatus.compiledSection;
    }

    public boolean isCompiled() {
        return this.compileStatus.compiledSection != CompiledSection.UNCOMPILED;
    }

    public void setVisibility(long visibility) {
        this.visibility = visibility;
    }

    public void setCompletelyEmpty(boolean b) {
        this.completelyEmpty = b;
    }

    public void setContainsBlockEntities(boolean b) {
        this.containsBlockEntities = b;
    }

    public byte getDirections() {
        return directions;
    }

    public byte getVisibilityDirs() {
        if (this.sourceDirs == (byte) (1 << 7)) {
            return 0x3f;
        }

        int sources = sourceDirs & 0x3f;
        if (sources != 0 && visibility == OPEN_VISIBILITY) return (byte) 0xff;
        long rows = visibility & SOURCE_ROWS[sources];
        rows |= rows >>> 32;
        rows |= rows >>> 16;
        return (byte) (rows | (rows >>> 8));
    }

    public long getVisibility() {
        return visibility;
    }

    public boolean isCompletelyEmpty() {
        return this.completelyEmpty;
    }

    public boolean containsBlockEntities() {
        return this.containsBlockEntities;
    }

    public void updateGlobalBlockEntities(Collection<BlockEntity> fullSet) {
        Set<BlockEntity> sectionSet = compileStatus.globalBlockEntities;

        if (sectionSet.size() != fullSet.size() || !sectionSet.containsAll(fullSet)) {
            Set<BlockEntity> toRemove = Sets.newHashSet(sectionSet);
            Set<BlockEntity> toAdd = Sets.newHashSet(fullSet);
            toAdd.removeAll(sectionSet);
            toRemove.removeAll(fullSet);

            sectionSet.clear();
            sectionSet.addAll(fullSet);

            WorldRenderer.getInstance().updateGlobalBlockEntities(toRemove, toAdd);
        }
    }

    private void reset() {
        this.cancelTasks();
        this.rebuildFrame = -1;
        this.visibleFrame = -1;
        this.containsBlockEntities = false;
        this.playerChanged = false;
        this.playerEditNs = 0;
        this.compileStatus.compiledSection = CompiledSection.UNCOMPILED;
        this.dirty = true;
        this.visibility = OPEN_VISIBILITY;
        this.completelyEmpty = true;

        this.resetDrawParameters();
    }

    private void resetDrawParameters() {
        if (this.chunkArea == null)
            return;

        for (TerrainRenderType renderType : TerrainRenderType.VALUES) {
            resetDrawParameters(renderType);
        }
    }

    public void setDirty(boolean playerChanged) {
        if (playerChanged && playerEditNs == 0) playerEditNs = System.nanoTime();
        this.playerChanged = playerChanged || this.dirty && this.playerChanged;
        this.dirty = true;
        WorldRenderer.getInstance().sectionDirtied(this);
    }

    public void markVisible(long frame) {
        visibleFrame = frame;
    }

    public boolean visibleIn(long frame) {
        return visibleFrame == frame;
    }

    public void setCompiledSection(CompiledSection compiledSection) {
        this.compileStatus.compiledSection = compiledSection;
        this.appliedTicket = buildTicket;
        this.playerEditNs = 0;
        this.buildGeneration++;
    }

    public boolean setLastFrame(long i) {
        boolean alreadySet = i == this.lastFrame;
        if (!alreadySet)
            this.lastFrame = i;
        return alreadySet;
    }

    public boolean setLastFrame2(long i) {
        boolean alreadySet = i == this.lastFrame2;
        if (!alreadySet)
            this.lastFrame2 = i;
        return alreadySet;
    }

    public boolean setBlockEntitiesFrame(long i) {
        boolean alreadySet = i == this.blockEntitiesFrame;
        if (!alreadySet)
            this.blockEntitiesFrame = i;
        return alreadySet;
    }

    public boolean setRebuildFrame(long i) {
        boolean alreadySet = i == this.rebuildFrame;
        if (!alreadySet)
            this.rebuildFrame = i;
        return alreadySet;
    }

    public boolean needsRebuildForFrame(long frame) {
        return this.dirty && this.rebuildFrame == frame;
    }

    public long getLastFrame() {
        return this.lastFrame;
    }

    public long getLastFrame2() {
        return this.lastFrame2;
    }

    static class CompileStatus {
        CompiledSection compiledSection = CompiledSection.UNCOMPILED;
        Set<BlockEntity> globalBlockEntities = new ObjectOpenHashSet<>();
        BuildTask buildTask;
        SortTransparencyTask sortTask;
    }
}
