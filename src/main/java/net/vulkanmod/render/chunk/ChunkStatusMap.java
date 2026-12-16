package net.vulkanmod.render.chunk;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.world.level.ChunkPos;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.dev.PerformanceProbe.Count;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;

import java.util.function.LongConsumer;

public class ChunkStatusMap {
    private static final long RETRY_INTERVAL_NS = 250_000_000L;
    private static final int RETRY_BUDGET = 4;
    public static final byte DATA_READY = 0b1;
    public static final byte LIGHT_READY = 0b10;
    public static final byte NEIGHBOURS_READY = 0b100;
    public static final byte CHUNK_READY = DATA_READY | LIGHT_READY;
    public static final byte ALL_FLAGS = CHUNK_READY | NEIGHBOURS_READY;

    public static ChunkStatusMap INSTANCE;

    public static void createInstance(int renderDistance) {
        INSTANCE = new ChunkStatusMap(renderDistance);
    }

    private final Long2ByteOpenHashMap map;
    // Render thread only. Keep one entry per column, never a reference to a recycled section.
    private final LongLinkedOpenHashSet waiting = new LongLinkedOpenHashSet();
    private final LongLinkedOpenHashSet ready = new LongLinkedOpenHashSet();
    private final Long2LongLinkedOpenHashMap waitingSince = PerformanceProbe.ENABLED
            ? new Long2LongLinkedOpenHashMap() : null;
    private long lastRetryNs = System.nanoTime();

    public ChunkStatusMap(int renderDistance) {
        int diameter = renderDistance * 2 + 1;
        map = new Long2ByteOpenHashMap(diameter * diameter);
        map.defaultReturnValue((byte) 0);
    }

    public void updateDistance(int renderDistance) {
        // The new grid rediscovers visible dirty sections. Packet state belongs to the world.
        clearDeferredRebuilds();
    }

    public void setChunkStatus(int x, int z, byte flag) {
        long key = ChunkPos.asLong(x, z);
        byte previous = map.get(key);
        byte current = (byte) (previous | (flag & CHUNK_READY));
        if (current == previous) return;
        map.put(key, current);

        if ((previous & CHUNK_READY) != CHUNK_READY && (current & CHUNK_READY) == CHUNK_READY)
            updateNeighbours(x, z);
    }

    public void resetChunkStatus(int x, int z, byte flag) {
        long key = ChunkPos.asLong(x, z);
        byte previous = map.get(key);
        byte current = (byte) (previous & ~(flag & CHUNK_READY));
        if (current == previous) return;
        if (current == 0) map.remove(key);
        else map.put(key, current);

        if ((previous & CHUNK_READY) == CHUNK_READY)
            updateNeighbours(x, z);
    }

    public void updateNeighbours(int x, int z) {
        for (int x1 = x - 1; x1 <= x + 1; ++x1) {
            for (int z1 = z - 1; z1 <= z + 1; ++z1) {
                long key = ChunkPos.asLong(x1, z1);
                byte current = map.get(key);
                if (checkNeighbours(x1, z1)) {
                    if (current != ALL_FLAGS) {
                        map.put(key, ALL_FLAGS);
                        if (waiting.contains(key)) ready.add(key);
                    }
                } else if ((current & NEIGHBOURS_READY) != 0) {
                    byte remaining = (byte) (current & CHUNK_READY);
                    if (remaining == 0) map.remove(key);
                    else map.put(key, remaining);
                    ready.remove(key);
                }
            }
        }
    }

    public boolean checkNeighbours(int x, int z) {
        byte flags = CHUNK_READY;
        for (int x1 = x - 1; x1 <= x + 1; ++x1) {
            for (int z1 = z - 1; z1 <= z + 1; ++z1) {
                flags &= map.get(ChunkPos.asLong(x1, z1));

                if (flags != CHUNK_READY)
                    return false;
            }
        }
        return true;
    }

    public boolean chunkRenderReady(int x, int z) {
        byte status = map.get(ChunkPos.asLong(x, z));
        return status == ALL_FLAGS;
    }

    public boolean isRebuildDeferred(long key) {
        return waiting.contains(key);
    }

    public void deferRebuild(long key) {
        if (waiting.add(key) && waitingSince != null) {
            waitingSince.put(key, System.nanoTime());
            PerformanceProbe.count(Count.REBUILD_DEFERRED);
        }
    }

    void forgetRebuild(int x, int z) {
        long key = ChunkPos.asLong(x, z);
        waiting.remove(key);
        if (waitingSince != null) waitingSince.remove(key);
        ready.remove(key);
    }

    public void drainReadyRebuilds(long nowNs, LongConsumer rebuild) {
        if (waiting.isEmpty()) return;
        if (waitingSince != null) {
            PerformanceProbe.count(Count.REBUILD_WAITING_COLUMNS, waiting.size());
            PerformanceProbe.oldestDirty(nowNs - waitingSince.get(waitingSince.firstLongKey()));
        }

        // Rotate a bounded sample in case a readiness notification was missed.
        if (nowNs - lastRetryNs >= RETRY_INTERVAL_NS) {
            lastRetryNs = nowNs;
            int checks = Math.min(waiting.size(), RETRY_BUDGET);
            PerformanceProbe.neighbourRetries(checks);
            for (int i = 0; i < checks; i++) {
                long key = waiting.firstLong();
                waiting.addAndMoveToLast(key);
                if (map.get(key) == ALL_FLAGS) ready.add(key);
            }
        }

        while (!ready.isEmpty()) {
            long key = ready.removeFirstLong();
            waiting.remove(key);
            if (waitingSince != null) waitingSince.remove(key);
            PerformanceProbe.count(Count.REBUILD_WAKEUPS);
            rebuild.accept(key);
        }
    }

    private void clearDeferredRebuilds() {
        waiting.clear();
        if (waitingSince != null) waitingSince.clear();
        ready.clear();
        lastRetryNs = System.nanoTime();
    }

    public void reset() {
        map.clear();
        clearDeferredRebuilds();
    }

}
