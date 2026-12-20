package net.vulkanmod.shaderpack;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShaderPackManagerTest {
    @TempDir
    Path temporaryDirectory;

    private Path gameDirectory;
    private Path configDirectory;

    @BeforeEach
    void setUp() throws IOException {
        ShaderPackManager.shutdown();
        gameDirectory = Files.createDirectory(temporaryDirectory.resolve("game"));
        configDirectory = Files.createDirectory(temporaryDirectory.resolve("config"));
        write(gameDirectory.resolve("shaderpacks/TestPack/shaders/gbuffers_terrain.vsh"), """
                #define QUALITY 1
                #include "lib/common.glsl"
                #if QUALITY == 2
                const char* selected = "HIGH";
                #else
                const char* selected = "LOW";
                #endif
                """);
        write(gameDirectory.resolve("shaderpacks/TestPack/shaders/gbuffers_terrain.fsh"), "void main() {}\n");
        write(gameDirectory.resolve("shaderpacks/TestPack/shaders/shaders.properties"), "program.shadow.enabled=false\n");
        write(gameDirectory.resolve("shaderpacks/TestPack/shaders/shadow.vsh"), "const char* shadowSource = \"PACK\";\n");
        write(gameDirectory.resolve("shaderpacks/TestPack/shaders/shadow.fsh"), "void main() {}\n");
        write(gameDirectory.resolve("shaderpacks/TestPack/shaders/lib/common.glsl"), """
                #define QUALITY 1
                const int FROM_PACK = 1;
                """);
        new ShaderPackConfig(true, "TestPack", Map.of("QUALITY", "2"))
                .save(configDirectory.resolve(ShaderPackConfig.FILE_NAME));
    }

    @AfterEach
    void tearDown() {
        ShaderPackManager.shutdown();
    }

    @Test
    void loadsSelectedPackAndPreprocessesPackSourcesBeforeFallback() throws IOException {
        ShaderPackManager.initialize(gameDirectory, configDirectory);
        ShaderPack pack = ShaderPackManager.getActivePack();
        assertEquals("TestPack", pack.name());
        assertEquals(2, pack.programs().size());

        ResourceProvider mustNotBeCalled = location -> {
            throw new AssertionError("Fallback resource provider called for " + location);
        };
        String source = ShaderPackManager.loadSource(mustNotBeCalled,
                ResourceLocation.parse("minecraft:shaders/gbuffers_terrain.vsh"));
        assertTrue(source.contains("HIGH"), source);
        assertFalse(source.contains("LOW"), source);
        assertTrue(source.contains("FROM_PACK"), source);
        assertFalse(source.contains("#include"), source);
    }

    @Test
    void preprocessesFallbackResourcesWithActivePackIncludesAndOptions() throws IOException {
        ShaderPackManager.initialize(gameDirectory, configDirectory);
        ResourceLocation location = ResourceLocation.parse("minecraft:shaders/core/fallback.vsh");
        String fallbackSource = """
                #include "lib/common.glsl"
                #if QUALITY == 2
                const char* selected = "HIGH";
                #else
                const char* selected = "LOW";
                #endif
                """;
        Resource resource = new Resource(null, () -> new ByteArrayInputStream(
                fallbackSource.getBytes(StandardCharsets.UTF_8)));
        ResourceProvider provider = ResourceProvider.fromMap(Map.of(location, resource));

        String source = ShaderPackManager.loadSource(provider, location);
        assertTrue(source.contains("HIGH"), source);
        assertFalse(source.contains("LOW"), source);
        assertTrue(source.contains("FROM_PACK"), source);
    }

    @Test
    void disabledProgramFallsBackToTheNormalResourceStack() throws IOException {
        ShaderPackManager.initialize(gameDirectory, configDirectory);
        ResourceLocation location = ResourceLocation.parse("minecraft:shaders/shadow.vsh");
        Resource resource = new Resource(null, () -> new ByteArrayInputStream(
                "const char* shadowSource = \"FALLBACK\";\n".getBytes(StandardCharsets.UTF_8)));
        ResourceProvider provider = ResourceProvider.fromMap(Map.of(location, resource));

        String source = ShaderPackManager.loadSource(provider, location);
        assertTrue(source.contains("FALLBACK"), source);
        assertFalse(source.contains("PACK"), source);
    }

    @Test
    void failedReplacementKeepsPreviousPackAndDisableClosesIt() throws IOException {
        ShaderPackManager.initialize(gameDirectory, configDirectory);
        ShaderPack previous = ShaderPackManager.getActivePack();

        new ShaderPackConfig(true, "Missing", Map.of())
                .save(configDirectory.resolve(ShaderPackConfig.FILE_NAME));
        ShaderPackManager.reload();
        assertSame(previous, ShaderPackManager.getActivePack());

        new ShaderPackConfig(false, "", Map.of())
                .save(configDirectory.resolve(ShaderPackConfig.FILE_NAME));
        ShaderPackManager.reload();
        assertNull(ShaderPackManager.getActivePack());
    }

    @Test
    void selectedProfileSuppliesOptionsWithoutRequiringDuplicatedOverrides() throws IOException {
        write(gameDirectory.resolve("shaderpacks/TestPack/shaders/shaders.properties"),
                "program.shadow.enabled=false\nprofile.HIGH=QUALITY=2\n");
        new ShaderPackConfig(true, "TestPack", Map.of(), "HIGH", "")
                .save(configDirectory.resolve(ShaderPackConfig.FILE_NAME));

        ShaderPackManager.initialize(gameDirectory, configDirectory);
        ResourceProvider mustNotBeCalled = location -> {
            throw new AssertionError("Fallback resource provider called for " + location);
        };
        String source = ShaderPackManager.loadSource(mustNotBeCalled,
                ResourceLocation.parse("minecraft:shaders/gbuffers_terrain.vsh"));
        assertTrue(source.contains("HIGH"), source);
        assertFalse(source.contains("LOW"), source);
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
