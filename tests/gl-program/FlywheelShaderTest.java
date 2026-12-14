package test.glprogram;

import net.vulkanmod.integration.opengl.shader.GlShaderProgramStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compiles and links Flywheel 1.0's instancing-backend programs through the GL compat shader layer, assembled
 * the way Flywheel's PipelineCompiler assembles them at runtime (sources read from the real Flywheel/Create jars).
 * Generated components (instance struct, buffer-texture unpack, uber fog/cutout switches) are reproduced by hand
 * with the same names, types and GLSL operations Flywheel's generators emit.
 */
public final class FlywheelShaderTest {
    private static int failures, programs;
    private static final List<String> problems = new ArrayList<>();

    private record Instance(String name, String vertex, String struct, String unpack) { }
    private enum Context { DEFAULT(null), EMBEDDED("FLW_EMBEDDED"), CRUMBLING("_FLW_CRUMBLING"); final String define; Context(String d){define=d;} }
    private enum Oit { OFF(null), DEPTH_RANGE("_FLW_DEPTH_RANGE"), GENERATE_COEFFICIENTS("_FLW_COLLECT_COEFFS"), EVALUATE("_FLW_EVALUATE"); final String define; Oit(String d){define=d;} }

    private static FileSystem flywheel, create;
    /** GlCompat.MAX_GLSL_VERSION: the highest GlslVersion whose empty vertex shader compiles. */
    private static int glslVersion;

    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        Path flywheelJar = Path.of(System.getProperty("vulkanmod.test.flywheelJar"));
        Path createJar = Path.of(System.getProperty("vulkanmod.test.createJar"));
        org.junit.jupiter.api.Assumptions.assumeTrue(
                Files.isRegularFile(flywheelJar) && Files.isRegularFile(createJar),
                "Flywheel/Create fixtures are not available");
        main(new String[]{flywheelJar.toString(), createJar.toString()});
    }

    public static void main(String[] args) throws Exception {
        Path flywheelJar = Path.of(args[0]), createJar = Path.of(args[1]);
        if (!Files.isRegularFile(flywheelJar) || !Files.isRegularFile(createJar)) {
            System.out.println("SKIP Flywheel shader regression: jars not present (" + flywheelJar + ", " + createJar + ")");
            return;
        }
        flywheel = FileSystems.newFileSystem(flywheelJar);
        create = FileSystems.newFileSystem(createJar);
        List<Instance> instances = List.of(transformed(), rotating());
        try (var store = new GlShaderProgramStore()) {
            glslVersion = probeGlslVersion(store);
            System.out.println("Flywheel MAX_GLSL_VERSION probe through the compat layer: " + glslVersion);
            for (Instance instance : instances)
                for (Context context : Context.values())
                    for (Oit oit : Oit.values())
                        for (boolean cutout : new boolean[]{false, true})
                            pipeline(store, instance, context, oit, cutout);
            oitComposite(store, "flywheel:internal/oit_depth.frag");
            oitComposite(store, "flywheel:internal/oit_composite.frag");
        }
        System.out.println("Flywheel programs attempted=" + programs + " failed=" + failures);
        for (String problem : problems) System.out.println(problem);
        if (failures != 0) throw new AssertionError(failures + " Flywheel program(s) failed through the GL compat shader layer");
        System.out.println("PASS Flywheel instancing programs compile and link through the GL compat shader layer");
    }

    private static int probeGlslVersion(GlShaderProgramStore store) {
        int best = 150; // GlCompat falls back to V150
        for (int version : new int[]{150, 330, 400, 410, 420, 430, 440, 450, 460}) {
            int shader = store.createShader(0x8B31);
            store.shaderSource(shader, "#version " + version + "\nvoid main() {}\n");
            store.compileShader(shader);
            if (store.getShaderi(shader, 0x8B81) == 1) best = version;
            store.deleteShader(shader);
        }
        return best;
    }

    /** PipelineCompiler: fma is emulated below GLSL 400 (GL_ARB_gpu_shader5 is never exposed by the compat layer). */
    private static List<String> versionDefines() {
        return glslVersion < 400 ? List.of("fma(a, b, c) ((a) * (b) + (c))") : List.of();
    }

    // ---- program assembly (mirrors PipelineCompiler.create) ----

    private static void pipeline(GlShaderProgramStore store, Instance instance, Context context, Oit oit, boolean cutout) throws IOException {
        String label = instance.name + "/" + context + "/" + oit + (cutout ? "/cutout" : "");
        List<String> defines = new ArrayList<>(versionDefines());
        if (context.define != null) defines.add(context.define);
        defines.add("_FLW_LIGHT_SMOOTHNESS 1");              // LightSmoothness default
        Unit vertex = new Unit(header(defines, false));
        vertex.resource("flywheel:internal/api_impl.vert");
        vertex.generated("instance_struct", instance.struct);
        vertex.resource(instance.vertex);
        vertex.resource("flywheel:material/default.vert");
        vertex.generated("buffer_texture_instance_assembler", instance.unpack);
        vertex.resource("flywheel:internal/vertex_input.vert");
        vertex.resource("flywheel:internal/instancing/main.vert");

        List<String> fragmentDefines = new ArrayList<>(defines);
        if (cutout) fragmentDefines.add("_FLW_USE_DISCARD");
        if (oit.define != null) { fragmentDefines.add("_FLW_OIT"); fragmentDefines.add(oit.define); }
        Unit fragment = new Unit(header(fragmentDefines, true));
        fragment.resource("flywheel:internal/api_impl.frag");
        fragment.resource("flywheel:material/default.frag");
        fragment.resource("flywheel:internal/components_header.frag");
        fragment.generated("uber_shader fog", uber("flw_fogFilter", "vec4", "_flw_uberFogIndex",
                List.of("fog/linear.glsl", "fog/linear_fade.glsl", "fog/none.glsl")));
        if (cutout) fragment.generated("uber_shader cutout", uber("flw_discardPredicate", "bool", "_flw_uberCutoutIndex",
                List.of("cutout/off.glsl", "cutout/epsilon.glsl", "cutout/one_tenth.glsl", "cutout/half.glsl")));
        else fragment.resource("flywheel:cutout/off.glsl");
        fragment.resource("flywheel:light/smooth_when_embedded.glsl");
        fragment.resource("flywheel:internal/instancing/main.frag");

        link(store, label, vertex.source(), fragment.source(), program -> {
            String[] attributes = {"_flw_aPos", "_flw_aColor", "_flw_aTexCoord", "_flw_aOverlay", "_flw_aLight", "_flw_aNormal"};
            for (int i = 0; i < attributes.length; i++) store.bindAttribLocation(program, i, attributes[i]);
            store.bindFragDataLocation(program, 0, "_flw_outputColor");
            store.bindFragDataLocation(program, 0, "_flw_depthRange_out");
            for (int i = 0; i < 4; i++) store.bindFragDataLocation(program, i, "_flw_coeffs" + i);
            store.bindFragDataLocation(program, 0, "_flw_accumulate");
        }, Map.of("flw_diffuseTex", 0, "flw_overlayTex", 1, "flw_lightTex", 2, "_flw_crumblingTex", 3,
                "_flw_instances", 4, "_flw_lightLut", 5, "_flw_lightSections", 6,
                "_flw_depthRange", 7, "_flw_coefficients", 8, "_flw_blueNoise", 9));
    }

    private static void oitComposite(GlShaderProgramStore store, String fragmentShader) throws IOException {
        List<String> defines = versionDefines();
        Unit vertex = new Unit(header(defines, false));
        vertex.resource("flywheel:internal/fullscreen.vert");
        Unit fragment = new Unit(header(defines, false));
        fragment.resource(fragmentShader);
        link(store, "oit " + fragmentShader, vertex.source(), fragment.source(), program -> { },
                Map.of("_flw_accumulate", 0, "_flw_depthRange", 1, "_flw_coefficients", 2));
    }

    private interface PreLink { void apply(int program); }

    private static void link(GlShaderProgramStore store, String label, String vertexSource, String fragmentSource,
                             PreLink preLink, Map<String, Integer> samplerUnits) {
        programs++;
        try {
            int vertex = compile(store, 0x8B31, vertexSource, label + " vertex");
            int fragment = compile(store, 0x8B30, fragmentSource, label + " fragment");
            if (vertex == 0 || fragment == 0) return;
            int program = store.createProgram();
            store.attachShader(program, vertex);
            store.attachShader(program, fragment);
            preLink.apply(program);
            store.linkProgram(program);
            if (store.getProgrami(program, 0x8B82) != 1) {
                fail(label + " link", store.getProgramInfoLog(program, 65536));
                return;
            }
            // GlProgram.setSamplerBinding: glUniform1i on each sampler that survived linking.
            store.useProgram(program);
            for (var entry : samplerUnits.entrySet()) {
                int location = store.getUniformLocation(program, entry.getKey());
                if (location >= 0) store.uniformInts(location, entry.getValue());
            }
            var executable = store.currentExecutable();
            if (!executable.samplerUnitsCompatible()) fail(label + " sampler units", "distinct units reported incompatible");
            if (store.getUniformBlockIndex(program, "_FlwFrameUniforms") < 0) fail(label + " uniform blocks", "_FlwFrameUniforms missing");
        } catch (RuntimeException failure) {
            fail(label, failure.toString());
        }
    }

    private static int compile(GlShaderProgramStore store, int type, String source, String label) {
        int shader = store.createShader(type);
        store.shaderSource(shader, source);
        store.compileShader(shader);
        if (store.getShaderi(shader, 0x8B81) == 1) return shader;
        fail(label, store.getShaderInfoLog(shader, 65536));
        return 0;
    }

    private static void fail(String label, String log) {
        failures++;
        String first = log == null ? "" : log.strip();
        if (first.length() > 1200) first = first.substring(0, 1200) + " ...";
        problems.add("FAIL " + label + "\n    " + first.replace("\n", "\n    "));
    }

    // ---- source handling (mirrors Compilation + SourceFile include resolution) ----

    private static String header(List<String> defines, boolean fragment) {
        StringBuilder b = new StringBuilder("#version " + glslVersion + "\n");
        // InstancingPrograms requires GL_ARB_shader_bit_encoding only below GLSL 330.
        if (glslVersion < 330) b.append("#extension GL_ARB_shader_bit_encoding : require\n");
        if (fragment) b.append("#extension GL_ARB_conservative_depth : enable\n");
        for (String define : defines) b.append("#define ").append(define).append('\n');
        return b.toString();
    }

    private static final Pattern INCLUDE = Pattern.compile("(?m)^\\s*#include\\s+\"([^\"]+)\"\\s*$");

    private static final class Unit {
        private final StringBuilder out;
        private final Set<String> included = new LinkedHashSet<>();
        Unit(String header) { out = new StringBuilder(header); }

        void resource(String id) throws IOException {
            if (!included.add(id)) return;
            String text = read(id);
            Matcher include = INCLUDE.matcher(text);
            while (include.find()) resource(include.group(1));
            out.append("\n#line 0 // ").append(id).append('\n').append(INCLUDE.matcher(text).replaceAll("")).append('\n');
        }

        void generated(String name, String text) {
            out.append("\n#line 0 // (generated) ").append(name).append('\n').append(text).append('\n');
        }

        String source() { return out.toString(); }
    }

    private static String read(String id) throws IOException {
        int colon = id.indexOf(':');
        String namespace = id.substring(0, colon), path = id.substring(colon + 1);
        FileSystem jar = namespace.equals("flywheel") ? flywheel : create;
        return Files.readString(jar.getPath("/assets/" + namespace + "/flywheel/" + path), StandardCharsets.UTF_8);
    }

    /** UberShaderComponent: each material source's adapted function renamed, plus a switch dispatcher. */
    private static String uber(String function, String returnType, String index, List<String> sources) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < sources.size(); i++)
            b.append(read("flywheel:" + sources.get(i)).replaceAll("\\b" + function + "\\b", function + "_" + i)).append('\n');
        b.append(returnType).append(' ').append(function).append("(vec4 color) {\n    switch (").append(index).append(") {\n");
        for (int i = 0; i < sources.size(); i++)
            b.append("    case ").append(i).append("u: return ").append(function).append('_').append(i).append("(color);\n");
        b.append("    default: return ").append(function).append("_0(color);\n    }\n}\n");
        return b.toString();
    }

    // ---- instance types (layouts from Flywheel InstanceTypes / Create AllInstanceTypes) ----

    /** Signed 16-bit field i (0 = low half) of a packed word, as InstanceAssemblerComponent sign-extends it. */
    private static String short16(String word, int half) {
        String raw = half == 0 ? "(" + word + " & 65535u)" : "(" + word + " >> 16u)";
        return "(int(" + raw + " ^ 32768u) - 32768)";
    }

    private static String unorm8(String word, int b) {
        return "(float((" + word + " >> " + (8 * b) + "u) & 255u) / 255.0)";
    }

    private static String snorm8(String word, int b) {
        return "max(float((int((" + word + " >> " + (8 * b) + "u) & 255u) ^ 128) - 128) / 127.0, -1.0)";
    }

    private static String f32(String word) { return "uintBitsToFloat(" + word + ")"; }

    /** Flywheel TRANSFORMED: color ubyte4n, overlay short2, light short2, pose mat4 = 21 words. */
    private static Instance transformed() {
        String struct = "struct FlwInstance {\n    vec4 color;\n    ivec2 overlay;\n    ivec2 light;\n    mat4 pose;\n};\n";
        StringBuilder u = unpackHeader(21);
        u.append("    i.color = vec4(").append(unorm8("w[0]", 0)).append(", ").append(unorm8("w[0]", 1)).append(", ")
                .append(unorm8("w[0]", 2)).append(", ").append(unorm8("w[0]", 3)).append(");\n");
        u.append("    i.overlay = ivec2(").append(short16("w[1]", 0)).append(", ").append(short16("w[1]", 1)).append(");\n");
        u.append("    i.light = ivec2(").append(short16("w[2]", 0)).append(", ").append(short16("w[2]", 1)).append(");\n");
        u.append("    i.pose = mat4(");
        for (int k = 0; k < 16; k++) u.append(k == 0 ? "" : ", ").append(f32("w[" + (3 + k) + "]"));
        u.append(");\n    return i;\n}\n");
        return new Instance("transformed", "flywheel:instance/transformed.vert", struct, u.toString());
    }

    /** Create ROTATING: color ubyte4n, light short2, overlay short2, rotation vec4, pos vec3, speed, offset, axis byte3n = 13 words. */
    private static Instance rotating() {
        String struct = "struct FlwInstance {\n    vec4 color;\n    ivec2 light;\n    ivec2 overlay;\n    vec4 rotation;\n"
                + "    vec3 pos;\n    float speed;\n    float offset;\n    vec3 axis;\n};\n";
        StringBuilder u = unpackHeader(13);
        u.append("    i.color = vec4(").append(unorm8("w[0]", 0)).append(", ").append(unorm8("w[0]", 1)).append(", ")
                .append(unorm8("w[0]", 2)).append(", ").append(unorm8("w[0]", 3)).append(");\n");
        u.append("    i.light = ivec2(").append(short16("w[1]", 0)).append(", ").append(short16("w[1]", 1)).append(");\n");
        u.append("    i.overlay = ivec2(").append(short16("w[2]", 0)).append(", ").append(short16("w[2]", 1)).append(");\n");
        u.append("    i.rotation = vec4(").append(f32("w[3]")).append(", ").append(f32("w[4]")).append(", ")
                .append(f32("w[5]")).append(", ").append(f32("w[6]")).append(");\n");
        u.append("    i.pos = vec3(").append(f32("w[7]")).append(", ").append(f32("w[8]")).append(", ").append(f32("w[9]")).append(");\n");
        u.append("    i.speed = ").append(f32("w[10]")).append(";\n");
        u.append("    i.offset = ").append(f32("w[11]")).append(";\n");
        u.append("    i.axis = vec3(").append(snorm8("w[12]", 0)).append(", ").append(snorm8("w[12]", 1)).append(", ")
                .append(snorm8("w[12]", 2)).append(");\n    return i;\n}\n");
        return new Instance("create:rotating", "create:instance/rotating.vert", struct, u.toString());
    }

    /** BufferTextureInstanceComponent: instance words fetched as uvec4 texels from a usamplerBuffer. */
    private static StringBuilder unpackHeader(int words) {
        int texels = (words + 3) / 4;
        StringBuilder u = new StringBuilder("uniform usamplerBuffer _flw_instances;\n\nFlwInstance _flw_unpackInstance(int index) {\n");
        u.append("    uint w[").append(texels * 4).append("];\n");
        for (int t = 0; t < texels; t++) {
            u.append("    uvec4 t").append(t).append(" = texelFetch(_flw_instances, index * ").append(texels).append(" + ").append(t).append(");\n");
            String[] c = {"x", "y", "z", "w"};
            for (int k = 0; k < 4; k++) u.append("    w[").append(t * 4 + k).append("] = t").append(t).append('.').append(c[k]).append(";\n");
        }
        u.append("    FlwInstance i;\n");
        return u;
    }
}
