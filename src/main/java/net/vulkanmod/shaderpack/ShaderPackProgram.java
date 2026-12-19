package net.vulkanmod.shaderpack;

import java.util.Objects;

public final class ShaderPackProgram {
    private final String name;
    private final String vertexPath;
    private final String fragmentPath;
    private final boolean enabled;

    public ShaderPackProgram(String name, String vertexPath, String fragmentPath, boolean enabled) {
        this.name = Objects.requireNonNull(name, "name");
        this.vertexPath = Objects.requireNonNull(vertexPath, "vertexPath");
        this.fragmentPath = Objects.requireNonNull(fragmentPath, "fragmentPath");
        this.enabled = enabled;
    }

    public String name() {
        return name;
    }

    public String vertexPath() {
        return vertexPath;
    }

    public String fragmentPath() {
        return fragmentPath;
    }

    public boolean enabled() {
        return enabled;
    }

    @Override
    public String toString() {
        return name;
    }
}
