package net.vulkanmod.integration.opengl;

import net.vulkanmod.Initializer;
import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.integration.opengl.shader.GlSamplerType;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkBufferViewCreateInfo;
import org.lwjgl.vulkan.VkFormatProperties;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

import static org.lwjgl.vulkan.VK10.*;

/**
 * GL 3.1 buffer textures ({@code glTexBuffer}, GLSL {@code samplerBuffer}) as Vulkan uniform texel buffers.
 * <p>
 * GL buffer stores live in host memory ({@link VkGlBuffer}). A draw that samples a buffer texture copies the
 * store into a host-visible {@code UNIFORM_TEXEL_BUFFER} copy, one per frame in flight, refreshed only when the
 * store's content generation changed. A copy already read by a draw recorded in the current frame is never
 * overwritten: a second change within one frame moves to a fresh allocation and retires the old one, so every
 * recorded draw keeps the contents it saw (the scheme {@code gpu.vulkan.VkGpuBuffer} uses for stream buffers).
 * <p>
 * Formats are exactly GL 3.3's TexBuffer table (no RGB32 formats, which need GL 4.0). A format the device cannot
 * use as a uniform texel buffer is reported as unsupported instead of being substituted. Render thread only.
 */
public final class GlTexelBuffers {
    public static final int TEXTURE_BUFFER = 0x8C2A;
    private static final int UNORM = 0, SINT = 1, UINT = 2, FLOAT = 3;

    /** One TexBuffer internal format: Vulkan equivalent, channel count, bytes per channel and channel kind. */
    record Format(int gl, int vk, int components, int componentBytes, int kind) {
        int texelBytes() { return components * componentBytes; }
        /** {@link GlSamplerType#numericType()}: 0 float or normalized, 1 signed, 2 unsigned integer. */
        int numericType() { return kind == SINT ? 1 : kind == UINT ? 2 : 0; }
    }

    private static final Map<Integer, Format> FORMATS = new HashMap<>();
    static {
        format(0x8229, VK_FORMAT_R8_UNORM, 1, 1, UNORM);              // R8
        format(0x822A, VK_FORMAT_R16_UNORM, 1, 2, UNORM);             // R16
        format(0x822D, VK_FORMAT_R16_SFLOAT, 1, 2, FLOAT);            // R16F
        format(0x822E, VK_FORMAT_R32_SFLOAT, 1, 4, FLOAT);            // R32F
        format(0x8231, VK_FORMAT_R8_SINT, 1, 1, SINT);                // R8I
        format(0x8233, VK_FORMAT_R16_SINT, 1, 2, SINT);               // R16I
        format(0x8235, VK_FORMAT_R32_SINT, 1, 4, SINT);               // R32I
        format(0x8232, VK_FORMAT_R8_UINT, 1, 1, UINT);                // R8UI
        format(0x8234, VK_FORMAT_R16_UINT, 1, 2, UINT);               // R16UI
        format(0x8236, VK_FORMAT_R32_UINT, 1, 4, UINT);               // R32UI
        format(0x822B, VK_FORMAT_R8G8_UNORM, 2, 1, UNORM);            // RG8
        format(0x822C, VK_FORMAT_R16G16_UNORM, 2, 2, UNORM);          // RG16
        format(0x822F, VK_FORMAT_R16G16_SFLOAT, 2, 2, FLOAT);         // RG16F
        format(0x8230, VK_FORMAT_R32G32_SFLOAT, 2, 4, FLOAT);         // RG32F
        format(0x8237, VK_FORMAT_R8G8_SINT, 2, 1, SINT);              // RG8I
        format(0x8239, VK_FORMAT_R16G16_SINT, 2, 2, SINT);            // RG16I
        format(0x823B, VK_FORMAT_R32G32_SINT, 2, 4, SINT);            // RG32I
        format(0x8238, VK_FORMAT_R8G8_UINT, 2, 1, UINT);              // RG8UI
        format(0x823A, VK_FORMAT_R16G16_UINT, 2, 2, UINT);            // RG16UI
        format(0x823C, VK_FORMAT_R32G32_UINT, 2, 4, UINT);            // RG32UI
        format(0x8058, VK_FORMAT_R8G8B8A8_UNORM, 4, 1, UNORM);        // RGBA8
        format(0x805B, VK_FORMAT_R16G16B16A16_UNORM, 4, 2, UNORM);    // RGBA16
        format(0x881A, VK_FORMAT_R16G16B16A16_SFLOAT, 4, 2, FLOAT);   // RGBA16F
        format(0x8814, VK_FORMAT_R32G32B32A32_SFLOAT, 4, 4, FLOAT);   // RGBA32F
        format(0x8D8E, VK_FORMAT_R8G8B8A8_SINT, 4, 1, SINT);          // RGBA8I
        format(0x8D88, VK_FORMAT_R16G16B16A16_SINT, 4, 2, SINT);      // RGBA16I
        format(0x8D82, VK_FORMAT_R32G32B32A32_SINT, 4, 4, SINT);      // RGBA32I
        format(0x8D7C, VK_FORMAT_R8G8B8A8_UINT, 4, 1, UINT);          // RGBA8UI
        format(0x8D76, VK_FORMAT_R16G16B16A16_UINT, 4, 2, UINT);      // RGBA16UI
        format(0x8D70, VK_FORMAT_R32G32B32A32_UINT, 4, 4, UINT);      // RGBA32UI
    }
    private static void format(int gl, int vk, int components, int componentBytes, int kind) {
        FORMATS.put(gl, new Format(gl, vk, components, componentBytes, kind));
    }

