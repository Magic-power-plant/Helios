package net.vulkanmod.gpu;

import java.util.Objects;

/** A non-owning, bounds-checked byte range in a GPU buffer. Closing the buffer invalidates its slices. */
public record GpuBufferSlice(GpuBuffer buffer, long offset, long length) {
    public GpuBufferSlice {
        Objects.requireNonNull(buffer, "buffer");
        if (offset < 0 || length <= 0 || offset > buffer.size() - length) {
            throw new IllegalArgumentException("Buffer slice [" + offset + ", " + length
                    + "] is outside a " + buffer.size() + " byte buffer");
        }
        if (buffer.isClosed()) {
            throw new IllegalArgumentException("Cannot create a slice of a closed buffer");
        }
    }

    /** Returns a validated subrange relative to this slice. */
    public GpuBufferSlice slice(long relativeOffset, long subLength) {
        if (relativeOffset < 0 || subLength <= 0 || relativeOffset > this.length - subLength) {
            throw new IllegalArgumentException("Sub-slice is outside this buffer slice");
        }
        return new GpuBufferSlice(this.buffer, this.offset + relativeOffset, subLength);
    }

    /** Fails when the owning buffer has been closed since this slice was created. */
    public void validateOpen() {
        if (this.buffer.isClosed()) {
            throw new IllegalStateException("Buffer slice refers to a closed buffer");
        }
    }
}
