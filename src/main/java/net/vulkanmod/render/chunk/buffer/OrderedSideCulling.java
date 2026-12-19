package net.vulkanmod.render.chunk.buffer;

import net.vulkanmod.render.chunk.cull.ChunkCullingProtocol;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.vertex.VertexBuilder.PackedVertexBuilder;

import java.nio.ByteBuffer;

/** The vertex allocation stays in bucket order. Only the index stream depends on the view. */
final class OrderedSideCulling extends SectionIndexStream {
    private static final int STRIDE = TerrainGeometryEncoding.COMPACT_SHORT_XYZ.vertexStride();
    private static final int QUAD = 4 * STRIDE;
    private static final int X = 0, Y = Short.BYTES, Z = 2 * Short.BYTES;
    private static final int MIN = (int) PackedVertexBuilder.POS_OFFSET_CONV;
    private static final int MAX = MIN + (int) (16 * PackedVertexBuilder.POS_CONV_MUL);
    private static final double MARGIN = 0.125;
    // Four conservative plane thresholds per direction fit alongside seven face bits.
    private static final int BANDS = 4;
    private static final int BAND_WIDTH = 16 / BANDS;
    private static final int BAND_UNITS = BAND_WIDTH * (int) PackedVertexBuilder.POS_CONV_MUL;
    private static final int AXIS_BITS = 2 * BANDS;
    private static final int BAND_MASK = (1 << BANDS) - 1;
    private static final int UNDEFINED = QuadFacing.UNDEFINED.ordinal();
    private static final int SIDE_SHIFT = QuadFacing.COUNT;
    private final int[] vertexCounts;
    private final byte[] hiddenBy;
    private final int[] sideCounts;
    private int presentSides;

    OrderedSideCulling(ByteBuffer vertices, int[] vertexCounts, int startVertex, int baseInstance, boolean banded) {
        super(startVertex, baseInstance);
        sideCounts = new int[banded ? 3 * AXIS_BITS : 4];
        this.vertexCounts = vertexCounts;
        int bytes = vertices == null ? 0 : vertices.remaining();
        if (bytes % QUAD != 0 || bytes / STRIDE != vertexCounts[UNDEFINED]) {
            throw new IllegalArgumentException("Incomplete compact terrain quad");
        }
        hiddenBy = new byte[bytes / QUAD];
        for (int i = 0; i < hiddenBy.length; i++) {
            int offset = vertices.position() + i * QUAD;
            int side = hiddenSide(vertices, offset, X, Y, Z, banded);
            if (side == 0) side = hiddenSide(vertices, offset, Z, X, Y, banded) << (banded ? 2 * AXIS_BITS : 2);
            if (banded && side == 0) side = hiddenSide(vertices, offset, Y, Z, X, true) << AXIS_BITS;
            if (side != 0) {
                int group = Integer.numberOfTrailingZeros(side);
                hiddenBy[i] = (byte) group;
                presentSides |= side;
                sideCounts[group]++;
            } else {
                hiddenBy[i] = -1;
            }
        }
    }

    static int mask(double cameraX, double cameraZ, int sectionX, int sectionZ) {
        return side(cameraX, sectionX) | (side(cameraZ, sectionZ) << 2);
    }

    /** Inside one section only its bands and the two adjacent margins can change. */
    static boolean sameAxis(double previous, double current, int origin, boolean banded) {
        if (previous == current) return true;
        if (!banded) {
            return side(previous, origin - 16) == side(current, origin - 16)
                    && side(previous, origin + 16) == side(current, origin + 16);
        }
        // Use the same subtraction order as bandMask at floating-point boundaries.
        for (int offset = -16; offset <= 16; offset += 16) {
            int start = origin + offset;
            if (axisMask(previous - start) != axisMask(current - start)) return false;
        }
        return true;
    }

    private static int side(double camera, int origin) {
        if (camera < origin - MARGIN) return 1;
        if (camera > origin + 16 + MARGIN) return 2;
        return 0;
    }

    static int bandMask(double cameraX, double cameraY, double cameraZ, int sectionX, int sectionY, int sectionZ) {
        return axisMask(cameraX - sectionX)
                | (axisMask(cameraY - sectionY) << AXIS_BITS)
                | (axisMask(cameraZ - sectionZ) << (2 * AXIS_BITS));
    }

