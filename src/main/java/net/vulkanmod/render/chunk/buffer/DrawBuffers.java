package net.vulkanmod.render.chunk.buffer;

import net.minecraft.world.phys.Vec3;
import net.vulkanmod.config.SharedRenderSettings;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.render.chunk.ChunkArea;
import net.vulkanmod.render.chunk.ChunkAreaManager;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.build.UploadBuffer;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.chunk.cull.ChunkCullingProtocol;
import net.vulkanmod.render.chunk.cull.TerrainBounds;
import net.vulkanmod.render.chunk.cull.TerrainView;
import net.vulkanmod.render.chunk.util.StaticQueue;
import net.vulkanmod.render.vertex.CustomVertexFormat;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.vulkanmod.vulkan.memory.buffer.IndirectBuffer;
import net.vulkanmod.vulkan.memory.buffer.index.AutoIndexBuffer;
import net.vulkanmod.vulkan.shader.Pipeline;
import org.joml.Vector3i;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.nio.ByteBuffer;
import java.util.EnumMap;

import static org.lwjgl.vulkan.VK10.VK_INDEX_TYPE_UINT16;
import static org.lwjgl.vulkan.VK10.nvkCmdBindVertexBuffers;
import static org.lwjgl.vulkan.VK10.vkCmdDrawIndexed;
import static org.lwjgl.vulkan.VK10.vkCmdDrawIndexedIndirect;
import static org.lwjgl.vulkan.VK10.vkCmdPushConstants;

public class DrawBuffers {
    public static final int INDEX_SIZE = Short.BYTES;
    public static final int UNDEFINED_FACING_IDX = QuadFacing.UNDEFINED.ordinal();
    public static final float POS_OFFSET = CustomVertexFormat.getPositionOffset();
    private static final TerrainCommands COMMANDS = new TerrainCommands(ChunkAreaManager.AREA_SIZE * QuadFacing.COUNT);
    public static final boolean BANDED_CULLING = Boolean.parseBoolean(System.getProperty("vulkanmod.bandedQuadCulling", "true"));
    public static final boolean MOVING_TERRAIN_CACHE = Boolean.parseBoolean(System.getProperty("vulkanmod.movingTerrainCache", "true"));

    private final Vector3i origin;
    private final int minHeight;
    private final TerrainGeometryEncoding encoding = PipelineManager.terrainEncoding();

    private int pendingTransfers;
    private long geometryVersion;
    private long commandVersion;
    private TerrainSelection.Sides preparedSides;
    private TerrainSelection.Range[] commandRanges;
    private final EnumMap<TerrainRenderType, LayerDrawList> layerLists = new EnumMap<>(TerrainRenderType.class);
    private long boundVertex, boundIndex, boundIndexOffset;
    private int boundIndexType;
    private boolean allocated = false;
    AreaBuffer indexBuffer;
    private AreaBuffer.MappedIndices sideIndices;
    private int sideIndexSize = INDEX_SIZE;
    private boolean boundSides;
    private final EnumMap<TerrainRenderType, AreaBuffer> vertexBuffers = new EnumMap<>(TerrainRenderType.class);

    public DrawBuffers(int index, Vector3i origin, int minHeight) {
        this.origin = origin;
        this.minHeight = minHeight;
    }

    public TerrainGeometryEncoding geometryEncoding() {
        return encoding;
    }

    public void invalidateDraws() {
        geometryVersion++;
        commandVersion++;
    }

    public void upload(RenderSection section, UploadBuffer buffer, TerrainRenderType renderType) {
        try {
            if (!buffer.matches(encoding)) {
                throw new IllegalArgumentException("Incompatible terrain upload for " + renderType);
            }
            recordUpload(section, buffer, renderType);
        } finally {
            buffer.release();
        }
    }

    private void recordUpload(RenderSection section, UploadBuffer buffer, TerrainRenderType renderType) {
        if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
            net.vulkanmod.dev.IceWaterProbe.upload(section, buffer, renderType);
        }
        var vertexBuffers = buffer.getVertexBuffers();

