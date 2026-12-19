package net.vulkanmod.render.chunk.graph;

import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.render.chunk.ChunkAreaManager;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.frustum.VFrustum;
import net.vulkanmod.render.chunk.util.ResettableQueue;
import org.joml.FrustumIntersection;

import java.util.Arrays;

/** Ordered subset of one BFS queue whose octree cells straddle the view frustum. */
final class FrustumBoundary {
    private final byte[][] cells;
    private final byte[][] snapshot;
    private int[] indices = new int[0];
    private int count;
    private boolean valid;

    FrustumBoundary(ChunkAreaManager areas) {
        cells = new byte[areas.size][];
        snapshot = new byte[areas.size][];
        for (int i = 0; i < areas.size; i++) {
            cells[i] = areas.getChunkArea(i).getFrustumBuffer();
            snapshot[i] = new byte[cells[i].length];
        }
    }

    void invalidate() {
        valid = false;
    }

    private boolean sameCells() {
        if (!valid) return false;
        for (int i = 0; i < cells.length; i++) {
            if (!Arrays.equals(cells[i], snapshot[i])) return false;
        }
        return true;
    }

    int firstChange(ResettableQueue<RenderSection> queue, long frame, VFrustum frustum, int maxChanges) {
        if (sameCells()) {
            PerformanceProbe.count(PerformanceProbe.Count.GRAPH_BOUNDARY_HITS);
            PerformanceProbe.count(PerformanceProbe.Count.GRAPH_BOUNDARY_SKIPPED, queue.size() - count);
            for (int i = 0; i < count; i++) {
                int index = indices[i];
                RenderSection section = queue.get(index);
                if (section.visibleIn(frame) != frustum.testSection(section)) return index;
            }
            return -1;
        }

        // Both accepted and rejected neighbours matter. A previously hidden path can open
        // through any rejected neighbour. Only direction costs are independent of the view.
        valid = false;
        count = 0;
        for (int i = 0; i < queue.size(); i++) {
            RenderSection section = queue.get(i);
            if (section.directionChanges > maxChanges) continue;
            byte cell = section.getChunkArea().inFrustum(section.frustumIndex);
            boolean visible = cell == FrustumIntersection.INSIDE;
            if (cell == FrustumIntersection.INTERSECT) {
                if (count == indices.length) indices = Arrays.copyOf(indices, Math.max(128, count * 2));
                indices[count++] = i;
                visible = frustum.testSection(section);
            }
            if (section.visibleIn(frame) != visible) return i;
        }
        for (int i = 0; i < cells.length; i++) {
            System.arraycopy(cells[i], 0, snapshot[i], 0, cells[i].length);
        }
        valid = true;
        return -1;
    }
}
