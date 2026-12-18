package net.vulkanmod.render.chunk.buffer;

import net.vulkanmod.render.chunk.buffer.DrawBuffers.DrawParameters;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Render-thread encoder for one area, layer and bound pair of buffers. */
final class TerrainCommands {
    static final int STRIDE = 32;
    private final ByteBuffer scratch;
    private ByteBuffer data;
    private int start;
    private int capacity;
    private int count;
    private int previousCount;
    private int nextVertex;
    private int instance;

    TerrainCommands(int maxCommands) {
        scratch = ByteBuffer.allocateDirect(maxCommands * STRIDE + STRIDE - 1)
                .alignedSlice(STRIDE).order(ByteOrder.nativeOrder());
    }

    void begin(int autoIndexCapacity) {
        begin(autoIndexCapacity, scratch.clear(), 0);
    }

    void begin(int autoIndexCapacity, ByteBuffer destination, int offset) {
        data = destination;
        start = offset;
        count = 0;
        capacity = autoIndexCapacity;
        beginSection();
    }

    void beginSection() {
        previousCount = 0;
    }

    int count() {
        return count;
    }

    ByteBuffer bytes() {
        if (data != scratch) throw new IllegalStateException("Commands already mapped");
        return scratch.limit(count * STRIDE);
    }

    void append(DrawParameters draw) {
        int indices = draw.indexCount;
        int vertex = draw.vertexOffset;
        boolean automatic = draw.firstIndex == -1;
        // Upload already ensures each bucket fits. At most one new command per bucket,
        // even when the previous command has room for just part of this one.
        if (automatic && previousCount > 0 && vertex == nextVertex && instance == draw.baseInstance) {
            int take = Math.min(capacity - previousCount, indices);
            previousCount += take;
            data.putInt(start + (count - 1) * STRIDE, previousCount);
            nextVertex += take / 6 * 4;
            indices -= take;
            if (indices == 0) return;
            vertex = nextVertex;
        }

        int offset = start + count * STRIDE;
        data.putInt(offset, indices);
        data.putInt(offset + 4, 1);
        data.putInt(offset + 8, automatic ? 0 : draw.firstIndex);
        data.putInt(offset + 12, vertex);
        data.putInt(offset + 16, draw.baseInstance);
        count++;
        previousCount = automatic && indices < capacity ? indices : 0;
        nextVertex = vertex + indices / 6 * 4;
        instance = draw.baseInstance;
    }

    /** Consume the mapped commands independently of where the writer split the quad stream. */
    static final class Verifier {
        private final long address;
        private final int count;
        private final int capacity;
        private int command;
        private int consumed;

        Verifier(long address, int count, int autoIndexCapacity) {
            this.address = address;
            this.count = count;
            this.capacity = autoIndexCapacity;
        }

        boolean matches(DrawParameters draw) {
            if (draw.indexCount <= 0 || draw.indexCount % 6 != 0) return false;
            int remaining = draw.indexCount;
            int vertex = draw.vertexOffset;
            while (remaining > 0) {
                if (command >= count) return false;
                long ptr = address + (long) command * STRIDE;
                int indices = MemoryUtil.memGetInt(ptr);
                if (indices <= 0 || indices % 6 != 0 || MemoryUtil.memGetInt(ptr + 4) != 1
                        || MemoryUtil.memGetInt(ptr + 8) != Math.max(0, draw.firstIndex)
                        || MemoryUtil.memGetInt(ptr + 16) != draw.baseInstance) return false;
                if (draw.firstIndex == -1) {
                    if (indices > capacity) return false;
                } else if (consumed != 0 || indices != draw.indexCount) {
                    return false;
                }
                // Both runs use the same six-index pattern, so equality of the first
                // vertex proves equality for every quad in their common prefix.
                if (MemoryUtil.memGetInt(ptr + 12) + consumed / 6 * 4 != vertex) return false;
                int prefix = Math.min(indices - consumed, remaining);
                remaining -= prefix;
                vertex += prefix / 6 * 4;
                consumed += prefix;
                if (consumed == indices) {
                    consumed = 0;
                    command++;
                }
            }
            return true;
        }

        boolean atBoundary() {
            return consumed == 0;
        }

        boolean complete() {
            return atBoundary() && command == count;
        }
    }
}
