package net.vulkanmod.render.chunk.buffer;

import net.vulkanmod.render.chunk.cull.QuadFacing;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import static net.vulkanmod.render.chunk.buffer.OrderedSideCulling.mask;
import static net.vulkanmod.render.chunk.cull.ChunkCullingProtocol.UNDEFINED_BIT;
import static net.vulkanmod.render.chunk.cull.ChunkCullingProtocol.visibleFaces;
import static org.junit.jupiter.api.Assertions.*;

class OrderedSideCullingTest {
    private static final int QUAD = 64;

    @Test
    void bandCacheMatchesNeighbourMasksAtEveryThreshold() {
        for (int origin : new int[]{-32, -16, 0, 16}) {
            for (int plane = origin; plane <= origin + 16; plane += 4) {
                for (double margin : new double[]{-0.125, 0.125}) {
                    double at = plane + margin;
                    if (at < origin || at >= origin + 16) continue;
                    for (double near : new double[]{Math.nextDown(at), Math.nextUp(at), at + 0.01}) {
                        boolean same = true;
                        for (int x = origin - 48; x <= origin + 48; x += 16) {
                            same &= OrderedSideCulling.bandMask(at, 0, 0, x, 0, 0)
                                    == OrderedSideCulling.bandMask(near, 0, 0, x, 0, 0);
                        }
                        assertEquals(same, OrderedSideCulling.sameAxis(at, near, origin, true));
                    }
                }
            }
        }
    }

    private static OrderedSideCulling classify(ByteBuffer vertices) {
        return classify(vertices, false);
    }

    private static OrderedSideCulling classify(ByteBuffer vertices, boolean banded) {
        int[] counts = new int[QuadFacing.COUNT];
        counts[QuadFacing.UNDEFINED.ordinal()] = vertices.remaining() / 16;
        return new OrderedSideCulling(vertices, counts, 40, 123, banded);
    }

    private static int visibleIndices(OrderedSideCulling stream, int mask) {
        return stream.indexCount(stream.selection(UNDEFINED_BIT, mask));
    }

    @Test
    void crossedFoliageKeepsFrontFacesAndAmbiguousQuadsInOrder() {
        ByteBuffer vertices = stream(5);
        for (int face = 0; face < 5; face++) {
            int start = vertices.position();
            quad(vertices, 0, face % 2 == 0 ? 1 : -1, 0);
            for (int i = start; i < vertices.position(); i += 16) {
                int z = vertices.getShort(i + 4) == 0 ? 0 : 2048;
                vertices.putShort(i + 4, (short) z);
                vertices.putShort(i, (short) (face < 2 ? 2048 - z : z));
            }
        }
        vertices.putShort(4 * QUAD, (short) 1);
        var sides = classify(vertices.flip(), true);
        var indices = new Indices(2);
        sides.update(indices, sides.selection(UNDEFINED_BIT, OrderedSideCulling.diagonalMask(-20, 0, 0, 0)));
        indices.assertQuads(sides, 4, 12, 16);
        sides.update(indices, sides.selection(UNDEFINED_BIT, OrderedSideCulling.diagonalMask(40, 0, 0, 0)));
        indices.assertQuads(sides, 0, 8, 16);
        assertEquals(0, OrderedSideCulling.diagonalMask(-0.25, 0, 0, 0));
        assertFalse(OrderedSideCulling.sameDiagonal(-0.25, Math.nextDown(-0.25)));
        assertFalse(OrderedSideCulling.sameDiagonal(16.25, Math.nextUp(16.25)));
    }

    @Test
    void strictMarginAndBothSidesOfEachAxis() {
        assertEquals(0, mask(-32.125, 32.125, -32, 16));
        assertEquals(0, mask(-15.875, 15.875, -32, 16));
        for (int axis : new int[]{0, 2}) {
            for (int sign : new int[]{-1, 1}) {
                double camera = sign > 0 ? Math.nextDown(-0.125) : Math.nextUp(16.125);
                int side = axis == 0 ? mask(camera, 8, 0, 0) : mask(8, camera, 0, 0);
                ByteBuffer vertices = stream(2);
                quad(vertices, axis, sign, -8192);
                quad(vertices, axis, sign, 24576);
                vertices.flip();
                var stream = classify(vertices);
                assertEquals(0, visibleIndices(stream, side));
                double boundary = sign > 0 ? -0.125 : 16.125;
                assertEquals(12, visibleIndices(stream, mask(boundary, boundary, 0, 0)));
                assertEquals(12, visibleIndices(stream, 0));
                double other = sign > 0 ? 17 : -1;
                int opposite = axis == 0 ? mask(other, 8, 0, 0) : mask(8, other, 0, 0);
                assertEquals(12, visibleIndices(stream, opposite));
            }
        }
    }

