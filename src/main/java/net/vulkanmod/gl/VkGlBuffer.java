package net.vulkanmod.gl;

import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;
import net.vulkanmod.integration.opengl.GlCompatErrors;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.ShortBuffer;
import java.nio.DoubleBuffer;

/** Render-thread-owned CPU buffer stores. No supported operation writes these buffers on the GPU. */
public class VkGlBuffer {
    private static int ID_COUNTER = 1;
    private static final Int2ReferenceOpenHashMap<VkGlBuffer> map = new Int2ReferenceOpenHashMap<>();
    private static VkGlBuffer arrayBufferBound, pixelPackBufferBound,
            pixelUnpackBufferBound, uniformBufferBound, copyReadBufferBound, copyWriteBufferBound, textureBufferBound, feedbackBound;
    private static final int FEEDBACK = 0x8C8E;
    private static final UniformBinding[] feedbackBindings = new UniformBinding[4];
    /** GL_TEXTURE_BUFFER: a buffer binding point only; buffer textures name their store via TexBuffer. */
    private static final int TEXTURE_BUFFER = 0x8C2A;
    private record UniformBinding(VkGlBuffer buffer, long offset, long size, boolean wholeStore) { }
    private static final UniformBinding[] uniformBindings = new UniformBinding[GlBufferLimits.UNIFORM_BUFFER_BINDINGS];

    final int id;
    // Kept package-visible for the existing texture pack/unpack paths.
    ByteBuffer data;
    private boolean mapped, deleted, created;
    private int usage = GL32.GL_STATIC_DRAW;
    private int access = GL32.GL_READ_WRITE, accessFlags;
    private long mapOffset, mapLength;
    // Never expose the authoritative store to a client mapping: explicit flush must not
    // accidentally publish writes to unflushed regions (including writes after a flush).
    private ByteBuffer mapping;
    private static final int MAP_BITS = GL32.GL_MAP_READ_BIT | GL32.GL_MAP_WRITE_BIT
            | GL32.GL_MAP_INVALIDATE_RANGE_BIT | GL32.GL_MAP_INVALIDATE_BUFFER_BIT
            | GL32.GL_MAP_FLUSH_EXPLICIT_BIT | GL32.GL_MAP_UNSYNCHRONIZED_BIT;
    private int vertexReferences;
    /** Bumped by every path that can write the store (conservatively also by shared views), never by vertexView. */
    private long contentGeneration;
    private static long contentGenerations;

    public VkGlBuffer(int id) { this.id = id; }

    public static int glGenBuffers() {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (ID_COUNTER <= 0) { error(GL32.GL_OUT_OF_MEMORY); return 0; }
        int id = ID_COUNTER++;
        map.put(id, new VkGlBuffer(id));
        return id;
    }

    /** DSA creation establishes an object immediately without changing context bindings. */
    public static int glCreateBuffers() {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        int id = glGenBuffers();
        if (id != 0) map.get(id).created = true;
        return id;
    }

