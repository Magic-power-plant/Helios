package net.vulkanmod.render.chunk.cull;

import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static net.vulkanmod.render.chunk.cull.ChunkCullingProtocol.*;
import static org.junit.jupiter.api.Assertions.*;

class ChunkCullingProtocolTest {
    @Test
    void layerBoundsIncludeOverhangingGeometryAndRespectBufferWindows() {
        var encoding = TerrainGeometryEncoding.COMPACT_SHORT_XYZ;
        ByteBuffer first = ByteBuffer.allocate(32).order(ByteOrder.nativeOrder()).position(16);
        first.putShort(16, (short) -12288).putShort(18, (short) 4096).putShort(20, (short) 0);
        ByteBuffer second = ByteBuffer.allocate(16).order(ByteOrder.nativeOrder());
        second.putShort(0, (short) 26624).putShort(2, (short) 2048).putShort(4, (short) 8192);
        ByteBuffer[] buckets = { first, null, second };
        assertEquals(new TerrainBounds(-2, 5, 4, 17, 6, 8), TerrainBounds.measure(buckets, encoding));
        assertEquals(16, first.position());
        assertNull(TerrainBounds.measure(buckets, TerrainGeometryEncoding.DEFAULT_FLOAT_XYZ));
        assertNull(TerrainBounds.measure(new ByteBuffer[1], encoding));
    }

    @Test
    void exactDrawVolumeTracksProjectionTranslationAndNearestFogEdge() {
        TerrainView view = new TerrainView();
        var model = new Matrix4f();
        var projection = new Matrix4f().ortho(-100, 100, -100, 100, -100, 100);
        var bounds = new TerrainBounds(-1, 0, 0, 16, 16, 16);
        view.update(model, projection, Vec3.ZERO, 16);
        long original = view.revision();
        view.update(model, projection, Vec3.ZERO, 16);
        assertEquals(original, view.revision());
        assertTrue(view.visible(bounds, 17, 0, 0));
        assertFalse(view.visible(bounds, 18, 0, 0));
        assertFalse(view.visible(bounds, 14, 0, 14));
        view.update(model, projection, Vec3.ZERO, Float.POSITIVE_INFINITY);
        assertNotEquals(original, view.revision());
        assertTrue(view.visible(bounds, 18, 0, 0));
        view.update(model, projection.identity(), Vec3.ZERO, Float.POSITIVE_INFINITY);
        assertFalse(view.visible(bounds, 18, 0, 0));
        view.update(model, projection, new Vec3(18, 0, 0), Float.POSITIVE_INFINITY);
        assertTrue(view.visible(bounds, 18, 0, 0));
        assertTrue(view.visible(null, -100, 0, 0));
    }

    @Test
    void faceBitsAndHalfOpenCameraBoundariesMatchShader() {
        assertEquals(FACE_COUNT, QuadFacing.COUNT);
        assertEquals(32, UNDEFINED_BIT);
        assertEquals(127, visibleFaces(-16, -16, -16, -16, -16, -16));
        assertEquals(32 | 1 | 2 | 4, visibleFaces(0, 0, 0, -16, -16, -16));
        assertEquals(32 | 8 | 16 | 64, visibleFaces(-0.5, -0.5, -0.5, 0, 0, 0));
        assertEquals(32 | 1 | 64 | 16, visibleFaces(16, -1, -1, 0, 0, 0));
        assertEquals(32 | 8 | 2 | 16, visibleFaces(-1, 16, -1, 0, 0, 0));
    }

    @Test
    void shiftedFrustumAndLiveCameraUseSeparateOrigins() {
        var frustum = new Frustum();
        assertFalse(frustum.ready());
        frustum.capture(new Matrix4f().zero(), 0, 0, 0);
        assertFalse(frustum.ready());
        frustum.capture(new Matrix4f(), -29_999_999.75, 10.5, 7.25);
        assertTrue(frustum.ready());
        ByteBuffer data = nativeBuffer(112 + 160 * 2);
        frustum.writeHeader(data, -0.000000001, 16.0, 15.999999999, 2);
        assertEquals(-1, data.getInt(0));
        assertEquals(16, data.getInt(4));
        assertEquals(15, data.getInt(8));
        assertEquals(2, data.getInt(12));
        assertEquals(1f, data.getFloat(16));
        assertEquals(-1f, data.getFloat(104));
        assertEquals(1f, data.getFloat(108));
        int base = frustum.writeSection(data, 1, -30_000_000, 16, 0, 65, 3);
        assertEquals(320, base);
        assertEquals(65, data.getInt(284));
        assertEquals(-0.25f, data.getFloat(288));
        assertEquals(5.5f, data.getFloat(292));
        assertEquals(-7.25f, data.getFloat(296));
        assertEquals(3, data.getInt(300));
        assertEquals(15.75f, data.getFloat(304));
        frustum.writeOutsideProbe(data, 1, 4);
        assertEquals(UNDEFINED_BIT, data.getInt(284));
        assertTrue(data.getFloat(312) < -1);
    }

    @Test
    void packedPlanesReproduceGraphMembershipAcrossRotationsAndLargeCoordinates() {
        var data = nativeBuffer(HEADER_BYTES + SECTION_BYTES);
        var frustum = new Frustum();
        for (int angle = 0; angle < 360; angle += 15) {
            var matrix = new Matrix4f().perspective(1.2f, 16f / 9, 0.05f, 320f)
                    .rotateX(0.4f).rotateY((float) Math.toRadians(angle));
            var graph = new FrustumIntersection(matrix, false);
            frustum.capture(matrix, -29_000_000.1, 100.5, 40.75);
            assertTrue(frustum.ready());
            frustum.writeHeader(data, 0, 0, 0, 1);
            for (int x = -256; x <= 256; x += 16) {
                for (int z = -256; z <= 256; z += 16) {
                    frustum.writeSection(data, 0, x - 29_000_000, 80, z, UNDEFINED_BIT, 0);
                    boolean visible = graph.testAab((float) (x + 0.1), -20.5f, z - 40.75f,
                            (float) (x + 16.1), -4.5f, z - 24.75f);
                    assertEquals(visible, intersects(data));
                }
            }
        }
    }

    private static boolean intersects(ByteBuffer data) {
        for (int plane = 16; plane < HEADER_BYTES; plane += 16) {
            float distance = 0;
            for (int axis = 0; axis < 12; axis += 4) {
                float normal = data.getFloat(plane + axis);
                int corner = normal < 0 ? 16 : 32;
                distance += normal * data.getFloat(HEADER_BYTES + corner + axis);
            }
            if (distance < -data.getFloat(plane + 12)) return false;
        }
        return true;
    }

    @Test
    void tightlyPackedIndirectCommandsCheckAllFieldsIncludingZeroInstances() {
        ByteBuffer data = nativeBuffer(HEADER_BYTES + SECTION_BYTES);
        int base = HEADER_BYTES + FACE_OFFSET;
        writeFace(data, base, 6, 36, -1, -8, 0x703010);
        ByteBuffer results = nativeBuffer(40);
        results.position(20).putInt(36).putInt(0).putInt(0).putInt(-8).putInt(0x703010);
        assertEquals(20, COMMAND_BYTES);
        assertTrue(matches(data, base + 96, results, 1, false));
        assertFalse(matches(data, base + 96, results, 1, true));
        for (int offset = 20; offset < 40; offset += 4) {
            int saved = results.getInt(offset);
            results.putInt(offset, saved + 1);
            assertFalse(matches(data, base + 96, results, 1, false));
            results.putInt(offset, saved);
        }
    }

    private static ByteBuffer nativeBuffer(int size) {
        return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
    }
}
