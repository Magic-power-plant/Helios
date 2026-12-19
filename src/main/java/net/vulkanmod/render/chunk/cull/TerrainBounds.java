package net.vulkanmod.render.chunk.cull;

import net.vulkanmod.render.vertex.TerrainGeometryEncoding;

import java.nio.ByteBuffer;

/** Local mesh bounds, including geometry which extends outside the nominal section. */
public record TerrainBounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
    public static TerrainBounds measure(ByteBuffer[] buckets, TerrainGeometryEncoding encoding) {
        if (encoding != TerrainGeometryEncoding.COMPACT_SHORT_XYZ) return null;
        int minX = Short.MAX_VALUE, minY = Short.MAX_VALUE, minZ = Short.MAX_VALUE;
        int maxX = Short.MIN_VALUE, maxY = Short.MIN_VALUE, maxZ = Short.MIN_VALUE;
        int stride = encoding.vertexStride();
        for (ByteBuffer vertices : buckets) {
            if (vertices == null) continue;
            for (int i = vertices.position(); i <= vertices.limit() - stride; i += stride) {
                short x = vertices.getShort(i);
                short y = vertices.getShort(i + 2);
                short z = vertices.getShort(i + 4);
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
                maxZ = Math.max(maxZ, z);
            }
        }
        if (minX > maxX) return null;
        return new TerrainBounds(encoding.decodeCompressedPosition((short) minX),
                encoding.decodeCompressedPosition((short) minY), encoding.decodeCompressedPosition((short) minZ),
                encoding.decodeCompressedPosition((short) maxX), encoding.decodeCompressedPosition((short) maxY),
                encoding.decodeCompressedPosition((short) maxZ));
    }
}
