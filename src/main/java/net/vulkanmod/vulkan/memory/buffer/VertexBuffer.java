package net.vulkanmod.vulkan.memory.buffer;

import net.vulkanmod.vulkan.memory.MemoryType;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_VERTEX_BUFFER_BIT;

public class VertexBuffer extends Buffer {

    public VertexBuffer(int size) {
        this(size, MemoryTypes.HOST_MEM);
    }

    public VertexBuffer(int size, MemoryType type) {
        super(VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, type);
        this.createBuffer(size);
    }

    /** Reserve both streams before writing so growth cannot split a draw across allocations. */
    public long appendStreams(ByteBuffer vertices, ByteBuffer instances) {
        if (!type.mappable()) throw new IllegalStateException("Vertex streams require mapped memory");
        int vertexBytes = vertices == null ? 0 : vertices.remaining();
        int instanceBytes = instances == null ? 0 : instances.remaining();
        long start = (usedBytes + 15L) & ~15L;
        long bytes = (long) vertexBytes + instanceBytes;
        if (bytes > bufferSize - start) {
            resizeBuffer(Math.max(bytes, bufferSize * 2));
            start = 0;
        }
        if (vertexBytes > 0) writeStream(vertices, start);
        if (instanceBytes > 0) writeStream(instances, start + vertexBytes);
        offset = start;
        usedBytes = start + bytes;
        return start;
    }

    private void writeStream(ByteBuffer source, long destination) {
        if (source.isDirect()) {
            type.copyToBuffer(this, source, source.remaining(), 0, destination);
        } else {
            MemoryUtil.memByteBuffer(dataPtr + destination, source.remaining()).put(source.duplicate());
        }
    }

}
