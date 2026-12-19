package net.vulkanmod.render.chunk.graph;

import net.vulkanmod.dev.PerformanceProbe;

import java.util.Arrays;

/** Accumulate requests until the next uncaptured terrain setup on the render thread. */
public final class GraphInvalidations {
    public enum Reason {
        TRANSLATION, ROTATION, PROJECTION, CULL_MODE, DIRTY, EXTERNAL, RESET,
        FULL_RESULT, TOPOLOGY, BLOCK_ENTITIES, DRAW_DATA, TRANSPARENT_INDEX, REJECTED, NEIGHBOUR_RETRY,
        CAMERA_SECTION;

        public final int bit = 1 << ordinal();
    }

    private static final int VIEW = Reason.TRANSLATION.bit | Reason.ROTATION.bit | Reason.PROJECTION.bit;
    private static final int TRAVERSAL = VIEW | Reason.CAMERA_SECTION.bit
            | Reason.CULL_MODE.bit | Reason.EXTERNAL.bit | Reason.RESET.bit | Reason.TOPOLOGY.bit
            | Reason.BLOCK_ENTITIES.bit;
    private static final int CONSERVATIVE = TRAVERSAL | Reason.DIRTY.bit | Reason.FULL_RESULT.bit
            | Reason.TRANSPARENT_INDEX.bit | Reason.REJECTED.bit;

    private final int traversalMask;
    private final int[] counts = new int[Reason.values().length];
    private int pending;

    public GraphInvalidations(boolean reuse) {
        traversalMask = reuse ? TRAVERSAL : CONSERVATIVE;
    }

    public void request(Reason reason) {
        pending |= reason.bit;
        counts[reason.ordinal()]++;
    }

    public boolean needsTraversal() {
        return (pending & traversalMask) != 0;
    }

    public boolean canResume(boolean exactView) {
        int eligible = exactView ? VIEW : Reason.TRANSLATION.bit;
        return (pending & eligible) != 0 && (pending & traversalMask & ~eligible) == 0;
    }

    public boolean has(Reason reason) {
        return (pending & reason.bit) != 0;
    }

    public void consume() {
        if (pending == 0) return;
        PerformanceProbe.graphRequests(pending, pending & traversalMask, counts);
        pending = 0;
        Arrays.fill(counts, 0);
    }

    public void reset() {
        pending = 0;
        Arrays.fill(counts, 0);
        request(Reason.RESET);
    }
}
