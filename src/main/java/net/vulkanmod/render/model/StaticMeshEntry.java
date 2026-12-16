package net.vulkanmod.render.model;

/** Render-thread lifetime of cached local geometry. */
abstract class StaticMeshEntry implements AutoCloseable {
    private enum State { NEW, BUILDING, READY, INVALID, RELEASED }

    private State state = State.NEW;
    private long revision;
    private int bytes;

    final int build(long revision) {
        if (state != State.NEW) throw new IllegalStateException("Mesh already built");
        state = State.BUILDING;
        try {
            bytes = buildLocal();
            this.revision = revision;
            state = State.READY;
            return bytes;
        } finally {
            if (state == State.BUILDING) close();
        }
    }

    final boolean ready(long revision) {
        return state == State.READY && this.revision == revision;
    }

    final int invalidate() {
        state = State.INVALID;
        int released = bytes;
        close();
        return released;
    }

    protected abstract int buildLocal();
    protected abstract void release();

    @Override
    public final void close() {
        if (state == State.RELEASED) return;
        release();
        bytes = 0;
        state = State.RELEASED;
    }
}
