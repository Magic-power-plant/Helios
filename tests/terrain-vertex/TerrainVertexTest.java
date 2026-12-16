package net.vulkanmod.dev;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.vulkanmod.api.scene.SceneGeometryLayer;
import net.vulkanmod.api.scene.SceneSectionKey;
import net.vulkanmod.internal.scene.SceneGeometryExtractor;
import net.vulkanmod.render.chunk.build.UploadBuffer;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.vertex.CustomVertexFormat;
import net.vulkanmod.render.vertex.TerrainBuilder;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.render.vertex.VertexBuilder;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.EnumMap;

import static net.vulkanmod.render.vertex.TerrainGeometryEncoding.*;
import static org.junit.jupiter.api.Assertions.*;

class TerrainVertexTest {
    private static final int FACE = QuadFacing.UNDEFINED.ordinal();

    @Test
    void startupSelectionAndWriterContracts() {
        assertEquals(COMPACT_SHORT_XYZ, select(null, false, false));
        assertEquals(COMPRESSED_SHORT_XYZ, select(null, true, false));
        assertEquals(COMPRESSED_SHORT_XYZ, select(null, false, true));
        assertEquals(COMPRESSED_SHORT_XYZ, select(CustomVertexFormat.NONE, false, false));
        assertEquals(COMPRESSED_SHORT_XYZ, select(CustomVertexFormat.COMPRESSED_TERRAIN, false, false));
        assertEquals(DEFAULT_FLOAT_XYZ, select(DefaultVertexFormat.BLOCK, true, false));
        for (var encoding : values()) {
            assertEquals(encoding.vertexStride(), encoding.format().getVertexSize());
            assertEquals(encoding.vertexStride(), encoding.newWriter().getStride());
            assertEquals(encoding, forBuilder(encoding.newWriter()));
        }
        assertEquals(COMPRESSED_SHORT_XYZ.format().getElements().subList(0, 3),
                COMPACT_SHORT_XYZ.format().getElements());
    }

