package net.vulkanmod.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;

import java.nio.ByteBuffer;

/**
 * A block of GPU-visible memory. Created and owned through {@link GpuDevice}; backends subclass it. Contents can
 * be replaced with {@link CommandEncoder#writeToBuffer} if the buffer has {@link #USAGE_COPY_DST}.
 */
public abstract class GpuBuffer implements AutoCloseable {
    public static final int USAGE_VERTEX = 1;
    public static final int USAGE_INDEX = 1 << 1;
    public static final int USAGE_COPY_DST = 1 << 2;
    public static final int USAGE_MAP_READ = 1 << 3;
    /** Readable by shaders as a storage buffer; requires {@link GpuDevice#supportsStorageBuffers()}. */
    public static final int USAGE_STORAGE = 1 << 4;
    /**
     * Hint: rewritten often, typically every frame. Kept in memory the CPU writes directly, with one copy per frame
     * in flight, so a rewrite costs a copy instead of a new allocation. Best written once per frame before its draws.
     */
    public static final int USAGE_STREAM = 1 << 5;

    private final int usage;
    private final long size;
    private boolean readbackPending;

    protected GpuBuffer(int usage, long size) {
        this.usage = usage;
        this.size = size;
    }

    public int usage() {
        return this.usage;
    }

    public long size() {
        return this.size;
    }

    /** Returns a non-owning view of a byte range in this buffer. */
    public final GpuBufferSlice slice(long offset, long length) {
        return new GpuBufferSlice(this, offset, length);
    }

    /**
     * Copies bytes into {@code out} from its position to its limit without advancing it.
     * Call on the render thread, after any texture readback into this buffer completes.
     */
    public final void read(long offset, ByteBuffer out) {
        RenderSystem.assertOnRenderThread();
        if (this.isClosed() || (this.usage & USAGE_MAP_READ) == 0) {
            throw new IllegalStateException("Reading requires an open USAGE_MAP_READ buffer");
        }
        this.checkNoPendingReadback();
        if (offset < 0 || offset > this.size - out.remaining()) {
            throw new IllegalArgumentException("Read range is outside the buffer");
        }
        if (out.isReadOnly()) {
            throw new IllegalArgumentException("Read destination is read-only");
        }
        if (out.hasRemaining()) {
            this.readBytes(offset, out.slice());
        }
    }

    protected void readBytes(long offset, ByteBuffer out) {
        throw new UnsupportedOperationException("Buffer does not support readback");
    }

    protected final boolean isReadbackPending() {
        return this.readbackPending;
    }

    final void checkNoPendingReadback() {
        if (this.readbackPending) {
            throw new IllegalStateException("Buffer already has a pending texture readback");
        }
    }

    final void beginReadback() {
        this.readbackPending = true;
    }

    final void finishReadback() {
        this.readbackPending = false;
    }

    final void notifyReadback(Runnable callback) {
        this.finishReadback();
        try {
            callback.run();
        } catch (RuntimeException exception) {
            LogUtils.getLogger().error("GPU texture readback callback failed", exception);
        }
    }

    public abstract boolean isClosed();

    @Override
    public abstract void close();
}
