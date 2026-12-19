package net.vulkanmod.render;

import net.vulkanmod.backend.RenderBackend;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class RenderManagerTest {
    @Test
    void ownsFrameLifecycleAndIgnoresDuplicateBoundaries() {
        var events = new ArrayList<String>();
        var manager = new RenderManager(() -> true);
        manager.initialize(RenderBackend.VULKAN, () -> events.add("init"), new RenderManager.FrameHooks(
                () -> events.add("begin"), () -> events.add("end")));

        assertEquals(RenderBackend.VULKAN, manager.backend());
        assertEquals(0L, manager.frameSerial());
        manager.beginFrame();
        manager.beginFrame();
        assertTrue(manager.isFrameOpen());
        manager.endFrame();
        manager.endFrame();

        assertFalse(manager.isFrameOpen());
        assertEquals(1L, manager.frameSerial());
        assertEquals(List.of("init", "begin", "end"), events);
    }

    @Test
    void enforcesRenderThreadAndReadyState() {
        var onRenderThread = new AtomicBoolean(false);
        var manager = new RenderManager(onRenderThread::get);
        assertThrows(IllegalStateException.class,
                () -> manager.initialize(RenderBackend.OPENGL, () -> {}, RenderManager.FrameHooks.none()));

        onRenderThread.set(true);
        assertThrows(IllegalStateException.class, manager::beginFrame);
        manager.initialize(RenderBackend.OPENGL, () -> {}, RenderManager.FrameHooks.none());
        assertTrue(manager.isInitialized());
        assertThrows(IllegalStateException.class,
                () -> manager.initialize(RenderBackend.VULKAN, () -> {}, RenderManager.FrameHooks.none()));
    }

    @Test
    void resizeUsesRegistrationSnapshot() {
        var events = new ArrayList<String>();
        var manager = readyManager(events);
        manager.addResizeCallback(() -> {
            events.add("first");
            manager.addResizeCallback(() -> events.add("late"));
        });
        manager.addResizeCallback(() -> events.add("second"));

        manager.notifyResize();
        assertEquals(List.of("init", "first", "second"), events);
        manager.notifyResize();
        assertEquals(List.of("init", "first", "second", "first", "second", "late"), events);
    }

    @Test
    void initializationFailureRollsBackInReverseOrderAndAllowsRetry() {
        var events = new ArrayList<String>();
        var manager = new RenderManager(() -> true);
        manager.addShutdownCallback(() -> events.add("first"));
        manager.addShutdownCallback(() -> events.add("second"));

        assertThrows(IllegalArgumentException.class, () -> manager.initialize(RenderBackend.VULKAN, () -> {
            manager.addShutdownCallback(() -> events.add("third"));
            throw new IllegalArgumentException("init");
        }, RenderManager.FrameHooks.none()));
        assertEquals(List.of("third", "second", "first"), events);
        assertFalse(manager.isInitialized());

        manager.initialize(RenderBackend.OPENGL, () -> events.add("retry"), RenderManager.FrameHooks.none());
        assertTrue(manager.isInitialized());
        assertEquals(List.of("third", "second", "first", "retry"), events);
    }

    @Test
    void shutdownRunsReverseOrderContinuesAfterFailuresAndIsIdempotent() {
        var events = new ArrayList<String>();
        var manager = readyManager(events);
        manager.addShutdownCallback(() -> events.add("first"));
        manager.addShutdownCallback(() -> {
            events.add("second");
            throw new IllegalArgumentException("close");
        });
        manager.addShutdownCallback(() -> events.add("third"));

        var failure = assertThrows(IllegalStateException.class, manager::shutdown);
        assertEquals(1, failure.getSuppressed().length);
        assertEquals(List.of("init", "third", "second", "first"), events);
        assertFalse(manager.isInitialized());
        manager.shutdown();
        assertEquals(List.of("init", "third", "second", "first"), events);
        assertThrows(IllegalStateException.class, manager::beginFrame);
    }

    @Test
    void failedFrameHooksDoNotLeaveFrameOpen() {
        var beginFailure = new RenderManager(() -> true);
        beginFailure.initialize(RenderBackend.VULKAN, () -> {}, new RenderManager.FrameHooks(
                () -> { throw new IllegalArgumentException("begin"); }, () -> {}));
        assertThrows(IllegalArgumentException.class, beginFailure::beginFrame);
        assertFalse(beginFailure.isFrameOpen());

        var endFailure = new RenderManager(() -> true);
        endFailure.initialize(RenderBackend.VULKAN, () -> {}, new RenderManager.FrameHooks(
                () -> {}, () -> { throw new IllegalArgumentException("end"); }));
        endFailure.beginFrame();
        assertThrows(IllegalArgumentException.class, endFailure::endFrame);
        assertFalse(endFailure.isFrameOpen());
    }

    private static RenderManager readyManager(List<String> events) {
        var manager = new RenderManager(() -> true);
        manager.initialize(RenderBackend.VULKAN, () -> events.add("init"), RenderManager.FrameHooks.none());
        return manager;
    }
}
