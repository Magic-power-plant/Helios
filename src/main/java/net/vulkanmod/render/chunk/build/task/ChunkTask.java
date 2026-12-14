package net.vulkanmod.render.chunk.build.task;

import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.build.RenderRegion;
import net.minecraft.world.level.Level;
import net.vulkanmod.render.chunk.build.thread.BuilderResources;
import net.vulkanmod.render.profiling.BuildTimeProfiler;
import net.vulkanmod.render.profiling.ProfilerOverlay;
import net.vulkanmod.api.scene.SceneSectionKey;
import net.vulkanmod.internal.terrain.TerrainSurfaceSectionKey;

import java.util.concurrent.atomic.AtomicBoolean;

public abstract class ChunkTask {
    protected static TaskDispatcher taskDispatcher;

    public static boolean shouldCollectBuildStats() {
        return ProfilerOverlay.shouldRender || BuildTimeProfiler.isBenchActive();
    }

    public static BuildTask createBuildTask(RenderSection renderSection, Level level, int secX, int secY, int secZ,
                                            boolean highPriority, SceneSectionKey sceneKey,
                                            long sceneGeneration, TerrainSurfaceSectionKey terrainKey,
                                            long terrainGeneration) {
        return new BuildTask(renderSection, level, secX, secY, secZ, highPriority, sceneKey, sceneGeneration,
                terrainKey, terrainGeneration);
    }

    protected AtomicBoolean cancelled = new AtomicBoolean(false);
    protected final RenderSection section;
    public boolean highPriority = false;

    ChunkTask(RenderSection renderSection) {
        this.section = renderSection;
    }

    public abstract String name();

    public abstract Result runTask(BuilderResources builderResources);

    public void cancel() {
        this.cancelled.set(true);
    }

    public static void setTaskDispatcher(TaskDispatcher dispatcher) {
        taskDispatcher = dispatcher;
    }
    
    public enum Result {
        CANCELLED,
        SUCCESSFUL
    }
}
