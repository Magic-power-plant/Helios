package net.vulkanmod.gpu.backend;

import net.minecraft.server.packs.resources.ResourceProvider;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.TextureFormat;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.function.Supplier;

/** What a rendering engine implements to back {@link net.vulkanmod.gpu.GpuDevice}. Arguments are pre-validated. */
public interface GpuDeviceBackend {
    String getBackendName();

    net.vulkanmod.gpu.GpuDeviceInfo getDeviceInfo();

    CommandEncoderBackend createCommandEncoder();

    void reloadShaders(ResourceProvider resources);

    boolean preparePipeline(RenderPipeline pipeline);

    void discardPipeline(RenderPipeline pipeline);

    boolean supportsTexture(TextureFormat format, int usage, int width, int height, int mipLevels);

    GpuTexture createTexture(String label, int usage, TextureFormat format, int width, int height, int mipLevels);

    boolean supportsDebugGroups();

    boolean supportsStorageBuffers();

    boolean supportsIndependentSamplers();

    /** Maximum number of simultaneous colour attachments supported by this backend. */
    int maxColorAttachments();

    long storageBufferOffsetAlignment();

    /** Starts a native debug label and returns its matching end action. */
    Runnable beginDebugGroup(String label);

    GpuBuffer createBuffer(@Nullable Supplier<String> label, int usage, ByteBuffer data);

    /** Tightly packed rows in the destination texture format. */
    /** {@code rowLength}: pixels from one source row to the next, at least {@code width}. */
    void writeToTexture(GpuTexture texture, ByteBuffer pixels, int mipLevel, int x, int y, int width, int height,
                        int rowLength);

    /** Blocking readback of tightly packed rows into {@code destination}. */
    void readTexture(GpuTexture source, int mipLevel, int x, int y, int width, int height, ByteBuffer destination);

    void copyTextureToTexture(GpuTexture source, GpuTexture destination, int sourceMipLevel, int destinationMipLevel,
                              int srcX, int srcY, int dstX, int dstY, int width, int height);

    void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable onDone,
                             Runnable onCancel, int mipLevel, int x, int y, int width, int height);

    /** Draws recorded before the write must keep seeing the previous contents. */
    void writeToBuffer(GpuBuffer buffer, long offset, ByteBuffer data);

    /** Frees what the backend created on its own (framebuffers, render passes, vertex arrays). */
    void close();
}
