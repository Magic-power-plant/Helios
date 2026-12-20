package net.vulkanmod.shaderpack.config;

import net.vulkanmod.shaderpack.ShaderPackConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShaderPackConfigTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void roundTripsProfileScreenAndOptions() throws IOException {
        Path file = temporaryDirectory.resolve("config/helios-shaderpacks.properties");
        ShaderPackConfig original = new ShaderPackConfig(false, "Example.zip",
                Map.of("QUALITY", "2", "ENABLED", "true"), "HIGH", "settings");

        original.save(file);
        ShaderPackConfig loaded = ShaderPackConfig.load(file);

        assertEquals(original.enabled(), loaded.enabled());
        assertEquals(original.pack(), loaded.pack());
        assertEquals(original.options(), loaded.options());
        assertEquals("HIGH", loaded.profile());
        assertEquals("settings", loaded.screen());
        try (Stream<Path> files = Files.list(file.getParent())) {
            assertEquals(1L, files.count(), "Saving should not leave temporary files behind");
        }
    }

    @Test
    void loadsLegacyPropertiesWithoutProfileOrScreen() throws IOException {
        Path file = temporaryDirectory.resolve(ShaderPackConfig.FILE_NAME);
        Files.writeString(file, """
                enabled=true
                pack=LegacyPack
                option.QUALITY=1
                option.EXTRA_MACRO=some value
                option.=ignored
                """, StandardCharsets.UTF_8);

        ShaderPackConfig loaded = ShaderPackConfig.load(file);

        assertTrue(loaded.enabled());
        assertEquals("LegacyPack", loaded.pack());
        assertEquals(Map.of("QUALITY", "1", "EXTRA_MACRO", "some value"), loaded.options());
        assertEquals("", loaded.profile());
        assertEquals("", loaded.screen());
    }

    @Test
    void missingFileAndLegacyConstructorUseSafeDefaults() throws IOException {
        ShaderPackConfig missing = ShaderPackConfig.load(temporaryDirectory.resolve("missing.properties"));
        ShaderPackConfig legacy = new ShaderPackConfig(true, "Pack", Map.of());

        assertTrue(missing.enabled());
        assertEquals("", missing.pack());
        assertEquals("", missing.profile());
        assertEquals("", missing.screen());
        assertEquals("", legacy.profile());
        assertEquals("", legacy.screen());
    }

    @Test
    void nullSelectionsAreNormalizedToEmptyStrings() throws IOException {
        Path file = temporaryDirectory.resolve(ShaderPackConfig.FILE_NAME);
        new ShaderPackConfig(true, "Pack", Map.of(), null, null).save(file);

        ShaderPackConfig loaded = ShaderPackConfig.load(file);

        assertEquals("", loaded.profile());
        assertEquals("", loaded.screen());
    }
}