    @Test
    void interiorBandsAreConservativeForBothWindingsOnAllAxes() {
        for (int axis = 0; axis < 3; axis++) {
            var vertices = stream(34);
            for (int plane = 0; plane <= 16; plane++) {
                int packed = plane * 2048 - 8192;
                quad(vertices, axis, 1, packed);
                quad(vertices, axis, -1, packed);
            }
            var sides = classify(vertices.flip(), true);
            var indices = new Indices(2);
            for (int step = -2; step <= 130; step++) {
                double camera = step / 8.0;
                int mask = OrderedSideCulling.bandMask(camera, camera, camera, 0, 0, 0);
                long selection = sides.selection(UNDEFINED_BIT, mask);
                sides.update(indices, selection);
                var expected = new ArrayList<Integer>();
                for (int plane = 0; plane <= 16; plane++) {
                    int lower = Math.min(12, plane / 4 * 4);
                    int upper = Math.max(4, (plane + 3) / 4 * 4);
                    if (camera >= lower - 0.125) expected.add(plane * 8);
                    if (camera <= upper + 0.125) expected.add(plane * 8 + 4);
                }
                indices.assertQuads(sides, expected.stream().mapToInt(Integer::intValue).toArray());
            }
        }
    }

    @Test
    void horizontalQuadsRespectNegativeHeightMarginAndWinding() {
        ByteBuffer vertices = stream(5);
        quad(vertices, 1, 1, -8192);
        quad(vertices, 1, -1, 24576);
        quad(vertices, 1, -1, 24577);
        quad(vertices, 1, 1, -8193);
        quad(vertices, 1, 1, 0);
        vertices.putShort(4 * QUAD + 48 + 2, (short) 1);
        var sides = classify(vertices.flip(), true);
        var indices = new Indices(4);
        for (double y : new double[]{-64.125, -47.875, -64.126, -47.874}) {
            int mask = OrderedSideCulling.bandMask(8, y, 8, 0, -64, 0);
            sides.update(indices, sides.selection(UNDEFINED_BIT, mask));
            if (y < -64.125) indices.assertQuads(sides, 4, 8, 12, 16);
            else if (y > -47.875) indices.assertQuads(sides, 0, 8, 12, 16);
            else indices.assertQuads(sides, 0, 4, 8, 12, 16);
        }
    }

    @Test
    void windingUsesTheFullSignedShortRange() {
        ByteBuffer vertices = stream(1);
        quad(vertices, 2, 1, 0);
        for (int i = 0; i < 4; i++) {
            for (int axis = 0; axis <= 2; axis += 2) {
                int offset = i * 16 + axis;
                if (vertices.getShort(offset) == 0) vertices.putShort(offset, Short.MIN_VALUE);
            }
        }
        var stream = classify(vertices.flip());
        assertEquals(0, visibleIndices(stream, mask(8, -1, 0, 0)));
        assertEquals(6, visibleIndices(stream, mask(8, 17, 0, 0)));
    }

    @Test
    void retainsOverhangsSlopesAndAmbiguousTriangles() {
        ByteBuffer vertices = stream(6);
        quad(vertices, 0, 1, -8193);
        quad(vertices, 2, 1, 24577);
        quad(vertices, 1, 1, 0);
        quad(vertices, 0, 1, 0);
        vertices.putShort(3 * QUAD + 48, (short) 1);
        quad(vertices, 0, 1, 0);
        vertices.putShort(4 * QUAD + 48 + 4, (short) 0); // Second triangle collapses.
        quad(vertices, 2, 1, 0);
        vertices.putShort(5 * QUAD + 48 + 2, Short.MIN_VALUE); // Second triangle reverses.
        assertEquals(36, visibleIndices(classify(vertices.flip()), mask(-1, -1, 0, 0)));
        assertEquals(36, visibleIndices(classify(vertices, true), OrderedSideCulling.bandMask(-1, 4, -1, 0, 0, 0)));
        vertices.limit(vertices.limit() - 1);
        assertThrows(IllegalArgumentException.class, () -> classify(vertices));
    }

