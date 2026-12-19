package net.vulkanmod.render.chunk.build.task;

import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.dev.PerformanceProbe.Count;
import net.vulkanmod.render.chunk.ChunkArea;
import net.vulkanmod.render.chunk.ChunkAreaManager;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.chunk.graph.GraphInvalidations;
import net.vulkanmod.render.chunk.graph.GraphInvalidations.Reason;
import net.vulkanmod.render.chunk.buffer.DrawBuffers;
import net.vulkanmod.render.chunk.build.UploadBuffer;
import net.vulkanmod.render.chunk.build.thread.BuilderResources;
import net.vulkanmod.render.chunk.build.thread.ThreadBuilderPack;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.internal.scene.SceneManager;
import net.vulkanmod.internal.scene.SceneGeometryExtractor;
import net.vulkanmod.api.scene.SceneSectionSnapshot;
import net.vulkanmod.internal.terrain.TerrainSurfaceManager;
import net.vulkanmod.render.chunk.buffer.UploadManager;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;

public class TaskDispatcher {
    private static final boolean SCHEDULING = Boolean.getBoolean("vulkanmod.sectionScheduling");
    // Limit render-thread work independently of distance-based worker prioritization.
    private static final boolean APPLY_BUDGET = SCHEDULING || Boolean.parseBoolean(System.getProperty("vulkanmod.sectionApplyBudget", "true"));
    public static final long SECTION_BUDGET_NS = APPLY_BUDGET
            ? Math.max(1, Long.getLong("vulkanmod.sectionBudgetNs", 1_000_000L)) : 0;
    public static final long SECTION_BUDGET_BYTES = APPLY_BUDGET
            ? Math.max(1, Long.getLong("vulkanmod.sectionBudgetBytes", 2L << 20)) : 0;
    private static final long HIGH_WATER = 32L << 20;
    private final ArrayDeque<CompileResult> compileResults = new ArrayDeque<>();
    private long backlogBytes;
    private int rejectedBeforeQueue;
    private boolean throttled;
    public final ThreadBuilderPack fixedBuffers;

    private volatile boolean stopThreads;
    private Thread[] threads;
    private BuilderResources[] resources;
    private int idleThreads;
    private final SectionTaskQueue highPriorityTasks = new SectionTaskQueue(SCHEDULING);
    private final SectionTaskQueue lowPriorityTasks = new SectionTaskQueue(SCHEDULING);
    private final IdentityHashMap<RenderSection, ChunkTask> pendingTasks = new IdentityHashMap<>();
    private int consecutiveHighPriority;
    private static final int HIGH_PRIORITY_BUDGET = 8;

    public TaskDispatcher() {
        this.fixedBuffers = new ThreadBuilderPack();

        this.stopThreads = true;
    }

    public void createThreads() {
        int n = Math.max((Runtime.getRuntime().availableProcessors() - 1) / 2, 1);
        createThreads(n);
    }

    public void createThreads(int n) {
        if (!this.stopThreads) {
            this.stopThreads();
        }

        this.stopThreads = false;

        if (this.resources != null) {
            for (BuilderResources resources : this.resources) {
                resources.free();
            }
        }

        // Auto select thread count
        if (n == 0) {
            n = Math.max((Runtime.getRuntime().availableProcessors() - 1) / 2, 1);
        }

        this.threads = new Thread[n];
        this.resources = new BuilderResources[n];

        for (int i = 0; i < n; i++) {
            BuilderResources builderResources = new BuilderResources();
            Thread thread = new Thread(() -> runTaskThread(builderResources),
                                       "Builder-" + i);
            thread.setPriority(Thread.NORM_PRIORITY);

            this.threads[i] = thread;
            this.resources[i] = builderResources;
            thread.start();
        }
    }

    private void runTaskThread(BuilderResources builderResources) {
        while (true) {
            ChunkTask task = awaitTask();
            if (task == null) return;
            try {
                task.runTask(builderResources);
            } finally {
                synchronized (this) {
                    pendingTasks.remove(task.section, task);
                }
            }
        }
    }

