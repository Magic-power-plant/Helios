package net.vulkanmod.render.chunk.build.task;

import net.vulkanmod.render.chunk.RenderSection;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SectionTaskQueueTest {
    private static BuildTask build(int x) {
        var section = new RenderSection(0, x * 16, 0, 0);
        return ChunkTask.createBuildTask(section, null, x, 0, 0, false, null, 0, null, 0);
    }

    @Test
    void nearWinsUntilTheOlderFarBuildAgesIntoTheSameBucket() {
        var queue = new SectionTaskQueue(true);
        var far = build(12);
        var near = build(1);
        queue.add(far);
        queue.add(near);
        assertSame(near, queue.poll(near.createdNs, false));
        queue.add(near);
        assertSame(far, queue.poll(near.createdNs + 300_000_000L, false));
        assertSame(near, queue.poll(near.createdNs + 300_000_000L, false));
        assertEquals(0, queue.size());
    }

    @Test
    void movingTheCameraPromotesWorkWhileBackpressureHoldsFarTasks() {
        var queue = new SectionTaskQueue(true);
        var near = build(0);
        var far = build(16);
        queue.add(near);
        queue.add(far);
        queue.moveCamera(16, 0, 0);
        assertSame(far, queue.poll(far.createdNs, true));
        assertNull(queue.poll(far.createdNs, true));
        assertSame(near, queue.poll(far.createdNs, false));
        assertEquals(0, queue.size());
    }

    @Test
    void disabledSchedulingKeepsFifoAndDiscardsCancelledWork() {
        var queue = new SectionTaskQueue(false);
        var cancelled = build(1);
        var far = build(12);
        var near = build(2);
        queue.add(cancelled);
        queue.add(far);
        queue.add(near);
        cancelled.cancel();
        assertSame(far, queue.poll(near.createdNs, false));
        assertSame(near, queue.poll(near.createdNs, false));
        assertNull(queue.poll(near.createdNs, false));
    }

    @Test
    void recyclingAndSameCoordinateRebuildsInvalidateLateCompletions() {
        var first = build(1);
        var section = first.section;
        var result = new CompileResult(first, true, null, 0, null, 0, null);
        var sort = new SortTransparencyTask(section);
        assertTrue(result.current());
        section.cancelTasks();
        assertFalse(result.current());
        assertFalse(sort.current());
        // A worker can finish constructing a result after the ticket has already advanced.
        var late = new CompileResult(first, true, null, 0, null, 0, null);
        assertFalse(late.current());
        section.setOrigin(32, 0, 0);
        section.setOrigin(16, 0, 0);
        assertFalse(result.current());
    }
}
