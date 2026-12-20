package net.vulkanmod.shaderpack.pipeline;

import net.vulkanmod.shaderpack.ShaderPack;
import net.vulkanmod.shaderpack.ShaderPackEntry;
import net.vulkanmod.shaderpack.ShaderPackProgram;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisPipelineDimensionTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void modelSelectsDimensionProgramSetsWithRootFallbacks() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("DimensionPipeline");
        pair(packDirectory, "shaders/gbuffers_basic", "void main() {}");
        pair(packDirectory, "shaders/gbuffers_textured", "void main() {}");
        pair(packDirectory, "shaders/gbuffers_terrain", "/* DRAWBUFFERS:0 */\nvoid main() {}");
        compute(packDirectory, "shaders/setup", "const ivec3 workGroups = ivec3(1, 1, 1);");
        pair(packDirectory, "shaders/world0/gbuffers_terrain", "/* DRAWBUFFERS:2 */\nvoid main() {}");
        pair(packDirectory, "shaders/world0/gbuffers_entities", "void main() {}");
        pair(packDirectory, "shaders/world0/deferred", "/* DRAWBUFFERS:4 */\nvoid main() {}");
        compute(packDirectory, "shaders/world0/setup", "const ivec3 workGroups = ivec3(8, 4, 2);");
        compute(packDirectory, "shaders/world0/setup_a", "void main() {}");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("DimensionPipeline", packDirectory), Map.of())) {
            IrisPipelineModel root = IrisPipelineModel.load(pack);
            assertEquals("shaders/gbuffers_terrain.fsh",
                    root.resolveGraphics(IrisProgramId.Terrain).orElseThrow().program().fragmentPath());
            assertEquals("gbuffers_textured",
                    root.resolveGraphics(IrisProgramId.Entities).orElseThrow().program().name());
            assertFalse(root.passes().stream().anyMatch(pass -> pass.name().equals("deferred")));
            assertEquals(List.of("setup"), root.setupPrograms().stream().map(ShaderPackComputeProgram::name).toList());
            assertEquals(1, root.setupPrograms().get(0).workGroupsX());

            IrisPipelineModel overworld = IrisPipelineModel.load(pack, ShaderPack.DimensionScope.OVERWORLD);
            ShaderPackProgram terrain = overworld.resolveGraphics(IrisProgramId.Terrain).orElseThrow().program();
            assertEquals("shaders/world0/gbuffers_terrain.fsh", terrain.fragmentPath());
            assertEquals(List.of(2), overworld.resolveGraphics(IrisProgramId.Terrain)
                    .orElseThrow().drawBuffers());
            assertEquals("shaders/gbuffers_basic.vsh", overworld.resolveGraphics(IrisProgramId.Line)
                    .orElseThrow().program().vertexPath());
            assertEquals("gbuffers_entities",
                    overworld.resolveGraphics(IrisProgramId.Entities).orElseThrow().program().name());
            assertTrue(overworld.passes().stream().anyMatch(pass -> pass.name().equals("deferred")));
            assertEquals(List.of("setup", "setup_a"), overworld.setupPrograms().stream()
                    .map(ShaderPackComputeProgram::name).toList());
            assertEquals(8, overworld.setupPrograms().get(0).workGroupsX());
            assertEquals("shaders/world0/setup.csh", overworld.setupPrograms().get(0).sourcePath());
            assertTrue(overworld.usedBufferNames().contains("colortex4"));
            assertTrue(overworld.shaderPackView().readRaw("shaders/gbuffers_terrain.fsh")
                    .contains("DRAWBUFFERS:2"));
        }
    }

    private static void pair(Path packDirectory, String shaderPath, String fragment) throws IOException {
        write(packDirectory.resolve(shaderPath + ".vsh"), "void main() {}");
        write(packDirectory.resolve(shaderPath + ".fsh"), fragment);
    }

    private static void compute(Path packDirectory, String shaderPath, String source) throws IOException {
        write(packDirectory.resolve(shaderPath + ".csh"), source);
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
