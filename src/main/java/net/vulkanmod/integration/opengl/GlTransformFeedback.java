package net.vulkanmod.integration.opengl;

import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.integration.opengl.shader.GlShaderProgramStore;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.lwjgl.vulkan.EXTTransformFeedback.*;
import static org.lwjgl.vulkan.VK10.*;

/** Each Vulkan capture is pass-local. The GL cursor spans draws, submissions and target switches. */
public final class GlTransformFeedback {
    private static GlTransformFeedback current;
    static boolean discard;
    private final GlShaderProgramStore.Executable executable;
    private final int mode;
    private final int[] strides;
    private final VkGlBuffer.UniformBindingInfo[] outputs;
    private long verticesWritten;

    private GlTransformFeedback(GlShaderProgramStore.Executable executable, int mode) {
        this.executable = executable;
        this.mode = mode;
        var fields = executable.feedback();
        strides = new int[fields.get(fields.size() - 1).buffer() + 1];
        outputs = new VkGlBuffer.UniformBindingInfo[strides.length];
        for (var field : fields) strides[field.buffer()] += field.bytes();
        for (int i = 0; i < outputs.length; i++) outputs[i] = VkGlBuffer.feedbackInfo(i);
    }

    static boolean active() { return current != null; }

    private static void error(int code) {
        VRenderSystem.getCompatState().errors().record(code);
    }

    public static void begin(int mode) {
        if (mode != 0 && mode != 1 && mode != 4) { error(0x500); return; }
        var executable = GlProgramRuntime.store().currentExecutable();
        if (active() || !DeviceManager.transformFeedbackEnabled || executable == null || executable.feedback().isEmpty()) {
            error(0x502);
            return;
        }
        var capture = new GlTransformFeedback(executable, mode);
        if (!capture.writable()) { error(0x502); return; }
        current = capture;
        VkGlBuffer.setFeedbackActive(true);
    }

    private boolean writable() {
        for (int i = 0; i < outputs.length; i++)
            if (!VkGlBuffer.feedbackWritable(i, outputs[i])) return false;
        return true;
    }

    public static void end() {
        if (!active()) { error(0x502); return; }
        current = null;
        VkGlBuffer.setFeedbackActive(false);
    }

    static void reset() {
        if (active()) end();
        discard = false;
    }

    static void draw(GlShaderProgramStore.Executable executable, GlVertexDraw.Packet packet, Runnable draw) {
        if (!active()) { draw.run(); return; }
        int count = packet.indices == null ? packet.vertexCount : packet.indexCount;
        int width = switch (packet.topology) {
            case VK_PRIMITIVE_TOPOLOGY_POINT_LIST -> 1;
            case VK_PRIMITIVE_TOPOLOGY_LINE_LIST, VK_PRIMITIVE_TOPOLOGY_LINE_STRIP -> 2;
            default -> 3;
        };
        if (current.executable != executable || !current.writable()
                || current.mode != (width == 1 ? 0 : width == 2 ? 1 : 4)) {
            error(0x502);
            return;
        }
        int primitives = switch (packet.topology) {
            case VK_PRIMITIVE_TOPOLOGY_LINE_STRIP, VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP,
                    VK_PRIMITIVE_TOPOLOGY_TRIANGLE_FAN -> Math.max(0, count - width + 1);
            default -> count / width;
        };
        current.record((long) primitives * packet.instanceCount, width, draw);
    }