    /** A buffer texture's TexBuffer state; {@code buffer} is null after TexBuffer with buffer zero. */
    private record Attachment(VkGlBuffer buffer, int bufferName, Format format) { }

    /** Host-visible texel buffer copy of one store for one frame slot, with its views by Vulkan format. */
    private static final class Copy {
        final Buffer buffer;
        final int size;
        final Map<Integer, Long> views = new HashMap<>();
        long generation = Long.MIN_VALUE;
        long usedSerial = -1L;
        Copy(Buffer buffer, int size) { this.buffer = buffer; this.size = size; }
    }

    private static final Map<Integer, Attachment> ATTACHED = new HashMap<>();
    private static final Map<VkGlBuffer, Copy[]> COPIES = new IdentityHashMap<>();
    private static final Map<Integer, Boolean> FORMAT_SUPPORT = new HashMap<>();
    private static Copy empty;

    private GlTexelBuffers() { }

    private static void error(int code) { VRenderSystem.getCompatState().errors().record(code); }

    private static int activeUnit() {
        return VRenderSystem.getCompatState().activeTexture() - 0x84C0; // GL_TEXTURE0
    }

    // ---- GL entry points -------------------------------------------------------------------------------------

    /** glTexBuffer: attaches {@code bufferName}'s store (zero detaches) to the active unit's buffer texture. */
    public static void texBuffer(int target, int internalFormat, int bufferName) {
        if (target != TEXTURE_BUFFER) { error(GlCompatErrors.GL_INVALID_ENUM); return; }
        Format format = FORMATS.get(internalFormat);
        if (format == null) { error(GlCompatErrors.GL_INVALID_ENUM); return; }
        VkGlBuffer buffer = null;
        if (bufferName != 0) {
            if (!VkGlBuffer.glIsBuffer(bufferName)) { error(GlCompatErrors.GL_INVALID_OPERATION); return; }
            buffer = VkGlBuffer.getBuffer(bufferName);
        }
        int texture = VRenderSystem.getCompatState().textureBinding(activeUnit(), TEXTURE_BUFFER);
        // The default (zero) texture objects are not modelled anywhere in this layer.
        if (texture == 0) { error(GlCompatErrors.GL_INVALID_OPERATION); return; }
        requireSupported(format);
        if (buffer != null) buffer.retainVertexReference();
        detach(ATTACHED.put(texture, new Attachment(buffer, bufferName, format)));
        GlDrawStateVersion.resourceChanged();
    }

    /** The texture object is gone: drop its reference to the buffer store. */
    public static void textureDeleted(int texture) {
        detach(ATTACHED.remove(texture));
    }

    /** GetIntegerv(TEXTURE_BUFFER_DATA_STORE_BINDING): the store of the active unit's buffer texture. */
    public static int dataStoreBinding() {
        Attachment attachment = ATTACHED.get(VRenderSystem.getCompatState().textureBinding(activeUnit(), TEXTURE_BUFFER));
        return attachment == null || attachment.buffer == null ? 0 : attachment.bufferName;
    }

    /** GetIntegerv(MAX_TEXTURE_BUFFER_SIZE), in texels. */
    public static int maxTexels() {
        var properties = DeviceManager.deviceProperties;
        if (properties == null) return 65536; // GL and Vulkan minimum; the device limit replaces it once known
        return (int) Math.min(Integer.MAX_VALUE, Integer.toUnsignedLong(properties.limits().maxTexelBufferElements()));
    }