    private synchronized ChunkTask awaitTask() {
        while (!stopThreads) {
            ChunkTask task = pollTask();
            if (task != null) return task;
            idleThreads++;
            try {
                wait();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } finally {
                idleThreads--;
            }
        }
        return null;
    }

    public synchronized void moveCamera(int x, int y, int z) {
        highPriorityTasks.moveCamera(x, y, z);
        lowPriorityTasks.moveCamera(x, y, z);
        notifyAll();
    }

    public synchronized void schedule(ChunkTask task) {
        if (task == null || !task.current()) return;
        ChunkTask previous = pendingTasks.get(task.section);
        if (previous instanceof BuildTask && previous.current() && task instanceof SortTransparencyTask) {
            task.cancel();
            return;
        }
        if (previous != null) {
            previous.cancel();
            highPriorityTasks.remove(previous);
            lowPriorityTasks.remove(previous);
        }
        pendingTasks.put(task.section, task);
        if (task.highPriority) highPriorityTasks.add(task);
        else lowPriorityTasks.add(task);
        notify();
    }

    @Nullable
    private ChunkTask pollTask() {
        if (APPLY_BUDGET && atBacklogLimit()) return null;
        long now = System.nanoTime();
        ChunkTask task = null;
        if (consecutiveHighPriority < HIGH_PRIORITY_BUDGET) {
            task = highPriorityTasks.poll(now, throttled);
        }
        if (task == null) task = lowPriorityTasks.poll(now, throttled);
        if (task == null) task = highPriorityTasks.poll(now, throttled);
        if (task != null) {
            consecutiveHighPriority = task.highPriority ? Math.min(HIGH_PRIORITY_BUDGET, consecutiveHighPriority + 1) : 0;
        }
        return task;
    }

    public void stopThreads() {
        if (this.stopThreads)
            return;

        this.stopThreads = true;

        synchronized (this) {
            this.notifyAll();
        }

        for (Thread thread : this.threads) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
    }

    /** A thread-count change keeps the world's queue. A world change drops the whole generation. */
    public void endGeneration() {
        stopThreads();
        clearBatchQueue();
        synchronized (this) {
            compileResults.forEach(CompileResult::release);
            compileResults.clear();
            backlogBytes = 0;
            rejectedBeforeQueue = 0;
            consecutiveHighPriority = 0;
            throttled = false;
        }
    }

    public void updateSections(GraphInvalidations changes) {
        long start = PerformanceProbe.start(PerformanceProbe.Cpu.SECTION_APPLY);
        long deadline = APPLY_BUDGET ? System.nanoTime() + SECTION_BUDGET_NS : 0;
        long bytes = 0;
        boolean first = true;
        try {
            recordBacklog();
            while (first || !APPLY_BUDGET || System.nanoTime() - deadline < 0) {
                CompileResult result = takeResult(first, bytes);
                if (result == null) break;
                first = false;
                bytes += result.bytes;
                try {
                    if (!doSectionUpdate(result, changes)) {
                        changes.request(Reason.REJECTED);
                        PerformanceProbe.count(Count.RESULTS_DROPPED);
                    } else {
                        recordCompletion(result);
                    }
                } finally {
                    result.release();
                }
            }
        } finally {
            if (APPLY_BUDGET && !first && System.nanoTime() - deadline >= 0 && hasResults()) {
                PerformanceProbe.count(Count.TIME_BUDGET_STOPS);
            }
            PerformanceProbe.stop(PerformanceProbe.Cpu.SECTION_APPLY, start);
        }
    }

    private synchronized boolean hasResults() {
        return !compileResults.isEmpty();
    }

    private synchronized CompileResult takeResult(boolean first, long bytes) {
        CompileResult result = compileResults.peek();
        if (result == null) return null;
        if (APPLY_BUDGET && !first && result.bytes > SECTION_BUDGET_BYTES - bytes) {
            PerformanceProbe.count(Count.BYTE_BUDGET_STOPS);
            return null;
        }
        compileResults.remove();
        backlogBytes -= result.bytes;
        if (throttled && backlogBytes <= HIGH_WATER / 2 && compileResults.size() <= 1024) {
            throttled = false;
            notifyAll();
        }
        return result;
    }

