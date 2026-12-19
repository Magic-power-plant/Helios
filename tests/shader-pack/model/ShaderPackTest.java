package net.vulkanmod.shaderpack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShaderPackTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void discoversProgramsDefaultsPropertiesAndOverrides() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("TestPack");
        write(packDirectory.resolve("shaders/shaders.properties"), """
                profile=HIGH
                profile.HIGH=detailed
                program.shadow.enabled=false
                """);
        write(packDirectory.resolve("shaders/gbuffers_terrain.vsh"), """
                #define QUALITY 1
                const int LEVEL = 3;
                const float EXPOSURE = 0.5;
                const bool BLOOM = true;
                void main() {}
                """);
        write(packDirectory.resolve("shaders/gbuffers_terrain.fsh"), "void main() {}");
        for (String name : List.of("begin", "prepare", "shadow", "deferred", "composite", "final")) {
            pair(packDirectory, name);
        }
        write(packDirectory.resolve("shaders/gbuffers_incomplete.vsh"), "void main() {}");
        pair(packDirectory, "unrelated");
        write(packDirectory.resolve("shaders/compute.csh"), "void main() {}");
        write(packDirectory.resolve("shaders/gbuffers_compute.csh"), "void main() {}");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("TestPack", packDirectory),
                Map.of("QUALITY", "2", "EXTRA", "yes"))) {
            assertEquals("TestPack", pack.name());
            assertEquals(List.of("begin", "composite", "deferred", "final", "gbuffers_terrain",
                    "prepare", "shadow"), pack.programs().stream().map(ShaderPackProgram::name).toList());
            assertFalse(pack.program("shadow").enabled());
            assertNull(pack.program("compute"));
            assertNull(pack.program("unrelated"));
            assertEquals("HIGH", pack.properties().profile());
            assertEquals("detailed", pack.properties().profile("HIGH"));
            assertEquals("2", pack.options().get("QUALITY"));
            assertEquals("3", pack.options().get("LEVEL"));
            assertEquals("0.5", pack.options().get("EXPOSURE"));
            assertEquals("true", pack.options().get("BLOOM"));
            assertEquals("yes", pack.options().get("EXTRA"));
            assertTrue(pack.contains("shaders/gbuffers_terrain.vsh"));
            assertTrue(pack.paths().contains("shaders/shaders.properties"));
        }

        ShaderPackEntry entry = new ShaderPackEntry("TestPack", packDirectory);
        try (ShaderPack overridden = ShaderPack.load(entry, Map.of("LEVEL", "7"))) {
            String source = overridden.read("shaders/gbuffers_terrain.vsh");
            assertTrue(source.contains("const int LEVEL = 7;"), source);
            assertFalse(source.contains("const int LEVEL = 3;"), source);
        }
        try (ShaderPack closed = ShaderPack.load(entry, Map.of())) {
            closed.close();
            assertThrows(IllegalStateException.class, () -> closed.read("shaders/gbuffers_terrain.vsh"));
        }
    }

    @Test
    void preprocessesIncludesAndAppliesOptionOverrides() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("Includes");
        write(packDirectory.resolve("shaders/gbuffers_terrain.vsh"), """
                #version 150
                #define QUALITY 1
                #include "lib/common.glsl"
                #include "/lib/absolute.glsl"
                #include <lib/angle.glsl>
                #if QUALITY == 2
                const char* selected = "HIGH";
                #else
                const char* selected = "LOW";
                #endif
                """);
        write(packDirectory.resolve("shaders/gbuffers_terrain.fsh"), "void main() {}");
        write(packDirectory.resolve("shaders/lib/common.glsl"), """
                #define COMMON 1
                #define QUALITY 1
                #include "nested.glsl"
                """);
        write(packDirectory.resolve("shaders/lib/nested.glsl"), "const int NESTED = 1;");
        write(packDirectory.resolve("shaders/lib/absolute.glsl"), "const int ABSOLUTE = 1;");
        write(packDirectory.resolve("shaders/lib/angle.glsl"), "const int ANGLE = 1;");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("Includes", packDirectory),
                Map.of("QUALITY", "2"))) {
            String source = pack.read("shaders/gbuffers_terrain.vsh");
            assertTrue(source.contains("HIGH"));
            assertFalse(source.contains("LOW"));
            assertTrue(source.contains("NESTED"));
            assertTrue(source.contains("ABSOLUTE"));
            assertTrue(source.contains("ANGLE"));
            assertFalse(source.contains("#include"));
        }
    }

    @Test
    void inactiveAndUnusedDefaultDefinesDoNotLeakIntoPrograms() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("InactiveOptions");
        write(packDirectory.resolve("shaders/gbuffers_terrain.vsh"), """
                #if 0
                #define GHOST 1
                #endif
                #ifdef GHOST
                int ghost;
                #endif
                #ifdef UNUSED
                int unused;
                #endif
                """);
        write(packDirectory.resolve("shaders/gbuffers_terrain.fsh"), "void main() {}");
        write(packDirectory.resolve("shaders/unused.glsl"), "#define UNUSED 1\n");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("InactiveOptions", packDirectory), Map.of())) {
            String source = pack.read("shaders/gbuffers_terrain.vsh");
            assertFalse(source.contains("int ghost;"), source);
            assertFalse(source.contains("int unused;"), source);
        }
    }

    @Test
    void missingIncludesAreReportedByThePreprocessor() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("MissingInclude");
        write(packDirectory.resolve("shaders/gbuffers_terrain.vsh"), "#include \"missing.glsl\"");
        write(packDirectory.resolve("shaders/gbuffers_terrain.fsh"), "void main() {}");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("MissingInclude", packDirectory), Map.of())) {
            IOException failure = assertThrows(IOException.class,
                    () -> pack.read("shaders/gbuffers_terrain.vsh"));
            assertTrue(failure.getMessage().contains("Failed to resolve include"));
            assertTrue(failure.getMessage().contains("missing.glsl"));
        }
    }

    @Test
    void includeCyclesAreReportedByThePreprocessor() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("Cycle");
        write(packDirectory.resolve("shaders/gbuffers_terrain.vsh"), "#include \"lib/a.glsl\"");
        write(packDirectory.resolve("shaders/gbuffers_terrain.fsh"), "void main() {}");
        write(packDirectory.resolve("shaders/lib/a.glsl"), "#include \"b.glsl\"");
        write(packDirectory.resolve("shaders/lib/b.glsl"), "#include \"a.glsl\"");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("Cycle", packDirectory), Map.of())) {
            IOException failure = assertThrows(IOException.class,
                    () -> pack.read("shaders/gbuffers_terrain.vsh"));
            assertTrue(failure.getMessage().contains("Include cycle"));
        }
    }

    @Test
    void loadsNestedZipAndPreprocessesItsIncludes() throws IOException {
        Path zip = temporaryDirectory.resolve("Nested.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(output, "Pack/shaders/shaders.properties", "profile=HIGH\n");
            entry(output, "Pack/shaders/gbuffers_terrain.vsh", """
                    #define QUALITY 1
                    #include "lib/common.glsl"
                    #if QUALITY == 2
                    const char* selected = "HIGH";
                    #else
                    const char* selected = "LOW";
                    #endif
                    """);
            entry(output, "Pack/shaders/gbuffers_terrain.fsh", "void main() {}\n");
            entry(output, "Pack/shaders/lib/common.glsl", "const int FROM_ZIP = 1;\n");
        }

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("Nested", zip), Map.of("QUALITY", "2"))) {
            assertEquals("Pack/shaders/gbuffers_terrain.vsh", pack.program("gbuffers_terrain").vertexPath());
            String source = pack.read("Pack/shaders/gbuffers_terrain.vsh");
            assertTrue(source.contains("FROM_ZIP"));
            assertTrue(source.contains("HIGH"));
            assertFalse(source.contains("LOW"));
        }
    }

    private static void pair(Path packDirectory, String name) throws IOException {
        write(packDirectory.resolve("shaders/" + name + ".vsh"), "void main() {}");
        write(packDirectory.resolve("shaders/" + name + ".fsh"), "void main() {}");
    }

    private static void entry(ZipOutputStream output, String name, String content) throws IOException {
        output.putNextEntry(new ZipEntry(name));
        output.write(content.getBytes(StandardCharsets.UTF_8));
        output.closeEntry();
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
