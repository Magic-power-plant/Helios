package net.vulkanmod.integration.runtime;

import java.util.ArrayDeque;
import java.util.Deque;

/** Render-thread lifecycle. Register each release action as its resource is acquired. */
public abstract class AbstractRenderIntegration implements AutoCloseable {
    private enum State { NEW, PREPARED, ACTIVE, CLOSED }
    private State state = State.NEW;
    private final Deque<Runnable> releases = new ArrayDeque<>();

    public final void prepare() {
        transition(State.NEW, State.PREPARED, this::onPrepare);
    }

    public final void activate() {
        transition(State.PREPARED, State.ACTIVE, this::onActivate);
    }

    private void transition(State expected, State next, Runnable action) {
        if (state != expected) throw new IllegalStateException(getClass().getName() + " in " + state);
        try {
            action.run();
            state = next;
        } catch (RuntimeException | Error failure) {
            try {
                close();
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    protected void onPrepare() {}
    protected void onActivate() {}

    protected final void onClose(Runnable release) {
        if (state == State.CLOSED) throw new IllegalStateException("Integration already closed");
        releases.push(release);
    }

    @Override
    public final void close() {
        if (state == State.CLOSED) return;
        state = State.CLOSED;
        IllegalStateException errors = null;
        while (!releases.isEmpty()) {
            try {
                releases.pop().run();
            } catch (RuntimeException | Error failure) {
                if (errors == null) errors = new IllegalStateException("Integration cleanup failed");
                errors.addSuppressed(failure);
            }
        }
        if (errors != null) throw errors;
    }
}
