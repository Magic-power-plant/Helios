package net.vulkanmod.vulkan;

import net.minecraft.world.phys.Vec3;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.dev.VulkanValidationProbe;
import net.vulkanmod.render.chunk.buffer.DrawBuffers;
import net.vulkanmod.render.chunk.cull.ChunkCuller;
import net.vulkanmod.render.chunk.graph.SectionGraph;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.shader.ComputePipeline;
import net.vulkanmod.vulkan.shader.Pipeline;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkBufferMemoryBarrier;
import org.lwjgl.vulkan.VkCommandBuffer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static net.vulkanmod.render.chunk.cull.ChunkCullingProtocol.*;
import static org.lwjgl.vulkan.VK10.*;

/** One dispatch per opaque layer. Compute and indirect draw share the graphics queue. */
public final class VulkanChunkCuller extends ChunkCuller {
    private final Frame[][] frames = new Frame[Renderer.getFramesNum()][TerrainRenderType.VALUES.length];
    private ComputePipeline pipeline;

    @Override
    protected Batch dispatch(SectionGraph graph, Vec3 camera, TerrainRenderType layer, boolean directional) {
        if (!Vulkan.SYNC_VALIDATION || VulkanValidationProbe.hasErrors()) {
            throw new IllegalStateException("Clean Vulkan synchronization validation required");
        }
        var limits = DeviceManager.deviceProperties.limits();
        if (!DeviceManager.graphicsComputeEnabled() || !DeviceManager.device.isDrawIndirectSupported()
                || limits.maxDrawIndirectCount() == 0 || Integer.toUnsignedLong(limits.maxComputeWorkGroupSize(0)) < GROUP_SIZE
                || Integer.toUnsignedLong(limits.maxComputeWorkGroupInvocations()) < GROUP_SIZE) {
            throw new IllegalStateException("Missing graphics-queue compute or indexed multi-draw support");
        }
        // Several drivers advertise UINT32_MAX for both storage descriptor limits.
        if (Integer.toUnsignedLong(limits.maxPerStageDescriptorStorageBuffers()) < 2
                || Integer.toUnsignedLong(limits.maxDescriptorSetStorageBuffers()) < 2
                || MemoryTypes.HOST_MEM == null || !MemoryTypes.HOST_MEM.mappable()) {
            throw new IllegalStateException("Two host-visible storage buffers required");
        }
        int count = graph.candidateCount() + 1;
        long range = Math.min(Integer.MAX_VALUE, Integer.toUnsignedLong(limits.maxStorageBufferRange()));
        if (HEADER_BYTES + (long) count * SECTION_BYTES > range || (long) count * FACE_COUNT * COMMAND_BYTES > range
                || (count + GROUP_SIZE - 1) / GROUP_SIZE > Integer.toUnsignedLong(limits.maxComputeWorkGroupCount(0))) {
            return null;
        }
        int slot = Renderer.getCurrentFrame();
        Frame[] layers = frames[slot];
        Frame frame = layers[layer.ordinal()];
        if (frame == null) {
            frame = new Frame();
            layers[layer.ordinal()] = frame;
        }
        // A second view of this layer before the slot fence must not overwrite recorded data.
        if (frame.pending) return null;
        frame.reserve(count, graph.getChunkAreaQueue().size());
        long packStart = PerformanceProbe.start(PerformanceProbe.Cpu.CULL_PACK);
        try {
            frame.pack(graph, camera, layer, directional);
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.CULL_PACK, packStart);
        }
        if (frame.commands == 0) return null;
        if (pipeline == null) pipeline = createPipeline(frame);
        pipeline.getStorageBuffers().get(0).setBuffer(frame.input, 0, HEADER_BYTES + (long) frame.sections * SECTION_BYTES);
        pipeline.getStorageBuffers().get(1).setBuffer(frame.output, 0, (long) frame.commands * COMMAND_BYTES);
        long recordStart = PerformanceProbe.start(PerformanceProbe.Cpu.CULL_RECORD);
        try {
            if (!Renderer.getInstance().tryRecordTransfer(frame::record)) return null;
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.CULL_RECORD, recordStart);
        }
        frame.pending = true;
        if (VulkanValidationProbe.hasErrors()) throw new IllegalStateException("Compute recording failed validation");
        return frame.verified ? frame : null;
    }

    private static ComputePipeline createPipeline(Frame frame) {
        String path = "/assets/vulkanmod/shaders/basic/chunk_cull.csh";
        try (var stream = VulkanChunkCuller.class.getResourceAsStream(path)) {
            if (stream == null) throw new IllegalStateException("Missing " + path);
            var builder = new Pipeline.Builder(null, "chunk_cull");
            builder.setUniforms(List.of(), List.of());
            builder.addStorageBuffer(0, VK_SHADER_STAGE_COMPUTE_BIT, frame.input);
            builder.addStorageBuffer(1, VK_SHADER_STAGE_COMPUTE_BIT, frame.output);
            builder.compileComputeShader("chunk_cull", new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            return builder.createComputePipeline();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @Override
    protected void verifyCompleted(int slot) {
        for (Frame frame : frames[slot]) {
            if (frame != null && frame.pending) {
                if (VulkanValidationProbe.hasErrors()) throw new IllegalStateException("Validation error during submission");
                frame.verify();
                frame.pending = false;
            }
        }
    }

    @Override
    public void close() {
        // Shutdown and frame-count changes both wait for device idle.
        for (int slot = 0; slot < frames.length; slot++) retire(slot);
        super.close();
    }

    @Override
    protected void release() {
        if (pipeline != null) pipeline.cleanUp();
        for (Frame[] layers : frames) {
            for (Frame frame : layers) {
                if (frame != null) frame.free();
            }
        }
    }

    private final class Frame implements Batch {
        private Buffer input, output;
        private ByteBuffer data, results;
        private int[] starts = new int[0], counts = new int[0];
        private boolean[] cpuVisible;
        private int sections, commands;
        private boolean pending, verified;
        private Vec3 camera;

        void reserve(int count, int areaCapacity) {
            if (starts.length < areaCapacity) {
                starts = new int[areaCapacity];
                counts = new int[areaCapacity];
            }
            if (data != null && data.capacity() >= HEADER_BYTES + count * SECTION_BYTES) return;
            free();
            int capacity = Math.max(64, Integer.highestOneBit(count - 1) * 2);
            cpuVisible = new boolean[capacity];
            input = new Buffer(VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, MemoryTypes.HOST_MEM);
            output = new Buffer(VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT, MemoryTypes.HOST_MEM);
            input.createBuffer(HEADER_BYTES + (long) capacity * SECTION_BYTES);
            output.createBuffer((long) capacity * FACE_COUNT * COMMAND_BYTES);
            data = MemoryUtil.memByteBuffer(input.getDataPtr(), Math.toIntExact(input.getBufferSize()));
            results = MemoryUtil.memByteBuffer(output.getDataPtr(), Math.toIntExact(output.getBufferSize()));
        }

        void pack(SectionGraph graph, Vec3 camera, TerrainRenderType layer, boolean directional) {
            this.camera = camera;
            sections = commands = 0;
            var frustum = graph.cullingFrustum();
            for (var areas = graph.getChunkAreaQueue().iterator(); areas.hasNext(); ) {
                var area = areas.next();
                starts[area.index] = commands;
                counts[area.index] = 0;
                var buffers = area.getDrawBuffers();
                if (buffers.getAreaBuffer(layer) == null) continue;
                boolean merged = buffers.usesSideIndices(layer, directional);
                if (merged) buffers.prepareSideDraws(area.cullingCandidates(), camera);
                for (var iterator = area.cullingCandidates().iterator(); iterator.hasNext(); ) {
                    var section = iterator.next();
                    int mask = section.drawableFaces(layer);
                    if (!directional) mask &= UNDEFINED_BIT;
                    if (merged && mask != 0) {
                        // The merged stream already includes the facing test. GPU frustum rejection still applies.
                        mask = DrawBuffers.sideDraw(section).getIndexCount() == 0 ? 0 : UNDEFINED_BIT;
                    }
                    if (mask == 0) continue;
                    cpuVisible[sections] = section.getLastFrame2() == graph.getLastFrame();
                    int base = frustum.writeSection(data, sections++, section.xOffset, section.yOffset, section.zOffset, mask, commands);
                    for (int faces = mask; faces != 0; faces &= faces - 1) {
                        int face = Integer.numberOfTrailingZeros(faces);
                        var draw = merged ? DrawBuffers.sideDraw(section) : section.getDrawParameters(layer, face);
                        writeFace(data, base, face, draw.getIndexCount(), draw.getFirstIndex(), draw.getVertexOffset(), draw.getBaseInstance());
                        commands++;
                    }
                }
                counts[area.index] = commands - starts[area.index];
            }
            // The first dispatch for each slot also checks an off-screen undefined face. It is
            // outside every area's command range and is never submitted for drawing.
            if (commands != 0 && !verified) {
                cpuVisible[sections] = false;
                frustum.writeOutsideProbe(data, sections++, commands++);
            }
            frustum.writeHeader(data, camera.x, camera.y, camera.z, sections);
        }

        void record(VkCommandBuffer commandBuffer) {
            int query = PerformanceProbe.gpuStart("chunk_culling");
            try (MemoryStack stack = MemoryStack.stackPush()) {
                pipeline.dispatch(commandBuffer, Renderer.getCurrentFrame(), (sections + GROUP_SIZE - 1) / GROUP_SIZE, 1, 1);
                VkBufferMemoryBarrier.Buffer barrier = VkBufferMemoryBarrier.calloc(1, stack);
                barrier.sType$Default().srcAccessMask(VK_ACCESS_SHADER_WRITE_BIT)
                        .dstAccessMask(VK_ACCESS_INDIRECT_COMMAND_READ_BIT | VK_ACCESS_HOST_READ_BIT)
                        .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                        .buffer(output.getId()).offset(0).size((long) commands * COMMAND_BYTES);
                vkCmdPipelineBarrier(commandBuffer, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                        VK_PIPELINE_STAGE_DRAW_INDIRECT_BIT | VK_PIPELINE_STAGE_HOST_BIT, 0, null, barrier, null);
                PerformanceProbe.count(PerformanceProbe.Count.BARRIERS);
                PerformanceProbe.count(PerformanceProbe.Count.CULL_DISPATCHES);
                PerformanceProbe.count(PerformanceProbe.Count.GPU_COMMAND_BYTES, (long) commands * COMMAND_BYTES);
                PerformanceProbe.count(PerformanceProbe.Count.CULL_SECTIONS, sections);
                PerformanceProbe.count(PerformanceProbe.Count.CULL_UPLOAD_BYTES, HEADER_BYTES + (long) sections * SECTION_BYTES);
            } finally {
                PerformanceProbe.gpuStop(query);
            }
        }

        void verify() {
            // CPU membership lives only in the slot's host-side audit data. The shader receives
            // coarse candidates, planes and geometry, never the CPU visibility result.
            int command = 0, drawnSections = 0, drawnCommands = 0;
            for (int section = 0; section < sections; section++) {
                int base = HEADER_BYTES + section * SECTION_BYTES;
                int mask = data.getInt(base + 12);
                int visible = mask & visibleFaces(camera.x, camera.y, camera.z,
                        data.getInt(base), data.getInt(base + 4), data.getInt(base + 8));
                if (!cpuVisible[section]) visible = 0;
                if (visible != 0) drawnSections++;
                drawnCommands += Integer.bitCount(visible);
                for (int faces = mask; faces != 0; faces &= faces - 1) {
                    int face = Integer.numberOfTrailingZeros(faces);
                    if (!matches(data, base + FACE_OFFSET + face * 16, results, command, (visible & (1 << face)) != 0)) {
                        PerformanceProbe.count(PerformanceProbe.Count.COMMAND_MISMATCHES);
                        throw new IllegalStateException("CPU/GPU mismatch at section " + section + ", face " + face + ", command " + command);
                    }
                    command++;
                }
            }
            verified(sections, commands, drawnSections, drawnCommands);
            verified |= drawnCommands > 0;
        }

        @Override
        public void draw(int areaIndex) {
            DrawBuffers.drawIndirect(output.getId(), (long) starts[areaIndex] * COMMAND_BYTES, counts[areaIndex], COMMAND_BYTES);
        }

        void free() {
            if (input != null && input.getId() != 0) input.scheduleFree();
            if (output != null && output.getId() != 0) output.scheduleFree();
            input = output = null;
            data = results = null;
        }
    }
}
