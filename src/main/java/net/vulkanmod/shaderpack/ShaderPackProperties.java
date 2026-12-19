package net.vulkanmod.shaderpack;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;

public final class ShaderPackProperties {
    private static final String PROFILE_PREFIX = "profile.";
    private static final String PROGRAM_PREFIX = "program.";
    private static final String ENABLED_SUFFIX = ".enabled";

    private final Map<String, String> raw;
    private final Map<String, String> profiles;
    private final Map<String, Boolean> programEnabled;

    private ShaderPackProperties(Map<String, String> raw, Map<String, String> profiles,
                                 Map<String, Boolean> programEnabled) {
        this.raw = Map.copyOf(raw);
        this.profiles = Map.copyOf(profiles);
        this.programEnabled = Map.copyOf(programEnabled);
    }

    public static ShaderPackProperties parse(String source) {
        Objects.requireNonNull(source, "source");
        try {
            return load(new StringReader(source));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static ShaderPackProperties load(Reader reader) throws IOException {
        Objects.requireNonNull(reader, "reader");
        Properties properties = new Properties();
        properties.load(reader);

        Map<String, String> raw = new TreeMap<>();
        Map<String, String> profiles = new LinkedHashMap<>();
        Map<String, Boolean> programEnabled = new TreeMap<>();
        for (String key : properties.stringPropertyNames()) {
            String value = properties.getProperty(key);
            raw.put(key, value);
            if (key.startsWith(PROFILE_PREFIX) && key.length() > PROFILE_PREFIX.length()) {
                profiles.put(key.substring(PROFILE_PREFIX.length()), value);
            }
            if (key.startsWith(PROGRAM_PREFIX) && key.endsWith(ENABLED_SUFFIX)) {
                String name = key.substring(PROGRAM_PREFIX.length(),
                        key.length() - ENABLED_SUFFIX.length());
                if (!name.isBlank()) {
                    programEnabled.put(name, Boolean.parseBoolean(value));
                }
            }
        }
        return new ShaderPackProperties(raw, profiles, programEnabled);
    }

    public Map<String, String> raw() {
        return raw;
    }

    public Map<String, String> profiles() {
        return profiles;
    }

    public Map<String, Boolean> programEnabled() {
        return programEnabled;
    }

    public String get(String key) {
        return raw.get(key);
    }

    public String getOrDefault(String key, String defaultValue) {
        return raw.getOrDefault(key, defaultValue);
    }

    public String profile() {
        return raw.get("profile");
    }

    public String profile(String name) {
        return profiles.get(name);
    }

    public boolean programEnabled(String name) {
        return programEnabled.getOrDefault(name, true);
    }
}
