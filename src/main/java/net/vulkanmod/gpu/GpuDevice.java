package net.vulkanmod.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.gpu.backend.GpuDeviceBackend;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Entry point of the backend-neutral GPU API. The backend follows the cold backend switch and is fixed for the
 * session; call {@link #get()} on the render thread once the renderer is initialised.
 */
public final class GpuDevice {
    private static GpuDevice instance;
    private static volatile GpuDeviceInfo deviceInfo;

    private final GpuDeviceBackend backend;

    private GpuDevice(GpuDeviceBackend backend) {
        this.backend = backend;
    }

    /** Queries metadata on the render thread without constructing a resource backend. */
    public static GpuDeviceInfo getDeviceInfo() {
        if (deviceInfo == null) {
            RenderSystem.assertOnRenderThread();
            deviceInfo = instance != null ? instance.backend.getDeviceInfo()
                    : BackendSelection.isVulkan()
                    ? net.vulkanmod.gpu.vulkan.VkDeviceBackend.readDeviceInfo()
                    : net.vulkanmod.gpu.opengl.GlDeviceBackend.readDeviceInfo();
        }
        return deviceInfo;
    }

    /** Does not initialise a device or query a context; early compatibility queries can remain empty. */
    public static @Nullable GpuDeviceInfo getDeviceInfoIfInitialized() {
        return deviceInfo;
    }

    public static GpuDevice get() {
        RenderSystem.assertOnRenderThread();
        if (instance == null) {
            instance = new GpuDevice(BackendSelection.isVulkan()
                    ? new net.vulkanmod.gpu.vulkan.VkDeviceBackend()
                    : new net.vulkanmod.gpu.opengl.GlDeviceBackend());
        }
        return instance;
    }

    /**
     * Releases the backend's own objects at renderer shutdown. Textures and buffers belong to whoever created
     * them and should be closed by them before this.
     */
    public static void shutdown() {
        GpuDevice previous = instance;
        instance = null;
        try {
            if (previous != null) {
                previous.backend.close();
            }
        } finally {
            LegacyPipelines.clearAll();
        }
        // Keep immutable metadata for compatibility queries during the remaining shutdown callbacks.
    }

    public static void registerShaderReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> {
            LegacyPipelines.clear();
            if (instance != null) {
                RenderSystem.assertOnRenderThread();
                instance.backend.reloadShaders(resources);
            }
        });
    }

    /** Compiles a custom pipeline before a caller starts work that needs it; legacy pipelines need no preparation. */
    public boolean preparePipeline(RenderPipeline pipeline) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(pipeline, "pipeline");
        return !pipeline.isCustom() || this.backend.preparePipeline(pipeline);
    }

    /** Releases a custom pipeline if it was compiled by the current device. */
    public static void discardPipeline(RenderPipeline pipeline) {
        if (instance != null && pipeline.isCustom()) {
            RenderSystem.assertOnRenderThread();
            instance.backend.discardPipeline(pipeline);
        }
    }

    /** Compiles a custom compute pipeline before a caller starts work that needs it. */
    public boolean prepareComputePipeline(ComputePipeline pipeline) {
        RenderSystem.assertOnRenderThread();
        Objects.requireNonNull(pipeline, "pipeline");
        return this.backend.prepareComputePipeline(pipeline);
    }

    /** Releases a custom compute pipeline if it was compiled by the current device. */
    public static void discardComputePipeline(ComputePipeline pipeline) {
        if (instance != null) {
            RenderSystem.assertOnRenderThread();
            instance.backend.discardComputePipeline(pipeline);
        }
    }

    public String getBackendName() {
        return this.backend.getBackendName();
    }

    public CommandEncoder createCommandEncoder() {
        return new CommandEncoder(this.backend, this.backend.createCommandEncoder());
    }

    public GpuTexture createTexture(@Nullable String label, int usage, TextureFormat format, int width, int height) {
        return this.createTexture(label, usage, format, width, height, 1);
    }

    public GpuTexture createTexture(@Nullable String label, int usage, TextureFormat format,
                                    int width, int height, int mipLevels) {
        return this.createTexture(label, usage, format, width, height, mipLevels, 1);
    }

    public GpuTexture createTexture(@Nullable String label, int usage, TextureFormat format,
                                     int width, int height, int mipLevels, int sampleCount) {
        Objects.requireNonNull(format, "format");
        if (usage == 0) {
            throw new IllegalArgumentException("Texture usage must not be empty");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Texture size must be positive: " + width + "x" + height);
        }
        int maxLevels = Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(width, height));
        if (mipLevels <= 0 || mipLevels > maxLevels) {
            throw new IllegalArgumentException("Expected 1.." + maxLevels + " mip levels, got " + mipLevels);
        }
        if (sampleCount <= 0 || Integer.bitCount(sampleCount) != 1) {
            throw new IllegalArgumentException("Sample count must be a positive power of two: " + sampleCount);
        }
        if (sampleCount > 1 && mipLevels != 1) {
            throw new IllegalArgumentException("Multisample textures require exactly one mip level");
        }
        if (!this.backend.supportsTexture(format, usage, width, height, mipLevels, sampleCount)) {
            throw new IllegalArgumentException(this.getBackendName() + " cannot create " + format + " texture "
                    + width + "x" + height + " with " + mipLevels + " mip levels, " + sampleCount
                    + " samples and usage " + usage);
        }
        return this.backend.createTexture(label != null ? label : "unnamed", usage, format, width, height,
                mipLevels, sampleCount);
    }

    public boolean supportsTexture(TextureFormat format, int usage, int width, int height, int mipLevels,
                                   int sampleCount) {
        return this.backend.supportsTexture(format, usage, width, height, mipLevels, sampleCount);
    }

    public GpuTextureView createTextureView(GpuTexture texture) {
        return this.createTextureView(texture, 0, texture.mipLevels());
    }

    public GpuTextureView createTextureView(GpuTexture texture, int baseMipLevel, int mipLevelCount) {
        return new GpuTextureView(texture, baseMipLevel, mipLevelCount);
    }

    /** Creates an independently bindable sampler description. Native objects are cached by the backend. */
    public GpuSampler createSampler(SamplerDescription description) {
        Objects.requireNonNull(description, "description");
        return new GpuSampler(description);
    }

    /**
     * Whether pipelines may declare storage buffers ({@code layout(std430) buffer} blocks). Always true on Vulkan;
     * OpenGL needs 4.3. Callers using them should keep a path for devices without.
     */
    public boolean supportsStorageBuffers() {
        return this.backend.supportsStorageBuffers();
    }

    public boolean supportsIndependentSamplers() {
        return this.backend.supportsIndependentSamplers();
    }

    /** Number of simultaneous colour attachments accepted by {@link CommandEncoder#createRenderPass}. */
    public int maxColorAttachments() {
        return this.backend.maxColorAttachments();
    }

    /** Minimum offset alignment for storage-buffer ranges, or one when storage buffers are unavailable. */
    public long storageBufferOffsetAlignment() {
        return this.backend.storageBufferOffsetAlignment();
    }

    public boolean supportsDebugGroups() {
        return this.backend.supportsDebugGroups();
    }

    public GpuBuffer createBuffer(@Nullable Supplier<String> label, int usage, ByteBuffer data) {
        if (usage == 0) {
            throw new IllegalArgumentException("Buffer usage must not be empty");
        }
        if ((usage & GpuBuffer.USAGE_MAP_READ) != 0
                && (usage & (GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_STORAGE
                        | GpuBuffer.USAGE_STREAM)) != 0) {
            throw new IllegalArgumentException("USAGE_MAP_READ buffers cannot be used for drawing");
        }
        if ((usage & GpuBuffer.USAGE_STORAGE) != 0 && !this.backend.supportsStorageBuffers()) {
            throw new IllegalArgumentException(this.getBackendName() + " does not support storage buffers");
        }
        if (!data.hasRemaining()) {
            throw new IllegalArgumentException("Buffer data must not be empty");
        }
        return this.backend.createBuffer(label, usage, directBuffer(data));
    }

    /** A zero-filled buffer, typically filled later with {@link CommandEncoder#writeToBuffer}. */
    public GpuBuffer createBuffer(@Nullable Supplier<String> label, int usage, int size) {
        if (size <= 0) {
            throw new IllegalArgumentException("Buffer size must be positive: " + size);
        }
        ByteBuffer zeroes = MemoryUtil.memCalloc(size);
        try {
            return this.createBuffer(label, usage, zeroes);
        } finally {
            MemoryUtil.memFree(zeroes);
        }
    }

    /** Keeps direct inputs unchanged and adapts heap inputs without advancing the caller's buffer. */
    static ByteBuffer directBuffer(ByteBuffer source) {
        Objects.requireNonNull(source, "data");
        if (source.isDirect()) {
            return source;
        }
        ByteBuffer direct = ByteBuffer.allocateDirect(source.remaining()).order(source.order());
        direct.put(source.duplicate());
        direct.flip();
        return direct;
    }
}
