package net.vulkanmod.render.chunk.buffer;

import net.minecraft.world.phys.Vec3;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.render.chunk.ChunkArea;
import net.vulkanmod.render.chunk.ChunkAreaManager;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.build.UploadBuffer;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.chunk.util.StaticQueue;
import net.vulkanmod.render.vertex.CustomVertexFormat;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.vulkanmod.vulkan.memory.buffer.IndirectBuffer;
import net.vulkanmod.vulkan.memory.buffer.index.AutoIndexBuffer;
import net.vulkanmod.vulkan.shader.Pipeline;
import org.joml.Vector3i;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.nio.ByteBuffer;
import java.util.EnumMap;

import static org.lwjgl.vulkan.VK10.VK_INDEX_TYPE_UINT16;
import static org.lwjgl.vulkan.VK10.VK_SHADER_STAGE_VERTEX_BIT;
import static org.lwjgl.vulkan.VK10.nvkCmdBindVertexBuffers;
import static org.lwjgl.vulkan.VK10.vkCmdBindIndexBuffer;
import static org.lwjgl.vulkan.VK10.vkCmdDrawIndexed;
import static org.lwjgl.vulkan.VK10.vkCmdDrawIndexedIndirect;
import static org.lwjgl.vulkan.VK10.vkCmdPushConstants;

public class DrawBuffers {
    public static final int INDEX_SIZE = Short.BYTES;
    public static final int UNDEFINED_FACING_IDX = QuadFacing.UNDEFINED.ordinal();
    public static final float POS_OFFSET = CustomVertexFormat.getPositionOffset();
    private static final int CMD_STRIDE = 32;
    private static final long CMD_BUFFER_PTR = MemoryUtil.nmemAlignedAlloc(
            CMD_STRIDE,
            (long) ChunkAreaManager.AREA_SIZE * QuadFacing.COUNT * CMD_STRIDE
    );

    private final Vector3i origin;
    private final int minHeight;

    private boolean allocated = false;
    AreaBuffer indexBuffer;
    private final EnumMap<TerrainRenderType, AreaBuffer> vertexBuffers = new EnumMap<>(TerrainRenderType.class);

    public DrawBuffers(int index, Vector3i origin, int minHeight) {
        this.origin = origin;
        this.minHeight = minHeight;
    }

    public void upload(RenderSection section, UploadBuffer buffer, TerrainRenderType renderType) {
        if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
            net.vulkanmod.dev.IceWaterProbe.upload(section, buffer, renderType);
        }
        var vertexBuffers = buffer.getVertexBuffers();

        if (buffer.indexOnly) {
            DrawParameters drawParameters = section.getDrawParameters(renderType, UNDEFINED_FACING_IDX);

            int oldOffset = drawParameters.firstIndex > 0 ? drawParameters.firstIndex : -1;
            AreaBuffer.Segment segment = this.indexBuffer.upload(buffer.getIndexBuffer(), oldOffset, drawParameters);
            int committedFirstIndex = segment.offset / INDEX_SIZE;
            SectionUploadState uploadState = SectionUploadState.capture(section);
            UploadManager.INSTANCE.addCompletionCallback(() -> {
                if (uploadState.matches(section)) {
                    drawParameters.firstIndex = committedFirstIndex;
                }
            });

            buffer.release();
            return;
        }

        int oldOffset = -1;
        int totalSize = 0;
        for (int i = 0; i < QuadFacing.COUNT; i++) {
            DrawParameters drawParameters = section.getDrawParameters(renderType, i);
            if (oldOffset == -1 && drawParameters.vertexOffset != -1) {
                oldOffset = drawParameters.vertexOffset;
            }

            var vertexBuffer = vertexBuffers[i];
            if (vertexBuffer != null) {
                totalSize += vertexBuffer.remaining();
            }
        }

        if (totalSize == 0 && buffer.autoIndices) {
            AreaBuffer existingBuffer = this.getAreaBuffer(renderType);
            if (existingBuffer != null && oldOffset != -1) {
                existingBuffer.freeSegment(oldOffset);
            }

            for (int i = 0; i < QuadFacing.COUNT; i++) {
                section.getDrawParameters(renderType, i).set(0, -1, -1, 0);
                section.setDrawable(renderType, i, false);
            }

            buffer.release();
            return;
        }

