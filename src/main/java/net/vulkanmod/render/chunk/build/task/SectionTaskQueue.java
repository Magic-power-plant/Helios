package net.vulkanmod.render.chunk.build.task;

import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import net.vulkanmod.render.chunk.RenderSection;

import java.util.List;

/** One priority class, accessed under the dispatcher's worker monitor. */
final class SectionTaskQueue {
    private static final long AGE_STEP_NS = 150_000_000L;
    private final List<ObjectLinkedOpenHashSet<ChunkTask>> buckets = List.of(
            new ObjectLinkedOpenHashSet<>(), new ObjectLinkedOpenHashSet<>(), new ObjectLinkedOpenHashSet<>());
    private final boolean dynamic;
    private int x, y, z;

    SectionTaskQueue(boolean dynamic) {
        this.dynamic = dynamic;
    }

    void moveCamera(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int distance(RenderSection section) {
        int dx = (section.xOffset() >> 4) - x;
        int dy = (section.yOffset() >> 4) - y;
        int dz = (section.zOffset() >> 4) - z;
        return Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
    }

    private int bucket(ChunkTask task) {
        if (!dynamic || task.playerEditNs != 0) return 0;
        int distance = distance(task.section);
        if (distance <= 2) return 0;
        return distance <= 6 ? 1 : 2;
    }

    void add(ChunkTask task) {
        buckets.get(bucket(task)).add(task);
    }

    void remove(ChunkTask task) {
        for (var queue : buckets) queue.remove(task);
    }

    ChunkTask poll(long now, boolean throttleFar) {
        ChunkTask best = null;
        int bestRank = Integer.MAX_VALUE;
        // Reclassify only exposed heads. A camera move never scans the entire backlog.
        for (int i = 0; i < buckets.size(); i++) {
            var queue = buckets.get(i);
            while (!queue.isEmpty()) {
                ChunkTask head = queue.first();
                if (!head.current()) {
                    queue.removeFirst();
                    continue;
                }
                int target = bucket(head);
                if (target != i) {
                    queue.removeFirst();
                    buckets.get(target).add(head);
                }
                if (throttleFar && target == 2) break;
                int rank = Math.max(0, target - (int) Math.min(2, (now - head.createdNs) / AGE_STEP_NS));
                if (best == null || rank < bestRank || rank == bestRank && head.createdNs < best.createdNs) {
                    bestRank = rank;
                    best = head;
                }
                break;
            }
        }
        if (best != null) remove(best);
        return best;
    }

    long oldestAge(long now) {
        long age = 0;
        for (var queue : buckets) {
            if (!queue.isEmpty()) age = Math.max(age, now - queue.first().createdNs);
        }
        return age;
    }

    int size() {
        return buckets.get(0).size() + buckets.get(1).size() + buckets.get(2).size();
    }

    void clear() {
        for (var queue : buckets) queue.clear();
    }
}
