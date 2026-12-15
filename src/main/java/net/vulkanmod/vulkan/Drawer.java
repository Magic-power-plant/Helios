package net.vulkanmod.vulkan;

import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.vulkan.memory.*;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.vulkanmod.vulkan.memory.buffer.UniformBuffer;
import net.vulkanmod.vulkan.memory.buffer.VertexBuffer;
import net.vulkanmod.vulkan.memory.buffer.index.AutoIndexBuffer;
import net.vulkanmod.vulkan.util.VUtil;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;

import static org.lwjgl.vulkan.VK10.*;

public class Drawer {
    private static final int INITIAL_VB_SIZE = 4000000;
    private static final int INITIAL_IB_SIZE = 1000000;
    private static final int INITIAL_UB_SIZE = 200000;

    private static final LongBuffer buffers = MemoryUtil.memAllocLong(1);
    private static final LongBuffer offsets = MemoryUtil.memAllocLong(1);
    private static final long pBuffers = MemoryUtil.memAddress0(buffers);
    private static final long pOffsets = MemoryUtil.memAddress0(offsets);

    private int framesNum;
    private VertexBuffer[] vertexBuffers;
    private IndexBuffer[] indexBuffers;

    private final AutoIndexBuffer quadsIndexBuffer;
    private final AutoIndexBuffer quadsIntIndexBuffer;
    private final AutoIndexBuffer linesIndexBuffer;
    private final AutoIndexBuffer debugLineStripIndexBuffer;
    private final AutoIndexBuffer triangleFanIndexBuffer;
    private final AutoIndexBuffer triangleStripIndexBuffer;

    private UniformBuffer[] uniformBuffers;
    private Buffer[] textureTransfers;

    private int currentFrame;

    public Drawer() {
        // Index buffers
        this.quadsIndexBuffer = new AutoIndexBuffer(AutoIndexBuffer.U16_MAX_VERTEX_COUNT, AutoIndexBuffer.DrawType.QUADS);
        this.quadsIntIndexBuffer = new AutoIndexBuffer(100000, AutoIndexBuffer.DrawType.QUADS);
        this.linesIndexBuffer = new AutoIndexBuffer(10000, AutoIndexBuffer.DrawType.LINES);
        this.debugLineStripIndexBuffer = new AutoIndexBuffer(10000, AutoIndexBuffer.DrawType.DEBUG_LINE_STRIP);
        this.triangleFanIndexBuffer = new AutoIndexBuffer(1000, AutoIndexBuffer.DrawType.TRIANGLE_FAN);
        this.triangleStripIndexBuffer = new AutoIndexBuffer(10000, AutoIndexBuffer.DrawType.TRIANGLE_STRIP);
    }

    public void setCurrentFrame(int currentFrame) {
        this.currentFrame = currentFrame;
    }

    public void createResources(int framesNum) {
        this.framesNum = framesNum;

        if (this.vertexBuffers != null) {
            Arrays.stream(this.vertexBuffers).iterator().forEachRemaining(
                    Buffer::scheduleFree
            );
        }
        this.vertexBuffers = new VertexBuffer[framesNum];
        Arrays.setAll(this.vertexBuffers, i -> new VertexBuffer(INITIAL_VB_SIZE, MemoryTypes.HOST_MEM));

        if (this.indexBuffers != null) {
            Arrays.stream(this.indexBuffers).iterator().forEachRemaining(
                    Buffer::scheduleFree
            );
        }
        this.indexBuffers = new IndexBuffer[framesNum];
        Arrays.setAll(this.indexBuffers, i -> new IndexBuffer(INITIAL_IB_SIZE, MemoryTypes.HOST_MEM));

        if (this.uniformBuffers != null) {
            Arrays.stream(this.uniformBuffers).iterator().forEachRemaining(
                    Buffer::scheduleFree
            );
        }
        this.uniformBuffers = new UniformBuffer[framesNum];
        Arrays.setAll(this.uniformBuffers, i -> new UniformBuffer(INITIAL_UB_SIZE, MemoryTypes.HOST_MEM));
        if (textureTransfers != null) {
            for (Buffer buffer : textureTransfers) {
                if (buffer != null) buffer.scheduleFree();
            }
        }
        textureTransfers = new Buffer[framesNum];
    }

    /** Main-command-buffer copies outlive upload-queue flushes. Reuse only after this slot's frame fence. */
    public Buffer stageTexture(ByteBuffer source, int alignment) {
        Buffer buffer = textureTransfers[currentFrame];
        int size = source.remaining();
        long offset = buffer == null ? 0 : (buffer.getUsedBytes() + alignment - 1) / alignment * alignment;
        if (buffer == null || offset + size > buffer.getBufferSize()) {
            Buffer next = new Buffer(VK_BUFFER_USAGE_TRANSFER_SRC_BIT, MemoryTypes.HOST_MEM);
            long capacity = buffer == null ? 1L << 20 : Math.min(16L << 20, buffer.getBufferSize() * 2);
            next.createBuffer(Math.max(capacity, size));
            if (buffer != null) buffer.scheduleFree();
            textureTransfers[currentFrame] = buffer = next;
            offset = 0;
        }
        buffer.copyBuffer(source, size, Math.toIntExact(offset));
        return buffer;
    }