    @Test
    void scatteredQuadsAndDirectionalBucketsProduceOneOrderedIndirectCommand() {
        ByteBuffer vertices = stream(7);
        quad(vertices, 1, 1, 0); // Prefix outside the source view.
        quad(vertices, 2, -1, 32);
        quad(vertices, 0, 1, 0);
        quad(vertices, 0, -1, 128);
        quad(vertices, 1, -1, 64);
        quad(vertices, 2, 1, 0);
        quad(vertices, 0, -1, 512);
        vertices.flip().position(QUAD);
        ByteBuffer original = stream(6).put(vertices.duplicate()).flip();
        var sides = new OrderedSideCulling(vertices, counts(24), 40, 123, false);
        assertEquals(QUAD, vertices.position());
        assertEquals(original, vertices);
        vertices.clear(); // The upload scratch no longer belongs to this section.
        while (vertices.hasRemaining()) vertices.put((byte) 0);

        var indices = new Indices(2);
        int faces = UNDEFINED_BIT | (1 << QuadFacing.Y_NEG.ordinal());
        long selection = sides.selection(faces, mask(-1, -1, 0, 0));
        assertTrue(sides.update(indices, selection));
        assertEquals(12, sides.skippedIndices(selection));
        indices.assertQuads(sides, 8, 16, 20, 28, 32);
        assertEquals(40, sides.draw.getVertexOffset());
        assertEquals(123, sides.draw.getBaseInstance());
        var commands = new TerrainCommands(1);
        commands.begin(6); // Explicit stream is independent of the automatic index capacity.
        commands.append(sides.draw);
        assertEquals(1, commands.count());
        var verifier = new TerrainCommands.Verifier(MemoryUtil.memAddress(commands.bytes()), 1, 6);
        assertTrue(verifier.matches(sides.draw));
        assertTrue(verifier.complete());
    }

    @Test
    void matchesOriginalFaceOrderForEveryCameraOctantAndInsideTheSection() {
        var vertices = stream(5);
        quad(vertices, 0, 1, 0);
        quad(vertices, 2, -1, 0);
        quad(vertices, 1, 1, 0);
        quad(vertices, 2, 1, 0);
        quad(vertices, 0, -1, 0);
        int[] counts = new int[QuadFacing.COUNT];
        java.util.Arrays.fill(counts, 4);
        counts[QuadFacing.UNDEFINED.ordinal()] = 20;
        var sides = new OrderedSideCulling(vertices.flip(), counts, 4, 11, true);
        var indices = new Indices(2);
        int[] positions = {-1, 4, 17};
        for (int x : positions) {
            for (int y : positions) {
                for (int z : positions) {
                    int faces = visibleFaces(x, y, z, 0, 0, 0);
                    sides.update(indices, sides.selection(faces, OrderedSideCulling.bandMask(x, y, z, 0, 0, 0)));
                    // First five directional buckets, the five mixed quads, then Y_NEG.
                    boolean[] visible = {x >= 0, y >= 0, z >= 0, x < 16, z < 16,
                            x >= 0, z < 16, y >= 0, z >= 0, x < 16, y < 16};
                    var expected = new ArrayList<Integer>();
                    for (int i = 0; i < visible.length; i++) {
                        if (visible[i]) expected.add(i * 4);
                    }
                    indices.assertQuads(sides, expected.stream().mapToInt(Integer::intValue).toArray());
                }
            }
        }
    }

    @Test
    void movingBetweenViewsReusesOnlyMatchingIndicesAndRetiresOldRanges() {
        ByteBuffer vertices = stream(3);
        quad(vertices, 0, 1, 0);
        quad(vertices, 0, -1, 0);
        quad(vertices, 1, 1, 0);
        var sides = classify(vertices.flip());
        var indices = new Indices(2);
        long west = sides.selection(UNDEFINED_BIT, mask(-33, 15, -32, 16));
        assertTrue(sides.update(indices, west));
        indices.assertQuads(sides, 4, 8);
        assertFalse(sides.update(indices, sides.selection(UNDEFINED_BIT, mask(-50, 20, -32, 16))));
        assertEquals(0, indices.retired.size());
        int first = sides.draw.firstIndex;
        assertTrue(sides.update(indices, sides.selection(UNDEFINED_BIT, mask(-32.125, 12, -32, 16))));
        indices.assertQuads(sides, 0, 4, 8);
        assertEquals(first, indices.retired.get(0));
        assertEquals(4, indices.data.getShort(first * 2));
        assertTrue(sides.update(indices, sides.selection(UNDEFINED_BIT, mask(1, 12, -32, 16))));
        indices.assertQuads(sides, 0, 8);
        assertTrue(sides.update(indices, west));
        indices.assertQuads(sides, 4, 8);
        assertTrue(sides.update(indices, 0));
        assertEquals(0, sides.draw.indexCount);
        assertEquals(-1, sides.draw.firstIndex);
        assertFalse(sides.update(indices, 0));
        assertEquals(4, indices.retired.size());
    }

