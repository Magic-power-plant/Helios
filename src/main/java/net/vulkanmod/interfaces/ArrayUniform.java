package net.vulkanmod.interfaces;

import net.vulkanmod.vulkan.shader.layout.Uniform.Info;
import net.vulkanmod.vulkan.util.MappedBuffer;
import org.lwjgl.BufferUtils;

import java.util.function.Supplier;

/** Uniform implementations that replace vanilla's NIO buffers with primitive arrays. */
public interface ArrayUniform {
    Object vulkanmod$values();
    boolean vulkanmod$transpose();

    default Supplier<MappedBuffer> vulkanmod$supplier(Info info) {
        // The std140 size also covers the tightly packed input of Mat3 and PaddedColumns.
        var mapped = MappedBuffer.createFromBuffer(BufferUtils.createByteBuffer(info.size * Float.BYTES));
        var floats = mapped.buffer.asFloatBuffer();
        var integers = mapped.buffer.asIntBuffer();
        int dimension = switch (info.type) {
            case "mat2" -> 2;
            case "mat3" -> 3;
            case "mat4" -> 4;
            default -> 0;
        };
        return () -> {
            // Setters can replace the array after apply(). Always sample it at draw time.
            Object values = vulkanmod$values();
            if (values instanceof int[] data) {
                integers.put(0, data, 0, Math.min(data.length, info.size));
            } else if (values instanceof float[] data) {
                int length = Math.min(data.length, info.size);
                if (dimension > 0 && vulkanmod$transpose()) {
                    int stride = dimension * dimension;
                    for (int base = 0; base + stride <= length; base += stride) {
                        for (int i = 0; i < stride; i++) {
                            floats.put(base + i, data[base + (i % dimension) * dimension + i / dimension]);
                        }
                    }
                } else {
                    floats.put(0, data, 0, length);
                }
            }
            return mapped;
        };
    }
}
