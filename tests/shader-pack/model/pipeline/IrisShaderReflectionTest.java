package net.vulkanmod.shaderpack.pipeline;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IrisShaderReflectionTest {
    @Test
    void reflectsUniformsSamplersAndStd430BuffersAcrossStages() {
        IrisShaderReflection.Reflection reflection = IrisShaderReflection.reflect("""
                #version 150
                // uniform float commentedOut;
                uniform float time;
                uniform highp int frame;
                uniform bool enabled;
                uniform vec2 uv;
                uniform vec3 tint;
                uniform vec4 color;
                uniform mat4 modelView;
                uniform sampler2D texture0;
                void main() {}
                """, """
                #version 150
                uniform sampler2DShadow shadowtex0;
                layout(std430, binding = 2) readonly buffer Data {
                    vec4 values[];
                } data;
                void main() {}
                """);

        assertEquals(Map.of(
                "time", "float",
                "frame", "int",
                "enabled", "bool",
                "uv", "vec2",
                "tint", "vec3",
                "color", "vec4",
                "modelView", "mat4"), reflection.uniforms());
        assertEquals(Set.of("texture0", "shadowtex0"), reflection.samplers());
        assertEquals("sampler2D", reflection.samplerTypes().get("texture0"));
        assertEquals("sampler2DShadow", reflection.samplerTypes().get("shadowtex0"));
        assertEquals(List.of("Data"), reflection.storageBuffers());
        assertThrows(UnsupportedOperationException.class, () -> reflection.uniforms().put("x", "float"));
    }

    @Test
    void retainsArrayElementTypesLengthsAndAdditionalStageResources() {
        IrisShaderReflection.Reflection reflection = IrisShaderReflection.reflect("""
                const int COUNT = 3;
                uniform vec4 lights[COUNT];
                uniform sampler2D textures[2];
                void main() {}
                """, """
                uniform sampler2DArrayShadow shadows[2];
                void main() {}
                """, """
                uniform float geometryOnly;
                void main() {}
                """);

        assertEquals("vec4", reflection.uniforms().get("lights"));
        assertEquals(3, reflection.uniformArrayLengths().get("lights"));
        assertEquals(1, reflection.uniformArrayLengths().getOrDefault("geometryOnly", 1));
        assertEquals("float", reflection.uniforms().get("geometryOnly"));
        assertEquals(2, reflection.samplerArrayLengths().get("textures"));
        assertEquals(2, reflection.samplerArrayLengths().get("shadows"));
        assertEquals("sampler2DArrayShadow", reflection.samplerTypes().get("shadows"));
        assertThrows(UnsupportedOperationException.class,
                () -> IrisShaderReflection.reflect("uniform vec4 lights[0];", "void main() {}"));
        assertThrows(UnsupportedOperationException.class,
                () -> IrisShaderReflection.reflect("uniform vec4 lights[MISSING];", "void main() {}"));
    }
}
