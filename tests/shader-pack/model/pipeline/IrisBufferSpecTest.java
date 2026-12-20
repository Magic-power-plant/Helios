package net.vulkanmod.shaderpack.pipeline;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IrisBufferSpecTest {
    @Test
    void defensivelyCopiesClearColorAndUsesValueEquality() {
        float[] input = {0.25F, 0.5F, 0.75F, 1.0F};
        IrisBufferSpec spec = new IrisBufferSpec("colortex2", IrisBufferFormat.RGBA16F,
                0.5, 0.25, false, input, true);
        input[0] = 99.0F;
        assertArrayEquals(new float[]{0.25F, 0.5F, 0.75F, 1.0F}, spec.clearColor());

        float[] exposed = spec.clearColor();
        exposed[1] = 99.0F;
        assertArrayEquals(new float[]{0.25F, 0.5F, 0.75F, 1.0F}, spec.clearColor());

        IrisBufferSpec equal = new IrisBufferSpec("colortex2", IrisBufferFormat.RGBA16F,
                0.5, 0.25, false, new float[]{0.25F, 0.5F, 0.75F, 1.0F}, true);
        assertEquals(equal, spec);
        assertEquals(equal.hashCode(), spec.hashCode());
    }

    @Test
    void sampleCountIsValidatedAndPartOfValueEquality() {
        IrisBufferSpec single = new IrisBufferSpec("colortex0", IrisBufferFormat.RGBA16F,
                1.0, 1.0, true, new float[]{0.0F, 0.0F, 0.0F, 1.0F}, false);
        IrisBufferSpec msaa = new IrisBufferSpec("colortex0", IrisBufferFormat.RGBA16F,
                1.0, 1.0, true, new float[]{0.0F, 0.0F, 0.0F, 1.0F}, false, 4);

        assertEquals(1, single.sampleCount());
        assertEquals(4, msaa.sampleCount());
        assertNotEquals(single, msaa);
        assertThrows(IllegalArgumentException.class, () -> new IrisBufferSpec("colortex0",
                IrisBufferFormat.RGBA16F, 1.0, 1.0, true, null, false, 3));
    }
}
