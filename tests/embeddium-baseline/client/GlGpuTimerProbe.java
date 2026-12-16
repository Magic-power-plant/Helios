package net.vulkanmod.baseline;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.lwjgl.opengl.GL33.GL_FALSE;
import static org.lwjgl.opengl.GL33.GL_QUERY_RESULT;
import static org.lwjgl.opengl.GL33.GL_QUERY_RESULT_AVAILABLE;
import static org.lwjgl.opengl.GL33.GL_TIME_ELAPSED;
import static org.lwjgl.opengl.GL33.glBeginQuery;
import static org.lwjgl.opengl.GL33.glDeleteQueries;
import static org.lwjgl.opengl.GL33.glEndQuery;
import static org.lwjgl.opengl.GL33.glFinish;
import static org.lwjgl.opengl.GL33.glGenQueries;
import static org.lwjgl.opengl.GL33.glGetQueryObjecti;
import static org.lwjgl.opengl.GL33.glGetQueryObjecti64;

/** Optional full-client-render GPU timer for the isolated Embeddium baseline. */
public final class GlGpuTimerProbe {
    private static final int CAPACITY = 16;
    private static final int[] queries = new int[CAPACITY];
    private static final int[] queryFrames = new int[CAPACITY];
    private static final boolean[] inUse = new boolean[CAPACITY];
    private static final List<Sample> samples = new ArrayList<>();
    private static int nextFrame;
    private static int activeSlot = -1;
    private static int warmup;
    private static int sampleCount;
    private static boolean started;

    private GlGpuTimerProbe() {}

    private record Sample(int index, long gpuNs) {}

    public static synchronized void start(int warmupFrames, int frames) {
        if (started) throw new IllegalStateException("GPU timer already started");
        warmup = warmupFrames;
        sampleCount = frames;
        nextFrame = 0;
        activeSlot = -1;
        samples.clear();
        Arrays.fill(inUse, false);
        for (int i = 0; i < CAPACITY; i++) queries[i] = glGenQueries();
        started = true;
    }

    public static synchronized int beginFrame() {
        if (!started) return -1;
        drain();
        if (nextFrame >= warmup + sampleCount) return -1;
        int slot = -1;
        for (int i = 0; i < CAPACITY; i++) {
            if (!inUse[i]) {
                slot = i;
                break;
            }
        }
        if (slot < 0) throw new IllegalStateException("No available OpenGL timer query");
        queryFrames[slot] = nextFrame++;
        inUse[slot] = true;
        activeSlot = slot;
        glBeginQuery(GL_TIME_ELAPSED, queries[slot]);
        return slot;
    }

    public static synchronized void endFrame(int slot) {
        if (!started || slot < 0) return;
        if (slot != activeSlot) throw new IllegalStateException("Unbalanced OpenGL timer query");
        glEndQuery(GL_TIME_ELAPSED);
        activeSlot = -1;
    }

    public static synchronized java.util.Map<String, Object> finish() {
        if (!started) return null;
        glFinish();
        drain();
        if (samples.size() != warmup + sampleCount) {
            throw new IllegalStateException("Incomplete OpenGL GPU timer samples: " + samples.size());
        }
        double[] values = samples.stream()
                .filter(sample -> sample.index >= warmup)
                .mapToDouble(sample -> sample.gpuNs / 1e6)
                .toArray();
        Arrays.sort(values);
        glDeleteQueries(queries);
        started = false;
        return java.util.Map.of(
                "method", "GL_TIME_ELAPSED",
                "scope", "GameRenderer.render",
                "sampleCount", values.length,
                "medianMs", median(values),
                "p95Ms", values[(int) Math.ceil(values.length * 0.95) - 1],
                "meanMs", Arrays.stream(values).average().orElseThrow()
        );
    }

    private static void drain() {
        for (int i = 0; i < CAPACITY; i++) {
            if (!inUse[i] || i == activeSlot) continue;
            if (glGetQueryObjecti(queries[i], GL_QUERY_RESULT_AVAILABLE) == GL_FALSE) continue;
            long gpuNs = glGetQueryObjecti64(queries[i], GL_QUERY_RESULT);
            if (gpuNs < 0) throw new IllegalStateException("Invalid OpenGL GPU timer result");
            samples.add(new Sample(queryFrames[i], gpuNs));
            inUse[i] = false;
        }
    }

    private static double median(double[] sorted) {
        int middle = sorted.length / 2;
        return sorted.length % 2 == 0 ? (sorted[middle - 1] + sorted[middle]) / 2.0 : sorted[middle];
    }
}
