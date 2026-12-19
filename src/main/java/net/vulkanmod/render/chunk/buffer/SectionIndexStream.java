package net.vulkanmod.render.chunk.buffer;

import java.nio.ByteBuffer;

/** One published index range per section. Previous views may still be in flight. */
abstract class SectionIndexStream {
    interface Storage {
        int indexSize();
        int reserve(int indices);
        ByteBuffer range(int firstIndex, int indices);
        void retire(int firstIndex);
    }

    final DrawBuffers.DrawParameters draw = new DrawBuffers.DrawParameters();
    private Storage owner;
    private long selection;

    SectionIndexStream(int vertexOffset, int baseInstance) {
        draw.set(0, -1, vertexOffset, baseInstance);
    }

    protected abstract int indexCount(long selection);
    protected abstract void writeIndices(ByteBuffer destination, int indexSize, long selection);

    final boolean matches(Storage storage, long selection) {
        return owner == storage && this.selection == selection;
    }

    final boolean update(Storage storage, long selection) {
        if (matches(storage, selection)) return false;
        int count = indexCount(selection);
        int first = -1;
        if (count > 0) {
            first = storage.reserve(count);
            try {
                ByteBuffer range = storage.range(first, count);
                writeIndices(range, storage.indexSize(), selection);
                if (range.hasRemaining()) throw new IllegalStateException("Incomplete section indices");
            } catch (RuntimeException | Error failure) {
                storage.retire(first);
                throw failure;
            }
        }
        release();
        owner = storage;
        this.selection = selection;
        draw.firstIndex = first;
        draw.indexCount = count;
        return true;
    }

    final void release() {
        if (owner != null && draw.firstIndex >= 0) owner.retire(draw.firstIndex);
        owner = null;
        draw.firstIndex = -1;
        draw.indexCount = 0;
    }
}
