package net.vulkanmod.integration.opengl;

import net.vulkanmod.integration.opengl.shader.GlShaderProgramStore;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.VertexInputLayout;
import org.lwjgl.system.MemoryUtil;

import java.util.*;
import java.util.function.IntConsumer;

import static org.lwjgl.vulkan.VK10.*;

/** Fixed-function variants own a separate program store so internal links cannot disturb GL program bindings. */
final class GlLegacyDraw implements AutoCloseable {
    private record Variant(int texture, int alpha, int fog, boolean lighting, boolean light, boolean flat) {}
    private final Map<Variant, Integer> programs = new HashMap<>();
    private final GlShaderProgramStore fixed = new GlShaderProgramStore();
    private final GlProgramPipelines pipelines = new GlProgramPipelines();

    private int compile(Variant variant) {
        String interpolation = variant.flat ? "flat " : "";
        String light = !variant.lighting ? "color" : variant.light
                ? "vec4(color.rgb*(0.04+0.8*max(0.0,normalize(transpose(inverse(mat3(model)))*normal.xyz).z)),color.a)"
                : "vec4(0.04,0.04,0.04,color.a)";
        String vertex = """
                #version 330 core
                layout(location=0) in vec4 position;
                layout(location=1) in vec4 color;
                layout(location=2) in vec4 normal;
                layout(location=3) in vec4 texCoord;
                uniform mat4 model;
                uniform mat4 projection;
                uniform mat4 textureMatrix;
                %sout vec4 shade;
                out vec4 uv;
                out float distanceEye;
                void main() {
                    vec4 eye = model*position;
                    gl_Position = projection*eye;
                    %s
                    distanceEye = abs(eye.z);
                    uv = textureMatrix*texCoord;
                    shade = %s;
                }
                """.formatted(interpolation, net.vulkanmod.vulkan.device.DeviceManager.depthClipControlEnabled
                        ? "" : "gl_Position.z = (gl_Position.z + gl_Position.w)*0.5;", light);
        String sample = "textureProj(source,uv)";
        String combine = switch (variant.texture) {
            case 0x2100 -> "shade*" + sample;
            case 0x1E01 -> sample;
            case 0x104 -> "vec4(shade.rgb+" + sample + ".rgb,shade.a*" + sample + ".a)";
            default -> "shade";
        };
        String alpha = switch (variant.alpha) {
            case 0x200 -> "false";
            case 0x201 -> "result.a<reference";
            case 0x202 -> "result.a==reference";
            case 0x203 -> "result.a<=reference";
            case 0x204 -> "result.a>reference";
            case 0x205 -> "result.a!=reference";
            case 0x206 -> "result.a>=reference";
            default -> "true";
        };
        String fog = switch (variant.fog) {
            case 0x2601 -> "(fogParams.y-distanceEye)/(fogParams.y-fogParams.x)";
            case 0x800 -> "exp(-fogParams.z*distanceEye)";
            case 0x801 -> "exp(-pow(fogParams.z*distanceEye,2.0))";
            default -> "1.0";
        };
        String fragment = """
                #version 330 core
                %sin vec4 shade;
                in vec4 uv;
                in float distanceEye;
                uniform sampler2D source;
                uniform float reference;
                uniform vec3 fogParams;
                uniform vec4 fogColor;
                out vec4 result;
                void main() {
                    result = %s;
                    if (!(%s)) discard;
                    result.rgb = mix(fogColor.rgb, result.rgb, clamp(%s,0.0,1.0));
                }
                """.formatted(interpolation, combine, alpha, fog);
        int program = fixed.createProgram();
        try {
            attach(program, 0x8B31, vertex);
            attach(program, 0x8B30, fragment);
            fixed.linkProgram(program);
            if (fixed.getProgrami(program, 0x8B82) == 0)
                throw new IllegalStateException(fixed.getProgramInfoLog(program, 4096));
            return program;
        } catch (RuntimeException failure) {
            fixed.deleteProgram(program);
            throw failure;
        }
    }

    private void attach(int program, int type, String source) {
        int shader = fixed.createShader(type);
        try {
            fixed.shaderSource(shader, source);
            fixed.compileShader(shader);
            if (fixed.getShaderi(shader, 0x8B81) == 0) throw new IllegalStateException(fixed.getShaderInfoLog(shader, 4096));
            fixed.attachShader(program, shader);
        } finally { fixed.deleteShader(shader); }
    }

