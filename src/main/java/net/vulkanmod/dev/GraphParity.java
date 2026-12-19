package net.vulkanmod.dev;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.graph.SectionGraph;
import net.vulkanmod.render.vertex.TerrainRenderType;

import java.util.ArrayList;
import java.util.List;

/** Diagnostic run only. A forced traversal replaces the reused lists for the rest of this frame. */
public final class GraphParity {
    public static final boolean ENABLED = PerformanceProbe.ENABLED && Boolean.getBoolean("vulkanmod.verifySectionGraph");

    private record Entry(BlockPos origin, String layer, int faces) {}

    public static void verify(SectionGraph graph, Camera camera, Frustum frustum, boolean smartCull) {
        if (!PerformanceProbe.settledSample()) return;
        List<Entry> actual = snapshot(graph);
        graph.update(camera, frustum, smartCull);
        compare(graph, actual);
    }

    public static void verifyPrepared(SectionGraph graph, Camera camera, boolean smartCull) {
        if (!PerformanceProbe.settledSample()) return;
        List<Entry> actual = snapshot(graph);
        graph.rebuildPrepared(camera, smartCull);
        compare(graph, actual);
    }

    private static void compare(SectionGraph graph, List<Entry> actual) {
        List<Entry> expected = snapshot(graph);
        PerformanceProbe.count(PerformanceProbe.Count.GRAPH_PARITY_CHECKS);
        if (!actual.equals(expected)) {
            int i = 0;
            while (i < Math.min(actual.size(), expected.size()) && actual.get(i).equals(expected.get(i))) i++;
            throw new AssertionError("Section graph mismatch at " + i + ", actual="
                    + (i < actual.size() ? actual.get(i) : "end") + ", expected="
                    + (i < expected.size() ? expected.get(i) : "end"));
        }
    }

    private static List<Entry> snapshot(SectionGraph graph) {
        List<Entry> entries = new ArrayList<>();
        for (RenderSection section : graph.getSectionQueue()) {
            entries.add(new Entry(origin(section), section.visibleIn(graph.getLastFrame()) ? "accepted" : "rejected", 0));
        }
        for (var areas = graph.getChunkAreaQueue().iterator(); areas.hasNext();) {
            var area = areas.next();
            for (RenderSection section : area.sectionQueue) {
                BlockPos origin = origin(section);
                entries.add(new Entry(origin, "visible", 0));
                for (TerrainRenderType layer : TerrainRenderType.VALUES) {
                    int faces = section.drawableFaces(layer);
                    if (faces != 0) entries.add(new Entry(origin, layer.name(), faces));
                }
            }
            if (area.cullingCandidates() != null) {
                for (RenderSection section : area.cullingCandidates()) {
                    entries.add(new Entry(origin(section), "candidate", 0));
                }
            }
        }
        for (RenderSection section : graph.getBlockEntitiesSections()) {
            entries.add(new Entry(origin(section), "entitySection", 0));
            for (var entity : section.getCompiledSection().getBlockEntities()) {
                entries.add(new Entry(entity.getBlockPos(), "entity", 0));
            }
        }
        return entries;
    }

    private static BlockPos origin(RenderSection section) {
        return new BlockPos(section.xOffset(), section.yOffset(), section.zOffset());
    }
}
