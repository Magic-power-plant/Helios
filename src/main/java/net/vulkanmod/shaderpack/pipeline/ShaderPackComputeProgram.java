package net.vulkanmod.shaderpack.pipeline;

import java.util.Objects;

public record ShaderPackComputeProgram(
        String name,
        String sourcePath,
        boolean enabled,
        int workGroupsX,
        int workGroupsY,
        int workGroupsZ,
        float workGroupsScaleX,
        float workGroupsScaleY) {
    public ShaderPackComputeProgram {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(sourcePath, "sourcePath");
    }
}