    private void bind(GlLegacy state) {
        var variant = new Variant(state.enabled(0xDE1) ? state.environment : 0, state.enabled(0xBC0) ? state.alpha : 0,
                state.enabled(0xB60) ? state.fogMode : 0, state.enabled(0xB50), state.enabled(0x4000), state.shade == 0x1D00);
        int program = programs.computeIfAbsent(variant, this::compile);
        fixed.useProgram(program);
        String[] names = {"model", "projection", "textureMatrix"};
        for (int i = 0; i < names.length; i++) {
            int location = fixed.getUniformLocation(program, names[i]);
            if (location >= 0) fixed.uniformMatrix(location, 4, 1, false, state.matrix(0x1700+i).get(new float[16]));
        }
        fixed.uniformFloats(fixed.getUniformLocation(program, "reference"), state.reference);
        fixed.uniformFloats(fixed.getUniformLocation(program, "fogParams"), state.fogStart, state.fogEnd, state.density);
        fixed.uniformFloats(fixed.getUniformLocation(program, "fogColor"), state.fogColor);
    }

    private static void indices(int mode, int count, boolean last, IntConsumer out) {
        if (mode == 2) {
            if (count < 2) return;
            GlPrimitiveRestart.emit(null, count, 0, 3, last, out);
            out.accept(last ? 0 : count - 1);
            out.accept(last ? count - 1 : 0);
        } else if (mode == 7 || mode == 8) {
            for (int i = 0; i + 3 < count; i += mode == 7 ? 4 : 2) {
                int a = i, b = i + 1, c = mode == 7 ? i + 2 : i + 3, d = mode == 7 ? i + 3 : i + 2;
                // Both triangles start at the same GL provoking vertex.
                if (last && mode == 7) {
                    out.accept(d); out.accept(a); out.accept(b);
                    out.accept(d); out.accept(b); out.accept(c);
                } else if (last) {
                    out.accept(c); out.accept(d); out.accept(a);
                    out.accept(c); out.accept(a); out.accept(b);
                } else {
                    out.accept(a); out.accept(b); out.accept(c);
                    out.accept(a); out.accept(c); out.accept(d);
                }
            }
        } else if (mode == 9) {
            int first = last ? count - 1 : 0;
            for (int i = 1; i + 1 < count; i++) {
                out.accept(first); out.accept((first + i) % count); out.accept((first + i + 1) % count);
            }
        } else GlPrimitiveRestart.emit(null, count, 0, mode, last, out);
    }

    void draw(GlLegacy state, int mode, List<float[]> vertices) {
        if (vertices.isEmpty() || GlQueryObjects.skipRendering()) return;
        int topology = mode == 0 ? VK_PRIMITIVE_TOPOLOGY_POINT_LIST :
                mode < 4 ? VK_PRIMITIVE_TOPOLOGY_LINE_LIST : VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
        int previous = VRenderSystem.topology;
        var indices = MemoryUtil.memAlloc(Math.multiplyExact(vertices.size(), 12));
        try {
            indices(mode, vertices.size(), VRenderSystem.getCompatState().provokingVertex() == 0x8E4E, indices::putInt);
            indices.flip();
            if (!indices.hasRemaining()) return;
            if (!Renderer.isRecording()) { VRenderSystem.getCompatState().errors().record(0x502); return; }
            boolean custom = GlProgramRuntime.customProgramActive();
            if (!custom) bind(state);
            var store = custom ? GlProgramRuntime.store() : fixed;
            var executable = store.currentExecutable();
            List<VertexInputLayout.Attribute> attributes = new ArrayList<>();
            for (var input : executable.inputs()) {
                int slot = switch (input.location()) {
                    case 0 -> 0;
                    case 1 -> 1;
                    case 2 -> 2;
                    case 3 -> custom ? 1 : 3;
                    case 8 -> 3;
                    default -> -1;
                };
                if (slot < 0 || input.locationWidth() != 1 || !input.type().matches("float|vec[234]")) {
                    VRenderSystem.getCompatState().errors().record(0x502);
                    return;
                }
                attributes.add(new VertexInputLayout.Attribute(input.location(), 0, VK_FORMAT_R32G32B32A32_SFLOAT, slot*16));
            }
            var layout = new VertexInputLayout(List.of(new VertexInputLayout.Binding(0, 64, VK_VERTEX_INPUT_RATE_VERTEX)), attributes);
            VRenderSystem.restorePrimitiveTopology(topology);
            if (pipelines.prepareNative(store, executable, layout) == null) return;
            var data = MemoryUtil.memAlloc(Math.multiplyExact(vertices.size(), 64));
            try {
                var floats = data.asFloatBuffer();
                for (float[] vertex : vertices) floats.put(vertex);
                Renderer.getDrawer().drawExplicit(data, null, indices, vertices.size(), 0, indices.remaining()/4,
                        VK_INDEX_TYPE_UINT32, 1, true, false);
            } finally { MemoryUtil.memFree(data); }
        } finally {
            MemoryUtil.memFree(indices);
            VRenderSystem.restorePrimitiveTopology(previous);
        }
    }

    @Override public void close() {
        pipelines.close();
        fixed.close();
    }
}
