package net.vulkanmod.gl;

/** IEEE 754 binary16 transfers for Java 17. */
final class HalfFloat {
    private HalfFloat() {}

    static short encode(float value) {
        int bits = Float.floatToRawIntBits(value);
        int sign = (bits >>> 16) & 0x8000;
        int magnitude = bits & 0x7fffffff;
        if (magnitude > 0x7f800000) return (short) (sign | 0x7e00);
        if (magnitude >= 0x47800000) return (short) (sign | 0x7c00);
        if (magnitude < 0x38800000) {
            // At 0.5f the float spacing is 2^-24, exactly one half subnormal step.
            int rounded = Float.floatToRawIntBits(Math.abs(value) + 0.5f);
            return (short) (sign | (rounded - Float.floatToRawIntBits(0.5f)));
        }
        // Rebase the exponent and drop 13 mantissa bits, rounding ties to even.
        int rounded = magnitude - ((127 - 15) << 23) + 0xfff + ((magnitude >>> 13) & 1);
        return (short) (sign | (rounded >>> 13));
    }

    static float decode(short value) {
        int exponent = (value >>> 10) & 31;
        int fraction = value & 0x3ff;
        if (exponent == 0) return fraction * (value < 0 ? -0x1p-24f : 0x1p-24f);
        int floatExponent = exponent == 31 ? 255 : exponent + (127 - 15);
        return Float.intBitsToFloat(((value & 0x8000) << 16) | (floatExponent << 23) | (fraction << 13));
    }
}
