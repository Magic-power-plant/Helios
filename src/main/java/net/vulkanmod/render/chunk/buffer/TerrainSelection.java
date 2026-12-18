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
                && view.x == camera.x && view.y == camera.y && view.z == camera.z;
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
