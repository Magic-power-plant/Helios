package net.vulkanmod.gpu.vulkan;

import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.lwjgl.vulkan.VK10.*;

/**
 * Device-local buffer with a host copy of its contents. A write updates the host copy; the next draw then moves
 * the buffer to a fresh device allocation and retires the old one once in-flight frames are done with it (as
 * VulkanMod's own VBOs do), so earlier draws keep their contents and nothing waits on the GPU. The host copy also
 * feeds VulkanMod's streamed path for pipelines that need expanded vertices.
 * <p>
 * {@link #USAGE_STREAM} buffers instead keep one host-visible copy per frame in flight. A draw refreshes the current
 * frame's copy if the contents changed; that copy's earlier frame has finished, so it is overwritten in place. Only
 * a second change within one frame, after a draw already used the copy, falls back to a fresh allocation.
 */
final class VkGpuBuffer extends GpuBuffer {
    private final int vkUsage;
    private ByteBuffer contents;
    private Buffer device;
    private boolean dirty = true;
    private final boolean stream;
    private long version;
    private Buffer[] frameCopies;
    private long[] frameVersions;
    private long[] frameUsed;
    /** Contents expanded with generated tangents, for VulkanMod's extended entity pipelines; see {@link #expanded}. */
    private Buffer expanded;
    private long expandedVersion = -1;

    VkGpuBuffer(int usage, ByteBuffer source) {
        super(usage, source.remaining());
        int vkUsage = 0;
        if ((usage & USAGE_VERTEX) != 0) vkUsage |= VK_BUFFER_USAGE_VERTEX_BUFFER_BIT;
        if ((usage & USAGE_INDEX) != 0) vkUsage |= VK_BUFFER_USAGE_INDEX_BUFFER_BIT;
        if ((usage & USAGE_STORAGE) != 0) vkUsage |= VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
        this.vkUsage = vkUsage;
        this.stream = (usage & USAGE_STREAM) != 0;
        this.contents = MemoryUtil.memAlloc(source.remaining());
        MemoryUtil.memCopy(source, this.contents);
    }

    void write(long offset, ByteBuffer data) {
        MemoryUtil.memCopy(MemoryUtil.memAddress(data), MemoryUtil.memAddress(this.contents) + offset, data.remaining());
        this.dirty = true;
        this.version++;
    }

    /** The device buffer holding the current contents, uploading them first if they changed. */
    Buffer deviceBuffer() {
        if (this.stream) {
            return this.frameCopy();
        }
        if (this.dirty) {
            if (this.device != null) {
                this.device.scheduleFree();
            }
            int size = this.contents.capacity();
            Buffer buffer = new Buffer(this.vkUsage, MemoryTypes.GPU_MEM);
            buffer.createBuffer(size);
            buffer.copyBuffer(MemoryUtil.memSlice(this.contents, 0, size), size, 0);
            this.device = buffer;
            this.dirty = false;
        }
        return this.device;
    }

    private Buffer frameCopy() {
        int frames = Renderer.getFramesNum();
        if (this.frameCopies == null || this.frameCopies.length != frames) {
            this.freeFrameCopies();
            this.frameCopies = new Buffer[frames];
            this.frameVersions = new long[frames];
            this.frameUsed = new long[frames];
            java.util.Arrays.fill(this.frameVersions, -1L);
            java.util.Arrays.fill(this.frameUsed, -1L);
        }
        int frame = Renderer.getCurrentFrame();
        long serial = Renderer.getInstance().getSubmissionSerial();
        Buffer copy = this.frameCopies[frame];
        if (copy == null || this.frameVersions[frame] != this.version) {
            if (copy != null && this.frameUsed[frame] == serial) {
                // Already read by a draw recorded this frame: keep its contents, write a new allocation.
                copy.scheduleFree();
                copy = null;
            }
            int size = this.contents.capacity();
            if (copy == null) {
                copy = new Buffer(this.vkUsage, MemoryTypes.HOST_MEM);
                copy.createBuffer(size);
                this.frameCopies[frame] = copy;
            }
            copy.copyBuffer(MemoryUtil.memSlice(this.contents, 0, size), size, 0);
            this.frameVersions[frame] = this.version;
        }
        this.frameUsed[frame] = serial;
        return copy;
    }

    private void freeFrameCopies() {
        if (this.frameCopies != null) {
            for (Buffer copy : this.frameCopies) {
                if (copy != null) {
                    copy.scheduleFree();
                }
            }
            this.frameCopies = null;
        }
    }

    /**
     * The contents as vertices of {@code format} expanded for a pipeline that needs generated tangents, built once
     * per change of the contents (VulkanMod's vertex buffers cache them the same way).
     */
    Buffer expanded(VertexFormat.Mode mode, VertexFormat format) {
        if (this.expanded == null || this.expandedVersion != this.version) {
            if (this.expanded != null) {
                this.expanded.scheduleFree();
            }
            int vertexCount = this.contents.capacity() / format.getVertexSize();
            ByteBuffer data = net.vulkanmod.render.vertex.ShaderEntityVertices.expand(
                    MemoryUtil.memSlice(this.contents, 0, vertexCount * format.getVertexSize()), mode, vertexCount, format);
            try {
                Buffer buffer = new Buffer(VK_BUFFER_USAGE_VERTEX_BUFFER_BIT,
                        this.stream ? MemoryTypes.HOST_MEM : MemoryTypes.GPU_MEM);
                buffer.createBuffer(data.remaining());
                buffer.copyBuffer(data, data.remaining(), 0);
                this.expanded = buffer;
                this.expandedVersion = this.version;
            } finally {
                MemoryUtil.memFree(data);
            }
        }
        return this.expanded;
    }

    ByteBuffer slice(int offset, int length) {
        return MemoryUtil.memSlice(this.contents, offset, length);
    }

    @Override
    public boolean isClosed() {
        return this.contents == null;
    }

    @Override
    public void close() {
        if (this.contents != null) {
            MemoryUtil.memFree(this.contents);
            this.contents = null;
            if (this.device != null) {
                this.device.scheduleFree();
                this.device = null;
            }
            this.freeFrameCopies();
            if (this.expanded != null) {
                this.expanded.scheduleFree();
                this.expanded = null;
            }
        }
    }
}
