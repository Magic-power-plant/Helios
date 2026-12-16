package net.vulkanmod.render.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.dev.PerformanceProbe.Count;
import net.vulkanmod.dev.PerformanceProbe.Cpu;
import net.vulkanmod.interfaces.ModelPartCubeMixed;
import net.vulkanmod.interfaces.ExtendedVertexBuilder;
import net.vulkanmod.render.vertex.format.I32_SNorm;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.List;

/** Only the normal world dispatcher opens a scope. Capture never intercepts the lid or lock. */
public final class StaticMeshCache {
    public static final boolean ENABLED = Boolean.getBoolean("vulkanmod.staticMeshes");
    private static final int MAX_ENTRIES = 32;
    private static final int MAX_BYTES = 24 * 1024;
    private static final LinkedHashMap<StaticMeshSource.Geometry, Mesh> entries =
            new LinkedHashMap<>(16, 0.75f, true);
    private static int bytes;
    private static StaticMeshSource.Geometry active;
    private static long revision;

    private StaticMeshCache() {}

    public static void begin(Object renderer, BlockEntity entity, boolean damaged) {
        active = null;
        if (renderer instanceof StaticMeshSource source) {
            if (!damaged) active = source.vulkanmod$geometry(entity);
            if (active == null) PerformanceProbe.count(Count.STATIC_MESH_FALLBACKS);
            else revision = source.vulkanmod$revision();
        }
    }

    public static void end() {
        active = null;
    }

    public static void clear() {
        end();
        entries.values().forEach(Mesh::close);
        entries.clear();
        bytes = 0;
    }

    public static boolean draw(ModelPart part, List<ModelPart.Cube> cubes, PoseStack.Pose pose,
                               VertexConsumer consumer, int light, int overlay) {
        if (active == null || active.part() != part) return false;
        if (consumer.getClass() != SpriteCoordinateExpander.class || overlay != OverlayTexture.NO_OVERLAY
                || !(consumer instanceof StaticMeshSource.SpriteWriter spriteWriter)
                || cubes.size() != 1 || cubes.get(0).getClass() != ModelPart.Cube.class
                || !((Object) cubes.get(0) instanceof ModelPartCubeMixed mixed)) {
            PerformanceProbe.count(Count.STATIC_MESH_FALLBACKS);
            return false;
        }
        ExtendedVertexBuilder writer = spriteWriter.vulkanmod$entityWriter();
        TextureAtlasSprite sprite = spriteWriter.vulkanmod$sprite();
        if (writer == null || sprite != active.material().sprite()) {
            PerformanceProbe.count(Count.STATIC_MESH_FALLBACKS);
            return false;
        }
        CubeModel model = mixed.getCubeModel();
        if (model == null || model.getPolygons().length != 6) {
            PerformanceProbe.count(Count.STATIC_MESH_FALLBACKS);
            return false;
        }
        Mesh mesh = entries.get(active);
        if (mesh == null || mesh.model != model || mesh.sprite != sprite || !mesh.ready(revision)) {
            long start = PerformanceProbe.start(Cpu.STATIC_MESH_BUILD);
            try {
                if (mesh != null) {
                    entries.remove(active);
                    bytes -= mesh.invalidate();
                }
                mesh = new Mesh(model, sprite);
                bytes += mesh.build(revision);
                entries.put(active, mesh);
                while (entries.size() > MAX_ENTRIES || bytes > MAX_BYTES) {
                    var oldest = entries.values().iterator();
                    bytes -= oldest.next().invalidate();
                    oldest.remove();
                    PerformanceProbe.count(Count.STATIC_MESH_EVICTIONS);
                }
                PerformanceProbe.count(Count.STATIC_MESH_MISSES);
            } finally {
                PerformanceProbe.stop(Cpu.STATIC_MESH_BUILD, start);
            }
        } else {
            PerformanceProbe.count(Count.STATIC_MESH_HITS);
        }
        mesh.emit(pose, writer, light, overlay);
        return true;
    }

    private static final class Mesh extends StaticMeshEntry {
        private final CubeModel model;
        private final TextureAtlasSprite sprite;
        private final Vector3f normal = new Vector3f();
        private final Vector3f[] corners = new Vector3f[8];
        private int[] indices;
        private float[] data;

        Mesh(CubeModel model, TextureAtlasSprite sprite) {
            this.model = model;
            this.sprite = sprite;
        }

        @Override
        protected int buildLocal() {
            // CubeModel remaps UVs per face but shares the eight local positions.
            indices = new int[24];
            data = new float[6 * (3 + 4 * 2)];
            for (int corner = 0; corner < corners.length; corner++) corners[corner] = new Vector3f();
            int i = 0;
            int index = 0;
            for (var polygon : model.getPolygons()) {
                data[i++] = polygon.normal().x();
                data[i++] = polygon.normal().y();
                data[i++] = polygon.normal().z();
                for (var vertex : polygon.vertices()) {
                    int corner = 0;
                    while (model.vertices[corner].pos != vertex.pos) corner++;
                    indices[index++] = corner;
                    data[i++] = sprite.getU(vertex.u() * 16.0F);
                    data[i++] = sprite.getV(vertex.v() * 16.0F);
                }
            }
            return (data.length + corners.length * 3) * Float.BYTES + indices.length * Integer.BYTES;
        }

        void emit(PoseStack.Pose pose, ExtendedVertexBuilder writer, int light, int overlay) {
            for (int corner = 0; corner < corners.length; corner++) {
                model.vertices[corner].pos.mulPosition(pose.pose(), corners[corner]);
            }
            int i = 0;
            int index = 0;
            while (i < data.length) {
                pose.normal().transform(normal.set(data[i], data[i + 1], data[i + 2]));
                int packed = I32_SNorm.packNormal(normal.x, normal.y, normal.z);
                i += 3;
                for (int vertex = 0; vertex < 4; vertex++, i += 2) {
                    Vector3f position = corners[indices[index++]];
                    writer.vertex(position.x, position.y, position.z, -1, data[i], data[i + 1], overlay, light, packed);
                }
            }
            PerformanceProbe.count(Count.STATIC_MESH_BYTES, (long) 24 * 36);
        }

        @Override
        protected void release() {
            indices = null;
            data = null;
        }
    }
}