    private static int axisMask(double local) {
        if (!Double.isFinite(local)) return 0;
        if (local < -MARGIN) return BAND_MASK;
        if (local > 16 + MARGIN) return BAND_MASK << BANDS;
        return hiddenBands(local) | (hiddenBands(16 - local) << BANDS);
    }

    // Bit i hides planes at least i bands from the near section boundary.
    private static int hiddenBands(double distance) {
        int firstHidden = (int) ((distance + MARGIN) / BAND_WIDTH) + 1;
        return (BAND_MASK << firstHidden) & BAND_MASK;
    }

    int selection(int visibleFaces, int sides) {
        int hidden = (visibleFaces & ChunkCullingProtocol.UNDEFINED_BIT) == 0 ? 0 : sides & presentSides;
        return visibleFaces | (hidden << SIDE_SHIFT);
    }

    int skippedIndices(int selection) {
        int skipped = 0;
        for (int sides = selection >>> SIDE_SHIFT; sides != 0; sides &= sides - 1) {
            skipped += sideCounts[Integer.numberOfTrailingZeros(sides)] * 6;
        }
        return skipped;
    }

    @Override
    protected int indexCount(int selection) {
        int vertices = 0;
        for (int faces = selection & ((1 << SIDE_SHIFT) - 1); faces != 0; faces &= faces - 1) {
            vertices += vertexCounts[Integer.numberOfTrailingZeros(faces)];
        }
        return vertices / 4 * 6 - skippedIndices(selection);
    }

    @Override
    protected void writeIndices(ByteBuffer destination, int indexSize, int selection) {
        int sides = selection >>> SIDE_SHIFT;
        int start = 0;
        for (int face = 0; face < vertexCounts.length; face++) {
            int end = start + vertexCounts[face];
            if ((selection & (1 << face)) != 0) {
                for (int vertex = start; vertex < end; vertex += 4) {
                    if (face == UNDEFINED) {
                        int group = hiddenBy[(vertex - start) / 4];
                        if (group >= 0 && (sides & (1 << group)) != 0) continue;
                    }
                    if (indexSize == Short.BYTES) {
                        destination.putShort((short) vertex).putShort((short) (vertex + 1)).putShort((short) (vertex + 2));
                        destination.putShort((short) vertex).putShort((short) (vertex + 2)).putShort((short) (vertex + 3));
                    } else {
                        destination.putInt(vertex).putInt(vertex + 1).putInt(vertex + 2);
                        destination.putInt(vertex).putInt(vertex + 2).putInt(vertex + 3);
                    }
                }
            }
            start = end;
        }
    }

    private static int hiddenSide(ByteBuffer source, int offset, int axis, int u, int v, boolean banded) {
        int plane = source.getShort(offset + axis);
        if (plane < MIN || plane > MAX) return 0;
        for (int i = 1; i < 4; i++) {
            if (source.getShort(offset + i * STRIDE + axis) != plane) return 0;
        }
        // Match the automatic index pattern (0,1,2), (0,2,3). A zero or mixed winding is ambiguous.
        long first = orientation(source, offset, u, v, STRIDE, 2 * STRIDE);
        long second = orientation(source, offset, u, v, 2 * STRIDE, 3 * STRIDE);
        if (first > 0 && second > 0) {
            return banded ? 1 << Math.min(BANDS - 1, (plane - MIN) / BAND_UNITS) : 1;
        }
        if (first < 0 && second < 0) {
            return banded ? 1 << (BANDS + Math.min(BANDS - 1, (MAX - plane) / BAND_UNITS)) : 2;
        }
        return 0;
    }

    private static long orientation(ByteBuffer source, int offset, int u, int v, int a, int b) {
        int u0 = source.getShort(offset + u);
        int v0 = source.getShort(offset + v);
        // Differences of two signed shorts can span 65535 units.
        long du = source.getShort(offset + a + u) - u0;
        long dv = source.getShort(offset + a + v) - v0;
        return du * (source.getShort(offset + b + v) - v0) - dv * (source.getShort(offset + b + u) - u0);
    }
}
