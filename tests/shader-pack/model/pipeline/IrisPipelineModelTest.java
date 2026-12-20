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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisPipelineModelTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void loadsFallbacksOrderedPassesComputeGapsDirectivesAndBuffers() throws IOException {
        Path packDirectory = temporaryDirectory.resolve("IrisPack");
        write(packDirectory.resolve("shaders/shaders.properties"), """
                program.begin1.enabled=false
                program.prepare.enabled=false
                program.setup1.enabled=false
                program.shadow_a.enabled=false
                size.buffer.colortex2=0.5 0.25
                size.buffer.colortex3.width=0.5 512
                size.buffer.colortex3.height=0.25 256
                size.buffer.gaux1=0.75 0.875
                """);
        pair(packDirectory, "gbuffers_basic", """
                #include "lib/buffers.glsl"
                void main() {}
                """);
        write(packDirectory.resolve("shaders/lib/buffers.glsl"), """
                uniform sampler2D colortex9;
                uniform sampler2D gaux1;
                """);
        pair(packDirectory, "gbuffers_textured", """
                #include "not-resolved.glsl"
                const int colortex2Format = RGBA16F;
                const bool colortex2Clear = false;
                const vec4 colortex2ClearColor = vec4(0.25, 0.5, 0.75, 1.0);
                const bool colortex2MipmapEnabled = true;
                const int gaux1Format = RGBA32F;
                const bool gaux1Clear = false;
                const vec4 gaux1ClearColor = vec4(1.0, 0.0, 0.0, 1.0);
                const bool gaux1MipmapEnabled = true;
                void main() {}
                """);
        pair(packDirectory, "begin", "/* DRAWBUFFERS:02 */\n/* RENDERTARGETS:3, 5 */\nvoid main() {}");
        pair(packDirectory, "begin1", "void main() {}");
        pair(packDirectory, "begin2", "/* RENDERTARGETS:1,2 */\n/* DRAWBUFFERS:67 */\nvoid main() {}");
        pair(packDirectory, "begin10", "void main() {}");
        pair(packDirectory, "shadow", "void main() {}");
        pair(packDirectory, "shadowcomp", "void main() {}");
        pair(packDirectory, "shadowcomp1", "void main() {}");
        pair(packDirectory, "prepare", "void main() {}");
        pair(packDirectory, "deferred", "void main() {}");
        pair(packDirectory, "composite", "void main() {}");
        pair(packDirectory, "final", "/* DRAWBUFFERS:01234567 */\nvoid main() {}");

        compute(packDirectory, "setup", "void main() {}");
        compute(packDirectory, "setup_a", "void main() {}");
        compute(packDirectory, "setup_c", "void main() {}");
        compute(packDirectory, "setup1", "void main() {}");
        compute(packDirectory, "setup2", "void main() {}");
        compute(packDirectory, "begin", """
                const ivec3 workGroups = ivec3(8, 4, 2);
                const vec2 workGroupsRender = vec2(0.5, 0.25);
                void main() {}
                """);
        compute(packDirectory, "begin_a", "void main() {}");
        compute(packDirectory, "begin_b", "void main() {}");
        compute(packDirectory, "begin_d", "void main() {}");
        compute(packDirectory, "shadow", "void main() {}");
        compute(packDirectory, "shadow_a", "void main() {}");
        compute(packDirectory, "shadowcomp1", "void main() {}");
        compute(packDirectory, "deferred", "void main() {}");
        compute(packDirectory, "deferred1", "void main() {}");
        compute(packDirectory, "composite", "void main() {}");
        compute(packDirectory, "final", "void main() {}");
        compute(packDirectory, "unrelated", "void main() {}");

        try (ShaderPack pack = ShaderPack.load(new ShaderPackEntry("IrisPack", packDirectory), Map.of())) {
            assertEquals(List.of("begin", "begin1", "begin2", "begin10"),
                    pack.programs().stream().map(ShaderPackProgram::name)
                            .filter(name -> name.startsWith("begin")).toList());
            assertEquals(List.of("setup", "setup_a", "setup_c", "setup1", "setup2"),
                    pack.computePrograms().stream().map(ShaderPackComputeProgram::name)
                            .filter(name -> name.startsWith("setup")).toList());
            assertNull(pack.program("setup"));
            assertFalse(pack.isPathEnabled("shaders/setup1.csh"));
            assertTrue(pack.readRaw("shaders/gbuffers_textured.fsh").contains("not-resolved.glsl"));

            IrisPipelineModel model = IrisPipelineModel.load(pack);
            assertEquals(List.of("begin", "begin2", "shadow", "shadowcomp", "shadowcomp1",
                    "deferred", "deferred1", "composite", "final"),
                    model.passes().stream().map(IrisPass::name).toList());
            assertEquals(List.of("setup", "setup_a", "setup2"),
                    model.setupPrograms().stream().map(ShaderPackComputeProgram::name).toList());

            IrisPass begin = pass(model, "begin");
            assertEquals(List.of(3, 5), begin.drawBuffers());
            assertEquals(List.of("begin", "begin_a", "begin_b"),
                    begin.compute().stream().map(ShaderPackComputeProgram::name).toList());
            ShaderPackComputeProgram beginCompute = begin.compute().get(0);
            assertEquals(8, beginCompute.workGroupsX());
            assertEquals(4, beginCompute.workGroupsY());
            assertEquals(2, beginCompute.workGroupsZ());
            assertEquals(0.5F, beginCompute.workGroupsScaleX());
            assertEquals(0.25F, beginCompute.workGroupsScaleY());
            assertEquals(List.of(6, 7), pass(model, "begin2").drawBuffers());
            assertEquals(List.of(0), pass(model, "shadow").drawBuffers());
            assertEquals(List.of("shadow"), pass(model, "shadow").compute()
                    .stream().map(ShaderPackComputeProgram::name).toList());
            assertNull(pass(model, "deferred1").graphics());
            assertEquals(List.of("deferred1"), pass(model, "deferred1").compute()
                    .stream().map(ShaderPackComputeProgram::name).toList());
            assertTrue(pass(model, "shadow").shadow());
            assertTrue(pass(model, "shadowcomp1").shadow());
            assertTrue(pass(model, "final").finalPass());
            assertEquals(List.of(0, 1, 2, 3, 4, 5, 6, 7), pass(model, "final").drawBuffers());

            assertEquals("gbuffers_basic", model.resolveGraphics(IrisProgramId.Line)
                    .orElseThrow().program().name());
            assertEquals("gbuffers_textured", model.resolveGraphics(IrisProgramId.Terrain)
                    .orElseThrow().program().name());
            assertEquals("gbuffers_basic", model.resolveGraphics(IrisProgramId.Basic)
                    .orElseThrow().program().name());
            assertEquals("shadow", model.resolveGraphics(IrisProgramId.ShadowSolid)
                    .orElseThrow().program().name());

            assertEquals(28, model.buffers().size());
            IrisBufferSpec colortex2 = model.buffer("colortex2");
            assertEquals(IrisBufferFormat.RGBA16F, colortex2.format());
            assertEquals(0.5, colortex2.scaleX());
            assertEquals(0.25, colortex2.scaleY());
            assertEquals(0.5, model.buffer("colortex3").scaleX());
            assertEquals(0.25, model.buffer("colortex3").scaleY());
            assertFalse(colortex2.clear());
            assertArrayEquals(new float[]{0.25F, 0.5F, 0.75F, 1.0F}, colortex2.clearColor());
            assertTrue(colortex2.mipmap());

            IrisBufferSpec legacy = model.buffer("colortex4");
            assertEquals(IrisBufferFormat.RGBA32F, legacy.format());
            assertEquals(0.75, legacy.scaleX());
            assertEquals(0.875, legacy.scaleY());
            assertFalse(legacy.clear());
            assertArrayEquals(new float[]{1.0F, 0.0F, 0.0F, 1.0F}, legacy.clearColor());
            assertTrue(legacy.mipmap());

            assertEquals(IrisBufferFormat.RGBA8, model.buffer("colortex15").format());
            assertEquals(IrisBufferFormat.DEPTH32F, model.buffer("depthtex3").format());
            assertEquals(IrisBufferFormat.DEPTH32F, model.buffer("shadowtex2").format());
            assertEquals(IrisBufferFormat.RGBA8, model.buffer("shadowcolor3").format());
            assertEquals(1.0, model.buffer("colortex0").scaleX());
            assertNull(model.buffer("missing"));
            assertTrue(model.usedBufferNames().contains("colortex0"));
            assertTrue(model.usedBufferNames().contains("colortex2"));
            assertTrue(model.usedBufferNames().contains("depthtex0"));
            assertTrue(model.usedBufferNames().contains("shadowtex0"));
            assertTrue(model.usedBufferNames().contains("colortex9"));
            assertTrue(model.usedBufferNames().contains("colortex4"));
            assertFalse(model.usedBufferNames().contains("colortex15"));

            assertThrows(UnsupportedOperationException.class, () -> model.passes().clear());
            assertThrows(UnsupportedOperationException.class, () -> model.setupPrograms().clear());
            assertThrows(UnsupportedOperationException.class, () -> model.buffers().put("x", colortex2));
            assertThrows(UnsupportedOperationException.class, () -> begin.compute().clear());
        }
    }

    private static IrisPass pass(IrisPipelineModel model, String name) {
        return model.passes().stream().filter(pass -> pass.name().equals(name)).findFirst().orElseThrow();
    }

    private static void pair(Path packDirectory, String name, String fragment) throws IOException {
        write(packDirectory.resolve("shaders/" + name + ".vsh"), "void main() {}");
        write(packDirectory.resolve("shaders/" + name + ".fsh"), fragment);
    }

    private static void compute(Path packDirectory, String name, String source) throws IOException {
        write(packDirectory.resolve("shaders/" + name + ".csh"), source);
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
