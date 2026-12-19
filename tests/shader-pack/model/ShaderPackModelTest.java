package net.vulkanmod.shaderpack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShaderPackModelTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void configurationRoundTripsRequiredKeys() throws IOException {
        Path path = temporaryDirectory.resolve("config/helios-shaderpacks.properties");
        ShaderPackConfig config = new ShaderPackConfig(false, "Pack = one",
                Map.of("SHADOW_QUALITY", "high=soft", "BLOOM", "true"));

        config.save(path);
        ShaderPackConfig loaded = ShaderPackConfig.load(path);

        assertFalse(loaded.enabled());
        assertEquals("Pack = one", loaded.pack());
        assertEquals(config.options(), loaded.options());
        String saved = Files.readString(path, StandardCharsets.UTF_8);
        assertTrue(saved.contains("enabled=false"));
        assertTrue(saved.contains("option.SHADOW_QUALITY"));
        assertThrows(UnsupportedOperationException.class, () -> loaded.options().put("NEW", "1"));
    }

    @Test
    void missingConfigurationUsesDefaults() throws IOException {
        ShaderPackConfig config = ShaderPackConfig.load(temporaryDirectory.resolve("missing.properties"));
        assertTrue(config.enabled());
        assertEquals("", config.pack());
        assertTrue(config.options().isEmpty());
    }

    @Test
    void propertiesParseRawProfileAndProgramKeys() throws IOException {
        ShaderPackProperties properties = ShaderPackProperties.parse("""
                # shader settings
                profile=HIGH
                profile.HIGH=detailed shadows
                profile.LOW=basic shadows
                program.gbuffers_terrain.enabled=false
                program.shadow.enabled=true
                screen=ACES
                """);

        assertEquals("HIGH", properties.profile());
        assertEquals("detailed shadows", properties.profile("HIGH"));
        assertEquals("basic shadows", properties.profiles().get("LOW"));
        assertEquals("ACES", properties.raw().get("screen"));
        assertFalse(properties.programEnabled("gbuffers_terrain"));
        assertTrue(properties.programEnabled("shadow"));
        assertTrue(properties.programEnabled("unlisted"));
        assertNull(properties.get("missing"));
    }
}