        if (buffer.indexOnly) {
            DrawParameters drawParameters = section.getDrawParameters(renderType, UNDEFINED_FACING_IDX);

            int oldOffset = drawParameters.firstIndex > 0 ? drawParameters.firstIndex : -1;
            AreaBuffer.Segment segment = this.indexBuffer.upload(buffer.getIndexBuffer(), oldOffset, drawParameters);
            int committedFirstIndex = segment.offset / INDEX_SIZE;
            SectionUploadState uploadState = SectionUploadState.capture(section, true);
            UploadManager.INSTANCE.addDrawPublication(() -> {
                if (uploadState.matches(section)) {
                    invalidateDraws();
                    drawParameters.firstIndex = committedFirstIndex;
                }
            });

            return;
        }

        if (!buffer.hasGeometry()) {
            section.resetDrawParameters(renderType);
            return;
        }

        int stride = buffer.vertexSize();
        int totalSize = 0;
        int[] vertexCounts = new int[QuadFacing.COUNT];
        for (int i = 0; i < QuadFacing.COUNT; i++) {
            ByteBuffer vertices = vertexBuffers[i];
            if (vertices == null) continue;
            if (vertices.remaining() % (4 * stride) != 0) {
                throw new IllegalArgumentException("Terrain upload is not quad-aligned");
            }
            vertexCounts[i] = vertices.remaining() / stride;
            totalSize = Math.addExact(totalSize, vertices.remaining());
        }

        AreaBuffer area = getAreaBufferOrAlloc(renderType);
        AreaBuffer.Segment segment = area.allocateSegment(totalSize);
        int startVertex = segment.offset / stride;
        int baseInstance = encodeSectionOffset(section.xOffset(), section.yOffset(), section.zOffset());
        int firstIndex = -1;
        OrderedSideCulling sides;
        boolean compact = renderType == TerrainRenderType.CUTOUT_MIPPED
                && encoding == TerrainGeometryEncoding.COMPACT_SHORT_XYZ;
        try {
            sides = compact && buffer.autoIndices && SharedRenderSettings.backFaceCulling()
                    ? new OrderedSideCulling(buffer.sideClassification(), vertexCounts, startVertex, baseInstance)
                    : null;
            area.uploadSection(segment, vertexBuffers);
            for (int i = 0; i < QuadFacing.COUNT; i++) {
                if (vertexCounts[i] == 0) continue;
                if (i != UNDEFINED_FACING_IDX || buffer.autoIndices) {
                    Renderer.getDrawer().getQuadsIndexBuffer().checkCapacity(vertexCounts[i]);
                }
            }
            if (!buffer.autoIndices) {
                if (this.indexBuffer == null) {
                    this.indexBuffer = new AreaBuffer(AreaBuffer.Usage.INDEX, 60000, INDEX_SIZE);
                }
                DrawParameters draw = section.getDrawParameters(renderType, UNDEFINED_FACING_IDX);
                int oldIndexOffset = draw.firstIndex > 0 ? draw.firstIndex : -1;
                firstIndex = this.indexBuffer.upload(buffer.getIndexBuffer(), oldIndexOffset, draw).offset / INDEX_SIZE;
            }
        } catch (RuntimeException | Error failure) {
            area.freeSegment(startVertex);
            throw failure;
        }

