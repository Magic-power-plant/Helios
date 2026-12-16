package net.vulkanmod.baseline;

import net.minecraft.client.renderer.texture.SpriteLoader;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.LongAdder;

/** Only the initial resource load participates. Keep the game's futures and supplier order. */
public final class AtlasTrial {
    private static final Map<String, Atlas> atlases = new TreeMap<>();
    private static final LongAdder suppliers = new LongAdder();
    private static final LongAdder tasks = new LongAdder();
    private static volatile boolean startup = true;
    private static long first = Long.MAX_VALUE;
    private static long last;

    private record Atlas(int width, int height, int mip, int sprites, int layoutHash, long elapsedNs) {}

    public static Executor executor(int count, Executor original) {
        if (!startup) return original;
        suppliers.add(count);
        if (!"candidate".equals(System.getProperty("helios.baseline.experiment")) || count < 32) {
            tasks.add(count);
            return original;
        }
        // runSpriteSuppliers submits exactly one future per entry in a sequential stream.
        return new Executor() {
            private final List<Runnable> pending = new ArrayList<>(16);
            private int remaining = count;

            public void execute(Runnable command) {
                pending.add(command);
                if (--remaining == 0 || pending.size() == 16) {
                    List<Runnable> batch = List.copyOf(pending);
                    pending.clear();
                    tasks.increment();
                    original.execute(() -> batch.forEach(Runnable::run));
                }
            }
        };
    }

    public static synchronized void observe(String id, long start, SpriteLoader.Preparations result) {
        if (!startup) return;
        long end = System.nanoTime();
        first = Math.min(first, start);
        last = Math.max(last, end);
        int hash = 0;
        for (var entry : result.regions().entrySet()) {
            var sprite = entry.getValue();
            hash += entry.getKey().hashCode() ^ (31 * sprite.getX() + sprite.getY());
        }
        atlases.put(id, new Atlas(result.width(), result.height(), result.mipLevel(), result.regions().size(), hash, end - start));
    }

    public static synchronized Map<String, Object> finish() {
        startup = false;
        if (atlases.isEmpty() || suppliers.sum() == 0) throw new IllegalStateException("Missing startup atlas measurements");
        return Map.of("atlases", atlases, "suppliers", suppliers.sum(), "tasks", tasks.sum(),
                "spanNs", last - first, "titleUptimeMs", ManagementFactory.getRuntimeMXBean().getUptime());
    }
}
