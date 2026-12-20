package net.vulkanmod.shaderpack.pipeline;

import java.util.Arrays;
import java.util.Objects;

public record IrisBufferSpec(
        String name,
        IrisBufferFormat format,
        double scaleX,
        double scaleY,
        boolean clear,
        float[] clearColor,
        boolean mipmap,
        int sampleCount) {
    public IrisBufferSpec {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(format, "format");
        if (sampleCount <= 0 || Integer.bitCount(sampleCount) != 1) {
            throw new IllegalArgumentException("Iris buffer sample count must be a positive power of two");
        }
        clearColor = clearColor == null ? null : clearColor.clone();
    }

    public IrisBufferSpec(String name, IrisBufferFormat format, double scaleX, double scaleY,
                          boolean clear, float[] clearColor, boolean mipmap) {
        this(name, format, scaleX, scaleY, clear, clearColor, mipmap, 1);
    }

    @Override
    public float[] clearColor() {
        return clearColor == null ? null : clearColor.clone();
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof IrisBufferSpec that
                && name.equals(that.name)
                && format == that.format
                && Double.compare(scaleX, that.scaleX) == 0
                && Double.compare(scaleY, that.scaleY) == 0
                && clear == that.clear
                && Arrays.equals(clearColor, that.clearColor)
                && mipmap == that.mipmap
                && sampleCount == that.sampleCount;
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(name, format, scaleX, scaleY, clear, mipmap, sampleCount);
        return 31 * result + Arrays.hashCode(clearColor);
    }

    @Override
    public String toString() {
        return "IrisBufferSpec[name=" + name + ", format=" + format
                + ", scaleX=" + scaleX + ", scaleY=" + scaleY
                + ", clear=" + clear + ", clearColor=" + Arrays.toString(clearColor)
                + ", mipmap=" + mipmap + ", sampleCount=" + sampleCount + "]";
    }
}
