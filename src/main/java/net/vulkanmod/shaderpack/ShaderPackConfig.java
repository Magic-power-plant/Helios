package net.vulkanmod.shaderpack;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

public final class ShaderPackConfig {
    public static final String FILE_NAME = "helios-shaderpacks.properties";
    private static final String OPTION_PREFIX = "option.";

    private final boolean enabled;
    private final String pack;
    private final Map<String, String> options;
    private final String profile;
    private final String screen;

    public ShaderPackConfig() {
        this(true, "", Map.of());
    }

    public ShaderPackConfig(boolean enabled, String pack, Map<String, String> options) {
        this(enabled, pack, options, "", "");
    }

    public ShaderPackConfig(boolean enabled, String pack, Map<String, String> options,
                            String profile, String screen) {
        this.enabled = enabled;
        this.pack = Objects.requireNonNull(pack, "pack");
        this.options = Map.copyOf(validateOptions(options));
        this.profile = normalizeSelection(profile);
        this.screen = normalizeSelection(screen);
    }

    public static ShaderPackConfig load(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        if (!Files.exists(path)) {
            return new ShaderPackConfig();
        }

        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }

        Map<String, String> options = new LinkedHashMap<>();
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith(OPTION_PREFIX)) {
                String name = key.substring(OPTION_PREFIX.length());
                if (!name.isBlank()) {
                    options.put(name, properties.getProperty(key));
                }
            }
        }
        return new ShaderPackConfig(
                Boolean.parseBoolean(properties.getProperty("enabled", "true")),
                properties.getProperty("pack", ""),
                options,
                properties.getProperty("profile", ""),
                properties.getProperty("screen", ""));
    }

    public void save(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        Properties properties = new Properties();
        properties.setProperty("enabled", Boolean.toString(enabled));
        properties.setProperty("pack", pack);
        properties.setProperty("profile", profile);
        properties.setProperty("screen", screen);
        options.forEach((name, value) -> properties.setProperty(OPTION_PREFIX + name, value));
        Path temporary = Files.createTempFile(parent, path.getFileName().toString(), ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                properties.store(writer, "Helios shaderpack configuration");
            }
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public String pack() {
        return pack;
    }

    public Map<String, String> options() {
        return options;
    }

    public String profile() {
        return profile;
    }

    public String screen() {
        return screen;
    }

    private static String normalizeSelection(String value) {
        return value == null ? "" : value;
    }

    private static Map<String, String> validateOptions(Map<String, String> options) {
        Objects.requireNonNull(options, "options");
        Map<String, String> copy = new LinkedHashMap<>();
        options.forEach((name, value) -> {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Option name must not be blank");
            }
            copy.put(name, Objects.requireNonNull(value, "option value"));
        });
        return copy;
    }
}
