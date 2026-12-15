package net.vulkanmod.render.vertex;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.vertex.format.I32_SNorm;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

public class TerrainBufferBuilder implements VertexConsumer {
    private static final Logger LOGGER = Initializer.LOGGER;
    private static final MemoryUtil.MemoryAllocator ALLOCATOR = MemoryUtil.getAllocator(false);

    private int capacity;
    private int vertexSize;

    protected long bufferPtr;

    protected int nextElementByte;
    int vertices;

	private long elementPtr;

    private VertexBuilder vertexBuilder;
    private int materialId;
    private int renderTypeId;
    private int blockEmission;
    private int localPosX;
    private int localPosY;
    private int localPosZ;

    public TerrainBufferBuilder(int size, int vertexSize, VertexBuilder vertexBuilder) {
        this.bufferPtr = ALLOCATOR.malloc(size);
        this.capacity = size;
        this.vertexSize = vertexSize;
        this.vertexBuilder = vertexBuilder;
    }

    public void ensureCapacity() {
        this.ensureCapacity(this.vertexSize * 4);
    }

    private void ensureCapacity(int size) {
        if (this.nextElementByte + size > this.capacity) {
            int capacity = this.capacity;
            int newSize = (capacity + size) * 2;
            this.resize(newSize);
        }
    }

    private void resize(int i) {
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.BUFFER_GROWTHS);
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.BUFFER_GROWTH_BYTES, i - this.capacity);
        long phase4ChunkStart = net.vulkanmod.dev.Phase4Chunks.start(net.vulkanmod.dev.Phase4Chunks.Scope.GROWTH);
        try {
        long oldAddress = this.bufferPtr;
        this.bufferPtr = ALLOCATOR.realloc(this.bufferPtr, i);
        net.vulkanmod.dev.Phase4Chunks.growth(oldAddress, this.bufferPtr, this.nextElementByte);
        LOGGER.debug("Needed to grow BufferBuilder buffer: Old size {} bytes, new size {} bytes.", this.capacity, i);
        if (this.bufferPtr == 0L) {
            throw new OutOfMemoryError("Failed to resize buffer from " + this.capacity + " bytes to " + i + " bytes");
        } else {
            this.capacity = i;
        }
    
        } finally { net.vulkanmod.dev.Phase4Chunks.stop(net.vulkanmod.dev.Phase4Chunks.Scope.GROWTH, phase4ChunkStart); }
    }

    public void endVertex() {
        this.nextElementByte += this.vertexSize;
        ++this.vertices;
    }

    public void vertex(float x, float y, float z, int color, float u, float v, int light, int packedNormal) {
        long phase4ChunkStart = net.vulkanmod.dev.Phase4Chunks.start(net.vulkanmod.dev.Phase4Chunks.Scope.VERTEX);
        try {
        final long ptr = this.bufferPtr + this.nextElementByte;
        this.vertexBuilder.vertex(ptr, x, y, z, color, u, v, light, packedNormal);
        this.vertexBuilder.material(ptr, x, y, z, this.materialId, this.renderTypeId, this.blockEmission,
                this.localPosX, this.localPosY, this.localPosZ);
        this.endVertex();
    
        } finally { net.vulkanmod.dev.Phase4Chunks.stop(net.vulkanmod.dev.Phase4Chunks.Scope.VERTEX, phase4ChunkStart); }
    }

    public void end() {
        net.vulkanmod.dev.Phase4Chunks.output(this.nextElementByte, this.capacity);
    }

    public void clear() {
        this.nextElementByte = 0;
        this.vertices = 0;
    }

    public void free() {
        ALLOCATOR.free(this.bufferPtr);
    }

    public ByteBuffer getBuffer() {
        return MemoryUtil.memByteBuffer(this.bufferPtr, this.vertices * this.vertexSize);
    }

    public long getPtr() {
        return bufferPtr;
    }

    public int getVertices() {
        return vertices;
    }

    public int getNextElementByte() {
        return nextElementByte;
    }

	public VertexConsumer addVertex(float x, float y, float z) {
		this.elementPtr = this.bufferPtr + this.nextElementByte;
		this.endVertex();

		this.vertexBuilder.position(this.elementPtr, x, y, z);
        this.vertexBuilder.material(this.elementPtr, x, y, z, this.materialId, this.renderTypeId, this.blockEmission,
                this.localPosX, this.localPosY, this.localPosZ);

		return this;
	}

    void verifyBlockAttributes(int material, int type, int emission, int x, int y, int z) {
        if (materialId != material || renderTypeId != type || blockEmission != emission
                || localPosX != x || localPosY != y || localPosZ != z)
            throw new IllegalStateException("Block attribute parity: metadata differs before quad submission");
    }

    public void setMaterialId(int materialId) {
        this.materialId = materialId;
    }

    public void setBlockAttributes(int materialId, int renderTypeId, int blockEmission,
                                   int localPosX, int localPosY, int localPosZ) {
        this.materialId = materialId;
        this.renderTypeId = renderTypeId;
        this.blockEmission = blockEmission;
        this.localPosX = localPosX;
        this.localPosY = localPosY;
        this.localPosZ = localPosZ;
    }

	public VertexConsumer setColor(int r, int g, int b, int a) {
		int color = (a & 0xFF) << 24 | (b & 0xFF) << 16 | (g & 0xFF) << 8 | (r & 0xFF);

		this.vertexBuilder.color(this.elementPtr, color);

		return this;
	}

	public VertexConsumer setUv(float u, float v) {
		this.vertexBuilder.uv(this.elementPtr, u, v);

		return this;
	}

	public VertexConsumer setLight(int i) {
		this.vertexBuilder.light(this.elementPtr, i);

		return this;
	}

	public VertexConsumer setNormal(float f, float g, float h) {
		int packedNormal = I32_SNorm.packNormal(f, g, h);

		this.vertexBuilder.normal(this.elementPtr, packedNormal);

		return this;
	}

	public VertexConsumer setUv1(int i, int j) {
		return this;
	}

	public VertexConsumer setUv2(int i, int j) {
		this.vertexBuilder.light(this.elementPtr, (j << 16) | (i & 0xFFFF));
		return this;
	}

    @Override
    public VertexConsumer vertex(double x, double y, double z) {
        return this.addVertex((float) x, (float) y, (float) z);
    }

    @Override
    public VertexConsumer color(int r, int g, int b, int a) {
        return this.setColor(r, g, b, a);
    }

    @Override
    public VertexConsumer uv(float u, float v) {
        return this.setUv(u, v);
    }

    @Override
    public VertexConsumer overlayCoords(int u, int v) {
        return this.setUv1(u, v);
    }

    @Override
    public VertexConsumer uv2(int u, int v) {
        return this.setUv2(u, v);
    }

    @Override
    public VertexConsumer normal(float x, float y, float z) {
        return this.setNormal(x, y, z);
    }

    @Override
    public void defaultColor(int r, int g, int b, int a) {
    }

    @Override
    public void unsetDefaultColor() {
    }
}