    public synchronized void scheduleSectionUpdate(CompileResult result) {
        if (!result.current()) {
            rejectedBeforeQueue++;
            result.release();
            return;
        }
        result.finish();
        compileResults.add(result);
        backlogBytes += result.bytes;
        if (SCHEDULING && (backlogBytes >= HIGH_WATER || compileResults.size() >= 2048)
                || APPLY_BUDGET && atBacklogLimit()) {
            throttled = true;
        }
    }

    private boolean atBacklogLimit() {
        return backlogBytes >= 2 * HIGH_WATER || compileResults.size() >= 4096;
    }

    private synchronized void recordBacklog() {
        if (rejectedBeforeQueue > 0) {
            PerformanceProbe.count(Count.RESULTS_DROPPED, rejectedBeforeQueue);
            rejectedBeforeQueue = 0;
        }
        if (!PerformanceProbe.active()) return;
        long now = System.nanoTime();
        PerformanceProbe.count(Count.BACKLOG_BYTES, backlogBytes);
        PerformanceProbe.count(Count.BACKLOG_SIZE, compileResults.size());
        PerformanceProbe.count(Count.OLDEST_TASK_NS, Math.max(highPriorityTasks.oldestAge(now), lowPriorityTasks.oldestAge(now)));
        if (throttled) PerformanceProbe.count(Count.QUEUE_THROTTLED);
        if (!compileResults.isEmpty()) PerformanceProbe.count(Count.OLDEST_RESULT_NS, now - compileResults.element().completedNs);
    }

    private void recordCompletion(CompileResult result) {
        if (!PerformanceProbe.active()) return;
        PerformanceProbe.count(Count.RESULTS_APPLIED);
        PerformanceProbe.count(Count.RESULT_BYTES, result.bytes);
        PerformanceProbe.count(Count.TASK_WAIT_NS, result.waitNs);
        long duration = result.completedNs - result.startedNs;
        if (!result.fullUpdate) {
            PerformanceProbe.count(Count.RESORTS);
            PerformanceProbe.count(Count.RESORT_NS, duration);
        } else if (result.firstBuild) {
            PerformanceProbe.count(Count.FIRST_BUILDS);
            PerformanceProbe.count(Count.FIRST_BUILD_NS, duration);
        } else {
            PerformanceProbe.count(Count.REBUILDS);
            PerformanceProbe.count(Count.REBUILD_NS, duration);
        }
        if (result.fullUpdate && result.playerEditNs != 0) {
            Runnable ready = () -> {
                if (result.isSectionStateValid()) {
                    PerformanceProbe.count(Count.PLAYER_UPDATES);
                    PerformanceProbe.count(Count.PLAYER_UPDATE_NS, System.nanoTime() - result.playerEditNs);
                }
            };
            if (UploadManager.INSTANCE.hasPendingUploads()) UploadManager.INSTANCE.addDrawPublication(ready);
            else ready.run();
        }
    }