        AreaBuffer areaBuffer = null;
        AreaBuffer.Segment sharedSegment = null;
        if (totalSize > 0) {
            areaBuffer = this.getAreaBufferOrAlloc(renderType);
            areaBuffer.freeSegment(oldOffset);
            sharedSegment = areaBuffer.allocateSegment(totalSize);
        }

        int uploadOffset = 0;

        for (int i = 0; i < QuadFacing.COUNT; i++) {
            DrawParameters drawParameters = section.getDrawParameters(renderType, i);
            int vertexOffset = -1;
            int firstIndex = -1;
            int indexCount = 0;

            var vertexBuffer = vertexBuffers[i];

            if (vertexBuffer != null) {
                areaBuffer.upload(sharedSegment, vertexBuffer, uploadOffset);
                vertexOffset = (sharedSegment.offset + uploadOffset) / vertexSize();
                uploadOffset += vertexBuffer.remaining();

                indexCount = vertexBuffer.limit() / vertexSize() * 6 / 4;
            }

            if (i == UNDEFINED_FACING_IDX && !buffer.autoIndices) {
                if (this.indexBuffer == null) {
                    this.indexBuffer = new AreaBuffer(AreaBuffer.Usage.INDEX, 60000, INDEX_SIZE);
                }

                int oldIndexOffset = drawParameters.firstIndex > 0 ? drawParameters.firstIndex : -1;
                AreaBuffer.Segment segment = this.indexBuffer.upload(buffer.getIndexBuffer(), oldIndexOffset, drawParameters);
                firstIndex = segment.offset / INDEX_SIZE;
            } else if (vertexBuffer != null) {
                Renderer.getDrawer().getQuadsIndexBuffer().checkCapacity(vertexBuffer.limit() / vertexSize());
            }

            int committedFirstIndex = firstIndex;
            int committedVertexOffset = vertexOffset;
            int committedIndexCount = indexCount;
            int committedFacing = i;
            int committedBaseInstance = vertexBuffer != null
                    ? encodeSectionOffset(section.xOffset(), section.yOffset(), section.zOffset())
                    : 0;
            SectionUploadState uploadState = SectionUploadState.capture(section);
            UploadManager.INSTANCE.addCompletionCallback(() -> {
                if (uploadState.matches(section)) {
                    drawParameters.set(committedIndexCount, committedFirstIndex, committedVertexOffset, committedBaseInstance);
                    section.setDrawable(renderType, committedFacing, committedIndexCount > 0);
                }
            });
        }