    /** GetTexLevelParameter on TEXTURE_BUFFER (level zero only), for the active unit's buffer texture. */
    public static Integer levelParameter(int level, int pname) {
        if (level != 0) { error(GlCompatErrors.GL_INVALID_VALUE); return null; }
        Attachment attachment = ATTACHED.get(VRenderSystem.getCompatState().textureBinding(activeUnit(), TEXTURE_BUFFER));
        boolean store = attachment != null && attachment.buffer != null;
        Format format = attachment == null ? FORMATS.get(0x8058) : attachment.format; // initial format is RGBA8
        long bytes = store ? attachment.buffer.byteSize() : 0;
        int texels = (int) Math.min(bytes / format.texelBytes(), maxTexels());
        if (pname >= 0x805C && pname <= 0x805F) // RED_SIZE..ALPHA_SIZE
            return pname - 0x805C < format.components() ? format.componentBytes() * 8 : 0;
        if (pname >= 0x8C10 && pname <= 0x8C13) { // RED_TYPE..ALPHA_TYPE
            if (pname - 0x8C10 >= format.components()) return 0;
            return switch (format.kind()) { case SINT -> 0x1404; case UINT -> 0x1405; case FLOAT -> 0x1406; default -> 0x8C17; };
        }
        return switch (pname) {
            case 0x8C2D -> store ? attachment.bufferName : 0;   // TEXTURE_BUFFER_DATA_STORE_BINDING
            case 0x1003 -> format.gl();                         // TEXTURE_INTERNAL_FORMAT
            case 0x1000 -> texels;                              // TEXTURE_WIDTH
            case 0x1001, 0x8071 -> store ? 1 : 0;               // TEXTURE_HEIGHT, TEXTURE_DEPTH
            case 0x919D -> 0;                                   // TEXTURE_BUFFER_OFFSET: TexBuffer binds the whole store
            case 0x919E -> (int) Math.min(Integer.MAX_VALUE, bytes); // TEXTURE_BUFFER_SIZE
            case 0x1005, 0x86A1, 0x884A, 0x88F1 -> 0;           // border, compressed, depth size, stencil size
            default -> { error(GlCompatErrors.GL_INVALID_ENUM); yield null; }
        };
    }

    // ---- Draw path -------------------------------------------------------------------------------------------

    /**
     * Why the buffer texture on {@code unit} cannot feed a sampler of {@code type}, or null when it can.
     * Pure check for ValidateProgram: never uploads, allocates or records an error.
     */
    public static String problem(int unit, GlSamplerType type) {
        int texture = VRenderSystem.getCompatState().textureBinding(unit, TEXTURE_BUFFER);
        if (texture == 0) return "no buffer texture is bound";
        Attachment attachment = ATTACHED.get(texture);
        if (attachment == null || attachment.buffer == null) return "buffer texture has no data store";
        if (attachment.format.numericType() != type.numericType())
            return "buffer texture format 0x" + Integer.toHexString(attachment.format.gl()) + " does not match " + type.glsl();
        if (attachment.buffer.isMapped()) return "buffer texture data store is mapped";
        return null;
    }

    /**
     * The texel buffer view a draw samples through {@code unit}, uploading the store if it changed.
     * Zero, with GL_INVALID_OPERATION recorded, when {@link #problem} reports one.
     */
    public static long bind(int unit, GlSamplerType type) {
        if (problem(unit, type) != null) { error(GlCompatErrors.GL_INVALID_OPERATION); return VK_NULL_HANDLE; }
        Attachment attachment = ATTACHED.get(VRenderSystem.getCompatState().textureBinding(unit, TEXTURE_BUFFER));
        VkGlBuffer buffer = attachment.buffer;
        int size = buffer.byteSize();
        Format format = attachment.format;
        // An empty store (or one smaller than a texel) has no texels: every texelFetch is out of range and
        // returns zero. Vulkan views cannot be empty, so it samples a one-texel buffer of zeros instead.
        if (size < format.texelBytes()) return view(empty(), format, 1);
        Copy copy = current(buffer, size);
        if (copy == null) return VK_NULL_HANDLE;
        return view(copy, format, Math.min(size / format.texelBytes(), maxTexels()));
    }