    public static void glGenBuffers(IntBuffer out) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (out == null || out.isReadOnly()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = out.position(); i < out.limit(); i++) out.put(i, glGenBuffers());
    }
    public static void glGenBuffers(int[] out) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (out == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = 0; i < out.length; i++) out[i] = glGenBuffers();
    }
    public static void glGenBuffers(int count, long out) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (count < 0 || !validPointer(out, count)) { if (count < 0) error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = 0; i < count; i++) MemoryUtil.memPutInt(out + 4L * i, glGenBuffers());
    }
    public static void glDeleteBuffers(int[] names) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (names == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int name : names) glDeleteBuffers(name);
    }
    public static void glDeleteBuffers(int count, long names) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (count < 0 || !validPointer(names, count)) { if (count < 0) error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = 0; i < count; i++) glDeleteBuffers(MemoryUtil.memGetInt(names + 4L * i));
    }

    public static void glBindBuffer(int target, int buffer) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (!validTarget(target)) return;
        VkGlBuffer object = namedBuffer(buffer);
        if (buffer != 0 && object == null) return;
        bind(target, object);
    }

    private static VkGlBuffer namedBuffer(int id) {
        VkGlBuffer buffer = map.get(id);
        // Core-profile object names must have been generated first. Java negative ints are GLuint bit patterns.
        if (id != 0 && buffer == null) error(GlCompatErrors.GL_INVALID_OPERATION);
        return buffer;
    }

    private static void bind(int target, VkGlBuffer buffer) {
        int id = buffer == null ? 0 : buffer.id;
        if (buffer != null) buffer.created = true;
        switch (target) {
            case GL32.GL_ARRAY_BUFFER -> { arrayBufferBound = buffer; VRenderSystem.getCompatState().bindArrayBuffer(id); }
            case GL32.GL_ELEMENT_ARRAY_BUFFER -> VkGlVertexArray.bindElement(buffer);
            case GL32.GL_PIXEL_PACK_BUFFER -> pixelPackBufferBound = buffer;
            case GL32.GL_PIXEL_UNPACK_BUFFER -> pixelUnpackBufferBound = buffer;
            case GL32.GL_UNIFORM_BUFFER -> uniformBufferBound = buffer;
            case GL32.GL_COPY_READ_BUFFER -> copyReadBufferBound = buffer;
            case GL32.GL_COPY_WRITE_BUFFER -> copyWriteBufferBound = buffer;
            case TEXTURE_BUFFER -> textureBufferBound = buffer;
            case FEEDBACK -> feedbackBound = buffer;
        }
    }

    public static void glBindBufferBase(int target, int index, int buffer) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (!validIndexedTarget(target, index)) return;
        VkGlBuffer object = namedBuffer(buffer);
        if (buffer != 0 && object == null) return;
        bindings(target)[index] = object == null ? null : new UniformBinding(object, 0, 0, true);
        bind(target, object);
    }

    public static void glBindBufferRange(int target, int index, int buffer, long offset, long size) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (!validIndexedTarget(target, index)) return;
        VkGlBuffer object = namedBuffer(buffer);
        if (buffer != 0 && object == null) return;
        // GL ignores offset/size when unbinding name zero.
        if (object != null && (offset < 0 || size <= 0
                || (target == FEEDBACK ? (offset | size) % 4 != 0 : offset % GlBufferLimits.UNIFORM_BUFFER_OFFSET_ALIGNMENT != 0)
                || !within(offset, size, object.size()))) {
            error(GlCompatErrors.GL_INVALID_VALUE); return;
        }
        bindings(target)[index] = object == null ? null : new UniformBinding(object, offset, size, false);
        bind(target, object);
    }

    private static UniformBinding[] bindings(int target) {
        return target == FEEDBACK ? feedbackBindings : uniformBindings;
    }

    private static boolean feedbackActive;
    public static void setFeedbackActive(boolean active) { feedbackActive = active; }
    public static boolean feedbackActive() { return feedbackActive; }
    public static int getFeedbackBinding() { return feedbackBound == null ? 0 : feedbackBound.id; }
    public static UniformBindingInfo feedbackInfo(int index) {
        if (index < 0 || index >= feedbackBindings.length) { error(GlCompatErrors.GL_INVALID_VALUE); return null; }
        var binding = feedbackBindings[index];
        if (binding == null) return new UniformBindingInfo(0, 0, 0);
        return new UniformBindingInfo(binding.buffer.id, binding.offset,
                binding.wholeStore ? binding.buffer.size() : binding.size);
    }

    public static boolean feedbackWritable(int index, UniformBindingInfo expected) {
        var binding = feedbackBindings[index];
        return binding != null && !binding.buffer.mapped && expected.equals(feedbackInfo(index))
                && expected.size > 0 && within(expected.offset, expected.size, binding.buffer.size());
    }

    public static void publishFeedback(int index, long offset, long source, long bytes) {
        VkGlBuffer buffer = feedbackBindings[index].buffer;
        MemoryUtil.memCopy(source, MemoryUtil.memAddress(buffer.data) + offset, bytes);
        buffer.written();
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
    }

    private static boolean validIndexedTarget(int target, int index) {
        if (target == FEEDBACK && feedbackActive) { error(GlCompatErrors.GL_INVALID_OPERATION); return false; }
        if (target != FEEDBACK && target != GL32.GL_UNIFORM_BUFFER) { error(GlCompatErrors.GL_INVALID_ENUM); return false; }
        if (index < 0 || index >= bindings(target).length) { error(GlCompatErrors.GL_INVALID_VALUE); return false; }
        return true;
    }

    public static int getPixelPackBufferBinding() { return pixelPackBufferBound == null ? 0 : pixelPackBufferBound.id; }
    public static int getPixelUnpackBufferBinding() { return pixelUnpackBufferBound == null ? 0 : pixelUnpackBufferBound.id; }
    public static int getUniformBufferBinding() { return uniformBufferBound == null ? 0 : uniformBufferBound.id; }
    /** Actual indexed store capacity shared by binding, query, draw validation and upload paths. */
    public static int getUniformBufferBindingCount() { return uniformBindings.length; }
    public static int getCopyReadBufferBinding() { return copyReadBufferBound == null ? 0 : copyReadBufferBound.id; }
    public static int getCopyWriteBufferBinding() { return copyWriteBufferBound == null ? 0 : copyWriteBufferBound.id; }
    public static int getTextureBufferBinding() { return textureBufferBound == null ? 0 : textureBufferBound.id; }
    public static boolean glIsBuffer(int id) {
        VkGlBuffer buffer = map.get(id);
        return buffer != null && buffer.created;
    }

    public record UniformBindingInfo(int buffer, long offset, long size) { }
    public static UniformBindingInfo getUniformBindingInfo(int index) {
        if (index < 0 || index >= uniformBindings.length) { error(GlCompatErrors.GL_INVALID_VALUE); return null; }
        UniformBinding binding = uniformBindings[index];
        if (binding == null) return new UniformBindingInfo(0, 0L, 0L);
        return new UniformBindingInfo(binding.buffer.id, binding.wholeStore ? 0L : binding.offset,
                binding.wholeStore ? binding.buffer.size() : binding.size);
    }

    /** Validates the current indexed binding; never captures a store/address across draws. */
    public static boolean validateUniformBinding(int binding, int requiredSize) {
        if (binding < 0 || binding >= uniformBindings.length || requiredSize <= 0
                || requiredSize > GlBufferLimits.MAX_UNIFORM_BLOCK_SIZE) {
            error(GlCompatErrors.GL_INVALID_VALUE); return false;
        }
        UniformBinding bound = uniformBindings[binding];
        if (bound == null || bound.buffer.mapped) { error(GlCompatErrors.GL_INVALID_OPERATION); return false; }
        long available = bound.wholeStore ? bound.buffer.size() : bound.size;
        if (available < requiredSize || !within(bound.offset, available, bound.buffer.size())) {
            error(GlCompatErrors.GL_INVALID_OPERATION); return false;
        }
        return true;
    }

    /** Copies exactly the block's proven size from the binding at this instant. */
    public static boolean copyUniformBinding(int binding, int requiredSize, long destination) {
        if (!validateUniformBinding(binding, requiredSize)) return false;
        if (destination == 0) { error(GlCompatErrors.GL_INVALID_VALUE); return false; }
        UniformBinding bound = uniformBindings[binding];
        MemoryUtil.memCopy(bound.buffer.address() + bound.offset, destination, requiredSize);
        return true;
    }

    public static void glBufferData(int target, ByteBuffer source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = dataTarget(target, source.remaining(), usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.remaining());
        if (replacement == null) return;
        replacement.put(source.duplicate()).clear();
        buffer.replace(replacement, usage);
    }

    public static void glBufferData(int target, long size, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged(); glBufferData(target, size, 0, usage); }

    public static void glBufferData(int target, long size, long source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        VkGlBuffer buffer = dataTarget(target, size, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate((int) size);
        if (replacement == null) return;
        if (size != 0 && source != 0) MemoryUtil.memCopy(source, MemoryUtil.memAddress(replacement), size);
        buffer.replace(replacement, usage);
    }

    public static void glBufferData(int target, float[] source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = dataTarget(target, (long) source.length * Float.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.length * Float.BYTES);
        if (replacement == null) return;
        replacement.asFloatBuffer().put(source);
        buffer.replace(replacement, usage);
    }

    public static void glBufferData(int target, int[] source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = dataTarget(target, (long) source.length * Integer.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.length * Integer.BYTES);
        if (replacement == null) return;
        replacement.asIntBuffer().put(source);
        buffer.replace(replacement, usage);
    }

    // LWJGL typed direct buffers are void* byte transfers; order must never
    // reinterpret their memory. Heap typed views are supported as an extension
    // using their own order(), with raw floating bits rather than arithmetic.
    public static void glBufferData(int target, short[] source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = dataTarget(target, (long) source.length * Short.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.length * Short.BYTES);
        if (replacement == null) return;
        replacement.asShortBuffer().put(source);
        buffer.replace(replacement, usage);
    }
    public static void glBufferSubData(int target, long offset, short[] source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.length * Short.BYTES);
        if (buffer != null) buffer.view(offset).asShortBuffer().put(source);
    }
    public static void glGetBufferSubData(int target, long offset, short[] destination) {
        if (destination == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.length * Short.BYTES);
        if (buffer != null) buffer.view(offset).asShortBuffer().get(destination);
    }
    public static void glGetBufferSubData(int target, long offset, ShortBuffer destination) {
        if (destination == null || destination.isReadOnly()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (destination.isDirect()) {
            glGetBufferSubData(target, offset, (long) destination.remaining() * Short.BYTES, MemoryUtil.memAddress(destination));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.remaining() * Short.BYTES);
        if (buffer != null && destination.hasRemaining()) {
            ShortBuffer source = buffer.view(offset).order(destination.order()).asShortBuffer(); source.limit(destination.remaining());
            destination.duplicate().put(source);
        }
    }
    public static void glBufferData(int target, double[] source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = dataTarget(target, (long) source.length * Double.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.length * Double.BYTES);
        if (replacement == null) return;
        replacement.asDoubleBuffer().put(source);
        buffer.replace(replacement, usage);
    }
    public static void glBufferSubData(int target, long offset, double[] source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.length * Double.BYTES);
        if (buffer != null) buffer.view(offset).asDoubleBuffer().put(source);
    }
    public static void glGetBufferSubData(int target, long offset, double[] destination) {
        if (destination == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.length * Double.BYTES);
        if (buffer != null) buffer.view(offset).asDoubleBuffer().get(destination);
    }
    public static void glGetBufferSubData(int target, long offset, DoubleBuffer destination) {
        if (destination == null || destination.isReadOnly()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (destination.isDirect()) {
            glGetBufferSubData(target, offset, (long) destination.remaining() * Double.BYTES, MemoryUtil.memAddress(destination));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.remaining() * Double.BYTES);
        if (buffer != null && destination.hasRemaining()) {
            ByteBuffer source = buffer.view(offset).order(destination.order());
            for (int i = 0; i < destination.remaining(); i++)
                destination.put(destination.position() + i, Double.longBitsToDouble(source.getLong(i * Double.BYTES)));
        }
    }
    public static void glBufferSubData(int target, long offset, ByteBuffer source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.remaining() * 1);
        if (buffer != null) buffer.view(offset).put(source.duplicate());
    }
    public static void glBufferData(int target, ShortBuffer source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferData(target, (long) source.remaining() * Short.BYTES, MemoryUtil.memAddress(source), usage);
            return;
        }
        VkGlBuffer buffer = dataTarget(target, (long) source.remaining() * Short.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.remaining() * Short.BYTES);
        if (replacement == null) return;
        replacement.order(source.order()).asShortBuffer().put(source.duplicate());
        replacement.order(ByteOrder.nativeOrder());
        buffer.replace(replacement, usage);
    }
    public static void glBufferSubData(int target, long offset, ShortBuffer source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferSubData(target, offset, (long) source.remaining() * Short.BYTES, MemoryUtil.memAddress(source));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.remaining() * Short.BYTES);
        if (buffer != null) buffer.view(offset).order(source.order()).asShortBuffer().put(source.duplicate());
    }
    public static void glBufferData(int target, IntBuffer source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferData(target, (long) source.remaining() * Integer.BYTES, MemoryUtil.memAddress(source), usage);
            return;
        }
        VkGlBuffer buffer = dataTarget(target, (long) source.remaining() * Integer.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.remaining() * Integer.BYTES);
        if (replacement == null) return;
        replacement.order(source.order()).asIntBuffer().put(source.duplicate());
        replacement.order(ByteOrder.nativeOrder());
        buffer.replace(replacement, usage);
    }
    public static void glBufferSubData(int target, long offset, IntBuffer source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferSubData(target, offset, (long) source.remaining() * Integer.BYTES, MemoryUtil.memAddress(source));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.remaining() * Integer.BYTES);
        if (buffer != null) buffer.view(offset).order(source.order()).asIntBuffer().put(source.duplicate());
    }
    public static void glBufferData(int target, FloatBuffer source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferData(target, (long) source.remaining() * Float.BYTES, MemoryUtil.memAddress(source), usage);
            return;
        }
        VkGlBuffer buffer = dataTarget(target, (long) source.remaining() * Float.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.remaining() * Float.BYTES);
        if (replacement == null) return;
        replacement.order(source.order());
        for (int i = 0; i < source.remaining(); i++)
            replacement.putInt(i * Float.BYTES, Float.floatToRawIntBits(source.get(source.position() + i)));
        replacement.order(ByteOrder.nativeOrder());
        buffer.replace(replacement, usage);
    }
    public static void glBufferSubData(int target, long offset, FloatBuffer source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferSubData(target, offset, (long) source.remaining() * Float.BYTES, MemoryUtil.memAddress(source));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.remaining() * Float.BYTES);
        if (buffer != null) {
            ByteBuffer targetBytes = buffer.view(offset).order(source.order());
            for (int i = 0; i < source.remaining(); i++)
                targetBytes.putInt(i * Float.BYTES, Float.floatToRawIntBits(source.get(source.position() + i)));
        }
    }
    public static void glBufferData(int target, DoubleBuffer source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferData(target, (long) source.remaining() * Double.BYTES, MemoryUtil.memAddress(source), usage);
            return;
        }
        VkGlBuffer buffer = dataTarget(target, (long) source.remaining() * Double.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.remaining() * Double.BYTES);
        if (replacement == null) return;
        replacement.order(source.order());
        for (int i = 0; i < source.remaining(); i++)
            replacement.putLong(i * Double.BYTES, Double.doubleToRawLongBits(source.get(source.position() + i)));
        replacement.order(ByteOrder.nativeOrder());
        buffer.replace(replacement, usage);
    }
    public static void glBufferSubData(int target, long offset, DoubleBuffer source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferSubData(target, offset, (long) source.remaining() * Double.BYTES, MemoryUtil.memAddress(source));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.remaining() * Double.BYTES);
        if (buffer != null) {
            ByteBuffer targetBytes = buffer.view(offset).order(source.order());
            for (int i = 0; i < source.remaining(); i++)
                targetBytes.putLong(i * Double.BYTES, Double.doubleToRawLongBits(source.get(source.position() + i)));
        }
    }
    public static void glBufferData(int target, long[] source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = dataTarget(target, (long) source.length * Long.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.length * Long.BYTES);
        if (replacement == null) return;
        replacement.asLongBuffer().put(source);
        buffer.replace(replacement, usage);
    }
    public static void glBufferSubData(int target, long offset, long[] source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.length * Long.BYTES);
        if (buffer != null) buffer.view(offset).asLongBuffer().put(source);
    }
    public static void glGetBufferSubData(int target, long offset, long[] destination) {
        if (destination == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.length * Long.BYTES);
        if (buffer != null) buffer.view(offset).asLongBuffer().get(destination);
    }
    public static void glBufferData(int target, LongBuffer source, int usage) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferData(target, (long) source.remaining() * Long.BYTES, MemoryUtil.memAddress(source), usage);
            return;
        }
        VkGlBuffer buffer = dataTarget(target, (long) source.remaining() * Long.BYTES, usage);
        if (buffer == null) return;
        ByteBuffer replacement = allocate(source.remaining() * Long.BYTES);
        if (replacement == null) return;
        replacement.order(source.order()).asLongBuffer().put(source.duplicate());
        replacement.order(ByteOrder.nativeOrder());
        buffer.replace(replacement, usage);
    }
    public static void glBufferSubData(int target, long offset, LongBuffer source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (source.isDirect()) {
            glBufferSubData(target, offset, (long) source.remaining() * Long.BYTES, MemoryUtil.memAddress(source));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.remaining() * Long.BYTES);
        if (buffer != null) buffer.view(offset).order(source.order()).asLongBuffer().put(source.duplicate());
    }
    public static void glGetBufferSubData(int target, long offset, LongBuffer destination) {
        if (destination == null || destination.isReadOnly()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (destination.isDirect()) {
            glGetBufferSubData(target, offset, (long) destination.remaining() * Long.BYTES, MemoryUtil.memAddress(destination));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.remaining() * Long.BYTES);
        if (buffer != null && destination.hasRemaining()) {
            LongBuffer source = buffer.view(offset).order(destination.order()).asLongBuffer(); source.limit(destination.remaining());
            destination.duplicate().put(source);
        }
    }

    private static VkGlBuffer dataTarget(int target, long size, int usage) {
        if (!validTarget(target)) return null;
        if (size < 0) { error(GlCompatErrors.GL_INVALID_VALUE); return null; }
        if (!validUsage(usage)) { error(GlCompatErrors.GL_INVALID_ENUM); return null; }
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null) return null;
        if (size > Integer.MAX_VALUE) { error(GL32.GL_OUT_OF_MEMORY); return null; }
        return buffer;
    }

    public static void glBufferSubData(int target, long offset, long size, long source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        VkGlBuffer buffer = transferTarget(target, offset, size);
        if (buffer == null || !validPointer(source, size)) return;
        if (size != 0) MemoryUtil.memCopy(source, buffer.address() + offset, size);
    }

    public static void glGetBufferSubData(int target, long offset, long size, long destination) {
        VkGlBuffer buffer = transferTarget(target, offset, size);
        if (buffer == null || !validPointer(destination, size)) return;
        if (size != 0) MemoryUtil.memCopy(buffer.address() + offset, destination, size);
    }

    public static void glBufferSubData(int target, long offset, float[] source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.length * Float.BYTES);
        if (buffer != null) buffer.view(offset).asFloatBuffer().put(source);
    }

    public static void glBufferSubData(int target, long offset, int[] source) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (source == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) source.length * Integer.BYTES);
        if (buffer != null) buffer.view(offset).asIntBuffer().put(source);
    }

    public static void glGetBufferSubData(int target, long offset, float[] destination) {
        if (destination == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.length * Float.BYTES);
        if (buffer != null) buffer.view(offset).asFloatBuffer().get(destination);
    }

    public static void glGetBufferSubData(int target, long offset, int[] destination) {
        if (destination == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.length * Integer.BYTES);
        if (buffer != null) buffer.view(offset).asIntBuffer().get(destination);
    }

    public static void glGetBufferSubData(int target, long offset, ByteBuffer destination) {
        if (destination == null || destination.isReadOnly()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        VkGlBuffer buffer = transferTarget(target, offset, destination.remaining());
        if (buffer != null && destination.hasRemaining()) {
            ByteBuffer source = buffer.view(offset); source.limit(destination.remaining());
            destination.duplicate().put(source);
        }
    }

    public static void glGetBufferSubData(int target, long offset, FloatBuffer destination) {
        if (destination == null || destination.isReadOnly()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (destination.isDirect()) {
            glGetBufferSubData(target, offset, (long) destination.remaining() * Float.BYTES, MemoryUtil.memAddress(destination));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.remaining() * Float.BYTES);
        if (buffer != null && destination.hasRemaining()) {
            ByteBuffer source = buffer.view(offset).order(destination.order());
            for (int i = 0; i < destination.remaining(); i++)
                destination.put(destination.position() + i, Float.intBitsToFloat(source.getInt(i * Float.BYTES)));
        }
    }

    public static void glGetBufferSubData(int target, long offset, IntBuffer destination) {
        if (destination == null || destination.isReadOnly()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (destination.isDirect()) {
            glGetBufferSubData(target, offset, (long) destination.remaining() * Integer.BYTES, MemoryUtil.memAddress(destination));
            return;
        }
        VkGlBuffer buffer = transferTarget(target, offset, (long) destination.remaining() * Integer.BYTES);
        if (buffer != null && destination.hasRemaining()) {
            IntBuffer source = buffer.view(offset).order(destination.order()).asIntBuffer(); source.limit(destination.remaining());
            destination.duplicate().put(source);
        }
    }

    private static VkGlBuffer transferTarget(int target, long offset, long size) {
        if (!validTarget(target)) return null;
        if (offset < 0 || size < 0 || offset > Integer.MAX_VALUE || size > Integer.MAX_VALUE) {
            error(GlCompatErrors.GL_INVALID_VALUE); return null;
        }
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null) return null;
        if (!within(offset, size, buffer.size())) { error(GlCompatErrors.GL_INVALID_VALUE); return null; }
        if (buffer.mapped) { error(GlCompatErrors.GL_INVALID_OPERATION); return null; }
        return buffer;
    }

    private static boolean within(long offset, long size, long capacity) {
        return offset >= 0 && size >= 0 && offset <= capacity && size <= capacity - offset;
    }

    private static boolean validPointer(long pointer, long size) {
        if (size != 0 && pointer == 0) { error(GlCompatErrors.GL_INVALID_VALUE); return false; }
        return true;
    }

    public static ByteBuffer glMapBuffer(int target, int access) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        return mapBuffer(target, access, -1, false);
    }

    /** Maps the whole store, exposing the caller's requested Java view length; oldBuffer reuse is optional. */
    public static ByteBuffer glMapBuffer(int target, int access, long length, ByteBuffer oldBuffer) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        return mapBuffer(target, access, length, true);
    }

    private static ByteBuffer mapBuffer(int target, int access, long length, boolean explicitLength) {
        if (!validTarget(target)) return null;
        if (access != GL32.GL_READ_ONLY && access != GL32.GL_WRITE_ONLY && access != GL32.GL_READ_WRITE) {
            error(GlCompatErrors.GL_INVALID_ENUM); return null;
        }
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null) return null;
        if (explicitLength && (length < 0 || length > buffer.size())) {
            error(GlCompatErrors.GL_INVALID_VALUE); return null;
        }
        int flags = access == GL32.GL_READ_ONLY ? GL32.GL_MAP_READ_BIT
                : access == GL32.GL_WRITE_ONLY ? GL32.GL_MAP_WRITE_BIT
                : GL32.GL_MAP_READ_BIT | GL32.GL_MAP_WRITE_BIT;
        ByteBuffer result = beginMapping(buffer, 0, buffer.size(), flags);
        if (result == null) return null;
        if (explicitLength) result = result.limit((int) length).slice().order(ByteOrder.nativeOrder());
        return result;
    }

    public static ByteBuffer glMapBufferRange(int target, long offset, long length, int access) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (!validTarget(target)) return null;
        if (offset < 0 || length < 0 || (access & ~MAP_BITS) != 0) {
            error(GlCompatErrors.GL_INVALID_VALUE); return null;
        }
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null) return null;
        if (!within(offset, length, buffer.size())) { error(GlCompatErrors.GL_INVALID_VALUE); return null; }
        if ((access & (GL32.GL_MAP_READ_BIT | GL32.GL_MAP_WRITE_BIT)) == 0
                || ((access & GL32.GL_MAP_READ_BIT) != 0 && (access & (GL32.GL_MAP_INVALIDATE_RANGE_BIT
                | GL32.GL_MAP_INVALIDATE_BUFFER_BIT | GL32.GL_MAP_UNSYNCHRONIZED_BIT)) != 0)
                || ((access & GL32.GL_MAP_FLUSH_EXPLICIT_BIT) != 0 && (access & GL32.GL_MAP_WRITE_BIT) == 0)) {
            error(GlCompatErrors.GL_INVALID_OPERATION); return null;
        }
        return beginMapping(buffer, offset, length, access);
    }

    public static ByteBuffer glMapBufferRange(int target, long offset, long length, int access, ByteBuffer oldBuffer) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        return glMapBufferRange(target, offset, length, access);
    }

    private static ByteBuffer beginMapping(VkGlBuffer buffer, long offset, long length, int flags) {
        if (buffer.mapped) { error(GlCompatErrors.GL_INVALID_OPERATION); return null; }
        // GL 3.3 core (March 11, 2010), section 2.9.3 permits a zero-length
        // range. Keep a non-null allocation while exposing no client bytes.
        ByteBuffer replacement = allocate((int) Math.max(1L, length));
        if (replacement == null) return null;
        // INVALIDATE permits discarding old bytes, but does not require it. Retaining them
        // is legal and avoids introducing fabricated contents. No GPU operation writes this
        // CPU-authoritative store, so UNSYNCHRONIZED needs no device wait or ownership change.
        if (length > 0) MemoryUtil.memCopy(buffer.address() + offset, MemoryUtil.memAddress(replacement), length);
        buffer.mapping = replacement;
        buffer.mapOffset = offset; buffer.mapLength = length; buffer.accessFlags = flags;
        buffer.access = (flags & GL32.GL_MAP_READ_BIT) == 0 ? GL32.GL_WRITE_ONLY
                : (flags & GL32.GL_MAP_WRITE_BIT) == 0 ? GL32.GL_READ_ONLY : GL32.GL_READ_WRITE;
        buffer.mapped = true;
        ByteBuffer result = replacement.duplicate().limit((int) length).slice().order(ByteOrder.nativeOrder());
        return (flags & GL32.GL_MAP_WRITE_BIT) == 0 ? result.asReadOnlyBuffer().order(ByteOrder.nativeOrder()) : result;
    }

    public static void glFlushMappedBufferRange(int target, long offset, long length) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (!validTarget(target)) return;
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null) return;
        if (!buffer.mapped || (buffer.accessFlags & GL32.GL_MAP_FLUSH_EXPLICIT_BIT) == 0) {
            error(GlCompatErrors.GL_INVALID_OPERATION); return;
        }
        if (!within(offset, length, buffer.mapLength)) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        if (length != 0) MemoryUtil.memCopy(MemoryUtil.memAddress0(buffer.mapping) + offset,
                buffer.address() + buffer.mapOffset + offset, length);
    }

    public static boolean glUnmapBuffer(int target) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (!validTarget(target)) return false;
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null) return false;
        if (!buffer.mapped) { error(GlCompatErrors.GL_INVALID_OPERATION); return false; }
        if (buffer.mapLength > 0 && (buffer.accessFlags & GL32.GL_MAP_WRITE_BIT) != 0
                && (buffer.accessFlags & GL32.GL_MAP_FLUSH_EXPLICIT_BIT) == 0)
            MemoryUtil.memCopy(MemoryUtil.memAddress0(buffer.mapping), buffer.address() + buffer.mapOffset, buffer.mapLength);
        buffer.endMapping();
        return true;
    }

    public static void glCopyBufferSubData(int readTarget, int writeTarget, long readOffset, long writeOffset, long size) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (!validTarget(readTarget) || !validTarget(writeTarget)) return;
        VkGlBuffer read = transferTarget(readTarget, readOffset, size);
        if (read == null) return;
        VkGlBuffer write = transferTarget(writeTarget, writeOffset, size);
        if (write == null) return;
        if (read == write && size != 0 && readOffset < writeOffset + size && writeOffset < readOffset + size) {
            error(GlCompatErrors.GL_INVALID_VALUE); return;
        }
        if (size != 0) MemoryUtil.memCopy(read.address() + readOffset, write.address() + writeOffset, size);
    }

    private static Long parameter(int target, int pname) {
        if (!validTarget(target)) return null;
        VkGlBuffer buffer = getBoundBuffer(target);
        if (buffer == null) return null;
        return switch (pname) {
            case GL32.GL_BUFFER_SIZE -> (long) buffer.size();
            case GL32.GL_BUFFER_USAGE -> (long) buffer.usage;
            case GL32.GL_BUFFER_ACCESS -> (long) buffer.access;
            case GL32.GL_BUFFER_MAPPED -> buffer.mapped ? 1L : 0L;
            case GL32.GL_BUFFER_ACCESS_FLAGS -> (long) buffer.accessFlags;
            case GL32.GL_BUFFER_MAP_OFFSET -> buffer.mapOffset;
            case GL32.GL_BUFFER_MAP_LENGTH -> buffer.mapLength;
            default -> { error(GlCompatErrors.GL_INVALID_ENUM); yield null; }
        };
    }
    public static int glGetBufferParameteri(int target, int pname) {
        Long result = parameter(target, pname); return result == null ? 0 : result.intValue();
    }
    public static long glGetBufferParameteri64(int target, int pname) {
        Long result = parameter(target, pname); return result == null ? 0 : result;
    }
    public static void glGetBufferParameteriv(int target, int pname, long out) {
        Long result = parameter(target, pname);
        if (result != null && validPointer(out, Integer.BYTES)) MemoryUtil.memPutInt(out, result.intValue());
    }
    public static void glGetBufferParameteriv(int target, int pname, IntBuffer out) {
        Long result = parameter(target, pname);
        if (result == null) return;
        if (out == null || out.isReadOnly() || !out.hasRemaining()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        out.put(out.position(), result.intValue());
    }
    public static void glGetBufferParameteriv(int target, int pname, int[] out) {
        Long result = parameter(target, pname);
        if (result == null) return;
        if (out == null || out.length == 0) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        out[0] = result.intValue();
    }
    public static void glGetBufferParameteri64v(int target, int pname, long out) {
        Long result = parameter(target, pname);
        if (result != null && validPointer(out, Long.BYTES)) MemoryUtil.memPutLong(out, result);
    }
    public static void glGetBufferParameteri64v(int target, int pname, LongBuffer out) {
        Long result = parameter(target, pname);
        if (result == null) return;
        if (out == null || out.isReadOnly() || !out.hasRemaining()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        out.put(out.position(), result);
    }
    public static void glGetBufferParameteri64v(int target, int pname, long[] out) {
        Long result = parameter(target, pname);
        if (result == null) return;
        if (out == null || out.length == 0) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        out[0] = result;
    }
    private static Long pointer(int target, int pname) {
        if (!validTarget(target)) return null;
        if (pname != GL32.GL_BUFFER_MAP_POINTER) { error(GlCompatErrors.GL_INVALID_ENUM); return null; }
        VkGlBuffer buffer = getBoundBuffer(target);
        return buffer == null ? null : buffer.mapped ? MemoryUtil.memAddress0(buffer.mapping) : 0L;
    }
    public static long glGetBufferPointer(int target, int pname) {
        Long result = pointer(target, pname); return result == null ? 0 : result;
    }
    public static void glGetBufferPointerv(int target, int pname, long out) {
        Long result = pointer(target, pname);
        if (result != null && validPointer(out, org.lwjgl.system.Pointer.POINTER_SIZE)) MemoryUtil.memPutAddress(out, result);
    }
    public static void glGetBufferPointerv(int target, int pname, PointerBuffer out) {
        Long result = pointer(target, pname);
        if (result == null) return;
        if (out == null || !out.hasRemaining()) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        out.put(out.position(), result);
    }

    public static void glDeleteBuffers(IntBuffer ids) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        if (ids == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = ids.position(); i < ids.limit(); i++) glDeleteBuffers(ids.get(i));
    }

    public static void glDeleteBuffers(int id) {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();
        VkGlBuffer buffer = map.remove(id);
        if (buffer == null) return;
        if (arrayBufferBound == buffer) bind(GL32.GL_ARRAY_BUFFER, null);
        VkGlVertexArray.bufferDeleted(buffer);
        if (pixelPackBufferBound == buffer) bind(GL32.GL_PIXEL_PACK_BUFFER, null);
        if (pixelUnpackBufferBound == buffer) bind(GL32.GL_PIXEL_UNPACK_BUFFER, null);
        if (uniformBufferBound == buffer) bind(GL32.GL_UNIFORM_BUFFER, null);
        if (copyReadBufferBound == buffer) bind(GL32.GL_COPY_READ_BUFFER, null);
        if (copyWriteBufferBound == buffer) bind(GL32.GL_COPY_WRITE_BUFFER, null);
        if (feedbackBound == buffer) bind(FEEDBACK, null);
        for (int i = 0; i < feedbackBindings.length; i++)
            if (feedbackBindings[i] != null && feedbackBindings[i].buffer == buffer) feedbackBindings[i] = null;
        if (textureBufferBound == buffer) bind(TEXTURE_BUFFER, null);
        for (int i = 0; i < uniformBindings.length; i++)
            if (uniformBindings[i] != null && uniformBindings[i].buffer == buffer) uniformBindings[i] = null;
        buffer.deleted = true;
        buffer.endMapping();
        if (buffer.vertexReferences == 0) buffer.freeData();
    }

    public static VkGlBuffer getBuffer(int id) { return map.get(id); }
    public static VkGlBuffer getPixelUnpackBufferBound() { return pixelUnpackBufferBound; }
    public static VkGlBuffer getPixelPackBufferBound() { return pixelPackBufferBound; }

    private static boolean validTarget(int target) {
        if (target == GL32.GL_ARRAY_BUFFER || target == GL32.GL_ELEMENT_ARRAY_BUFFER
                || target == GL32.GL_PIXEL_PACK_BUFFER || target == GL32.GL_PIXEL_UNPACK_BUFFER
                || target == GL32.GL_UNIFORM_BUFFER || target == GL32.GL_COPY_READ_BUFFER
                || target == GL32.GL_COPY_WRITE_BUFFER || target == TEXTURE_BUFFER || target == FEEDBACK) return true;
        error(GlCompatErrors.GL_INVALID_ENUM); return false;
    }

    private static boolean validUsage(int usage) {
        return usage == GL32.GL_STREAM_DRAW || usage == GL32.GL_STREAM_READ || usage == GL32.GL_STREAM_COPY
                || usage == GL32.GL_STATIC_DRAW || usage == GL32.GL_STATIC_READ || usage == GL32.GL_STATIC_COPY
                || usage == GL32.GL_DYNAMIC_DRAW || usage == GL32.GL_DYNAMIC_READ || usage == GL32.GL_DYNAMIC_COPY;
    }

    private static VkGlBuffer getBoundBuffer(int target) {
        VkGlBuffer buffer = switch (target) {
            case GL32.GL_ARRAY_BUFFER -> arrayBufferBound;
            case GL32.GL_ELEMENT_ARRAY_BUFFER -> VkGlVertexArray.elementBuffer();
            case GL32.GL_PIXEL_PACK_BUFFER -> pixelPackBufferBound;
            case GL32.GL_PIXEL_UNPACK_BUFFER -> pixelUnpackBufferBound;
            case GL32.GL_UNIFORM_BUFFER -> uniformBufferBound;
            case GL32.GL_COPY_READ_BUFFER -> copyReadBufferBound;
            case GL32.GL_COPY_WRITE_BUFFER -> copyWriteBufferBound;
            case TEXTURE_BUFFER -> textureBufferBound;
            case FEEDBACK -> feedbackBound;
            default -> null;
        };
        if (buffer == null) error(GlCompatErrors.GL_INVALID_OPERATION);
        return buffer;
    }

    public void retainVertexReference() { vertexReferences++; }
    public void releaseVertexReference() {
        if (--vertexReferences < 0) throw new IllegalStateException("unbalanced VAO buffer reference");
        if (deleted && vertexReferences == 0) freeData();
    }
    public int byteSize() { return size(); }
    public boolean isMapped() { return mapped; }
    /** Bounds checked read-only view; render-thread caller must not keep it across store changes. */
    public ByteBuffer vertexView(long offset, long length) {
        if (mapped || !within(offset, length, size())) { error(GlCompatErrors.GL_INVALID_OPERATION); return null; }
        if (data == null) return ByteBuffer.allocate(0).order(ByteOrder.nativeOrder()).asReadOnlyBuffer();
        ByteBuffer view = data.duplicate().clear().position((int) offset).slice(); view.limit((int) length);
        return view.asReadOnlyBuffer().order(ByteOrder.nativeOrder());
    }
    private int size() { return data == null ? 0 : data.capacity(); }
    private long address() { written(); return MemoryUtil.memAddress0(data); }
    private ByteBuffer view(long offset) {
        written();
        if (data == null) return ByteBuffer.allocate(0).order(ByteOrder.nativeOrder());
        return data.duplicate().clear().position((int) offset).slice().order(ByteOrder.nativeOrder());
    }
    private static ByteBuffer allocate(int size) {
        try { return MemoryUtil.memAlloc(size).order(ByteOrder.nativeOrder()); }
        catch (OutOfMemoryError failure) { error(GL32.GL_OUT_OF_MEMORY); return null; }
    }
    private void replace(ByteBuffer replacement, int usage) {
        // BufferData deletes the previous store, including any mapping of that store.
        freeData(); data = replacement; this.usage = usage; written();
        access = GL32.GL_READ_WRITE;
    }
    /** Writable store for pixel pack/unpack paths: counts as a write. */
    public ByteBuffer getData() { written(); return data; }
    void written() { contentGeneration = ++contentGenerations; }
    /** Changes whenever the store may have been written or replaced; equal values mean identical contents. */
    public long contentGeneration() { return contentGeneration; }
    private void endMapping() {
        MemoryUtil.memFree(mapping); mapping = null; mapped = false;
        accessFlags = 0; mapOffset = 0; mapLength = 0;
    }
    private void freeData() { net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged(); written(); endMapping(); MemoryUtil.memFree(data); data = null; }
    private static void error(int code) { VRenderSystem.getCompatState().errors().record(code); }
}