    public void resetBuffers(int currentFrame) {
        this.vertexBuffers[currentFrame].reset();
        this.indexBuffers[currentFrame].reset();
        this.uniformBuffers[currentFrame].reset();
        if (textureTransfers[currentFrame] != null) textureTransfers[currentFrame].reset();
    }

    public void draw(ByteBuffer vertexData, VertexFormat.Mode mode, VertexFormat vertexFormat, int vertexCount) {
        draw(vertexData, null, mode, vertexFormat, vertexCount);
    }

    public void draw(ByteBuffer vertexData, ByteBuffer indexData, VertexFormat.Mode mode, VertexFormat vertexFormat, int vertexCount) {
        draw(vertexData, indexData, mode, vertexFormat, vertexCount, vertexCount * 3 / 2, VertexFormat.IndexType.SHORT);
    }

    public void draw(ByteBuffer vertexData, ByteBuffer indexData, VertexFormat.Mode mode, VertexFormat vertexFormat,
                     int vertexCount, int indexCount, VertexFormat.IndexType indexType) {
        VertexBuffer vertexBuffer = this.vertexBuffers[this.currentFrame];
        if (Renderer.getInstance().getBoundPipeline() instanceof net.vulkanmod.vulkan.shader.GraphicsPipeline graphics
                && graphics.getVertexFormat() != null
                && net.vulkanmod.render.vertex.ShaderEntityVertices.extended(graphics.getVertexFormat())) {
            ByteBuffer expanded = net.vulkanmod.render.vertex.ShaderEntityVertices.expand(vertexData, mode, vertexCount, vertexFormat);
            try { vertexBuffer.copyBuffer(expanded, expanded.remaining()); }
            finally { org.lwjgl.system.MemoryUtil.memFree(expanded); }
        } else if (Renderer.getInstance().getBoundPipeline() instanceof net.vulkanmod.vulkan.shader.GraphicsPipeline graphics
                && graphics.getVertexInputLayout() == null
                && net.vulkanmod.render.vertex.VertexFormatRepack.needed(vertexFormat, graphics.getVertexFormat())) {
            ByteBuffer repacked = net.vulkanmod.render.vertex.VertexFormatRepack.repack(vertexData, vertexFormat, graphics.getVertexFormat(), vertexCount);
            try { vertexBuffer.copyBuffer(repacked, repacked.remaining()); }
            finally { org.lwjgl.system.MemoryUtil.memFree(repacked); }
        } else {
            int size = vertexFormat.getVertexSize() * vertexCount;
            vertexBuffer.copyBuffer(vertexData, size);
        }

        if (indexData != null) {
            IndexBuffer.IndexType vkIndexType = switch (indexType) {
                case SHORT -> IndexBuffer.IndexType.UINT16;
                case INT -> IndexBuffer.IndexType.UINT32;
            };
            IndexBuffer indexBuffer = new IndexBuffer(indexData.remaining(), MemoryTypes.HOST_MEM, vkIndexType);
            indexBuffer.copyBuffer(indexData, indexData.remaining());
            try {
                drawIndexed(vertexBuffer, indexBuffer, indexCount);
            } finally {
                indexBuffer.scheduleFree();
            }
        }
        else {
            AutoIndexBuffer autoIndexBuffer = getAutoIndexBuffer(mode, vertexCount);

            if (autoIndexBuffer != null) {
                int autoIndexCount = autoIndexBuffer.getIndexCount(vertexCount);
                autoIndexBuffer.checkCapacity(vertexCount);

                drawIndexed(vertexBuffer, autoIndexBuffer.getIndexBuffer(), autoIndexCount);
            }
            else {
                draw(vertexBuffer, vertexCount);
            }
        }
    }

