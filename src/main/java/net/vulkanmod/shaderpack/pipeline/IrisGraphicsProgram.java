package net.vulkanmod.shaderpack.pipeline;

import net.vulkanmod.shaderpack.ShaderPackProgram;

import java.util.List;
import java.util.Objects;

public record IrisGraphicsProgram(ShaderPackProgram program, List<Integer> drawBuffers) {
    public IrisGraphicsProgram {
        Objects.requireNonNull(program, "program");
        drawBuffers = List.copyOf(drawBuffers);
    }
}
