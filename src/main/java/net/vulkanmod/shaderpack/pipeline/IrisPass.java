package net.vulkanmod.shaderpack.pipeline;

import java.util.List;

public record IrisPass(
        String name,
        IrisGraphicsProgram graphics,
        List<ShaderPackComputeProgram> compute,
        List<Integer> drawBuffers,
        boolean shadow,
        boolean finalPass) {
    public IrisPass {
        name = java.util.Objects.requireNonNull(name, "name");
        compute = List.copyOf(compute);
        drawBuffers = List.copyOf(drawBuffers);
    }
}
