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
    private static final int LOW = 1, HIGH = 2;
    private static final int UNDEFINED = QuadFacing.UNDEFINED.ordinal();
    private static final int SIDE_SHIFT = QuadFacing.COUNT;
    private final int[] vertexCounts;
    private final byte[] hiddenBy;
    private final int[] sideCounts = new int[4];
    private int presentSides;

    OrderedSideCulling(ByteBuffer vertices, int[] vertexCounts, int startVertex, int baseInstance) {
        super(startVertex, baseInstance);
        this.vertexCounts = vertexCounts;
        int bytes = vertices == null ? 0 : vertices.remaining();
        if (bytes % QUAD != 0 || bytes / STRIDE != vertexCounts[UNDEFINED]) {
            throw new IllegalArgumentException("Incomplete compact terrain quad");
        }
        hiddenBy = new byte[bytes / QUAD];
        for (int i = 0; i < hiddenBy.length; i++) {
            int offset = vertices.position() + i * QUAD;
            int side = hiddenSide(vertices, offset, X, Y, Z);
            if (side == 0) side = hiddenSide(vertices, offset, Z, X, Y) << 2;
            if (side != 0) {
                hiddenBy[i] = (byte) side;
                presentSides |= side;
                sideCounts[Integer.numberOfTrailingZeros(side)]++;
            }
        }
    }

    static int mask(double cameraX, double cameraZ, int sectionX, int sectionZ) {
        return side(cameraX, sectionX) | (side(cameraZ, sectionZ) << 2);
    }

    private static int side(double camera, int origin) {
        if (camera < origin - MARGIN) return LOW;
        if (camera > origin + 16 + MARGIN) return HIGH;
        return 0;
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
                    if (face == UNDEFINED && (hiddenBy[(vertex - start) / 4] & sides) != 0) continue;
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

    private static int hiddenSide(ByteBuffer source, int offset, int axis, int u, int v) {
        int plane = source.getShort(offset + axis);
        if (plane < MIN || plane > MAX) return 0;
        for (int i = 1; i < 4; i++) {
            if (source.getShort(offset + i * STRIDE + axis) != plane) return 0;
        }
        // Match the automatic index pattern (0,1,2), (0,2,3). A zero or mixed winding is ambiguous.
        long first = orientation(source, offset, u, v, STRIDE, 2 * STRIDE);
        long second = orientation(source, offset, u, v, 2 * STRIDE, 3 * STRIDE);
        if (first > 0 && second > 0) return LOW;
        if (first < 0 && second < 0) return HIGH;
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
