package net.vulkanmod.render.vertex;

import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.render.util.SortUtil;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

@SuppressWarnings("all")
public class QuadSorter {

    private Vector3f[] sortingPoints;
    private float sortX = Float.NaN;
    private float sortY = Float.NaN;
    private float sortZ = Float.NaN;
    private boolean indexOnly;

    private VertexFormat format;
    private int vertexCount;
    private int indexCount;

    private float[] distances;
    private int[] sortingPointsIndices;
    private int[] sortSupport;

    public void setQuadSortOrigin(float x, float y, float z) {
        this.sortX = x;
        this.sortY = y;
        this.sortZ = z;
    }

    public SortState getSortState() {
        return new SortState(this.vertexCount, this.sortingPoints);
    }

    public void restoreSortState(QuadSorter.SortState sortState) {
        this.vertexCount = sortState.vertexCount;
        this.sortingPoints = sortState.sortingPoints;
        ensureSortCapacity(sortState.sortingPoints.length);

        this.indexOnly = true;
    }

    public void setupQuadSortingPoints(long bufferPtr, int vertexCount, VertexFormat format) {
        this.vertexCount = vertexCount;
        int pointCount = vertexCount / 4;
        Vector3f[] sortingPoints = new Vector3f[pointCount];

        int vertexSize = format.getVertexSize();
        int quadStride = vertexSize * 4;
        int offset = vertexSize * 2;

        if (format == CustomVertexFormat.COMPRESSED_TERRAIN) {
            final float invConv = 1.0f / VertexBuilder.CompressedVertexBuilder.POS_CONV_MUL;
            final float convOffset = -VertexBuilder.CompressedVertexBuilder.POS_OFFSET;

            for (int m = 0; m < pointCount; ++m) {
                long ptr = bufferPtr + (long) m * quadStride;

                short x0 = MemoryUtil.memGetShort(ptr + 0);
                short y0 = MemoryUtil.memGetShort(ptr + 2);
                short z0 = MemoryUtil.memGetShort(ptr + 4);
                short x2 = MemoryUtil.memGetShort(ptr + offset + 0);
                short y2 = MemoryUtil.memGetShort(ptr + offset + 2);
                short z2 = MemoryUtil.memGetShort(ptr + offset + 4);

                float xa = (x0 + x2) * invConv * 0.5f + convOffset;
                float ya = (y0 + y2) * invConv * 0.5f + convOffset;
                float za = (z0 + z2) * invConv * 0.5f + convOffset;
                sortingPoints[m] = new Vector3f(xa, ya, za);
            }
        } else {
            for (int m = 0; m < pointCount; ++m) {
                long ptr = bufferPtr + (long) m * quadStride;

                float x0 = MemoryUtil.memGetFloat(ptr + 0);
                float y0 = MemoryUtil.memGetFloat(ptr + 4);
                float z0 = MemoryUtil.memGetFloat(ptr + 8);
                float x2 = MemoryUtil.memGetFloat(ptr + offset + 0);
                float y2 = MemoryUtil.memGetFloat(ptr + offset + 4);
                float z2 = MemoryUtil.memGetFloat(ptr + offset + 8);

                float q = (x0 + x2) * 0.5f;
                float r = (y0 + y2) * 0.5f;
                float s = (z0 + z2) * 0.5f;
                sortingPoints[m] = new Vector3f(q, r, s);
            }
        }

        this.sortingPoints = sortingPoints;
        ensureSortCapacity(pointCount);
    }

