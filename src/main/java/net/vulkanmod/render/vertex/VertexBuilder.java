package net.vulkanmod.render.vertex;

import org.lwjgl.system.MemoryUtil;

/** Stock terrain vertex encoders used by VulkanMod's chunk renderer. */
public interface VertexBuilder {
    void vertex(long ptr, float x, float y, float z, int color, float u, float v, int light, int packedNormal);

    void position(long ptr, float x, float y, float z);

    void color(long ptr, int color);

    void uv(long ptr, float u, float v);

    void light(long ptr, int light);

    void normal(long ptr, int normal);

    void material(long ptr, float x, float y, float z, int materialId, int renderTypeId, int blockEmission,
                  int localPosX, int localPosY, int localPosZ);

    int getStride();

    class DefaultVertexBuilder implements VertexBuilder {

        @Override
        public void vertex(long ptr, float x, float y, float z, int color, float u, float v, int light, int packedNormal) {
            MemoryUtil.memPutFloat(ptr, x);
            MemoryUtil.memPutFloat(ptr + 4, y);
            MemoryUtil.memPutFloat(ptr + 8, z);
            MemoryUtil.memPutInt(ptr + 12, color);
            MemoryUtil.memPutFloat(ptr + 16, u);
            MemoryUtil.memPutFloat(ptr + 20, v);
            light(ptr, light);
            normal(ptr, packedNormal);
        }

        @Override
        public void position(long ptr, float x, float y, float z) {
            MemoryUtil.memPutFloat(ptr, x);
            MemoryUtil.memPutFloat(ptr + 4, y);
            MemoryUtil.memPutFloat(ptr + 8, z);
        }

        @Override
        public void color(long ptr, int color) {
            MemoryUtil.memPutInt(ptr + 12, color);
        }

        @Override
        public void uv(long ptr, float u, float v) {
            MemoryUtil.memPutFloat(ptr + 16, u);
            MemoryUtil.memPutFloat(ptr + 20, v);
        }

        @Override
        public void light(long ptr, int light) {
            MemoryUtil.memPutShort(ptr + 24, (short) (light & 0xFFFF));
            MemoryUtil.memPutShort(ptr + 26, (short) ((light >>> 16) & 0xFFFF));
        }

        @Override
        public void normal(long ptr, int normal) {
            MemoryUtil.memPutInt(ptr + 28, normal);
        }

        @Override
        public void material(long ptr, float x, float y, float z, int materialId, int renderTypeId,
                             int blockEmission, int localPosX, int localPosY, int localPosZ) {
            // The stock vertex format has no material channel.
        }

        @Override
        public int getStride() {
            return TerrainGeometryEncoding.DEFAULT_FLOAT_XYZ.vertexStride();
        }
    }

    abstract class PackedVertexBuilder implements VertexBuilder {
        public static final float POS_CONV_MUL = 2048.0f;
        public static final float POS_OFFSET = -4.0f;
        public static final float POS_OFFSET_CONV = POS_OFFSET * POS_CONV_MUL;
        public static final float UV_CONV_MUL = 32768.0f;

        @Override
        public void vertex(long ptr, float x, float y, float z, int color, float u, float v, int light, int packedNormal) {
            position(ptr, x, y, z);
            this.light(ptr, light);
            uv(ptr, u, v);
            color(ptr, color);
            normal(ptr, packedNormal);
        }

        @Override
        public void position(long ptr, float x, float y, float z) {
            MemoryUtil.memPutShort(ptr, (short) (x * POS_CONV_MUL + POS_OFFSET_CONV));
            MemoryUtil.memPutShort(ptr + 2, (short) (y * POS_CONV_MUL + POS_OFFSET_CONV));
            MemoryUtil.memPutShort(ptr + 4, (short) (z * POS_CONV_MUL + POS_OFFSET_CONV));
        }

        @Override
        public void color(long ptr, int color) {
            MemoryUtil.memPutInt(ptr + 12, color);
        }

        @Override
        public void uv(long ptr, float u, float v) {
            // UV0 is stored as an unsigned short and restored with a 1 / 32768 scale.
            // Round to the nearest representable value so atlas coordinates do not
            // accumulate a half-texel bias toward the upper-left edge.
            MemoryUtil.memPutShort(ptr + 8, (short) Math.round(u * UV_CONV_MUL));
            MemoryUtil.memPutShort(ptr + 10, (short) Math.round(v * UV_CONV_MUL));
        }

        @Override
        public void light(long ptr, int light) {
            MemoryUtil.memPutShort(ptr + 6, (short) (((light >>> 8) & 0xFF00) | (light & 0xFF)));
        }
    }

    final class CompactVertexBuilder extends PackedVertexBuilder {
        @Override
        public void normal(long ptr, int normal) {
            // The built-in terrain shader consumes only the packed prefix.
        }

        @Override
        public void material(long ptr, float x, float y, float z, int materialId, int renderTypeId,
                             int blockEmission, int localPosX, int localPosY, int localPosZ) {
        }

        @Override
        public int getStride() {
            return TerrainGeometryEncoding.COMPACT_SHORT_XYZ.vertexStride();
        }
    }

    class CompressedVertexBuilder extends PackedVertexBuilder {
        @Override
        public void normal(long ptr, int normal) {
            MemoryUtil.memPutInt(ptr + 20, normal);
        }

        @Override
        public void material(long ptr, float x, float y, float z, int materialId, int renderTypeId,
                             int blockEmission, int localPosX, int localPosY, int localPosZ) {
            MemoryUtil.memPutInt(ptr + 16, materialId);
        }

        @Override
        public int getStride() {
            return TerrainGeometryEncoding.COMPRESSED_SHORT_XYZ.vertexStride();
        }
    }
}
