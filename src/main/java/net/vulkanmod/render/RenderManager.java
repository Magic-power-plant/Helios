package net.vulkanmod.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.backend.RenderBackend;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Render-thread owner for the backend-independent renderer lifecycle.
 *
 * <p>The backend still owns Vulkan/OpenGL objects. This manager owns when those objects may be used and gives
 * frame, resize and shutdown services one entry point. It deliberately mirrors blaze3d's explicit renderer
 * initialization/shutdown boundary without importing version-specific renderpearl APIs.</p>
 */
public final class RenderManager {
    private enum State { NEW, INITIALIZING, READY, CLOSING, CLOSED }

    /** Backend work performed at the vanilla frame boundaries. */
    public record FrameHooks(Runnable begin, Runnable end) {
        public FrameHooks {
            Objects.requireNonNull(begin, "begin");
            Objects.requireNonNull(end, "end");
        }

        public static FrameHooks none() {
            return new FrameHooks(() -> {}, () -> {});
        }
    }

    private static final class Holder {
        private static final RenderManager INSTANCE = new RenderManager(RenderSystem::isOnRenderThread);
    }

    private final BooleanSupplier onRenderThread;
    private final List<Runnable> resizeCallbacks = new ArrayList<>();
    private final List<Runnable> shutdownCallbacks = new ArrayList<>();

    private State state = State.NEW;
    private RenderBackend backend;
    private FrameHooks frameHooks;
    private boolean frameOpen;
    private long frameSerial;

    RenderManager(BooleanSupplier onRenderThread) {
        this.onRenderThread = Objects.requireNonNull(onRenderThread, "onRenderThread");
    }

    public static RenderManager getInstance() {
        return Holder.INSTANCE;
    }

    /** Called once by the selected backend after vanilla has created its render context. */
    public synchronized void initialize(RenderBackend backend, Runnable initializer, FrameHooks frameHooks) {
        assertOnRenderThread();
        Objects.requireNonNull(backend, "backend");
        Objects.requireNonNull(initializer, "initializer");
        Objects.requireNonNull(frameHooks, "frameHooks");
        if (state != State.NEW) {
            throw new IllegalStateException("RenderManager is already " + state);
        }

        state = State.INITIALIZING;
        try {
            initializer.run();
            this.backend = backend;
            this.frameHooks = frameHooks;
            state = State.READY;
        } catch (RuntimeException | Error failure) {
            this.backend = null;
            this.frameHooks = null;
            state = State.NEW;
            try {
                runShutdownCallbacks();
            } catch (IllegalStateException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** Starts one backend frame. Repeated calls before {@link #endFrame()} are ignored. */
    public void beginFrame() {
        assertReady();
        synchronized (this) {
            if (frameOpen) {
                return;
            }
            frameOpen = true;
            frameSerial++;
        }
        try {
            frameHooks.begin().run();
        } catch (RuntimeException | Error failure) {
            synchronized (this) {
                frameOpen = false;
            }
            throw failure;
        }
    }

    /** Ends the current backend frame. Repeated calls are ignored. */
    public void endFrame() {
        assertReady();
        synchronized (this) {
            if (!frameOpen) {
                return;
            }
            frameOpen = false;
        }
        frameHooks.end().run();
    }

    public synchronized void addResizeCallback(Runnable callback) {
        assertReady();
        resizeCallbacks.add(Objects.requireNonNull(callback, "callback"));
    }

    /** Called after the backend has rebuilt its swapchain and frame-slot resources. */
    public void notifyResize() {
        assertReady();
        List<Runnable> callbacks;
        synchronized (this) {
            callbacks = List.copyOf(resizeCallbacks);
        }
        callbacks.forEach(Runnable::run);
    }

    /** Adds a release action; callbacks run in reverse acquisition order. */
    public synchronized void addShutdownCallback(Runnable callback) {
        if (state != State.NEW && state != State.INITIALIZING && state != State.READY) {
            throw new IllegalStateException("RenderManager is " + state);
        }
        shutdownCallbacks.add(Objects.requireNonNull(callback, "callback"));
    }

    /** Runs registered release actions once, continuing after individual failures. */
    public void shutdown() {
        assertOnRenderThread();
        synchronized (this) {
            if (state == State.CLOSING || state == State.CLOSED) {
                return;
            }
            state = State.CLOSING;
            resizeCallbacks.clear();
        }
        try {
            runShutdownCallbacks();
        } finally {
            synchronized (this) {
                backend = null;
                frameHooks = null;
                frameOpen = false;
                state = State.CLOSED;
            }
        }
    }

    private void runShutdownCallbacks() {
        List<Runnable> callbacks;
        synchronized (this) {
            callbacks = new ArrayList<>(shutdownCallbacks);
            shutdownCallbacks.clear();
        }
        IllegalStateException failure = null;
        for (int i = callbacks.size() - 1; i >= 0; i--) {
            try {
                callbacks.get(i).run();
            } catch (RuntimeException | Error callbackFailure) {
                if (failure == null) {
                    failure = new IllegalStateException("One or more render shutdown callbacks failed");
                }
                failure.addSuppressed(callbackFailure);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    public synchronized boolean isInitialized() {
        return state == State.READY;
    }

    public synchronized boolean isFrameOpen() {
        return frameOpen;
    }

    public synchronized long frameSerial() {
        return frameSerial;
    }

    public synchronized RenderBackend backend() {
        if (backend == null) {
            throw new IllegalStateException("RenderManager is not initialized");
        }
        return backend;
    }

    private void assertReady() {
        assertOnRenderThread();
        if (!isInitialized()) {
            throw new IllegalStateException("RenderManager is not ready: " + state);
        }
    }

    private void assertOnRenderThread() {
        if (!onRenderThread.getAsBoolean()) {
            throw new IllegalStateException("RenderManager must be accessed on the render thread");
        }
    }
}