    @Test
    void promotionAndFailedUpdatesPreservePublishedIndices() {
        var counts = counts(0);
        counts[QuadFacing.X_POS.ordinal()] = 65532;
        var sides = new OrderedSideCulling(null, counts, 80, 2, false);
        long selection = sides.selection(1 << QuadFacing.Y_NEG.ordinal(), 0);
        var small = new Indices(2);
        assertTrue(sides.update(small, selection));
        small.assertQuads(sides, 65532);
        var wide = new Indices(4);
        wide.fail = true;
        assertThrows(IllegalStateException.class, () -> sides.update(wide, selection));
        assertEquals(1, wide.retired.size());
        assertTrue(small.retired.isEmpty());
        assertFalse(sides.update(small, selection));
        wide.fail = false;
        assertTrue(sides.update(wide, selection));
        assertEquals(1, small.retired.size());
        wide.assertQuads(sides, 65532);
        sides.release();
        sides.release();
        assertEquals(2, wide.retired.size());
        counts[QuadFacing.X_POS.ordinal()] = 65536;
        var oversized = new OrderedSideCulling(null, counts, 0, 0, false);
        oversized.update(wide, selection);
        wide.assertQuads(oversized, 65536);
    }

    private static final class Indices implements SectionIndexStream.Storage {
        final ByteBuffer data = stream(64);
        final List<Integer> retired = new ArrayList<>();
        final int size;
        int used;
        boolean fail;

        Indices(int size) {
            this.size = size;
        }

        public int indexSize() { return size; }

        public int reserve(int indices) {
            assertTrue(indices > 0);
            int first = used;
            used += indices;
            return first;
        }

        public ByteBuffer range(int first, int indices) {
            if (fail) throw new IllegalStateException("Unavailable index range");
            return data.slice(first * size, indices * size).order(data.order());
        }

        public void retire(int firstIndex) {
            assertFalse(retired.contains(firstIndex));
            retired.add(firstIndex);
        }

        void assertQuads(OrderedSideCulling sides, int... vertices) {
            assertEquals(vertices.length * 6, sides.draw.indexCount);
            var bytes = range(sides.draw.firstIndex, sides.draw.indexCount);
            for (int vertex : vertices) {
                for (int offset : new int[]{0, 1, 2, 0, 2, 3}) {
                    assertEquals(vertex + offset, size == 2 ? Short.toUnsignedInt(bytes.getShort()) : bytes.getInt());
                }
            }
        }
    }

    private static int[] counts(int undefined) {
        int[] counts = new int[QuadFacing.COUNT];
        counts[QuadFacing.X_POS.ordinal()] = 8;
        counts[QuadFacing.UNDEFINED.ordinal()] = undefined;
        counts[QuadFacing.Y_NEG.ordinal()] = 4;
        return counts;
    }

    private static ByteBuffer stream(int quads) {
        return ByteBuffer.allocateDirect(quads * QUAD).order(ByteOrder.nativeOrder());
    }

    private static void quad(ByteBuffer vertices, int axis, int sign, int plane) {
        for (int i = 0; i < 4; i++) {
            int corner = (i * sign) & 3;
            int offset = vertices.position();
            vertices.putShort(offset + axis * 2, (short) plane);
            vertices.putShort(offset + (axis + 1) % 3 * 2, (short) (corner == 1 || corner == 2 ? 32767 : 0));
            vertices.putShort(offset + (axis + 2) % 3 * 2, (short) (corner >= 2 ? 32767 : 0));
            vertices.putLong(offset + 8, offset);
            vertices.position(offset + 16);
        }
    }
}