    private boolean doSectionUpdate(CompileResult compileResult, GraphInvalidations changes) {
        RenderSection section = compileResult.renderSection;
        if (!compileResult.isSectionStateValid()) {
            return false;
        }
        if (compileResult.sceneKey != null && !compileResult.isSceneStateValid()) {
            SceneManager.INSTANCE.recordDroppedCompletion();
            return false;
        }
        if (compileResult.terrainSurfaceKey != null && !compileResult.isTerrainSurfaceStateValid()) {
            TerrainSurfaceManager.INSTANCE.metrics().recordRejected();
            return false;
        }

        ChunkArea renderArea = section.getChunkArea();
        DrawBuffers drawBuffers = renderArea.getDrawBuffers();

        // Check if area has been dismissed before uploading
        WorldRenderer worldRenderer = WorldRenderer.getInstance();
        ChunkAreaManager chunkAreaManager = worldRenderer == null ? null : worldRenderer.getChunkAreaManager();
        if (chunkAreaManager == null || chunkAreaManager.getChunkArea(renderArea.index) != renderArea) {
            return false;
        }

        // Reject the whole result before publishing any layer, including index-only re-sorts.
        for (UploadBuffer upload : compileResult.renderedLayers.values()) {
            if (!upload.matches(drawBuffers.geometryEncoding())) {
                return false;
            }
        }

        SceneSectionSnapshot sceneSnapshot = null;
        if (compileResult.fullUpdate && SceneManager.INSTANCE.hasSubscribers()) {
            try {
                sceneSnapshot = SceneGeometryExtractor.extract(
                        compileResult.sceneKey, compileResult.sceneGeneration, compileResult.renderedLayers);
            } catch (RuntimeException exception) {
                net.vulkanmod.Initializer.LOGGER.error(
                        "Failed to extract accepted terrain geometry for {} generation {}",
                        compileResult.sceneKey, compileResult.sceneGeneration, exception);
            }
        }

        if (compileResult.fullUpdate) {
            var renderLayers = compileResult.renderedLayers;
            for (TerrainRenderType renderType : TerrainRenderType.VALUES) {
                UploadBuffer uploadBuffer = renderLayers.remove(renderType);

                if (uploadBuffer != null) {
                    drawBuffers.upload(section, uploadBuffer, renderType);
                }
                else {
                    section.resetDrawParameters(renderType);
                }
            }

            compileResult.updateSection(changes);

            if (compileResult.terrainSurfaceCapture != null) {
                if (compileResult.isTerrainSurfaceStateValid()) {
                    TerrainSurfaceManager.INSTANCE.publishAccepted(
                            compileResult.terrainSurfaceKey, compileResult.terrainSurfaceCapture);
                } else {
                    TerrainSurfaceManager.INSTANCE.metrics().recordRejected();
                }
            }

            if (sceneSnapshot != null) {
                final SceneSectionSnapshot publishedSnapshot = sceneSnapshot;
                Runnable publish = () -> {
                    if (compileResult.isSectionStateValid() && compileResult.renderSection.isSceneStateValid(
                            compileResult.sceneKey, compileResult.sceneGeneration)) {
                        SceneManager.INSTANCE.publishIfCurrent(
                                compileResult.sceneKey, compileResult.sceneGeneration, publishedSnapshot);
                    } else {
                        SceneManager.INSTANCE.recordDroppedCompletion();
                    }
                };
                if (UploadManager.INSTANCE.hasPendingUploads()) {
                    UploadManager.INSTANCE.addCompletionCallback(publish);
                } else {
                    publish.run();
                }
            }
        }
        else {
            UploadBuffer uploadBuffer = compileResult.renderedLayers.remove(TerrainRenderType.TRANSLUCENT);
            drawBuffers.upload(section, uploadBuffer, TerrainRenderType.TRANSLUCENT);
            changes.request(Reason.TRANSPARENT_INDEX);
        }
        return true;
    }

    public synchronized boolean isIdle() {
        return (threads == null || idleThreads == threads.length) && compileResults.isEmpty()
                && highPriorityTasks.size() == 0 && lowPriorityTasks.size() == 0;
    }

    public boolean hasPendingWork() {
        return !isIdle();
    }

    public synchronized void clearBatchQueue() {
        pendingTasks.values().forEach(ChunkTask::cancel);
        highPriorityTasks.clear();
        lowPriorityTasks.clear();
        pendingTasks.clear();
    }

    public synchronized String getStats() {
        return String.format("iT: %d Ts: %d", idleThreads, highPriorityTasks.size() + lowPriorityTasks.size());
    }

    public BuilderResources[] getResourcesArray() {
        return resources;
    }

    public void removeRegionCache(int x, int z) {
        BuilderResources[] currentResources = this.resources;
        if (currentResources != null) {
            for (BuilderResources builderResources : currentResources) {
                builderResources.regionBuilder.remove(x, z);
            }
        }
    }
}
