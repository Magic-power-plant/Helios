package net.vulkanmod.dev;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.graph.SectionGraph;
import net.vulkanmod.render.vertex.TerrainRenderType;

import java.util.HashSet;
import java.util.Set;

/** Diagnostic run only. A forced traversal replaces the reused lists for the rest of this frame. */
public final class GraphParity {
    public static final boolean ENABLED = PerformanceProbe.ENABLED && Boolean.getBoolean("vulkanmod.verifySectionGraph");

    private record Entry(BlockPos origin, String layer, int faces) {}

    public static void verify(SectionGraph graph, Camera camera, Frustum frustum, boolean smartCull) {
        if (!PerformanceProbe.settledSample()) return;
        Set<Entry> actual = snapshot(graph);
        graph.update(camera, frustum, smartCull);
        Set<Entry> expected = snapshot(graph);
        PerformanceProbe.count(PerformanceProbe.Count.GRAPH_PARITY_CHECKS);
        if (!actual.equals(expected)) {
            Set<Entry> missing = new HashSet<>(expected);
            missing.removeAll(actual);
            actual.removeAll(expected);
            throw new AssertionError("Section graph mismatch, missing=" + missing + " extra=" + actual);
        }
    }

    private static Set<Entry> snapshot(SectionGraph graph) {
        Set<Entry> entries = new HashSet<>();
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
