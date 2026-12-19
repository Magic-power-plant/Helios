package net.vulkanmod.shaderpack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;

public final class ShaderPackEntry {
    private final String name;
    private final Path path;

    public ShaderPackEntry(String name, Path path) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Shaderpack name must not be blank");
        }
        this.name = name;
        this.path = Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
    }

    public String name() {
        return name;
    }

    public Path path() {
        return path;
    }

    public boolean isDirectory() {
        return Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
    }

    public PackSource open() throws IOException {
        return PackSource.open(path);
    }

    @Override
    public String toString() {
        return name;
    }
}