    private void record(long primitives, int width, Runnable draw) {
        for (int i = 0; i < strides.length; i++) {
            long remaining = outputs[i].size() / strides[i] - verticesWritten;
            primitives = Math.min(primitives, remaining / width);
        }
        if (primitives <= 0) { draw.run(); return; }
        long vertices = primitives * width;
        Buffer[] staging = new Buffer[strides.length];
        long[] handles = new long[strides.length], sizes = new long[strides.length];
        try {
            for (int i = 0; i < staging.length; i++) {
                sizes[i] = vertices * strides[i];
                staging[i] = new Buffer(VK_BUFFER_USAGE_TRANSFORM_FEEDBACK_BUFFER_BIT_EXT, MemoryTypes.HOST_MEM);
                staging[i].createBuffer(sizes[i]);
                handles[i] = staging[i].getId();
            }
            var command = Renderer.getCommandBuffer();
            vkCmdBindTransformFeedbackBuffersEXT(command, 0, handles, new long[handles.length], sizes);
            vkCmdBeginTransformFeedbackEXT(command, 0, (long[]) null, null);
            try { draw.run(); }
            finally { vkCmdEndTransformFeedbackEXT(command, 0, (long[]) null, null); }
            // The authoritative GL buffers are CPU stores, also consumed by VAO packing and mapped reads.
            GlFrameSync.finish();
            for (int i = 0; i < staging.length; i++) {
                long offset = outputs[i].offset() + verticesWritten * strides[i];
                long source = staging[i].getDataPtr();
                // Undo GlPrimitiveRestart's last-to-first rotation before exposing the GL stream.
                if (width > 1 && VRenderSystem.getCompatState().provokingVertex() == 0x8E4E) {
                    int stride = strides[i];
                    try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                        long first = stack.nmalloc(stride);
                        for (long p = source; p < source + sizes[i]; p += (long) stride * width) {
                            MemoryUtil.memCopy(p, first, stride);
                            for (int j = 1; j < width; j++)
                                MemoryUtil.memCopy(p + (long) stride * j, p + (long) stride * (j - 1), stride);
                            MemoryUtil.memCopy(first, p + (long) stride * (width - 1), stride);
                        }
                    }
                }
                VkGlBuffer.publishFeedback(i, offset, source, sizes[i]);
            }
            verticesWritten += vertices;
            GlQueryObjects.captured(primitives);
        } finally {
            for (Buffer buffer : staging) if (buffer != null && buffer.getId() != 0) buffer.scheduleFree();
        }
    }

    public static void varyings(int program, CharSequence[] names, int mode) {
        if (names == null || Arrays.asList(names).contains(null)) { error(0x501); return; }
        try {
            GlProgramRuntime.store().feedbackVaryings(program, Arrays.stream(names).map(Object::toString).toList(), mode);
        } catch (GlShaderProgramStore.ApiException failure) { error(failure.errorCode()); }
    }

    public static void varyings(int program, PointerBuffer names, int mode) {
        if (names == null) { error(0x501); return; }
        varyings(program, names.remaining(), names.address(), mode);
    }

    public static void varyings(int program, int count, long names, int mode) {
        if (count < 0 || count > 65536 || count != 0 && names == 0) { error(0x501); return; }
        String[] copy = new String[count];
        for (int i = 0; i < count; i++) {
            long pointer = MemoryUtil.memGetAddress(names + (long) i * org.lwjgl.system.Pointer.POINTER_SIZE);
            if (pointer == 0) { error(0x501); return; }
            copy[i] = MemoryUtil.memUTF8(pointer);
        }
        varyings(program, copy, mode);
    }

    public static String get(int program, int index, int capacity, IntBuffer length, IntBuffer size, IntBuffer type, ByteBuffer name) {
        if (capacity < 0 || size == null || type == null || !size.hasRemaining() || !type.hasRemaining()
                || length != null && !length.hasRemaining()) { error(0x501); return ""; }
        try {
            var field = GlProgramRuntime.store().feedbackOutput(program, index);
            byte[] bytes = field.name().getBytes(StandardCharsets.UTF_8);
            int n = Math.min(bytes.length, Math.max(0, capacity - 1));
            if (name != null && capacity > 0) name.duplicate().put(bytes, 0, n).put((byte) 0);
            if (length != null) length.put(length.position(), n);
            size.put(size.position(), field.size());
            type.put(type.position(), field.type());
            return new String(bytes, 0, n, StandardCharsets.UTF_8);
        } catch (GlShaderProgramStore.ApiException failure) { error(failure.errorCode()); return ""; }
    }

    public static void get(int program, int index, int capacity, long length, long size, long type, long name) {
        if (capacity < 0 || name == 0 && capacity != 0) { error(0x501); return; }
        get(program, index, capacity, MemoryUtil.memIntBufferSafe(length, 1), MemoryUtil.memIntBufferSafe(size, 1),
                MemoryUtil.memIntBufferSafe(type, 1), MemoryUtil.memByteBufferSafe(name, capacity));
    }
}
