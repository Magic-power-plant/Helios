package net.vulkanmod.render.vertex;

import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

public class TerrainBuilder {
    private static final Logger LOGGER = Initializer.LOGGER;
    private static final MemoryUtil.MemoryAllocator ALLOCATOR = MemoryUtil.getAllocator(false);
    protected long indexBufferPtr;

    private int indexBufferCapacity;

    private final TerrainGeometryEncoding geometryEncoding;

    private boolean building;

    private final QuadSorter quadSorter = new QuadSorter();

    private boolean needsSorting;
    private boolean indexOnly;
    private int sortedIndexBufferSize;

    protected VertexBuilder vertexBuilder;

    private final TerrainBufferBuilder[] bufferBuilders;

    private final TerrainRenderType renderType;

    public TerrainBuilder(int size, VertexBuilder vertexBuilder) {
        this(size, vertexBuilder, null);
    }

    public TerrainBuilder(int size, VertexBuilder vertexBuilder, TerrainRenderType renderType) {
        this.geometryEncoding = TerrainGeometryEncoding.forBuilder(vertexBuilder);
        if (vertexBuilder.getStride() != geometryEncoding.vertexStride()) {
            throw new IllegalArgumentException("Terrain writer stride does not match builder encoding");
        }
        // NOTE: the same size is currently used for both index and vertex buffers
        this.indexBufferCapacity = size;
        this.indexBufferPtr = ALLOCATOR.malloc(this.indexBufferCapacity);

        this.vertexBuilder = vertexBuilder;
        this.renderType = renderType;

        var bufferBuilders = new TerrainBufferBuilder[QuadFacing.COUNT];
        for (int i = 0; i < QuadFacing.COUNT; i++) {
            bufferBuilders[i] = new TerrainBufferBuilder(size, geometryEncoding.vertexStride(), this.vertexBuilder);
        }

        this.bufferBuilders = bufferBuilders;
    }

    public TerrainGeometryEncoding geometryEncoding() {
        return geometryEncoding;
    }

    public TerrainBufferBuilder getBufferBuilder(int i) {
        return this.bufferBuilders[i];
    }

    private void ensureIndexCapacity(int size) {
        if (size > this.indexBufferCapacity) {
            int capacity = this.indexBufferCapacity;
            int newSize = (capacity + size) * 2;
            this.resizeIndexBuffer(newSize);
        }
    }

    private void resizeIndexBuffer(int i) {
        this.indexBufferPtr = ALLOCATOR.realloc(this.indexBufferPtr, i);
        LOGGER.debug("Needed to grow index buffer: Old size {} bytes, new size {} bytes.", this.indexBufferCapacity, i);
        if (this.indexBufferPtr == 0L) {
            throw new OutOfMemoryError("Failed to resize buffer from " + this.indexBufferCapacity + " bytes to " + i + " bytes");
        } else {
            this.indexBufferCapacity = i;
        }
    }

    public void setupQuadSorting(float x, float y, float z) {
        this.quadSorter.setQuadSortOrigin(x, y, z);
        this.needsSorting = true;
    }

    public QuadSorter.SortState getSortState() {
        return this.quadSorter.getSortState();
    }

    public void restoreSortState(QuadSorter.SortState sortState) {
        this.quadSorter.restoreSortState(sortState);

        this.indexOnly = true;
    }

    public void setIndexOnly() {
        this.indexOnly = true;
    }

    public void begin() {
        if (this.building) {
            throw new IllegalStateException("Already building!");
        } else {
            this.building = true;
        }
    }

    public void setupQuadSortingPoints() {
        TerrainBufferBuilder bufferBuilder = bufferBuilders[QuadFacing.UNDEFINED.ordinal()];
        long bufferPtr = bufferBuilder.getPtr();
        int vertexCount = bufferBuilder.getVertices();

        this.quadSorter.setupQuadSortingPoints(bufferPtr, vertexCount, this.geometryEncoding);
    }

    public boolean hasVertices() {
        for (TerrainBufferBuilder bucket : bufferBuilders) {
            if (bucket.getVertices() != 0) return true;
        }
        return false;
    }

