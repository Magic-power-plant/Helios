package net.vulkanmod.integration.opengl.shader;

import java.util.List;

/** Exercises the production std140 front end without shaderc, Minecraft, or any native library. */
public final class UniformBlockLayoutRegressionTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    private static GlUniformBlocks.Block block(String source) {
        List<GlUniformBlocks.Segment> segments = GlUniformBlocks.segments(source);
        check(segments.size() == 1, "one complete block segment");
        return GlUniformBlocks.parse(segments.get(0));
    }
    private static void rejects(String source, String diagnostic) {
        try {
            block(source);
            throw new AssertionError("Unsupported block accepted: " + source);
        } catch (GlUniformBlocks.Failure expected) {
            check(expected.getMessage().contains(diagnostic), "explicit failure diagnostic: " + expected.getMessage());
        }
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        var b = block("#version 450\nlayout(std140,binding=3) uniform Camera { vec3 eye; float alpha; mat3 basis; float weights[2]; } camera;");
        check(b.name().equals("Camera") && b.instance().equals("camera") && b.initialBinding() == 3, "block identity and initial GL binding");
        check(b.size() == 96, "std140 final block alignment");
        int[] offsets = {0, 12, 16, 64}, strides = {12, 4, 48, 16};
        for (int i = 0; i < offsets.length; i++) {
            check(b.members().get(i).offset() == offsets[i], "proven member offset " + i);
            check(b.members().get(i).stride() == strides[i], "proven member stride " + i);
        }
        String vk = b.vulkan(9);
        check(vk.contains("set=0,binding=9") && !vk.contains("binding=3"), "Vulkan descriptor independent of GL point");
        check(vk.contains("layout(offset=12) float alpha;") && vk.contains("} camera;"), "translation preserves proven offsets and instance");
        var one = block("layout(std140) uniform One { float values[1]; float tail; };");
        check(one.initialBinding() == null && one.instance() == null, "optional initial binding and instance");
        check(one.members().get(0).array() && one.members().get(0).stride() == 16 && one.members().get(1).offset() == 16 && one.size() == 32,
                "array of length one remains an array with 16-byte stride");
        var alias = block("layout(std140) uniform Matrices { mat3x3 matrix; };");
        check(alias.members().get(0).type().equals("mat3") && alias.size() == 48, "square matrix aliases have identical layout");
        var same = block("layout(std140,binding=7) uniform Camera { vec3 eye; float alpha; mat3 basis; float weights[2]; } differentInstance;");
        check(b.sameLayout(same), "member layout independent of stage instance name and GL point");
        var changed = block("layout(std140) uniform Camera { vec3 eye; int alpha; mat3 basis; float weights[2]; };");
        check(!b.sameLayout(changed), "same offset with different member type is not compatible");
        check(block("layout(std140) uniform Max { vec4 values[4096]; };").size() == 65536, "64KiB inclusive block limit");
        var inline = GlUniformBlocks.segments("#version 450\nvoid helper(){float x=1; if(x>0){x=2;}} layout(std140) uniform A {float a;}; layout(std140) uniform B {int b;};");
        check(inline.size() == 2, "top-level scanner skips function body and finds inline blocks");
        check(GlUniformBlocks.parse(inline.get(0)).name().equals("A") && GlUniformBlocks.parse(inline.get(1)).name().equals("B"), "inline blocks preserve identity");
        String outOfRangeBinding="std140,binding="+net.vulkanmod.gl.GlBufferLimits.UNIFORM_BUFFER_BINDINGS;
        for (String layout : new String[]{"shared", "packed", "std430", "binding=1", "std140,row_major", "std140,column_major", "std140,set=1", outOfRangeBinding}) {
            rejects("layout(" + layout + ") uniform Bad { float value; };", layout.equals("binding=1") ? "explicit std140" : layout.equals(outOfRangeBinding) ? "binding" : "layout");
        }
        rejects("uniform Bad {float value;};", "explicit layout(std140)");
        rejects("layout(std140) buffer Bad {float value;};", "SSBO");
        rejects("layout(std140) uniform Bad {float value; } instances[2];", "block shape");
        rejects("layout(std140) uniform Bad {float values[];};", "member shape");
        rejects("layout(std140) uniform Bad {layout(offset=16) float value;};", "member shape");
        rejects("layout(std140) uniform Bad {double value;};", "member type");
        var rectangular=block("layout(std140) uniform Rectangular {mat2x3 a; mat3x2 b; float tail;};");
        check(rectangular.members().get(0).stride()==32&&rectangular.members().get(1).offset()==32,
                "mat2x3 occupies two sixteen-byte columns");
        check(rectangular.members().get(1).stride()==48&&rectangular.members().get(2).offset()==80&&rectangular.size()==96,
                "mat3x2 occupies three sixteen-byte columns before aligned block tail");
        rejects("layout(std140) uniform Bad {float a; float a;};", "duplicate");
        rejects("layout(std140) uniform Bad {vec4 values[4097];};", "64KiB");
        rejects("layout(std140) uniform Bad {float values[9999999999999999999];};", "array bound");
        try {
            GlUniformBlocks.segments("layout(std140) uniform Bad {float value;");
            throw new AssertionError("unclosed block accepted");
        } catch (GlUniformBlocks.Failure expected) {
            check(expected.getMessage().contains("unclosed"), "unclosed block diagnostic");
        }
        System.out.println("PASS real std140 front end: " + assertions + " assertions (no shaderc/native context)");
    }
}