    /**
     * Draws already-packed native streams: vertex binding 0, instance binding 1.
     * The caller supplies layout-compatible strides/data (including canonical 16-byte
     * attribute slots); this method performs no Minecraft conversion or expansion.
     * firstVertex is the native firstVertex, or vertexOffset for indexed draws.
     * Input buffer positions and limits are preserved. indexType is a VK_INDEX_TYPE_* value.
     */
    public void drawExplicit(ByteBuffer vertices, ByteBuffer instances, ByteBuffer indices,
                             int vertexCount, int firstVertex, int indexCount, int indexType,
                             int instanceCount, boolean hasVertexBinding, boolean hasInstanceBinding) {
        if (vertexCount < 0 || firstVertex < 0 || indexCount < 0 || instanceCount < 0) {
            throw new IllegalArgumentException("Negative explicit draw argument");
        }
        if (indices == null && indexCount != 0) {
            throw new IllegalArgumentException("Explicit index count requires index data");
        }
        final int indexSize;
        if (indices != null) {
            indexSize = switch (indexType) {
                case VK_INDEX_TYPE_UINT16 -> 2;
                case VK_INDEX_TYPE_UINT32 -> 4;
                default -> throw new IllegalArgumentException("Unsupported native index type " + indexType);
            };
            if ((long) indexCount * indexSize > indices.remaining()) {
                throw new IllegalArgumentException("Insufficient explicit index data");
            }
        } else {
            indexSize = 0;
        }
        if (instanceCount == 0 || (indices == null ? vertexCount == 0 : indexCount == 0)) {
            return;
        }
        if ((hasVertexBinding && (vertices == null || !vertices.hasRemaining()))
                || (hasInstanceBinding && (instances == null || !instances.hasRemaining()))) {
            throw new IllegalArgumentException("Missing explicit vertex/instance stream");
        }
        int vertexBytes = hasVertexBinding ? vertices.remaining() : 0;
        int instanceBytes = hasInstanceBinding ? instances.remaining() : 0;
        int totalBytes = Math.addExact(vertexBytes, instanceBytes);
        VertexBuffer vertexBuffer = this.vertexBuffers[this.currentFrame];
        long vertexOffset = 0L;
        long vertexBufferId = 0L;
        if (totalBytes != 0) {
            // Exactly one copy/growth decision for both streams: a later instance copy
            // must never invalidate the VkBuffer captured for the vertex stream.
            ByteBuffer combined = MemoryUtil.memAlloc(totalBytes);
            try {
                if (hasVertexBinding) combined.put(vertices.duplicate());
                if (hasInstanceBinding) combined.put(instances.duplicate());
                combined.flip();
                int alignedOffset = Math.toIntExact((vertexBuffer.getUsedBytes() + 15L) & ~15L);
                vertexBuffer.copyBuffer(combined, totalBytes, alignedOffset);
                vertexOffset = vertexBuffer.getOffset();
                vertexBufferId = vertexBuffer.getId();
            } finally {
                MemoryUtil.memFree(combined);
            }
        }
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
        try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
            if (hasVertexBinding) {
                vkCmdBindVertexBuffers(commandBuffer, 0, stack.longs(vertexBufferId), stack.longs(vertexOffset));
            }
            if (hasInstanceBinding) {
                vkCmdBindVertexBuffers(commandBuffer, 1, stack.longs(vertexBufferId),
                        stack.longs(vertexOffset + vertexBytes));
            }
        }
        if (indices != null) {
            IndexBuffer indexBuffer = this.indexBuffers[this.currentFrame];
            int alignedOffset = Math.toIntExact((indexBuffer.getUsedBytes() + 3L) & ~3L);
            indexBuffer.copyBuffer(indices.duplicate(), Math.multiplyExact(indexCount, indexSize), alignedOffset);
            bindIndexBuffer(commandBuffer, indexBuffer, indexType);
        }
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
        net.vulkanmod.dev.PerformanceProbe.Cpu drawScope = net.vulkanmod.dev.PerformanceProbe.drawScope();
        long commandStart = net.vulkanmod.dev.PerformanceProbe.start(drawScope);
        try {
            if (indices != null) {
                if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, indexCount, instanceCount, 0, firstVertex, 0);
            } else {
                if (Renderer.isDrawReady()) vkCmdDraw(commandBuffer, vertexCount, instanceCount, firstVertex, 0);
            }
        } finally {
            net.vulkanmod.dev.PerformanceProbe.stop(drawScope, commandStart);
        }
    }

    public void drawIndexed(Buffer vertexBuffer, IndexBuffer indexBuffer, int indexCount) {
       drawIndexed(vertexBuffer, indexBuffer, indexCount, indexBuffer.indexType.value);
    }

    public void drawIndexed(Buffer vertexBuffer, Buffer indexBuffer, int indexCount, int indexType) {
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

        VUtil.UNSAFE.putLong(pBuffers, vertexBuffer.getId());
        VUtil.UNSAFE.putLong(pOffsets, vertexBuffer.getOffset());
        nvkCmdBindVertexBuffers(commandBuffer, 0, 1, pBuffers, pOffsets);

        bindIndexBuffer(commandBuffer, indexBuffer, indexType);
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
        { net.vulkanmod.dev.PerformanceProbe.Cpu phase4DrawScope = net.vulkanmod.dev.PerformanceProbe.drawScope(); long commandStart = net.vulkanmod.dev.PerformanceProbe.start(phase4DrawScope);
        try { if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, indexCount, 1, 0, 0, 0); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(phase4DrawScope, commandStart); } }
    }

    public void drawIndexedInstanced(Buffer vertexBuffer, Buffer indexBuffer, int indexCount,
                                     int indexType, int instanceCount, int firstInstance) {
        if (instanceCount <= 0 || firstInstance < 0) {
            return;
        }
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

        VUtil.UNSAFE.putLong(pBuffers, vertexBuffer.getId());
        VUtil.UNSAFE.putLong(pOffsets, vertexBuffer.getOffset());
        nvkCmdBindVertexBuffers(commandBuffer, 0, 1, pBuffers, pOffsets);

        bindIndexBuffer(commandBuffer, indexBuffer, indexType);
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
        { net.vulkanmod.dev.PerformanceProbe.Cpu phase4DrawScope = net.vulkanmod.dev.PerformanceProbe.drawScope(); long commandStart = net.vulkanmod.dev.PerformanceProbe.start(phase4DrawScope);
        try { if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, indexCount, instanceCount, 0, 0, firstInstance); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(phase4DrawScope, commandStart); } }
    }

    public void draw(VertexBuffer vertexBuffer, int vertexCount) {
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

        VUtil.UNSAFE.putLong(pBuffers, vertexBuffer.getId());
        VUtil.UNSAFE.putLong(pOffsets, vertexBuffer.getOffset());
        nvkCmdBindVertexBuffers(commandBuffer, 0, 1, pBuffers, pOffsets);

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
        { net.vulkanmod.dev.PerformanceProbe.Cpu phase4DrawScope = net.vulkanmod.dev.PerformanceProbe.drawScope(); long commandStart = net.vulkanmod.dev.PerformanceProbe.start(phase4DrawScope);
        try { if (Renderer.isDrawReady()) vkCmdDraw(commandBuffer, vertexCount, 1, 0, 0); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(phase4DrawScope, commandStart); } }
    }

    public void bindIndexBuffer(VkCommandBuffer commandBuffer, Buffer indexBuffer, int indexType) {
        vkCmdBindIndexBuffer(commandBuffer, indexBuffer.getId(), indexBuffer.getOffset(), indexType);
    }

    public void cleanUpResources() {
        Buffer buffer;
        for (int i = 0; i < this.framesNum; ++i) {
            buffer = this.vertexBuffers[i];
            MemoryManager.freeBuffer(buffer.getId(), buffer.getAllocation());

            buffer = this.indexBuffers[i];
            MemoryManager.freeBuffer(buffer.getId(), buffer.getAllocation());

            buffer = this.uniformBuffers[i];
            MemoryManager.freeBuffer(buffer.getId(), buffer.getAllocation());
            buffer = this.textureTransfers[i];
            if (buffer != null) MemoryManager.freeBuffer(buffer.getId(), buffer.getAllocation());
        }

        this.quadsIndexBuffer.freeBuffer();
        this.quadsIntIndexBuffer.freeBuffer();
        this.linesIndexBuffer.freeBuffer();
        this.triangleFanIndexBuffer.freeBuffer();
        this.triangleStripIndexBuffer.freeBuffer();
        this.debugLineStripIndexBuffer.freeBuffer();
    }

    public AutoIndexBuffer getQuadsIndexBuffer() {
        return this.quadsIndexBuffer;
    }

    public AutoIndexBuffer getLinesIndexBuffer() {
        return this.linesIndexBuffer;
    }

    public AutoIndexBuffer getQuadsIntIndexBuffer() {
        return this.quadsIntIndexBuffer;
    }

    public AutoIndexBuffer getTriangleFanIndexBuffer() {
        return this.triangleFanIndexBuffer;
    }

    public AutoIndexBuffer getTriangleStripIndexBuffer() {
        return this.triangleStripIndexBuffer;
    }

    public AutoIndexBuffer getDebugLineStripIndexBuffer() {
        return this.debugLineStripIndexBuffer;
    }

    public UniformBuffer getUniformBuffer() {
        return this.uniformBuffers[this.currentFrame];
    }

    public AutoIndexBuffer getAutoIndexBuffer(VertexFormat.Mode mode, int vertexCount) {
        return switch (mode) {
            case QUADS -> {
                yield vertexCount > AutoIndexBuffer.U16_MAX_VERTEX_COUNT
                        ? this.quadsIntIndexBuffer : this.quadsIndexBuffer;
            }
            case LINES -> this.linesIndexBuffer;
            case TRIANGLE_FAN -> this.triangleFanIndexBuffer;
            case TRIANGLE_STRIP, LINE_STRIP -> this.triangleStripIndexBuffer;
            case DEBUG_LINE_STRIP -> this.debugLineStripIndexBuffer;
            case TRIANGLES, DEBUG_LINES -> null;
		};
    }
}
