package net.vulkanmod.render.chunk.cull;

import net.minecraft.world.phys.Vec3;
import net.vulkanmod.Initializer;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.render.chunk.graph.SectionGraph;
import net.vulkanmod.render.vertex.TerrainRenderType;

/** Render-thread owner. An unverified submission is always shadowed by the CPU path. */
public abstract class ChunkCuller implements AutoCloseable {
    public interface Batch {
        void draw(int areaIndex);
    }

    private enum State { VERIFYING, ACTIVE, DISABLED, CLOSED }

    private State state = State.VERIFYING;
    private long checkedSections;
    private long checkedCommands;
    private long visibleSections;
    private long visibleCommands;

    public final Batch prepare(SectionGraph graph, Vec3 camera, TerrainRenderType layer, boolean directional) {
        if (state == State.DISABLED || state == State.CLOSED) return null;
        if (graph.candidateCount() == 0 || graph.cullingFrustum() == null || !graph.cullingFrustum().ready()) {
            return null;
        }
        long start = PerformanceProbe.start(PerformanceProbe.Cpu.CHUNK_CULLING);
        try {
            Batch batch = dispatch(graph, camera, layer, directional);
            if (batch != null && state == State.ACTIVE) return batch;
        } catch (RuntimeException | LinkageError failure) {
            state = State.DISABLED;
            Initializer.LOGGER.warn("GPU_CHUNK_CULLING disabled, using CPU for {}", layer, failure);
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.CHUNK_CULLING, start);
        }
        PerformanceProbe.count(PerformanceProbe.Count.CULL_FALLBACKS);
        return null;
    }

    protected abstract Batch dispatch(SectionGraph graph, Vec3 camera, TerrainRenderType layer, boolean directional);

    /** Called only after the renderer has waited for the corresponding frame fence. */
    public final void retire(int slot) {
        if (state == State.DISABLED || state == State.CLOSED) return;
        long start = PerformanceProbe.start(PerformanceProbe.Cpu.CHUNK_CULLING);
        try {
            verifyCompleted(slot);
        } catch (RuntimeException failure) {
            state = State.DISABLED;
            Initializer.LOGGER.warn("GPU_CHUNK_CULLING failed slot {} verification, using CPU", slot, failure);
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.CHUNK_CULLING, start);
        }
    }

    protected abstract void verifyCompleted(int slot);

    protected final void verified(int sections, int commands, int drawnSections, int drawnCommands) {
        checkedSections += sections;
        checkedCommands += commands;
        visibleSections += drawnSections;
        visibleCommands += drawnCommands;
        PerformanceProbe.count(PerformanceProbe.Count.CULL_VISIBLE_SECTIONS, drawnSections);
        PerformanceProbe.count(PerformanceProbe.Count.CULL_VISIBLE_COMMANDS, drawnCommands);
        if (state == State.VERIFYING && drawnCommands > 0) {
            state = State.ACTIVE;
            Initializer.LOGGER.info("GPU_CHUNK_CULLING active sections={} visibleCommands={}/{}", sections, drawnCommands, commands);
        }
    }

    @Override
    public void close() {
        if (state == State.CLOSED) return;
        Initializer.LOGGER.info("GPU_CHUNK_CULLING final state={} checkedSections={} checkedCommands={} visibleSections={} visibleCommands={}",
                state, checkedSections, checkedCommands, visibleSections, visibleCommands);
        state = State.CLOSED;
        release();
    }

    protected abstract void release();
}
