package net.vulkanmod.render.chunk.build;

import net.vulkanmod.render.chunk.buffer.DrawBuffers;
import net.vulkanmod.render.chunk.buffer.OrderedSideCulling;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.chunk.cull.TerrainBounds;
import net.vulkanmod.render.chunk.util.BufferUtil;
import net.vulkanmod.render.vertex.TerrainBuilder;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

public class UploadBuffer {
    public final int indexCount;
    public final boolean autoIndices;
    public final boolean indexOnly;
    public final TerrainBounds bounds;
    private final int vertexSize;
    private final TerrainGeometryEncoding geometryEncoding;
    private final ByteBuffer[] vertexBuffers;
    private final ByteBuffer indexBuffer;
    private OrderedSideCulling.Classification sides;

    public OrderedSideCulling.Classification sideClassification() {
        if (sides == null) {
            sides = new OrderedSideCulling.Classification(vertexBuffers[QuadFacing.UNDEFINED.ordinal()],
                    DrawBuffers.BANDED_CULLING);
        }
        return sides;
    }

    public UploadBuffer(TerrainBuilder terrainBuilder, TerrainBuilder.DrawState drawState) {
        this.indexCount = drawState.indexCount();
        this.autoIndices = drawState.sequentialIndex();
        this.indexOnly = drawState.indexOnly();
        this.vertexSize = drawState.vertexSize();
        this.geometryEncoding = drawState.geometryEncoding();
        if (!matches(terrainBuilder.geometryEncoding())) {
            throw new IllegalArgumentException("Upload vertex stride does not match geometry encoding");
        }

        if (!this.indexOnly) {
            this.vertexBuffers = new ByteBuffer[QuadFacing.COUNT];

            for (int i = 0; i < QuadFacing.COUNT; i++) {
                var bufferBuilder = terrainBuilder.getBufferBuilder(i);

                if (bufferBuilder.getVertices() > 0) {
                    this.vertexBuffers[i] = BufferUtil.clone(bufferBuilder.getBuffer());
                }
            }
        }
        else {
            this.vertexBuffers = null;
        }

        // Run on the builder thread while the compact vertices are still cache hot.
        this.bounds = indexOnly ? null : TerrainBounds.measure(vertexBuffers, geometryEncoding);
        if (!drawState.sequentialIndex()) {
            this.indexBuffer = BufferUtil.clone(terrainBuilder.getIndexBuffer());
        }
        else {
            this.indexBuffer = null;
        }
    }

    public int indexCount() {
        return indexCount;
    }

    public int vertexSize() {
        return vertexSize;
    }

    public TerrainGeometryEncoding geometryEncoding() {
        return geometryEncoding;
    }

    public boolean matches(TerrainGeometryEncoding expected) {
        return geometryEncoding == expected && vertexSize == expected.vertexStride();
    }

    public boolean hasGeometry() {
        if (this.indexOnly) {
            return this.indexCount > 0;
        }

        if (this.vertexBuffers == null) {
            return false;
        }

        for (ByteBuffer vertexBuffer : this.vertexBuffers) {
            if (vertexBuffer != null && vertexBuffer.remaining() > 0) {
                return true;
            }
        }

        return false;
    }

    public ByteBuffer[] getVertexBuffers() {
        return vertexBuffers;
    }

    public ByteBuffer getIndexBuffer() {
        return indexBuffer;
    }

    public long byteSize() {
        long size = indexBuffer == null ? 0 : indexBuffer.remaining();
        if (vertexBuffers != null) {
            for (ByteBuffer vertices : vertexBuffers) {
                if (vertices != null) size += vertices.remaining();
            }
        }
        return size;
    }

    public void release() {
        if (vertexBuffers != null)
            for (var vertexBuffer : vertexBuffers) {
                if (vertexBuffer != null)
                    MemoryUtil.memFree(vertexBuffer);
            }

        if (indexBuffer != null)
            MemoryUtil.memFree(indexBuffer);
    }
}
