package net.vulkanmod.render.chunk.buffer;

import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.chunk.util.StaticQueue;
import net.vulkanmod.vulkan.memory.buffer.IndirectBuffer;

/** Render-thread snapshots. Queue order, published geometry and the view determine visibility. */
abstract class TerrainSelection {
    private StaticQueue<?> queue;
    private long revision;
    private long geometry;
    private Vec3 view;

    final boolean matches(StaticQueue<?> sections, long version, Vec3 camera) {
        return queue == sections && revision == sections.revision() && geometry == version
                && (view.x == camera.x && view.y == camera.y && view.z == camera.z
                    || DrawBuffers.MOVING_TERRAIN_CACHE && sameSelection(view, camera));
    }

    abstract boolean sameSelection(Vec3 previous, Vec3 current);

    // visibleFaces uses half-open, section-aligned intervals on all three axes.
    static boolean sameSection(Vec3 a, Vec3 b) {
        return section(a.x) == section(b.x) && section(a.y) == section(b.y) && section(a.z) == section(b.z);
    }

    private static int section(double coordinate) {
        return (int) Math.floor(coordinate) >> 4;
    }

    final void capture(StaticQueue<?> sections, long version, Vec3 camera) {
        queue = sections;
        revision = sections.revision();
        geometry = version;
        view = camera;
    }

    static final class Sides extends TerrainSelection {
        int hits;
        long skippedIndices;

        @Override
        boolean sameSelection(Vec3 previous, Vec3 current) {
            if (!sameSection(previous, current)) return false;
            boolean banded = DrawBuffers.BANDED_CULLING;
            return OrderedSideCulling.sameAxis(previous.x, current.x, section(previous.x) << 4, banded)
                    && OrderedSideCulling.sameAxis(previous.z, current.z, section(previous.z) << 4, banded)
                    && (!banded || (OrderedSideCulling.sameAxis(previous.y, current.y, section(previous.y) << 4, true)
                    && OrderedSideCulling.sameDiagonal(previous.x + previous.z, current.x + current.z)
                    && OrderedSideCulling.sameDiagonal(previous.x - previous.z, current.x - current.z)));
        }
    }

    static final class Range extends TerrainSelection {
        private IndirectBuffer buffer;
        private long epoch;
        private long offset;
        private int capacity;
        private boolean directional;
        private boolean sides;
        int count;
        int ranges;
        long indices;

        @Override
        boolean sameSelection(Vec3 previous, Vec3 current) {
            // Side stream replacement advances geometryVersion before any range can match.
            return sides || !directional || sameSection(previous, current);
        }

        // Only the immediately preceding use of this retired slot proves that the
        // bytes survived. The current frame appends, so its prefix ends at offset.
        boolean reuse(IndirectBuffer target, int autoCapacity, boolean cull, boolean sideIndices) {
            if (buffer != target || epoch + 1 != target.slotEpoch() || offset != target.getUsedBytes()
                    || capacity != autoCapacity || directional != cull || sides != sideIndices) return false;
            target.appendMapped(count * TerrainCommands.STRIDE);
            epoch = target.slotEpoch();
            return true;
        }

        void record(IndirectBuffer target, int autoCapacity, boolean cull, boolean sideIndices,
                    int commands, int visibleRanges, long indexCount) {
            buffer = target;
            epoch = target.slotEpoch();
            offset = target.getOffset();
            capacity = autoCapacity;
            directional = cull;
            sides = sideIndices;
            count = commands;
            ranges = visibleRanges;
            indices = indexCount;
        }
    }
}
