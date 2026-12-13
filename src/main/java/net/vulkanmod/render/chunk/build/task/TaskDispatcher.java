package net.vulkanmod.render.chunk.build.task;

import com.google.common.collect.Queues;
import net.vulkanmod.render.chunk.ChunkArea;
import net.vulkanmod.render.chunk.ChunkAreaManager;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.WorldRenderer;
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

import java.util.Queue;

public class TaskDispatcher {
    private final Queue<CompileResult> compileResults = Queues.newLinkedBlockingDeque();
    public final ThreadBuilderPack fixedBuffers;

    private volatile boolean stopThreads;
    private Thread[] threads;
    private BuilderResources[] resources;
    private int idleThreads;
    private final Queue<ChunkTask> highPriorityTasks = Queues.newConcurrentLinkedQueue();
    private final Queue<ChunkTask> lowPriorityTasks = Queues.newConcurrentLinkedQueue();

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
        while (!this.stopThreads) {
            ChunkTask task = this.pollTask();

            if (task == null)
                synchronized (this) {
                    try {
                        if (this.stopThreads || !highPriorityTasks.isEmpty() || !lowPriorityTasks.isEmpty()) continue;
                        this.idleThreads++;
                        this.wait();
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                    this.idleThreads--;
                }

            if (task == null)
                continue;

            task.runTask(builderResources);
        }
    }

    public void schedule(ChunkTask chunkTask) {
        if (chunkTask == null)
            return;

        if (chunkTask.highPriority) {
            this.highPriorityTasks.offer(chunkTask);
        }
        else {
            this.lowPriorityTasks.offer(chunkTask);
        }

        synchronized (this) {
            this.notify();
        }
    }

    @Nullable
    private ChunkTask pollTask() {
        ChunkTask task = this.highPriorityTasks.poll();

        if (task == null)
            task = this.lowPriorityTasks.poll();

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
        CompileResult stale;
        while ((stale = compileResults.poll()) != null) {
            stale.renderedLayers.values().forEach(UploadBuffer::release);
        }
    }

    public boolean updateSections() {
        CompileResult result;
        boolean flag = false;
        while ((result = this.compileResults.poll()) != null) {
            flag = true;
            doSectionUpdate(result);
        }

        return flag;
    }

    public void scheduleSectionUpdate(CompileResult compileResult) {
        this.compileResults.add(compileResult);
    }

    private void doSectionUpdate(CompileResult compileResult) {
        RenderSection section = compileResult.renderSection;
        if (!compileResult.isSectionStateValid()) {
            compileResult.renderedLayers.values().forEach(UploadBuffer::release);
            return;
        }
        if (compileResult.sceneKey != null && !compileResult.isSceneStateValid()) {
            SceneManager.INSTANCE.recordDroppedCompletion();
            compileResult.renderedLayers.values().forEach(UploadBuffer::release);
            return;
        }
        if (compileResult.terrainSurfaceKey != null && !compileResult.isTerrainSurfaceStateValid()) {
            TerrainSurfaceManager.INSTANCE.metrics().recordRejected();
            compileResult.renderedLayers.values().forEach(UploadBuffer::release);
            return;
        }

        ChunkArea renderArea = section.getChunkArea();
        DrawBuffers drawBuffers = renderArea.getDrawBuffers();

        // Check if area has been dismissed before uploading
        WorldRenderer worldRenderer = WorldRenderer.getInstance();
        ChunkAreaManager chunkAreaManager = worldRenderer == null ? null : worldRenderer.getChunkAreaManager();
        if (chunkAreaManager == null) {
            compileResult.renderedLayers.values()
                    .forEach(UploadBuffer::release);
            return;
        }
        if (chunkAreaManager.getChunkArea(renderArea.index) != renderArea) {
            compileResult.renderedLayers.values()
                                        .forEach(UploadBuffer::release);
            return;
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
                UploadBuffer uploadBuffer = renderLayers.get(renderType);

                if (uploadBuffer != null) {
                    drawBuffers.upload(section, uploadBuffer, renderType);
                }
                else {
                    section.resetDrawParameters(renderType);
                }
            }

            compileResult.updateSection();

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
                    if (compileResult.renderSection.isSceneStateValid(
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
            UploadBuffer uploadBuffer = compileResult.renderedLayers.get(TerrainRenderType.TRANSLUCENT);
            drawBuffers.upload(section, uploadBuffer, TerrainRenderType.TRANSLUCENT);
        }
    }

    public boolean isIdle() {
        return this.idleThreads == this.threads.length && this.compileResults.isEmpty();
    }

    public boolean hasPendingWork() {
        return !this.highPriorityTasks.isEmpty()
                || !this.lowPriorityTasks.isEmpty()
                || !this.compileResults.isEmpty()
                || !this.isIdle();
    }

    public void clearBatchQueue() {
        while (!this.highPriorityTasks.isEmpty()) {
            ChunkTask chunkTask = this.highPriorityTasks.poll();
            if (chunkTask != null) {
                chunkTask.cancel();
            }
        }

        while (!this.lowPriorityTasks.isEmpty()) {
            ChunkTask chunkTask = this.lowPriorityTasks.poll();
            if (chunkTask != null) {
                chunkTask.cancel();
            }
        }
    }

    public String getStats() {
        int taskCount = highPriorityTasks.size() + lowPriorityTasks.size();
        return String.format("iT: %d Ts: %d", this.idleThreads, taskCount);
    }

    public BuilderResources[] getResourcesArray() {
        return resources;
    }
}