    public void putSortedQuadIndices(TerrainBufferBuilder bufferBuilder, VertexFormat.IndexType indexType) {
        int quadCount = this.sortingPoints.length;
        ensureSortCapacity(quadCount);

        float[] distances = this.distances;
        int[] sortingPointsIndices = this.sortingPointsIndices;

        for (int i = 0; i < quadCount; sortingPointsIndices[i] = i++) {
            float dx = this.sortingPoints[i].x() - this.sortX;
            float dy = this.sortingPoints[i].y() - this.sortY;
            float dz = this.sortingPoints[i].z() - this.sortZ;
            distances[i] = dx * dx + dy * dy + dz * dz;
        }

        System.arraycopy(sortingPointsIndices, 0, sortSupport, 0, quadCount);
        SortUtil.mergeSort(sortingPointsIndices, distances, 0, quadCount, sortSupport);

        long ptr = bufferBuilder.getPtr();

        final int size = indexType.bytes;
        final int stride = 4; // 4 vertices in a quad
        for (int i = 0; i < quadCount; ++i) {
            final int quadIndex = sortingPointsIndices[i];
            final int baseVertex = quadIndex * stride;

            putIndex(ptr + (size * 0L), indexType, baseVertex + 0);
            putIndex(ptr + (size * 1L), indexType, baseVertex + 1);
            putIndex(ptr + (size * 2L), indexType, baseVertex + 2);
            putIndex(ptr + (size * 3L), indexType, baseVertex + 2);
            putIndex(ptr + (size * 4L), indexType, baseVertex + 3);
            putIndex(ptr + (size * 5L), indexType, baseVertex + 0);

            ptr += size * 6L;
        }
    }

    public void putSortedQuadIndices(TerrainBuilder bufferBuilder, VertexFormat.IndexType indexType) {
        int quadCount = this.sortingPoints.length;
        ensureSortCapacity(quadCount);
        float[] distances = this.distances;
        int[] sortingPoints = this.sortingPointsIndices;

        for (int i = 0; i < quadCount; sortingPoints[i] = i++) {
            float dx = this.sortingPoints[i].x() - this.sortX;
            float dy = this.sortingPoints[i].y() - this.sortY;
            float dz = this.sortingPoints[i].z() - this.sortZ;
            distances[i] = dx * dx + dy * dy + dz * dz;
        }

        System.arraycopy(sortingPoints, 0, sortSupport, 0, quadCount);
        SortUtil.mergeSort(sortingPoints, distances, 0, quadCount, sortSupport);

        long ptr = bufferBuilder.indexBufferPtr;

        final int size = indexType.bytes;
        final int stride = 4; // 4 vertices in a quad
        for (int i = 0; i < quadCount; ++i) {
            final int quadIndex = sortingPoints[i];
            final int baseVertex = quadIndex * stride;

            putIndex(ptr + (size * 0L), indexType, baseVertex + 0);
            putIndex(ptr + (size * 1L), indexType, baseVertex + 1);
            putIndex(ptr + (size * 2L), indexType, baseVertex + 2);
            putIndex(ptr + (size * 3L), indexType, baseVertex + 2);
            putIndex(ptr + (size * 4L), indexType, baseVertex + 3);
            putIndex(ptr + (size * 5L), indexType, baseVertex + 0);

            ptr += size * 6L;
        }
    }

    private static void putIndex(long ptr, VertexFormat.IndexType indexType, int value) {
        switch (indexType) {
            case SHORT -> MemoryUtil.memPutShort(ptr, (short) value);
            case INT -> MemoryUtil.memPutInt(ptr, value);
        }
    }

    private void ensureSortCapacity(int size) {
        if (this.distances == null || this.distances.length < size) {
            this.distances = new float[size];
            this.sortingPointsIndices = new int[size];
            this.sortSupport = new int[size];
        }
    }

    public void reset() {
        this.vertexCount = 0;
    }

    public int getVertexCount() {
        return vertexCount;
    }

    public int getIndexCount() {
        return indexCount;
    }

    public static class SortState {
        final int vertexCount;
        final Vector3f[] sortingPoints;

        SortState(int vertexCount, Vector3f[] sortingPoints) {
            this.vertexCount = vertexCount;
            this.sortingPoints = sortingPoints;
        }
    }
}
