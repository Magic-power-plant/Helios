package net.vulkanmod.render.chunk.buffer;

import net.vulkanmod.render.chunk.cull.ChunkCullingProtocol;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.vertex.VertexBuilder.PackedVertexBuilder;

import java.nio.ByteBuffer;

/** The vertex allocation stays in bucket order. Only the index stream depends on the view. */
public final class OrderedSideCulling extends SectionIndexStream {
    private static final int STRIDE = TerrainGeometryEncoding.COMPACT_SHORT_XYZ.vertexStride();
    private static final int QUAD = 4 * STRIDE;
    private static final int X = 0, Y = Short.BYTES, Z = 2 * Short.BYTES;
    private static final int MIN = (int) PackedVertexBuilder.POS_OFFSET_CONV;
    private static final int MAX = MIN + (int) (16 * PackedVertexBuilder.POS_CONV_MUL);
    private static final double MARGIN = 0.125;
    // Four conservative plane thresholds per axis direction, then four diagonal groups.
    private static final int BANDS = 4;
    private static final int BAND_WIDTH = 16 / BANDS;
    private static final int BAND_UNITS = BAND_WIDTH * (int) PackedVertexBuilder.POS_CONV_MUL;
    private static final int AXIS_BITS = 2 * BANDS;
    private static final int BAND_MASK = (1 << BANDS) - 1;
    private static final int UNDEFINED = QuadFacing.UNDEFINED.ordinal();
    private static final int SIDE_SHIFT = QuadFacing.COUNT;
    private final int[] vertexCounts;
    private static final int DIAGONAL_SHIFT = 3 * AXIS_BITS;
    private static final double DIAGONAL_MARGIN = 2 * MARGIN;
    private final Classification classification;

    /** Builder-owned until publication. Contains no references to the native upload buffers. */
    public static final class Classification {
        private final byte[] hiddenBy;
        private final int[] sideCounts;
        private int presentSides;

        public Classification(ByteBuffer vertices, boolean banded) {
            sideCounts = new int[banded ? DIAGONAL_SHIFT + 4 : 4];
            int bytes = vertices == null ? 0 : vertices.remaining();
            if (bytes % QUAD != 0) {
                throw new IllegalArgumentException("Incomplete compact terrain quad");
            }
            hiddenBy = new byte[bytes / QUAD];
            for (int i = 0; i < hiddenBy.length; i++) {
                int offset = vertices.position() + i * QUAD;
                int side = hiddenSide(vertices, offset, X, Y, Z, banded);
                if (side == 0) side = hiddenSide(vertices, offset, Z, X, Y, banded) << (banded ? 2 * AXIS_BITS : 2);
                if (banded && side == 0) side = hiddenSide(vertices, offset, Y, Z, X, true) << AXIS_BITS;
                if (banded && side == 0) side = diagonalSide(vertices, offset) << DIAGONAL_SHIFT;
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
    }

    OrderedSideCulling(ByteBuffer vertices, int[] counts, int start, int instance, boolean banded) {
        this(new Classification(vertices, banded), counts, start, instance);
    }

    OrderedSideCulling(Classification classification, int[] counts, int start, int instance) {
        super(start, instance);
        if (classification.hiddenBy.length * 4 != counts[UNDEFINED]) {
            throw new IllegalArgumentException("Mismatched quad classification");
        }
        this.classification = classification;
        this.vertexCounts = counts;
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

    // For x+z and x-z the projected section spans 32 blocks around an aligned center.
    static int diagonalMask(double x, double z, int originX, int originZ) {
        int sum = diagonalHalfSpace(x + z, originX + originZ + 16);
        int difference = diagonalHalfSpace(x - z, originX - originZ);
        return (sum | (difference << 2)) << DIAGONAL_SHIFT;
    }

    private static int diagonalHalfSpace(double coordinate, int center) {
        if (coordinate < center - 16 - DIAGONAL_MARGIN) return 1;
        if (coordinate > center + 16 + DIAGONAL_MARGIN) return 2;
        return 0;
    }

    static boolean sameDiagonal(double previous, double current) {
        if (previous == current) return true;
        // Only the two nearest grid planes can change the result inside this interval.
        int lower = (int) Math.floor(previous / 16) * 16;
        return current >= lower && current < lower + 16
                && (previous > lower + DIAGONAL_MARGIN) == (current > lower + DIAGONAL_MARGIN)
                && (previous < lower + 16 - DIAGONAL_MARGIN) == (current < lower + 16 - DIAGONAL_MARGIN);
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

    long selection(int visibleFaces, int sides) {
        int hidden = (visibleFaces & ChunkCullingProtocol.UNDEFINED_BIT) == 0 ? 0 : sides & classification.presentSides;
        return visibleFaces | ((long) hidden << SIDE_SHIFT);
    }

    int skippedIndices(long selection) {
        int skipped = 0;
        for (int sides = (int) (selection >>> SIDE_SHIFT); sides != 0; sides &= sides - 1) {
            skipped += classification.sideCounts[Integer.numberOfTrailingZeros(sides)] * 6;
        }
        return skipped;
    }

    @Override
    protected int indexCount(long selection) {
        int vertices = 0;
        for (int faces = (int) selection & ((1 << SIDE_SHIFT) - 1); faces != 0; faces &= faces - 1) {
            vertices += vertexCounts[Integer.numberOfTrailingZeros(faces)];
        }
        return vertices / 4 * 6 - skippedIndices(selection);
    }

    @Override
    protected void writeIndices(ByteBuffer destination, int indexSize, long selection) {
        int sides = (int) (selection >>> SIDE_SHIFT);
        int start = 0;
        for (int face = 0; face < vertexCounts.length; face++) {
            int end = start + vertexCounts[face];
            if ((selection & (1 << face)) != 0) {
                for (int vertex = start; vertex < end; vertex += 4) {
                    if (face == UNDEFINED) {
                        int group = classification.hiddenBy[(vertex - start) / 4];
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

    // Crossed foliage has vertical planes x + z = c or x - z = c. Require both
    // triangles to agree on winding and all four packed positions to lie on the plane.
    private static int diagonalSide(ByteBuffer source, int offset) {
        int x = source.getShort(offset + X);
        int z = source.getShort(offset + Z);
        boolean sum = true;
        boolean difference = true;
        for (int i = 0; i < 4; i++) {
            int px = source.getShort(offset + i * STRIDE + X);
            int pz = source.getShort(offset + i * STRIDE + Z);
            if (px < MIN || px > MAX || pz < MIN || pz > MAX) return 0;
            sum &= px + pz == x + z;
            difference &= px - pz == x - z;
            if (!sum && !difference) return 0;
        }
        long first = orientation(source, offset, Y, Z, STRIDE, 2 * STRIDE);
        long second = orientation(source, offset, Y, Z, 2 * STRIDE, 3 * STRIDE);
        if (first > 0 && second > 0) return sum ? 1 : 4;
        if (first < 0 && second < 0) return sum ? 2 : 8;
        return 0;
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