        buffer.release();
    }

    private AreaBuffer getAreaBufferOrAlloc(TerrainRenderType renderType) {
        this.allocated = true;

        int initialSize = switch (renderType) {
            case SOLID, CUTOUT -> 100000;
            case CUTOUT_MIPPED -> 250000;
            case TRANSLUCENT, WATER, TRIPWIRE -> 60000;
        };

        return this.vertexBuffers.computeIfAbsent(
                renderType, key -> new AreaBuffer(AreaBuffer.Usage.VERTEX, initialSize, vertexSize())
        );
    }

    public AreaBuffer getAreaBuffer(TerrainRenderType renderType) {
        return this.vertexBuffers.get(renderType);
    }

    public Vector3i getPositionForProbe() {
        return this.origin;
    }

    private int encodeSectionOffset(int xOffset, int yOffset, int zOffset) {
        final int xOffset1 = (xOffset & 127);
        final int zOffset1 = (zOffset & 127);
        final int yOffset1 = (yOffset - this.minHeight & 127);
        return yOffset1 << 16 | zOffset1 << 8 | xOffset1;
    }

    private void updateChunkAreaOrigin(VkCommandBuffer commandBuffer, Pipeline pipeline, double camX, double camY, double camZ, MemoryStack stack) {
        float xOffset = (float) (this.origin.x + POS_OFFSET - camX);
        float yOffset = (float) (this.origin.y + POS_OFFSET - camY);
        float zOffset = (float) (this.origin.z + POS_OFFSET - camZ);

        ByteBuffer byteBuffer = stack.malloc(12);
        byteBuffer.putFloat(0, xOffset);
        byteBuffer.putFloat(4, yOffset);
        byteBuffer.putFloat(8, zOffset);

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.PUSH_CONSTANTS);
        { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PUSH);
        try { if (net.vulkanmod.dev.Phase4Commands.ENABLED) net.vulkanmod.dev.Phase4Commands.vkCmdPushConstants(commandBuffer, pipeline.getLayout(), VK_SHADER_STAGE_VERTEX_BIT, 0, byteBuffer); else vkCmdPushConstants(commandBuffer, pipeline.getLayout(), VK_SHADER_STAGE_VERTEX_BIT, 0, byteBuffer); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PUSH, commandStart); } }
    }

    public void buildDrawBatchesIndirect(Vec3 cameraPos, IndirectBuffer indirectBuffer, StaticQueue<RenderSection> queue, TerrainRenderType terrainRenderType) {
        long bufferPtr = CMD_BUFFER_PTR;

        boolean isTranslucent = terrainRenderType == TerrainRenderType.TRANSLUCENT
                || terrainRenderType == TerrainRenderType.WATER;
        // Drawing every directional bucket defeats the RenderType cull contract and lets
        // opposite faces overlap.  Keep the section visibility mask authoritative.
        boolean backFaceCulling = net.vulkanmod.config.SharedRenderSettings.backFaceCulling() && !isTranslucent;

        int drawCount = 0;

        if (backFaceCulling) {
            for (var iterator = queue.iterator(false); iterator.hasNext(); ) {
                final RenderSection section = iterator.next();
                int drawable = section.drawableFaces(terrainRenderType);
                if (drawable == 0) continue;
                int mask = getMask(cameraPos, section);
                long ptr = bufferPtr + ((long) drawCount * CMD_STRIDE);

                for (int faces = mask & drawable; faces != 0; faces &= faces - 1) {
                    int i = Integer.numberOfTrailingZeros(faces);
                    DrawParameters drawParameters = section.getDrawParameters(terrainRenderType, i);
                    if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                        net.vulkanmod.dev.IceWaterProbe.submission(section, terrainRenderType, drawCount,
                                false, mask, drawParameters, this.getAreaBuffer(terrainRenderType), this.indexBuffer, "indirect_directional");
                    }

                    MemoryUtil.memPutInt(ptr, drawParameters.indexCount);
                    MemoryUtil.memPutInt(ptr + 4, 1);
                    MemoryUtil.memPutInt(ptr + 8, drawParameters.firstIndex == -1 ? 0 : drawParameters.firstIndex);
                    MemoryUtil.memPutInt(ptr + 12, drawParameters.vertexOffset);
                    MemoryUtil.memPutInt(ptr + 16, drawParameters.baseInstance);

                    ptr += CMD_STRIDE;
                    drawCount++;
                }
            }
        } else {
            for (var iterator = queue.iterator(isTranslucent); iterator.hasNext(); ) {
                final RenderSection section = iterator.next();
                if ((section.drawableFaces(terrainRenderType) & (1 << UNDEFINED_FACING_IDX)) == 0) continue;
                DrawParameters drawParameters = section.getDrawParameters(terrainRenderType, UNDEFINED_FACING_IDX);
                if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                    net.vulkanmod.dev.IceWaterProbe.submission(section, terrainRenderType, drawCount,
                            isTranslucent, getMask(cameraPos, section), drawParameters,
                            this.getAreaBuffer(terrainRenderType), this.indexBuffer, "indirect_sorted");
                }

                long ptr = bufferPtr + ((long) drawCount * CMD_STRIDE);
                MemoryUtil.memPutInt(ptr, drawParameters.indexCount);
                MemoryUtil.memPutInt(ptr + 4, 1);
                MemoryUtil.memPutInt(ptr + 8, drawParameters.firstIndex == -1 ? 0 : drawParameters.firstIndex);
                MemoryUtil.memPutInt(ptr + 12, drawParameters.vertexOffset);
                MemoryUtil.memPutInt(ptr + 16, drawParameters.baseInstance);

                drawCount++;
            }
        }

        if (drawCount == 0) {
            return;
        }

        ByteBuffer byteBuffer = MemoryUtil.memByteBuffer(CMD_BUFFER_PTR, drawCount * CMD_STRIDE);
        indirectBuffer.recordCopyCmd(byteBuffer.position(0));
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.INDIRECT_DRAW_CALLS);
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.INDIRECT_DRAW_ITEMS, drawCount);
        { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_DRAW);
        try { if (Renderer.isDrawReady()) vkCmdDrawIndexedIndirect(Renderer.getCommandBuffer(), indirectBuffer.getId(), indirectBuffer.getOffset(), drawCount, CMD_STRIDE); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_DRAW, commandStart); } }
    }

    public void buildDrawBatchesDirect(Vec3 cameraPos, StaticQueue<RenderSection> queue, TerrainRenderType terrainRenderType) {
        boolean isTranslucent = terrainRenderType == TerrainRenderType.TRANSLUCENT
                || terrainRenderType == TerrainRenderType.WATER;
        // Keep the directional-bucket visibility mask authoritative; translucent
        // WATER/TRANSLUCENT retains its sorted/undefined path below.
        boolean backFaceCulling = net.vulkanmod.config.SharedRenderSettings.backFaceCulling() && !isTranslucent;

        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
        int drawCount = 0;

        if (backFaceCulling) {
            for (var iterator = queue.iterator(false); iterator.hasNext(); ) {
                final RenderSection section = iterator.next();
                int drawable = section.drawableFaces(terrainRenderType);
                if (drawable == 0) continue;
                int mask = getMask(cameraPos, section);

                for (int faces = mask & drawable; faces != 0; faces &= faces - 1) {
                    int i = Integer.numberOfTrailingZeros(faces);
                    DrawParameters drawParameters = section.getDrawParameters(terrainRenderType, i);

                    if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                        net.vulkanmod.dev.IceWaterProbe.submission(section, terrainRenderType, drawCount,
                                false, mask, drawParameters, this.getAreaBuffer(terrainRenderType), this.indexBuffer, "direct_directional");
                    }

                    int firstIndex = drawParameters.firstIndex == -1 ? 0 : drawParameters.firstIndex;
                    net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
                    net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DIRECT_DRAW_CALLS);
                    { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_DRAW);
                    try { if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, drawParameters.indexCount, 1, firstIndex, drawParameters.vertexOffset, drawParameters.baseInstance); }
                    finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_DRAW, commandStart); } }
                    drawCount++;
                }
            }
        } else {
            for (var iterator = queue.iterator(isTranslucent); iterator.hasNext(); ) {
                final RenderSection section = iterator.next();
                if ((section.drawableFaces(terrainRenderType) & (1 << UNDEFINED_FACING_IDX)) == 0) continue;
                DrawParameters drawParameters = section.getDrawParameters(terrainRenderType, UNDEFINED_FACING_IDX);

                if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                    net.vulkanmod.dev.IceWaterProbe.submission(section, terrainRenderType, drawCount,
                            isTranslucent, getMask(cameraPos, section), drawParameters,
                            this.getAreaBuffer(terrainRenderType), this.indexBuffer, "direct_sorted");
                }

                int firstIndex = drawParameters.firstIndex == -1 ? 0 : drawParameters.firstIndex;
                net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
                net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DIRECT_DRAW_CALLS);
                { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_DRAW);
                try { if (Renderer.isDrawReady()) vkCmdDrawIndexed(commandBuffer, drawParameters.indexCount, 1, firstIndex, drawParameters.vertexOffset, drawParameters.baseInstance); }
                finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_DRAW, commandStart); } }
                drawCount++;
            }
        }
    }

    private static int vertexSize() {
        return PipelineManager.terrainVertexFormat.getVertexSize();
    }

    private int getMask(Vec3 camera, RenderSection section) {
        final int secX = section.xOffset;
        final int secY = section.yOffset;
        final int secZ = section.zOffset;

        int mask = 1 << UNDEFINED_FACING_IDX;
        mask |= camera.x - secX >= 0 ? 1 << QuadFacing.X_POS.ordinal() : 0;
        mask |= camera.y - secY >= 0 ? 1 << QuadFacing.Y_POS.ordinal() : 0;
        mask |= camera.z - secZ >= 0 ? 1 << QuadFacing.Z_POS.ordinal() : 0;
        mask |= camera.x - (secX + 16) < 0 ? 1 << QuadFacing.X_NEG.ordinal() : 0;
        mask |= camera.y - (secY + 16) < 0 ? 1 << QuadFacing.Y_NEG.ordinal() : 0;
        mask |= camera.z - (secZ + 16) < 0 ? 1 << QuadFacing.Z_NEG.ordinal() : 0;

        return mask;
    }

    public void bindBuffers(VkCommandBuffer commandBuffer, Pipeline pipeline, TerrainRenderType terrainRenderType, double camX, double camY, double camZ) {
        if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
            net.vulkanmod.dev.IceWaterProbe.areaOrigin(this, terrainRenderType, camX, camY, camZ);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            AreaBuffer vertexBuffer = getAreaBuffer(terrainRenderType);
            nvkCmdBindVertexBuffers(commandBuffer, 0, 1, stack.npointer(vertexBuffer.getId()), stack.npointer(0));
            updateChunkAreaOrigin(commandBuffer, pipeline, camX, camY, camZ, stack);
        }

        // Only TRANSLUCENT uploads sorted indices. WATER uses automatic quad indices,
        // even when ice/glass has allocated a sorted buffer in the same chunk area.
        if (terrainRenderType == TerrainRenderType.TRANSLUCENT && this.indexBuffer != null) {
            vkCmdBindIndexBuffer(commandBuffer, this.indexBuffer.getId(), 0, VK_INDEX_TYPE_UINT16);
            if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                net.vulkanmod.dev.IceWaterProbe.binding(this, terrainRenderType, this.indexBuffer.getId(), "sorted");
            }
        } else {
            AutoIndexBuffer autoIndexBuffer = Renderer.getDrawer().getQuadsIndexBuffer();
            IndexBuffer indexBuffer = autoIndexBuffer.getIndexBuffer();
            vkCmdBindIndexBuffer(commandBuffer, indexBuffer.getId(), indexBuffer.getOffset(), indexBuffer.indexType.value);
            if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                net.vulkanmod.dev.IceWaterProbe.binding(this, terrainRenderType, indexBuffer.getId(), "automatic");
            }
        }
    }

    public void releaseBuffers() {
        if (!this.allocated) {
            return;
        }

        this.vertexBuffers.values().forEach(AreaBuffer::freeBuffer);
        this.vertexBuffers.clear();

        if (this.indexBuffer != null) {
            this.indexBuffer.freeBuffer();
        }
        this.indexBuffer = null;

        this.allocated = false;
    }

    public void free() {
        this.releaseBuffers();
    }

    public boolean isAllocated() {
        return !this.vertexBuffers.isEmpty();
    }

    public EnumMap<TerrainRenderType, AreaBuffer> getVertexBuffers() {
        return this.vertexBuffers;
    }

    public AreaBuffer getIndexBuffer() {
        return this.indexBuffer;
    }

    public static class DrawParameters {
        int indexCount = 0;
        int firstIndex = -1;
        int vertexOffset = -1;
        int baseInstance;

        public int getIndexCount() {
            return indexCount;
        }

        public int getFirstIndex() {
            return firstIndex;
        }

        public int getVertexOffset() {
            return vertexOffset;
        }

        public int getBaseInstance() {
            return baseInstance;
        }

        void set(int indexCount, int firstIndex, int vertexOffset, int baseInstance) {
            this.indexCount = indexCount;
            this.firstIndex = firstIndex;
            this.vertexOffset = vertexOffset;
            this.baseInstance = baseInstance;
        }

        public void reset(ChunkArea chunkArea, TerrainRenderType renderType) {
            AreaBuffer areaBuffer = chunkArea.getDrawBuffers().getAreaBuffer(renderType);
            if (areaBuffer != null && this.vertexOffset != -1) {
                areaBuffer.freeSegment(this.vertexOffset);
            }

            this.indexCount = 0;
            this.firstIndex = -1;
            this.vertexOffset = -1;
            this.baseInstance = 0;
        }
    }

    private record SectionUploadState(int x, int y, int z, short inAreaIndex, int chunkAreaIndex) {
        static SectionUploadState capture(RenderSection section) {
            ChunkArea chunkArea = section.getChunkArea();
            return new SectionUploadState(
                    section.xOffset(),
                    section.yOffset(),
                    section.zOffset(),
                    section.inAreaIndex,
                    chunkArea != null ? chunkArea.index : -1
            );
        }

        boolean matches(RenderSection section) {
            ChunkArea chunkArea = section.getChunkArea();
            return section.xOffset() == this.x
                    && section.yOffset() == this.y
                    && section.zOffset() == this.z
                    && section.inAreaIndex == this.inAreaIndex
                    && chunkArea != null
                    && chunkArea.index == this.chunkAreaIndex;
        }
    }
}
