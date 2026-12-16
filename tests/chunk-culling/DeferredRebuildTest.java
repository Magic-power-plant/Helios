package net.vulkanmod.render.chunk;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static net.vulkanmod.render.chunk.ChunkStatusMap.*;
import static org.junit.jupiter.api.Assertions.*;

class DeferredRebuildTest {
    private final ChunkStatusMap status = new ChunkStatusMap(6);
    private final List<Long> scheduled = new ArrayList<>();

    @Test
    void finalNeighbourWakesEachWaitingColumnOnceWithoutWaitingForRetry() {
        long origin = ChunkPos.asLong(0, 0);
        long west = ChunkPos.asLong(-1, 0);
        status.deferRebuild(origin);
        status.deferRebuild(origin);
        status.deferRebuild(west);
        status.deferRebuild(ChunkPos.asLong(5, 5));
        for (int x = -2; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                status.setChunkStatus(x, z, x == -1 && z == 1 ? DATA_READY : CHUNK_READY);
            }
        }
        long now = System.nanoTime();
        status.drainReadyRebuilds(now, scheduled::add);
        assertTrue(scheduled.isEmpty());
        status.setChunkStatus(-1, 1, LIGHT_READY);
        status.setChunkStatus(-1, 1, LIGHT_READY);
        status.drainReadyRebuilds(now, scheduled::add);
        assertEquals(2, scheduled.size());
        assertTrue(scheduled.containsAll(List.of(origin, west)));
        assertTrue(status.isRebuildDeferred(ChunkPos.asLong(5, 5)));
        assertFalse(status.isRebuildDeferred(origin));
        status.drainReadyRebuilds(now, scheduled::add);
        assertEquals(2, scheduled.size());
    }

    @Test
    void unloadBeforeDrainWithdrawsWakeupButRetainsDirtyColumn() {
        long key = ChunkPos.asLong(0, 0);
        status.deferRebuild(key);
        loadColumns(1);
        status.resetChunkStatus(1, -1, DATA_READY);
        status.drainReadyRebuilds(System.nanoTime(), scheduled::add);
        assertTrue(scheduled.isEmpty());
        assertFalse(status.chunkRenderReady(0, 0));
        assertTrue(status.isRebuildDeferred(key));
        status.setChunkStatus(1, -1, DATA_READY);
        status.drainReadyRebuilds(System.nanoTime(), scheduled::add);
        assertEquals(List.of(key), scheduled);
    }

    @Test
    void missedNotificationsAreRetriedInBoundedRoundRobinBatches() {
        loadColumns(6);
        // A full budget of unavailable columns must not starve later registrations.
        for (int x = -4; x < 6; x++) status.deferRebuild(ChunkPos.asLong(x, 0));
        long now = System.nanoTime() + 250_000_000L;
        status.drainReadyRebuilds(now, scheduled::add);
        assertTrue(scheduled.isEmpty());
        status.setChunkStatus(4, 0, LIGHT_READY);
        status.drainReadyRebuilds(now + 249_999_999L, scheduled::add);
        assertTrue(scheduled.isEmpty());
        status.drainReadyRebuilds(now + 250_000_000L, scheduled::add);
        assertEquals(4, scheduled.size());
        status.drainReadyRebuilds(now + 500_000_000L, scheduled::add);
        assertEquals(6, scheduled.size());
        assertTrue(status.isRebuildDeferred(ChunkPos.asLong(-4, 0)));
    }

    @Test
    void recycledColumnsAndReplacedGridsDiscardPendingWakeups() {
        status.deferRebuild(ChunkPos.asLong(0, 0));
        status.deferRebuild(ChunkPos.asLong(1, 0));
        loadColumns(2);
        status.forgetRebuild(0, 0);
        status.drainReadyRebuilds(System.nanoTime(), scheduled::add);
        assertEquals(List.of(ChunkPos.asLong(1, 0)), scheduled);
        status.resetChunkStatus(0, 0, LIGHT_READY);
        status.deferRebuild(ChunkPos.asLong(0, 0));
        status.setChunkStatus(0, 0, LIGHT_READY);
        status.updateDistance(8);
        assertTrue(status.chunkRenderReady(0, 0));
        assertFalse(status.isRebuildDeferred(ChunkPos.asLong(0, 0)));
        status.drainReadyRebuilds(System.nanoTime(), scheduled::add);
        assertEquals(1, scheduled.size());
        status.reset();
        assertFalse(status.chunkRenderReady(0, 0));
    }

    @Test
    void onlyDirtySectionsFromLatestVisibilityPassCanResume() {
        RenderSection section = new RenderSection(0, 0, -64, 0);
        section.setRebuildFrame(7);
        assertTrue(section.needsRebuildForFrame(7));
        assertFalse(section.needsRebuildForFrame(8));
        section.setOrigin(16, -64, 0);
        assertTrue(section.isDirty());
        assertFalse(section.needsRebuildForFrame(7));
        section.setRebuildFrame(8);
        section.setNotDirty();
        assertFalse(section.needsRebuildForFrame(8));
    }

    private void loadColumns(int count) {
        for (int x = -1; x <= count; x++) {
            for (int z = -1; z <= 1; z++) status.setChunkStatus(x, z, CHUNK_READY);
        }
    }
}