    private static Copy current(VkGlBuffer buffer, int size) {
        int frames = Renderer.getFramesNum(), frame = Renderer.getCurrentFrame();
        long serial = Renderer.getInstance().getSubmissionSerial();
        Copy[] copies = COPIES.get(buffer);
        if (copies == null || copies.length != frames) {
            if (copies != null) for (Copy copy : copies) retire(copy);
            copies = new Copy[frames];
            COPIES.put(buffer, copies);
        }
        Copy copy = copies[frame];
        long generation = buffer.contentGeneration();
        if (copy == null || copy.generation != generation) {
            ByteBuffer source = buffer.vertexView(0, size);
            if (source == null) return null; // vertexView recorded the error
            if (copy != null && (copy.usedSerial == serial || copy.size != size)) {
                // Read by a draw already recorded this frame (or the wrong size): keep it for that draw.
                retire(copy);
                copy = null;
            }
            if (copy == null) {
                Buffer allocation = new Buffer(VK_BUFFER_USAGE_UNIFORM_TEXEL_BUFFER_BIT, MemoryTypes.HOST_MEM);
                allocation.createBuffer(size);
                copy = new Copy(allocation, size);
                copies[frame] = copy;
            }
            MemoryUtil.memCopy(MemoryUtil.memAddress(source), copy.buffer.getDataPtr(), size);
            copy.generation = generation;
        }
        copy.usedSerial = serial;
        return copy;
    }

    private static Copy empty() {
        if (empty == null) {
            Buffer allocation = new Buffer(VK_BUFFER_USAGE_UNIFORM_TEXEL_BUFFER_BIT, MemoryTypes.HOST_MEM);
            allocation.createBuffer(16); // one texel of the widest format
            MemoryUtil.memSet(allocation.getDataPtr(), 0, 16);
            empty = new Copy(allocation, 16);
        }
        return empty;
    }

    private static long view(Copy copy, Format format, long texels) {
        Long existing = copy.views.get(format.vk());
        if (existing != null) return existing;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferViewCreateInfo info = VkBufferViewCreateInfo.calloc(stack)
                    .sType$Default()
                    .buffer(copy.buffer.getId())
                    .format(format.vk())
                    .offset(0)
                    .range(texels * format.texelBytes());
            LongBuffer view = stack.mallocLong(1);
            int result = vkCreateBufferView(DeviceManager.vkDevice, info, null, view);
            if (result != VK_SUCCESS) throw new IllegalStateException("vkCreateBufferView failed: " + result);
            copy.views.put(format.vk(), view.get(0));
            return view.get(0);
        }
    }

    // ---- Lifetime --------------------------------------------------------------------------------------------

    private static void detach(Attachment previous) {
        if (previous == null || previous.buffer == null) return;
        VkGlBuffer buffer = previous.buffer;
        boolean stillAttached = ATTACHED.values().stream().anyMatch(attachment -> attachment.buffer == buffer);
        if (!stillAttached) {
            Copy[] copies = COPIES.remove(buffer);
            if (copies != null) for (Copy copy : copies) retire(copy);
        }
        buffer.releaseVertexReference();
    }

    /** Frees a copy and its views once the frames that may have recorded draws with them have completed. */
    private static void retire(Copy copy) {
        if (copy == null) return;
        long[] views = copy.views.values().stream().mapToLong(Long::longValue).toArray();
        copy.views.clear();
        if (views.length > 0) MemoryManager.getInstance().addFrameOp(() -> {
            for (long view : views) vkDestroyBufferView(DeviceManager.vkDevice, view, null);
        });
        copy.buffer.scheduleFree();
    }

    private static void requireSupported(Format format) {
        if (DeviceManager.physicalDevice == null) return;
        boolean supported = FORMAT_SUPPORT.computeIfAbsent(format.vk(), vk -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkFormatProperties properties = VkFormatProperties.calloc(stack);
                vkGetPhysicalDeviceFormatProperties(DeviceManager.physicalDevice, vk, properties);
                return (properties.bufferFeatures() & VK_FORMAT_FEATURE_UNIFORM_TEXEL_BUFFER_BIT) != 0;
            }
        });
        if (!supported) throw new UnsupportedOperationException("glTexBuffer: internal format 0x"
                + Integer.toHexString(format.gl()) + " (VkFormat " + format.vk()
                + ") is not usable as a uniform texel buffer on this device");
    }

    /** Device teardown: every copy and view is freed immediately (the device is idle). */
    public static void destroy() {
        for (Copy[] copies : COPIES.values()) for (Copy copy : copies) destroyNow(copy);
        COPIES.clear();
        destroyNow(empty);
        empty = null;
        FORMAT_SUPPORT.clear();
        if (!ATTACHED.isEmpty()) Initializer.LOGGER.debug("GL buffer textures still attached at shutdown: {}", ATTACHED.size());
    }

    private static void destroyNow(Copy copy) {
        if (copy == null) return;
        for (long view : copy.views.values()) vkDestroyBufferView(DeviceManager.vkDevice, view, null);
        copy.views.clear();
        copy.buffer.scheduleFree();
    }
}
