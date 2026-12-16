package net.vulkanmod.render;

import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.Initializer;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded development census for immediate/VBO shader routing.
 *
 * The census is deliberately draw-oriented: a compatibility decision made by
 * bind() is not evidence that a draw happened. A row is emitted only when the
 * selected route reaches the Vulkan draw submission.
 */
public final class VboRouteDiagnostics {
    public enum Route {
        EXACT_NATIVE,
        EXPANDED_NATIVE,
        COMPATIBLE_NATIVE,
        STOCK_FALLBACK,
        SKIPPED
    }

    private static final boolean ENABLED = Boolean.getBoolean("vulkanmod.devMode")
            && Boolean.parseBoolean(System.getProperty("vulkanmod.devVboRoutes", "false"));
    private static long frameSerial = -1L;
    private static boolean emittedNoRoutes;
    private static final Map<Key, Counts> COUNTS = new LinkedHashMap<>();

    private VboRouteDiagnostics() {
    }

    public static void recordStock(VertexFormat source, GraphicsPipeline requested, Route route,
                                   int vertexCount, int indexCount) {
        if (!ENABLED) {
            return;
        }
        VertexFormat requestedFormat = requested == null ? null : requested.getVertexFormat();
        record("STOCK", "<none>", source == null ? null : source.toString(),
                requested == null ? null : requested.name,
                requestedFormat == null ? null : requestedFormat.toString(), route, vertexCount, indexCount);
    }

    public static void record(String category, String program, String sourceFormat,
                              String requestedPipeline, String requestedFormat, Route route,
                              int vertexCount, int indexCount) {
        if (!ENABLED) {
            return;
        }
        long currentFrame = Renderer.getInstance().getFrameSerial();
        if (frameSerial != currentFrame) {
            flush();
            frameSerial = currentFrame;
            emittedNoRoutes = false;
        }
        Key key = new Key(currentFrame, safe(category), safe(sourceFormat), safe(requestedPipeline),
                safe(requestedFormat), safe(program), route);
        Counts counts = COUNTS.computeIfAbsent(key, ignored -> new Counts());
        counts.drawCount++;
        counts.vertexCount += Math.max(0, vertexCount);
        counts.indexCount += Math.max(0, indexCount);
    }

    public static void flush() {
        if (!ENABLED || frameSerial < 0L) {
            return;
        }
        if (COUNTS.isEmpty()) {
            if (!emittedNoRoutes) {
                Initializer.LOGGER.info("VBO_ROUTE_SUMMARY frame={} status=no_routes", frameSerial);
                emittedNoRoutes = true;
            }
            return;
        }
        for (Map.Entry<Key, Counts> entry : COUNTS.entrySet()) {
            Key key = entry.getKey();
            Counts counts = entry.getValue();
            Initializer.LOGGER.info(
                    "VBO_ROUTE_SUMMARY frame={} category={} sourceFormat={} requestedPipeline={} requestedFormat={} program={} route={} drawCount={} vertexCount={} indexCount={}",
                    key.frameSerial, key.category, key.sourceFormat, key.requestedPipeline,
                    key.requestedFormat, key.program, key.route, counts.drawCount,
                    counts.vertexCount, counts.indexCount);
        }
        COUNTS.clear();
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "<none>" : value;
    }

    private record Key(long frameSerial, String category, String sourceFormat,
                       String requestedPipeline, String requestedFormat,
                       String program, Route route) {
    }

    private static final class Counts {
        private int drawCount;
        private long vertexCount;
        private long indexCount;
    }
}
