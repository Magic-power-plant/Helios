package net.vulkanmod.gpu;

import java.util.Map;
import java.util.Objects;

/** Immutable arguments for one compute dispatch. */
public record ComputeDispatch(
        ComputePipeline pipeline,
        int groupsX,
        int groupsY,
        int groupsZ,
        Map<String, UniformValue> uniforms,
        Map<String, GpuTextureView> samplers,
        Map<String, GpuBufferSlice> storageBuffers,
        Map<String, GpuTextureView> storageImages
) {
    public ComputeDispatch {
        Objects.requireNonNull(pipeline, "pipeline");
        uniforms = Map.copyOf(uniforms);
        samplers = Map.copyOf(samplers);
        storageBuffers = Map.copyOf(storageBuffers);
        storageImages = Map.copyOf(storageImages);
    }
}
