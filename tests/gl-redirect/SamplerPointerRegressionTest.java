package test.glredirect;

import net.vulkanmod.gl.GlSamplerObjects;
import net.vulkanmod.integration.opengl.GlSamplerFunctions;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.system.MemoryUtil;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static net.vulkanmod.integration.opengl.GlSamplerParameters.*;

/** Real native-memory/count/scalar sampler wrappers; no renderer, device or GL context. */
public final class SamplerPointerRegressionTest {
    private static int assertions;
    private static void check(boolean condition, String text) {
        assertions++;
        if (!condition) throw new AssertionError(text);
    }
    private static void error(int expected) {
        check(VRenderSystem.getCompatState().errors().getAndClear() == expected, "expected GL error " + expected);
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        GlSamplerObjects store = new GlSamplerObjects(4);
        ByteBuffer bytes = MemoryUtil.memAlloc(64).order(ByteOrder.nativeOrder());
        try {
            long base = MemoryUtil.memAddress(bytes), input = base + 8, output = base + 32;
            for (int i = 0; i < 16; i++) bytes.putInt(i * 4, 0x5a5a5a5a);
            GlSamplerFunctions.gen(store, 3, input);
            int first = MemoryUtil.memGetInt(input), second = MemoryUtil.memGetInt(input + 4), third = MemoryUtil.memGetInt(input + 8);
            check(store.isSampler(first) && store.isSampler(second) && store.isSampler(third), "native gen creates all objects");
            check(first != second && second != third, "generated distinct names");
            check(bytes.getInt(4) == 0x5a5a5a5a && bytes.getInt(20) == 0x5a5a5a5a, "gen leaves adjacent storage intact");
            GlSamplerFunctions.gen(store, -1, input); error(0x501);
            check(MemoryUtil.memGetInt(input) == first, "negative gen count preserves output");
            GlSamplerFunctions.gen(store, 1, 0); error(0x501);
            GlSamplerFunctions.gen(store, 0, 0); error(0);
            GlSamplerFunctions.delete(store, -1, input); error(0x501);
            GlSamplerFunctions.delete(store, 1, 0); error(0x501);
            GlSamplerFunctions.delete(store, 0, 0); error(0);
            store.bind(0, second); store.bind(3, second);
            GlSamplerFunctions.delete(store, 1, input + 4);
            check(!store.isSampler(second) && store.binding(0) == 0 && store.binding(3) == 0, "native delete unbinds every unit");
            check(store.isSampler(first) && store.isSampler(third), "native delete count isolates neighboring names");

            MemoryUtil.memPutInt(input, 0x812d);
            GlSamplerFunctions.setInts(store, first, WRAP_R, input, 0);
            check(GlSamplerFunctions.getInteger(store, first, WRAP_R, 0) == 0x812d, "pointer scalar integer round trip");
            MemoryUtil.memPutFloat(input, -3.125f);
            GlSamplerFunctions.setFloats(store, first, MIN_LOD, input);
            GlSamplerFunctions.getFloats(store, first, MIN_LOD, output);
            check(MemoryUtil.memGetFloat(output) == -3.125f, "pointer scalar float round trip");
            check(GlSamplerFunctions.getFloat(store, first, MIN_LOD) == -3.125f, "float convenience query");
            check(GlSamplerFunctions.getInteger(store, first, MIN_LOD, 0) == -3, "integer query conversion");
            check(bytes.getInt(28) == 0x5a5a5a5a && bytes.getInt(36) == 0x5a5a5a5a, "scalar query writes one component");

            float[] floats = {0.25f, -2.5f, 9f, -0f};
            for (int i = 0; i < 4; i++) MemoryUtil.memPutFloat(input + 4L * i, floats[i]);
            GlSamplerFunctions.setFloats(store, first, BORDER_COLOR, input);
            GlSamplerFunctions.getFloats(store, first, BORDER_COLOR, output);
            for (int i = 0; i < 4; i++) check(Float.floatToRawIntBits(MemoryUtil.memGetFloat(output + 4L * i)) == Float.floatToRawIntBits(floats[i]), "four-component float border " + i);
            check(GlSamplerFunctions.getFloat(store, first, BORDER_COLOR) == floats[0], "vector scalar convenience uses full safe storage");
            int[] integers = {Integer.MIN_VALUE, 0x12345678, -1, Integer.MAX_VALUE};
            for (int kind = 1; kind <= 2; kind++) {
                for (int i = 0; i < 4; i++) MemoryUtil.memPutInt(input + 4L * i, integers[i]);
                GlSamplerFunctions.setInts(store, first, BORDER_COLOR, input, kind);
                GlSamplerFunctions.getInts(store, first, BORDER_COLOR, output, kind);
                for (int i = 0; i < 4; i++) check(MemoryUtil.memGetInt(output + 4L * i) == integers[i], "signed/unsigned border bit preservation " + kind + ':' + i);
                check(GlSamplerFunctions.getInteger(store, first, BORDER_COLOR, kind) == integers[0], "integer vector scalar convenience " + kind);
            }
            for (int i = 0; i < 4; i++) MemoryUtil.memPutInt(input + 4L * i, integers[i]);
            GlSamplerFunctions.setInts(store, first, BORDER_COLOR, input, 0);
            GlSamplerFunctions.getFloats(store, first, BORDER_COLOR, output);
            check(MemoryUtil.memGetFloat(output) == -1 && MemoryUtil.memGetFloat(output + 12) == 1, "ordinary integer border uses normalized endpoints");
            check(bytes.getInt(28) == 0x5a5a5a5a && bytes.getInt(48) == 0x5a5a5a5a, "vector query adjacent sentinels");

            for (int i = 0; i < 4; i++) MemoryUtil.memPutInt(output + 4L * i, 0x71717171);
            GlSamplerFunctions.getInts(store, 0, BORDER_COLOR, output, 0); error(0x501);
            GlSamplerFunctions.getFloats(store, first, 0xdead, output); error(0x500);
            for (int i = 0; i < 4; i++) check(MemoryUtil.memGetInt(output + 4L * i) == 0x71717171, "failed getters preserve destination " + i);
            GlSamplerFunctions.getInts(store, first, WRAP_S, 0, 0); error(0x501);
            GlSamplerFunctions.setFloats(store, first, MIN_LOD, 0); error(0x501);
            GlSamplerFunctions.setInts(store, first, 0xdead, 1, 0); error(0x500);
            GlSamplerFunctions.getInts(store, first, 0xdead, 1, 0); error(0x500);
            GlSamplerFunctions.setFloats(store, 0, MIN_LOD, 1); error(0x501);
            check(GlSamplerFunctions.getFloat(store, first, MIN_LOD) == -3.125f, "failed pointer setters preserve state");
            check(GlSamplerFunctions.getInteger(store, 0, WRAP_S, 0) == 0, "invalid scalar returns neutral value"); error(0x501);
            error(0);
            GlSamplerFunctions.delete(store, 1, input); // input now holds unrelated components; ignored names are legal.
            store.delete(first); store.delete(third);
            System.out.println("PASS real sampler pointer semantics assertions=" + assertions);
        } finally { MemoryUtil.memFree(bytes); }
    }
}
