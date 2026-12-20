package net.vulkanmod.render.shaderpack;

import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuBufferSlice;
import net.vulkanmod.gpu.RenderPass;
import net.vulkanmod.gpu.RenderPipeline;

import java.util.Map;
import java.util.Objects;

/**
 * Render-thread-owned source of the storage buffers declared by Iris pipelines.
 * <p>
 * The runtime should own one provider explicitly; implementations must not introduce a global registry. Resolved maps
 * preserve declaration order and are immutable. They can be passed directly to {@code ComputeDispatch.storageBuffers}
 * or bound by name with {@link RenderPass#bindStorageBuffer(String, GpuBufferSlice)}.
 */
public interface IrisBufferProvider extends AutoCloseable {
    /**
     * Resolves every declared block, supplying an implementation-defined fallback for unregistered names.
     *
     * @param declaredNames unique GLSL block names in pipeline binding order
     * @return an immutable map containing exactly the declared names, in the same order
     */
    Map<String, GpuBufferSlice> resolveStorageBuffers(Iterable<String> declaredNames);

    default Map<String, GpuBufferSlice> resolveStorageBuffers(RenderPipeline pipeline) {
        return resolveStorageBuffers(Objects.requireNonNull(pipeline, "pipeline").storageBuffers());
    }

    default Map<String, GpuBufferSlice> resolveStorageBuffers(ComputePipeline pipeline) {
        return resolveStorageBuffers(Objects.requireNonNull(pipeline, "pipeline").storageBuffers());
    }

    /** Resolves and binds all storage blocks declared by a graphics pipeline. */
    default void bindStorageBuffers(RenderPass pass, RenderPipeline pipeline) {
        Objects.requireNonNull(pass, "pass");
        resolveStorageBuffers(pipeline).forEach(pass::bindStorageBuffer);
    }

    /**
     * Registers or replaces a caller-owned buffer range. The provider must not close registered buffers; the caller
     * must keep them alive until GPU work that used them has completed.
     */
    void register(String name, GpuBufferSlice slice);

    /** Registers a whole caller-owned buffer. */
    default void register(String name, GpuBuffer buffer) {
        Objects.requireNonNull(buffer, "buffer");
        register(name, buffer.slice(0, buffer.size()));
    }

    /** Removes a registration; subsequent resolution uses the provider's fallback for that name. */
    void unregister(String name);

    boolean isClosed();

    /** Releases provider-owned resources, but never buffers supplied through {@link #register(String, GpuBufferSlice)}. */
    @Override
    void close();
}
