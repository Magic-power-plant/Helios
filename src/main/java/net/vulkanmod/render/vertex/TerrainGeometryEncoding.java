package net.vulkanmod.render.vertex;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.function.Supplier;

/** Couples each terrain pipeline input with its writer and CPU position decoder. */
public enum TerrainGeometryEncoding {
    COMPACT_SHORT_XYZ(16, true, () -> CustomVertexFormat.COMPACT_TERRAIN, VertexBuilder.CompactVertexBuilder::new),
    COMPRESSED_SHORT_XYZ(24, true, () -> CustomVertexFormat.COMPRESSED_TERRAIN, VertexBuilder.CompressedVertexBuilder::new),
    DEFAULT_FLOAT_XYZ(32, false, () -> DefaultVertexFormat.BLOCK, VertexBuilder.DefaultVertexBuilder::new);

    private final int vertexStride;
    private final boolean compressed;
    private final Supplier<VertexFormat> format;
    private final Supplier<VertexBuilder> writer;

    TerrainGeometryEncoding(int vertexStride, boolean compressed,
                            Supplier<VertexFormat> format, Supplier<VertexBuilder> writer) {
        this.vertexStride = vertexStride;
        this.compressed = compressed;
        this.format = format;
        this.writer = writer;
    }

    public VertexFormat format() {
        VertexFormat input = format.get();
        if (input.getVertexSize() != vertexStride) {
            throw new IllegalStateException("Invalid terrain input stride for " + this);
        }
        return input;
    }

    public VertexBuilder newWriter() {
        return writer.get();
    }

    public static TerrainGeometryEncoding select(VertexFormat requested, boolean customShader, boolean customBuilder) {
        if (customShader && DefaultVertexFormat.BLOCK.equals(requested)) {
            return DEFAULT_FLOAT_XYZ;
        }
        if (customShader || customBuilder || (requested != null && !CustomVertexFormat.COMPACT_TERRAIN.equals(requested))) {
            return COMPRESSED_SHORT_XYZ;
        }
        return COMPACT_SHORT_XYZ;
    }

    public static TerrainGeometryEncoding forBuilder(VertexBuilder vertexBuilder) {
        Objects.requireNonNull(vertexBuilder, "vertexBuilder cannot be null");
        if (vertexBuilder instanceof VertexBuilder.CompactVertexBuilder) {
            return COMPACT_SHORT_XYZ;
        }
        if (vertexBuilder instanceof VertexBuilder.DefaultVertexBuilder) {
            return DEFAULT_FLOAT_XYZ;
        }
        // External writers implement the original material + normal contract.
        return COMPRESSED_SHORT_XYZ;
    }

    public int vertexStride() {
        return vertexStride;
    }

    public int positionComponentBytes() {
        return compressed ? Short.BYTES : Float.BYTES;
    }

    public boolean compressed() {
        return compressed;
    }

    public float decodePosition(ByteBuffer input, int offset) {
        return compressed ? decodeCompressedPosition(input.getShort(offset)) : input.getFloat(offset);
    }

    public float decodeCompressedPosition(short packed) {
        if (!compressed) {
            throw new IllegalStateException("Terrain encoding does not use compressed positions: " + this);
        }
        return packed / VertexBuilder.PackedVertexBuilder.POS_CONV_MUL - VertexBuilder.PackedVertexBuilder.POS_OFFSET;
    }
}
