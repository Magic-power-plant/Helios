package net.vulkanmod.shaderpack;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

public final class ShaderPackRepository {
    private final Path directory;
    private final List<ShaderPackEntry> entries;

    public ShaderPackRepository(Path directory) throws IOException {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
        this.entries = scan();
    }

    public List<ShaderPackEntry> entries() {
        return entries;
    }

    public ShaderPackEntry resolve(String name) {
        Objects.requireNonNull(name, "name");
        for (ShaderPackEntry entry : entries) {
            if (entry.name().equals(name)) {
                return entry;
            }
        }
        for (ShaderPackEntry entry : entries) {
            if (entry.name().equalsIgnoreCase(name)) {
                return entry;
            }
        }
        return null;
    }

    public Optional<ShaderPackEntry> find(String name) {
        return Optional.ofNullable(resolve(name));
    }

    public Path directory() {
        return directory;
    }

    public List<ShaderPackEntry> scan() throws IOException {
        List<ShaderPackEntry> found = new ArrayList<>();
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return List.copyOf(found);
        }

        try (DirectoryStream<Path> paths = Files.newDirectoryStream(directory)) {
            for (Path path : paths) {
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    found.add(new ShaderPackEntry(path.getFileName().toString(), path));
                } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    String fileName = path.getFileName().toString();
                    if (fileName.length() > 4) {
                        found.add(new ShaderPackEntry(fileName.substring(0, fileName.length() - 4), path));
                    }
                }
            }
        }

        found.sort(Comparator.comparing(ShaderPackEntry::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(ShaderPackEntry::name)
                .thenComparing(entry -> entry.path().toString()));
        return List.copyOf(found);
    }

}