    public DrawState endDrawing() {
        for (TerrainBufferBuilder bufferBuilder : this.bufferBuilders) {
            bufferBuilder.end();
        }

        int vertexCount = this.quadSorter.getVertexCount();

        int indexCount = vertexCount / 4 * 6;

        VertexFormat.IndexType indexType = VertexFormat.IndexType.least(indexCount);
        boolean sequentialIndexing;

        // NOTE: translucent sorting is still pending
        if (this.needsSorting) {
            int indexBufferSize = indexCount * indexType.bytes;
            this.ensureIndexCapacity(indexBufferSize);

            this.quadSorter.putSortedQuadIndices(this, indexType);
            this.sortedIndexBufferSize = indexBufferSize;

            sequentialIndexing = false;
        } else {
            this.sortedIndexBufferSize = 0;
            sequentialIndexing = true;
        }

        return new DrawState(this.geometryEncoding.vertexStride(), this.geometryEncoding,
                indexCount, indexType, this.indexOnly, sequentialIndexing);
    }

    public ByteBuffer getIndexBuffer() {
        return MemoryUtil.memByteBuffer(this.indexBufferPtr, this.sortedIndexBufferSize);
    }

    public void reset() {
        this.building = false;

        this.indexOnly = false;
        this.needsSorting = false;
        this.sortedIndexBufferSize = 0;
    }

    public void clear() {
        this.reset();

        for (TerrainBufferBuilder bufferBuilder : this.bufferBuilders) {
            bufferBuilder.clear();
        }
    }

    public void free() {
        ALLOCATOR.free(this.indexBufferPtr);

        for (TerrainBufferBuilder bufferBuilder : this.bufferBuilders) {
            bufferBuilder.free();
        }
    }

    private static final java.util.concurrent.atomic.AtomicLong VERIFIED_BLOCK_QUADS = new java.util.concurrent.atomic.AtomicLong();
    public static long verifiedBlockAttributeQuads() { return VERIFIED_BLOCK_QUADS.get(); }
    private static final boolean VERIFY_BLOCK_ATTRIBUTES = Boolean.getBoolean("vulkanmod.devMode")
            && Boolean.getBoolean("vulkanmod.performance.verifyBlockAttributes");
    public void verifyBlockAttributes(BlockState state, BlockPos pos) {
        if (!VERIFY_BLOCK_ATTRIBUTES) return;
        int material = 0;
        int type = renderType == TerrainRenderType.WATER ? 1 : -1;
        int emission = state != null ? state.getLightEmission() : 0;
        int x = pos != null ? pos.getX() & 15 : 0;
        int y = pos != null ? pos.getY() & 15 : 0;
        int z = pos != null ? pos.getZ() & 15 : 0;
        for (var buffer : bufferBuilders) buffer.verifyBlockAttributes(material, type, emission, x, y, z);
        VERIFIED_BLOCK_QUADS.incrementAndGet();
    }

    public void setBlockAttributes(BlockState blockState) {
        setBlockAttributes(blockState, null);
    }

    public void setBlockAttributes(BlockState blockState, BlockPos blockPos) {
        long phase4ChunkStart = net.vulkanmod.dev.Phase4Chunks.start(net.vulkanmod.dev.Phase4Chunks.Scope.BLOCK_ATTRIBUTES);
        try {
        int materialId = 0;
        int renderTypeId = renderType == TerrainRenderType.WATER ? 1 : -1;
        int blockEmission = blockState != null ? blockState.getLightEmission() : 0;
        int localPosX = blockPos != null ? blockPos.getX() & 15 : 0;
        int localPosY = blockPos != null ? blockPos.getY() & 15 : 0;
        int localPosZ = blockPos != null ? blockPos.getZ() & 15 : 0;
        for (TerrainBufferBuilder bufferBuilder : this.bufferBuilders) {
            bufferBuilder.setBlockAttributes(materialId, renderTypeId, blockEmission,
                    localPosX, localPosY, localPosZ);
        }
    
        } finally { net.vulkanmod.dev.Phase4Chunks.stop(net.vulkanmod.dev.Phase4Chunks.Scope.BLOCK_ATTRIBUTES, phase4ChunkStart); }
    }

    public record DrawState(int vertexSize, TerrainGeometryEncoding geometryEncoding,
                            int indexCount, VertexFormat.IndexType indexType,
                            boolean indexOnly, boolean sequentialIndex) {

        public DrawState {
            if (geometryEncoding == null) {
                throw new IllegalArgumentException("Terrain geometry encoding cannot be null");
            }
            if (vertexSize != geometryEncoding.vertexStride()) {
                throw new IllegalArgumentException("Terrain draw state stride does not match encoding");
            }
        }

        public int indexCount() {
            return this.indexCount;
        }

        public VertexFormat.IndexType indexType() {
            return this.indexType;
        }

        public boolean indexOnly() {
            return this.indexOnly;
        }

        public boolean sequentialIndex() {
            return this.sequentialIndex;
        }
    }
}
