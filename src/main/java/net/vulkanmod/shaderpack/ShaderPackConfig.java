package net.vulkanmod.shaderpack;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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

    public ShaderPackConfig() {
        this(true, "", Map.of());
    }

    public ShaderPackConfig(boolean enabled, String pack, Map<String, String> options) {
        this.enabled = enabled;
        this.pack = Objects.requireNonNull(pack, "pack");
        this.options = Map.copyOf(validateOptions(options));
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
                options);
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
        options.forEach((name, value) -> properties.setProperty(OPTION_PREFIX + name, value));
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            properties.store(writer, "Helios shaderpack configuration");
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
