package net.vulkanmod.gpu.backend;

import org.jetbrains.annotations.Nullable;
import java.nio.ByteBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.GpuSampler;
import net.vulkanmod.gpu.RenderPipeline;

public interface RenderPassBackend {
    void enableScissor(int x, int y, int width, int height);

    void disableScissor();

    void setPipeline(RenderPipeline pipeline);

    void setVertexBuffer(GpuBuffer buffer);

    /** {@code view == null} clears the override for that sampler. */
    void bindTexture(int samplerIndex, GpuTextureView view, GpuSampler sampler);

    /** The shader values are resolved by the facade; a backend must not leave them in shared state. */
    void draw(int firstVertex, int vertexCount, int instanceCount, DrawUniforms uniforms);

    void setIndexBuffer(GpuBuffer buffer, VertexFormat.IndexType indexType);

    void drawIndexed(int baseVertex, int firstIndex, int indexCount, int instanceCount, DrawUniforms uniforms);

    /**
     * Draws vertex (and optional index) data that is consumed before returning. {@code indices == null} uses
     * indices generated for the pipeline's mode.
     */
    void drawStreamed(ByteBuffer vertices, int vertexCount, @Nullable ByteBuffer indices,
                      VertexFormat.IndexType indexType, int indexCount, DrawUniforms uniforms);

    void close();
}