        // Publish the side classification only with the matching vertex allocation.
        int totalVertices = totalSize / stride;
        int committedFirstIndex = firstIndex;
        TerrainBounds bounds = buffer.bounds;
        SectionUploadState uploadState = SectionUploadState.capture(section, false);
        pendingTransfers++;
        UploadManager.INSTANCE.addDrawPublication(() -> {
            pendingTransfers--;
            if (!uploadState.matches(section) || getAreaBuffer(renderType) != area) {
                area.freeSegment(startVertex);
                return;
            }
            invalidateDraws();
            if (compact) {
                // All draws in an area must use the same index binding. Settings changes rebuild the areas.
                if (sides == null) {
                    sideIndexSize = 0;
                } else if (sideIndexSize != 0 && totalVertices > AutoIndexBuffer.U16_MAX_VERTEX_COUNT) {
                    sideIndexSize = Integer.BYTES;
                }
            }
            int vertex = startVertex;
            int previousStart = -1;
            for (int i = 0; i < QuadFacing.COUNT; i++) {
                DrawParameters draw = section.getDrawParameters(renderType, i);
                if (previousStart == -1) previousStart = draw.vertexOffset;
                int count = vertexCounts[i];
                boolean undefined = i == UNDEFINED_FACING_IDX;
                draw.set(count / 4 * 6, undefined ? committedFirstIndex : -1,
                        count == 0 ? -1 : vertex, count == 0 ? 0 : baseInstance);
                if (undefined) {
                    draw.side = sides;
                    draw.bounds = bounds;
                }
                section.setDrawable(renderType, i, count > 0);
                vertex += count;
            }
            area.freeSegment(previousStart);
        });
    }

    /** Filter before any bindings and preserve source order, including reverse translucent draws. */
    public StaticQueue<RenderSection> visibleSections(StaticQueue<RenderSection> source, TerrainRenderType layer, TerrainView view) {
        LayerDrawList list = layerLists.computeIfAbsent(layer, ignored -> new LayerDrawList());
        if (list.viewRevision != view.revision() || list.sourceRevision != source.revision()
                || list.geometry != geometryVersion || list.source != source || list.view != view) {
            list.visible.beginRewrite();
            for (int i = 0; i < source.size(); i++) {
                RenderSection section = source.get(i);
                if (section.drawableFaces(layer) == 0) continue;
                TerrainBounds bounds = section.getDrawParameters(layer, UNDEFINED_FACING_IDX).bounds;
                if (view.visible(bounds, section.xOffset, section.yOffset, section.zOffset)) {
                    list.visible.add(section);
                }
            }
            list.visible.finishRewrite();
            list.view = view;
            list.viewRevision = view.revision();
            list.source = source;
            list.sourceRevision = source.revision();
            list.geometry = geometryVersion;
        }
        return list.visible;
    }

    private static final class LayerDrawList {
        final StaticQueue<RenderSection> visible = new StaticQueue<>(ChunkAreaManager.AREA_SIZE);
        StaticQueue<RenderSection> source;
        TerrainView view;
        long sourceRevision;
        long viewRevision;
        long geometry;
    }

    public boolean usesSideIndices(TerrainRenderType layer, boolean directional) {
        return directional && layer == TerrainRenderType.CUTOUT_MIPPED && sideIndexSize != 0
                && encoding == TerrainGeometryEncoding.COMPACT_SHORT_XYZ;
    }

    /** Finish all allocations before binding. Growth can replace the area's VkBuffer. */
    public void prepareSideDraws(StaticQueue<RenderSection> queue, Vec3 camera) {
        if (preparedSides == null) preparedSides = new TerrainSelection.Sides();
        if (preparedSides.matches(queue, geometryVersion, camera)) {
            PerformanceProbe.count(PerformanceProbe.Count.SIDE_HITS, preparedSides.hits);
            PerformanceProbe.count(PerformanceProbe.Count.SIDE_SKIPPED_INDICES, preparedSides.skippedIndices);
            return;
        }
        int hits = 0;
        long skippedIndices = 0;
        if (sideIndices == null || sideIndices.indexSize() != sideIndexSize) {
            var replacement = new AreaBuffer.MappedIndices(sideIndexSize);
            if (sideIndices != null) sideIndices.freeBuffer();
            sideIndices = replacement;
        }
        for (int index = 0; index < queue.size(); index++) {
            RenderSection section = queue.get(index);
            int drawable = section.drawableFaces(TerrainRenderType.CUTOUT_MIPPED);
            if (drawable == 0) continue;
            OrderedSideCulling sides = section.getDrawParameters(TerrainRenderType.CUTOUT_MIPPED, UNDEFINED_FACING_IDX).side;
            long selection = sideSelection(camera, section, sides, drawable);
            boolean changed = sides.update(sideIndices, selection);
            // A new firstIndex invalidates recorded draws, but leaves mesh bounds and membership intact.
            if (changed) commandVersion++;
            if (PerformanceProbe.ENABLED && PerformanceProbe.DETAIL) {
                int skipped = sides.skippedIndices(selection);
                if (skipped > 0) hits++;
                skippedIndices += skipped;
                if (changed) {
                    PerformanceProbe.count(PerformanceProbe.Count.SIDE_UPDATES);
                    PerformanceProbe.count(PerformanceProbe.Count.SIDE_INDEX_BYTES, (long) sides.draw.indexCount * sideIndexSize);
                }
            }
        }
        preparedSides.capture(queue, geometryVersion, camera);
        preparedSides.hits = hits;
        preparedSides.skippedIndices = skippedIndices;
        PerformanceProbe.count(PerformanceProbe.Count.SIDE_HITS, hits);
        PerformanceProbe.count(PerformanceProbe.Count.SIDE_SKIPPED_INDICES, skippedIndices);
    }

    private long sideSelection(Vec3 camera, RenderSection section, OrderedSideCulling sides, int drawable) {
        int mask = BANDED_CULLING
                ? OrderedSideCulling.bandMask(camera.x, camera.y, camera.z, section.xOffset, section.yOffset, section.zOffset)
                    | OrderedSideCulling.diagonalMask(camera.x, camera.z, section.xOffset, section.zOffset)
                : OrderedSideCulling.mask(camera.x, camera.z, section.xOffset, section.zOffset);
        return sides.selection(getMask(camera, section) & drawable, mask);
    }

    public static DrawParameters sideDraw(RenderSection section) {
        return section.getDrawParameters(TerrainRenderType.CUTOUT_MIPPED, UNDEFINED_FACING_IDX).side.draw;
    }

    private AreaBuffer getAreaBufferOrAlloc(TerrainRenderType renderType) {
        this.allocated = true;

        int initialSize = switch (renderType) {
            case SOLID, CUTOUT -> 100000;
            case CUTOUT_MIPPED -> 250000;
            case TRANSLUCENT, WATER, TRIPWIRE -> 60000;
        };

        return this.vertexBuffers.computeIfAbsent(
                renderType, key -> new AreaBuffer(AreaBuffer.Usage.VERTEX, initialSize, encoding.vertexStride())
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

        int stages = pipeline.getPushConstants().stages();
        PerformanceProbe.count(PerformanceProbe.Count.PUSH_CONSTANTS);
        long commandStart = PerformanceProbe.start(PerformanceProbe.Cpu.COMMAND_PUSH);
        try {
            if (net.vulkanmod.dev.Phase4Commands.ENABLED) {
                net.vulkanmod.dev.Phase4Commands.vkCmdPushConstants(commandBuffer, pipeline.getLayout(), stages, 0, byteBuffer);
            } else {
                vkCmdPushConstants(commandBuffer, pipeline.getLayout(), stages, 0, byteBuffer);
            }
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.COMMAND_PUSH, commandStart);
        }
    }

    public boolean tryReadyIndirect(Vec3 camera, IndirectBuffer buffer, StaticQueue<RenderSection> queue,
                                    TerrainRenderType layer) {
        if (pendingTransfers != 0) {
            PerformanceProbe.count(PerformanceProbe.Count.INDIRECT_BUSY_AREA);
            return false;
        }
        if (!opaqueBindingMatches(layer)) {
            PerformanceProbe.count(PerformanceProbe.Count.INDIRECT_BINDING_CHANGED);
            return false;
        }
        long upperBound = (long) queue.size() * (boundSides ? 1 : QuadFacing.COUNT) * TerrainCommands.STRIDE;
        if (queue.size() > ChunkAreaManager.AREA_SIZE || !buffer.type.mappable()
                || upperBound > buffer.getBufferSize() - buffer.getUsedBytes()) {
            PerformanceProbe.count(PerformanceProbe.Count.INDIRECT_CAPACITY);
            return false;
        }
        buildDrawBatchesIndirect(camera, buffer, queue, layer);
        PerformanceProbe.count(PerformanceProbe.Count.CPU_INDIRECT_AREAS);
        return true;
    }

    public boolean opaqueBindingMatches(TerrainRenderType layer) {
        IndexBuffer index = boundSides ? sideIndices.indices() : Renderer.getDrawer().getQuadsIndexBuffer().getIndexBuffer();
        return boundVertex != 0 && boundVertex == getAreaBuffer(layer).getId()
                && boundIndex != 0 && boundIndex == index.getId()
                && boundIndexOffset == index.getOffset() && boundIndexType == index.indexType.value;
    }

    private TerrainSelection.Range commandRange(TerrainRenderType layer) {
        int layers = TerrainRenderType.VALUES.length;
        int slots = Renderer.getFramesNum();
        if (commandRanges == null || commandRanges.length != slots * layers) {
            commandRanges = new TerrainSelection.Range[slots * layers];
        }
        int index = Renderer.getCurrentFrame() * layers + layer.ordinal();
        if (commandRanges[index] == null) commandRanges[index] = new TerrainSelection.Range();
        return commandRanges[index];
    }

    public void buildDrawBatchesIndirect(Vec3 cameraPos, IndirectBuffer indirectBuffer, StaticQueue<RenderSection> queue, TerrainRenderType terrainRenderType) {
        boolean sorted = terrainRenderType == TerrainRenderType.TRANSLUCENT || terrainRenderType == TerrainRenderType.WATER;
        boolean directional = !sorted && SharedRenderSettings.backFaceCulling();
        int capacity = Renderer.getDrawer().getQuadsIndexBuffer().quadIndexCapacity();
        int maxBytes = queue.size() * (boundSides || !directional ? 1 : QuadFacing.COUNT) * TerrainCommands.STRIDE;
        ByteBuffer mapped = indirectBuffer.mappedStorage(maxBytes);
        TerrainSelection.Range cached = mapped != null && !net.vulkanmod.dev.IceWaterProbe.ACTIVE
                ? commandRange(terrainRenderType) : null;
        if (cached != null && cached.matches(queue, commandVersion, cameraPos)
                && cached.reuse(indirectBuffer, capacity, directional, boundSides)) {
            PerformanceProbe.count(PerformanceProbe.Count.CPU_COMMAND_CACHE_HITS);
            PerformanceProbe.count(PerformanceProbe.Count.CPU_COMMAND_REUSED_BYTES, (long) cached.count * TerrainCommands.STRIDE);
            submitCommands(cameraPos, indirectBuffer, queue, terrainRenderType, sorted, directional,
                    capacity, cached.count, cached.ranges, cached.indices);
            return;
        }
        if (mapped != null) COMMANDS.begin(capacity, mapped, (int) indirectBuffer.getUsedBytes());
        else COMMANDS.begin(capacity);
        int ranges = 0;
        long indices = 0;
        for (int index = 0; index < queue.size(); index++) {
            RenderSection section = queue.get(sorted ? queue.size() - index - 1 : index);
            int remaining = visibleDraws(section, terrainRenderType, cameraPos, directional);
            COMMANDS.beginSection();
            for (int faces = remaining; faces != 0; faces &= faces - 1) {
                int face = Integer.numberOfTrailingZeros(faces);
                DrawParameters draw = selectDraw(section, terrainRenderType, face);
                if (draw.indexCount == 0) continue;
                COMMANDS.append(draw);
                if (PerformanceProbe.ENABLED && PerformanceProbe.DETAIL) {
                    ranges++;
                    indices += draw.indexCount;
                }
                if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                    net.vulkanmod.dev.IceWaterProbe.submission(section, terrainRenderType, COMMANDS.count() - 1,
                            sorted, getMask(cameraPos, section), draw, getAreaBuffer(terrainRenderType),
                            boundSides ? sideIndices : this.indexBuffer,
                            directional ? "indirect_directional" : "indirect_sorted");
                }
            }
        }

        int drawCount = COMMANDS.count();
        if (mapped != null) {
            int bytes = drawCount * TerrainCommands.STRIDE;
            indirectBuffer.appendMapped(bytes);
            PerformanceProbe.count(PerformanceProbe.Count.CPU_COMMAND_MAPPED_BYTES, bytes);
            if (cached != null) {
                cached.capture(queue, commandVersion, cameraPos);
                cached.record(indirectBuffer, capacity, directional, boundSides, drawCount, ranges, indices);
            }
        } else if (drawCount > 0) {
            indirectBuffer.recordCopyCmd(COMMANDS.bytes());
        }
        submitCommands(cameraPos, indirectBuffer, queue, terrainRenderType, sorted, directional,
                capacity, drawCount, ranges, indices);
    }

    private void submitCommands(Vec3 cameraPos, IndirectBuffer indirectBuffer, StaticQueue<RenderSection> queue,
                                TerrainRenderType terrainRenderType, boolean sorted, boolean directional,
                                int capacity, int drawCount, int ranges, long indices) {
        PerformanceProbe.count(PerformanceProbe.Count.CPU_COMMAND_BYTES, (long) drawCount * TerrainCommands.STRIDE);
        PerformanceProbe.count(PerformanceProbe.Count.CPU_VISIBLE_RANGES, ranges);
        PerformanceProbe.count(sorted ? PerformanceProbe.Count.TRANSLUCENT_INDICES : PerformanceProbe.Count.OPAQUE_INDICES, indices);
        // Preserve the baseline's opaque readback workload. Validation runs also
        // check the reverse traversal and explicit firstIndex of sorted layers.
        if (PerformanceProbe.active() && (!sorted || Vulkan.ENABLE_VALIDATION_LAYERS) && indirectBuffer.type.mappable()) {
            verifyCommands(cameraPos, indirectBuffer, queue, terrainRenderType, sorted, directional, drawCount, capacity);
        }
        drawIndirect(indirectBuffer.getId(), indirectBuffer.getOffset(), drawCount, TerrainCommands.STRIDE);
    }

    private void verifyCommands(Vec3 camera, IndirectBuffer buffer, StaticQueue<RenderSection> queue,
                                TerrainRenderType layer, boolean sorted, boolean directional, int count, int capacity) {
        var verifier = new TerrainCommands.Verifier(buffer.getDataPtr() + buffer.getOffset(), count, capacity);
        for (var iter = queue.iterator(sorted); iter.hasNext(); ) {
            RenderSection section = iter.next();
            int remaining = visibleDraws(section, layer, camera, directional);
            if (boundSides && remaining != 0 && Vulkan.ENABLE_VALIDATION_LAYERS) {
                OrderedSideCulling sides = section.getDrawParameters(layer, UNDEFINED_FACING_IDX).side;
                if (!sides.matches(sideIndices, sideSelection(camera, section, sides, section.drawableFaces(layer)))) {
                    PerformanceProbe.count(PerformanceProbe.Count.COMMAND_MISMATCHES);
                    throw new IllegalStateException("Stale side selection in " + layer);
                }
            }
            for (int faces = remaining; faces != 0; faces &= faces - 1) {
                int face = Integer.numberOfTrailingZeros(faces);
                DrawParameters draw = selectDraw(section, layer, face);
                if (draw.indexCount == 0) continue;
                if (!verifier.matches(draw)) {
                    PerformanceProbe.count(PerformanceProbe.Count.COMMAND_MISMATCHES);
                    throw new IllegalStateException("Invalid quad stream in " + layer + " face " + face);
                }
            }
            if (!verifier.atBoundary()) {
                PerformanceProbe.count(PerformanceProbe.Count.COMMAND_MISMATCHES);
                throw new IllegalStateException("Indirect command spans sections in " + layer);
            }
        }
        if (!verifier.complete() || (!sorted && !opaqueBindingMatches(layer))) {
            PerformanceProbe.count(PerformanceProbe.Count.COMMAND_MISMATCHES);
            throw new IllegalStateException("Invalid draw bindings or count in " + layer);
        }
        PerformanceProbe.count(PerformanceProbe.Count.CPU_COMMAND_CHECKS, count);
    }

    public static void drawIndirect(long buffer, long offset, int drawCount, int stride) {
        if (drawCount == 0 || !Renderer.isDrawReady()) return;
        long limit = Integer.toUnsignedLong(DeviceManager.deviceProperties.limits().maxDrawIndirectCount());
        long start = PerformanceProbe.start(PerformanceProbe.Cpu.COMMAND_DRAW);
        try {
            while (drawCount > 0) {
                int count = (int) Math.min(drawCount, limit);
                vkCmdDrawIndexedIndirect(Renderer.getCommandBuffer(), buffer, offset, count, stride);
                PerformanceProbe.count(PerformanceProbe.Count.DRAWS);
                PerformanceProbe.count(PerformanceProbe.Count.INDIRECT_DRAW_CALLS);
                PerformanceProbe.count(PerformanceProbe.Count.INDIRECT_DRAW_ITEMS, count);
                offset += (long) count * stride;
                drawCount -= count;
            }
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.COMMAND_DRAW, start);
        }
    }

    public void buildDrawBatchesDirect(Vec3 cameraPos, StaticQueue<RenderSection> queue, TerrainRenderType terrainRenderType) {
        boolean isTranslucent = terrainRenderType == TerrainRenderType.TRANSLUCENT
                || terrainRenderType == TerrainRenderType.WATER;
        // Keep the directional-bucket visibility mask authoritative; translucent
        // WATER/TRANSLUCENT retains its sorted/undefined path below.
        boolean backFaceCulling = SharedRenderSettings.backFaceCulling() && !isTranslucent;

        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
        int drawCount = 0;

        if (backFaceCulling) {
            for (int index = 0; index < queue.size(); index++) {
                RenderSection section = queue.get(index);
                int remaining = visibleDraws(section, terrainRenderType, cameraPos, true);
                for (int faces = remaining; faces != 0; faces &= faces - 1) {
                    int i = Integer.numberOfTrailingZeros(faces);
                    DrawParameters drawParameters = selectDraw(section, terrainRenderType, i);
                    if (drawParameters.indexCount == 0) continue;

                    if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                        net.vulkanmod.dev.IceWaterProbe.submission(section, terrainRenderType, drawCount,
                                false, getMask(cameraPos, section), drawParameters, this.getAreaBuffer(terrainRenderType),
                                boundSides ? sideIndices : this.indexBuffer, "direct_directional");
                    }

                    PerformanceProbe.count(PerformanceProbe.Count.OPAQUE_INDICES, drawParameters.indexCount);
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
            for (int index = 0; index < queue.size(); index++) {
                RenderSection section = queue.get(isTranslucent ? queue.size() - index - 1 : index);
                if ((section.drawableFaces(terrainRenderType) & (1 << UNDEFINED_FACING_IDX)) == 0) continue;
                DrawParameters drawParameters = section.getDrawParameters(terrainRenderType, UNDEFINED_FACING_IDX);

                if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                    net.vulkanmod.dev.IceWaterProbe.submission(section, terrainRenderType, drawCount,
                            isTranslucent, getMask(cameraPos, section), drawParameters,
                            this.getAreaBuffer(terrainRenderType), this.indexBuffer, "direct_sorted");
                }

                PerformanceProbe.count(isTranslucent ? PerformanceProbe.Count.TRANSLUCENT_INDICES : PerformanceProbe.Count.OPAQUE_INDICES, drawParameters.indexCount);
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

    private int visibleDraws(RenderSection section, TerrainRenderType layer, Vec3 camera, boolean directional) {
        int drawable = section.drawableFaces(layer);
        if (drawable == 0) return 0;
        if (boundSides) return ChunkCullingProtocol.UNDEFINED_BIT;
        return drawable & (directional ? getMask(camera, section) : ChunkCullingProtocol.UNDEFINED_BIT);
    }

    private DrawParameters selectDraw(RenderSection section, TerrainRenderType layer, int face) {
        return boundSides ? sideDraw(section) : section.getDrawParameters(layer, face);
    }

    private int getMask(Vec3 camera, RenderSection section) {
        return ChunkCullingProtocol.visibleFaces(camera.x, camera.y, camera.z,
                section.xOffset, section.yOffset, section.zOffset);
    }

    public void bindBuffers(VkCommandBuffer commandBuffer, Pipeline pipeline, TerrainRenderType terrainRenderType,
                            double camX, double camY, double camZ, boolean useSides) {
        boundSides = useSides;
        if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
            net.vulkanmod.dev.IceWaterProbe.areaOrigin(this, terrainRenderType, camX, camY, camZ);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            AreaBuffer vertexBuffer = getAreaBuffer(terrainRenderType);
            boundVertex = vertexBuffer.getId();
            nvkCmdBindVertexBuffers(commandBuffer, 0, 1, stack.npointer(boundVertex), stack.npointer(0));
            updateChunkAreaOrigin(commandBuffer, pipeline, camX, camY, camZ, stack);
        }

        // Only TRANSLUCENT uploads sorted indices. WATER uses automatic quad indices,
        // even when ice/glass has allocated a sorted buffer in the same chunk area.
        if (terrainRenderType == TerrainRenderType.TRANSLUCENT && this.indexBuffer != null) {
            Renderer.bindIndexBuffer(commandBuffer, this.indexBuffer.getId(), 0, VK_INDEX_TYPE_UINT16);
            if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                net.vulkanmod.dev.IceWaterProbe.binding(this, terrainRenderType, this.indexBuffer.getId(), "sorted");
            }
        } else {
            IndexBuffer indexBuffer = useSides ? sideIndices.indices() : Renderer.getDrawer().getQuadsIndexBuffer().getIndexBuffer();
            boundIndex = indexBuffer.getId();
            boundIndexOffset = indexBuffer.getOffset();
            boundIndexType = indexBuffer.indexType.value;
            Renderer.bindIndexBuffer(commandBuffer, boundIndex, boundIndexOffset, boundIndexType);
            if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
                net.vulkanmod.dev.IceWaterProbe.binding(this, terrainRenderType, boundIndex, useSides ? "side" : "automatic");
            }
        }
    }

    public void releaseBuffers() {
        invalidateDraws();
        preparedSides = null;
        commandRanges = null;
        layerLists.clear();
        if (!this.allocated) {
            return;
        }

        this.vertexBuffers.values().forEach(AreaBuffer::freeBuffer);
        this.vertexBuffers.clear();

        if (this.indexBuffer != null) {
            this.indexBuffer.freeBuffer();
        }
        this.indexBuffer = null;
        if (sideIndices != null) sideIndices.freeBuffer();
        sideIndices = null;
        sideIndexSize = INDEX_SIZE;
        boundSides = false;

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

    public AreaBuffer getSideIndexBuffer() {
        return sideIndices;
    }

    public static class DrawParameters {
        int indexCount = 0;
        int firstIndex = -1;
        int vertexOffset = -1;
        int baseInstance;
        private transient OrderedSideCulling side;
        private TerrainBounds bounds;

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
            bounds = null;
            if (side != null) {
                side.release();
                side = null;
            }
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

            set(0, -1, -1, 0);
        }
    }

    private record SectionUploadState(int x, int y, int z, short inAreaIndex, int chunkAreaIndex,
                                      long buildTicket, long sortTicket, boolean sort) {
        static SectionUploadState capture(RenderSection section, boolean sort) {
            ChunkArea chunkArea = section.getChunkArea();
            return new SectionUploadState(
                    section.xOffset(),
                    section.yOffset(),
                    section.zOffset(),
                    section.inAreaIndex,
                    chunkArea != null ? chunkArea.index : -1, section.buildTicket(), section.sortTicket(), sort
            );
        }

        boolean matches(RenderSection section) {
            ChunkArea chunkArea = section.getChunkArea();
            return section.buildTicket() == buildTicket && (!sort || section.sortTicket() == sortTicket)
                    && section.xOffset() == this.x
                    && section.yOffset() == this.y
                    && section.zOffset() == this.z
                    && section.inAreaIndex == this.inAreaIndex
                    && chunkArea != null
                    && chunkArea.index == this.chunkAreaIndex;
        }
    }
}
