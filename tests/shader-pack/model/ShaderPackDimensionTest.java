package net.vulkanmod.shaderpack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShaderPackDimensionTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void mapsMinecraftDimensionIdsToIrisDirectories() {
        assertEquals(Optional.of(ShaderPack.DimensionScope.OVERWORLD),
                ShaderPack.DimensionScope.fromDimensionId("minecraft:overworld"));
        assertEquals(Optional.of(ShaderPack.DimensionScope.NETHER),
                ShaderPack.DimensionScope.fromDimensionId("minecraft:the_nether"));
        assertEquals(Optional.of(ShaderPack.DimensionScope.END),
                ShaderPack.DimensionScope.fromDimensionId("minecraft:the_end"));
        assertEquals("world0", ShaderPack.DimensionScope.OVERWORLD.directoryName());
        assertEquals("world-1", ShaderPack.DimensionScope.NETHER.directoryName());
        assertEquals("world1", ShaderPack.DimensionScope.END.directoryName());
        assertTrue(ShaderPack.DimensionScope.fromDimensionId("example:custom").isEmpty());
        assertTrue(ShaderPack.DimensionScope.fromDimensionId(null).isEmpty());
    }

    @Test
    void dimensionProgramsOverrideRootFallBackAndDiscoverDimensionOnlyPrograms() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("Dimensions");
        pair(packDirectory, "shaders/gbuffers_terrain", "ROOT_TERRAIN");
        pair(packDirectory, "shaders/gbuffers_basic", "ROOT_BASIC");
        pair(packDirectory, "shaders/world0/gbuffers_terrain", "OVERWORLD_TERRAIN");
        pair(packDirectory, "shaders/world-1/gbuffers_terrain", "NETHER_TERRAIN");
        pair(packDirectory, "shaders/world1/gbuffers_entities", "END_ONLY_ENTITIES");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("Dimensions", packDirectory), Map.of())) {
            ShaderPack.View root = pack.view(null);
            assertTrue(root.dimensionScope().isEmpty());
            assertEquals("shaders/gbuffers_terrain.vsh", root.program("gbuffers_terrain").vertexPath());
            assertNull(root.program("gbuffers_entities"));
            assertNull(pack.program("gbuffers_entities"));

            ShaderPack.View overworld = pack.view(ShaderPack.DimensionScope.OVERWORLD);
            assertEquals(Optional.of(ShaderPack.DimensionScope.OVERWORLD), overworld.dimensionScope());
            assertEquals("shaders/world0/gbuffers_terrain.vsh",
                    overworld.program("gbuffers_terrain").vertexPath());
            assertEquals("shaders/world0/gbuffers_terrain.fsh",
                    overworld.program("gbuffers_terrain").fragmentPath());
            assertTrue(overworld.read(overworld.program("gbuffers_terrain").vertexPath())
                    .contains("OVERWORLD_TERRAIN"));
            assertFalse(overworld.read(overworld.program("gbuffers_terrain").vertexPath())
                    .contains("ROOT_TERRAIN"));
            assertEquals("shaders/gbuffers_basic.vsh", overworld.program("gbuffers_basic").vertexPath());

            ShaderPack.View nether = pack.view(ShaderPack.DimensionScope.NETHER);
            assertEquals("shaders/world-1/gbuffers_terrain.vsh",
                    nether.program("gbuffers_terrain").vertexPath());
            assertTrue(nether.read(nether.program("gbuffers_terrain").vertexPath()).contains("NETHER_TERRAIN"));

            ShaderPack.View end = pack.view(ShaderPack.DimensionScope.END);
            assertEquals("shaders/world1/gbuffers_entities.vsh", end.program("gbuffers_entities").vertexPath());
            assertTrue(end.read(end.program("gbuffers_entities").vertexPath()).contains("END_ONLY_ENTITIES"));
            assertEquals("shaders/gbuffers_terrain.vsh", end.program("gbuffers_terrain").vertexPath());
        }
    }

    @Test
    void rootResourcePathsResolveToDimensionFilesForViewReads() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("ResourcePaths");
        pair(packDirectory, "shaders/gbuffers_terrain", "ROOT_TERRAIN");
        pair(packDirectory, "shaders/gbuffers_basic", "ROOT_BASIC");
        pair(packDirectory, "shaders/world0/gbuffers_terrain", "OVERWORLD_TERRAIN");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("ResourcePaths", packDirectory), Map.of())) {
            ShaderPack.View overworld = pack.view(ShaderPack.DimensionScope.OVERWORLD);
            assertEquals("shaders/world0/gbuffers_terrain.vsh",
                    overworld.resolveResourcePath("shaders/gbuffers_terrain.vsh"));
            assertEquals("shaders/gbuffers_basic.vsh",
                    overworld.resolveResourcePath("shaders/gbuffers_basic.vsh"));
            assertEquals("shaders/world0/gbuffers_terrain.vsh",
                    overworld.resolveResourcePath("shaders/world0/gbuffers_terrain.vsh"));
            assertTrue(overworld.read("shaders/gbuffers_terrain.vsh").contains("OVERWORLD_TERRAIN"));
            assertTrue(overworld.readRaw("shaders/gbuffers_terrain.vsh").contains("OVERWORLD_TERRAIN"));
            assertFalse(overworld.read("shaders/gbuffers_terrain.vsh").contains("ROOT_TERRAIN"));

            ShaderPack.View root = pack.view(null);
            assertEquals("shaders/gbuffers_terrain.vsh",
                    root.resolveResourcePath("shaders/gbuffers_terrain.vsh"));
            assertTrue(root.read("shaders/gbuffers_terrain.vsh").contains("ROOT_TERRAIN"));
        }
    }

    @Test
    void dimensionIncludesPreferDimensionDirectoryThenFallBackToRoot() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("DimensionIncludes");
        write(packDirectory.resolve("shaders/gbuffers_terrain.vsh"), """
                #include "lib/common.glsl"
                #include "shared/root.glsl"
                #include "/lib/absolute.glsl"
                """);
        write(packDirectory.resolve("shaders/gbuffers_terrain.fsh"), "void main() {}");
        write(packDirectory.resolve("shaders/world0/gbuffers_terrain.vsh"), """
                #include "lib/common.glsl"
                #include "shared/root.glsl"
                #include "/lib/absolute.glsl"
                """);
        write(packDirectory.resolve("shaders/world0/gbuffers_terrain.fsh"), "void main() {}");
        write(packDirectory.resolve("shaders/lib/common.glsl"), "const int ROOT_COMMON = 1;");
        write(packDirectory.resolve("shaders/world0/lib/common.glsl"), """
                #include "nested/local.glsl"
                const int DIMENSION_COMMON = 1;
                """);
        write(packDirectory.resolve("shaders/world0/lib/nested/local.glsl"), "const int LOCAL_INCLUDE = 1;");
        write(packDirectory.resolve("shaders/shared/root.glsl"), "const int ROOT_FALLBACK = 1;");
        write(packDirectory.resolve("shaders/lib/absolute.glsl"), "const int ABSOLUTE_INCLUDE = 1;");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("DimensionIncludes", packDirectory), Map.of())) {
            ShaderPack.View overworld = pack.view(ShaderPack.DimensionScope.OVERWORLD);
            String dimensionSource = overworld.read(overworld.program("gbuffers_terrain").vertexPath());
            assertTrue(dimensionSource.contains("DIMENSION_COMMON"), dimensionSource);
            assertTrue(dimensionSource.contains("LOCAL_INCLUDE"), dimensionSource);
            assertTrue(dimensionSource.contains("ROOT_FALLBACK"), dimensionSource);
            assertTrue(dimensionSource.contains("ABSOLUTE_INCLUDE"), dimensionSource);
            assertFalse(dimensionSource.contains("ROOT_COMMON"), dimensionSource);
            assertFalse(dimensionSource.contains("#include"), dimensionSource);

            String rootSource = pack.read(pack.program("gbuffers_terrain").vertexPath());
            assertTrue(rootSource.contains("ROOT_COMMON"), rootSource);
            assertFalse(rootSource.contains("DIMENSION_COMMON"), rootSource);
        }
    }

    private static void pair(Path packDirectory, String shaderPath, String marker) throws IOException {
        write(packDirectory.resolve(shaderPath + ".vsh"), "const int " + marker + " = 1;");
        write(packDirectory.resolve(shaderPath + ".fsh"), "void main() {}");
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