    @Test
    void compactNeverWritesIntoTheNextVertex() {
        var bytes = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder());
        bytes.putLong(16, 0x1234567812345678L);
        long ptr = MemoryUtil.memAddress(bytes);
        var writer = COMPACT_SHORT_XYZ.newWriter();
        writer.vertex(ptr, -0.5f, 4, 16, 0xabcdef01, 0.5f / 32768, 1, 0xf000a0, -1);
        writer.normal(ptr, -1);
        writer.material(ptr, 0, 0, 0, -1, 0, 0, 0, 0, 0);
        assertEquals(0x1234567812345678L, bytes.getLong(16));
        bytes.limit(16);
        assertEquals("posShort=(-9216,0,24576) light=0xf0a0 uv=(1, 32768) color=0xabcdef01",
                IceWaterProbe.describeVertex(bytes, COMPACT_SHORT_XYZ));
    }

    @Test
    void mismatchedWriterAndUploadMetadataAreRejectedBeforeCopying() {
        var invalid = new VertexBuilder.CompressedVertexBuilder() {
            @Override public int getStride() { return 16; }
        };
        assertThrows(IllegalArgumentException.class, () -> new TerrainBuilder(256, invalid));

        var compact = new TerrainBuilder(256, COMPACT_SHORT_XYZ.newWriter());
        var full = new TerrainBuilder(256, COMPRESSED_SHORT_XYZ.newWriter());
        try {
            for (boolean indexOnly : new boolean[]{false, true}) {
                if (indexOnly) full.setIndexOnly();
                var state = full.endDrawing();
                assertThrows(IllegalArgumentException.class, () -> new UploadBuffer(compact, state));
            }
        } finally {
            compact.free();
            full.free();
        }
    }

    @Test
    void componentWritesAndDiagnosticsUseTheCurrentVertexOnly() {
        for (var encoding : values()) {
            var builder = new TerrainBuilder(256, encoding.newWriter());
            try {
                var buffer = builder.getBufferBuilder(FACE);
                buffer.setMaterialId(0x10203040);
                for (int i = 0; i < 2; i++) {
                    buffer.addVertex(i, 2, -1);
                    buffer.setLight(0xa00040);
                    buffer.setUv(0.125f, 0.5f);
                    buffer.setColor(1, 2, 3, 4);
                    buffer.setNormal(0, 1, 0);
                }
                var data = buffer.getBuffer().position(encoding.vertexStride());
                String fields = IceWaterProbe.describeVertex(data, encoding);
                assertTrue(fields.contains("color=0x04030201"));
                assertEquals(encoding == COMPRESSED_SHORT_XYZ, fields.contains("material=0x10203040"));
                assertEquals(encoding != COMPACT_SHORT_XYZ, fields.contains("normal="));
                assertEquals(1.0f, encoding.decodePosition(data, data.position()));
                assertEquals(encoding.vertexStride(), data.remaining());
            } finally {
                builder.free();
            }
        }
    }

    @Test
    void blockAndFluidMeshesMatchThroughExtractionAndResorting() {
        for (var layer : new TerrainRenderType[]{TerrainRenderType.CUTOUT_MIPPED,
                TerrainRenderType.WATER, TerrainRenderType.TRANSLUCENT}) {
            var compact = mesh(COMPACT_SHORT_XYZ, layer);
            var full = mesh(COMPRESSED_SHORT_XYZ, layer);
            for (int i = 0; i < 8; i++) {
                assertEquals(full.vertices.slice(i * 24, 16), compact.vertices.slice(i * 16, 16));
                assertEquals(37, full.vertices.getInt(i * 24 + 16));
                assertEquals(layer == TerrainRenderType.WATER ? 0 : 0x7f00, full.vertices.getInt(i * 24 + 20));
            }
            assertEquals(full.scene.positions(), compact.scene.positions());
            assertEquals(full.scene.indices(), compact.scene.indices());
            assertEquals(-0.25f, compact.scene.positions().get(0));
            if (layer == TerrainRenderType.TRANSLUCENT) {
                var floats = mesh(DEFAULT_FLOAT_XYZ, layer);
                assertEquals(floats.scene.positions(), compact.scene.positions());
                assertEquals(floats.indices, compact.indices);
                assertEquals(floats.resorted, compact.resorted);
                assertEquals(full.indices, compact.indices);
                assertEquals(full.resorted, compact.resorted);
                assertEquals(4, compact.indices.getShort(0));
                assertEquals(0, compact.resorted.getShort(0));
            }
        }
    }

    private record Mesh(ByteBuffer vertices, SceneGeometryLayer scene, ByteBuffer indices, ByteBuffer resorted) {}

    private static Mesh mesh(TerrainGeometryEncoding encoding, TerrainRenderType layer) {
        var builder = new TerrainBuilder(256, encoding.newWriter(), layer);
        try {
            builder.begin();
            var buffer = builder.getBufferBuilder(FACE);
            buffer.setMaterialId(37);
            boolean water = layer == TerrainRenderType.WATER;
            for (int quad = 0; quad < 2; quad++) {
                buffer.ensureCapacity();
                for (int i = 0; i < 4; i++) {
                    float x = quad * 14 + (i >= 2 ? 1 : 0) - 0.25f;
                    float z = i == 0 || i == 3 ? 0 : 1;
                    buffer.vertex(x, water ? 0.875f : 1, z, 0x80fe0102 + i, i / 3f, z, 0xe00020, water ? 0 : 0x7f00);
                }
            }
            boolean sorted = layer == TerrainRenderType.TRANSLUCENT;
            if (sorted) {
                builder.setupQuadSortingPoints();
                builder.setupQuadSorting(0, 0, 0);
            }
            var upload = new UploadBuffer(builder, builder.endDrawing());
            try {
                assertTrue(upload.matches(encoding));
                var layers = new EnumMap<TerrainRenderType, UploadBuffer>(TerrainRenderType.class);
                layers.put(layer, upload);
                var key = new SceneSectionKey(1, "minecraft:overworld", -1, 0, 2);
                var scene = SceneGeometryExtractor.extract(key, 1, layers).layers().get(0);
                var vertices = copy(upload.getVertexBuffers()[FACE]);
                if (!sorted) return new Mesh(vertices, scene, null, null);
                return new Mesh(vertices, scene, copy(upload.getIndexBuffer()), resort(builder));
            } finally {
                upload.release();
            }
        } finally {
            builder.free();
        }
    }

    private static ByteBuffer resort(TerrainBuilder builder) {
        var state = builder.getSortState();
        builder.clear();
        builder.begin();
        builder.restoreSortState(state);
        builder.setupQuadSorting(16, 0, 0);
        var upload = new UploadBuffer(builder, builder.endDrawing());
        try {
            assertTrue(upload.indexOnly);
            assertNull(upload.getVertexBuffers());
            for (var encoding : values()) {
                assertEquals(encoding == builder.geometryEncoding(), upload.matches(encoding));
            }
            return copy(upload.getIndexBuffer());
        } finally {
            upload.release();
        }
    }

    private static ByteBuffer copy(ByteBuffer source) {
        return ByteBuffer.allocate(source.remaining()).order(ByteOrder.nativeOrder()).put(source.duplicate()).flip();
    }
}
