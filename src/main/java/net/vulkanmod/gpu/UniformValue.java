package net.vulkanmod.gpu;

import org.joml.Matrix4fc;
import org.joml.Vector2fc;
import org.joml.Vector3fc;
import org.joml.Vector4fc;

import java.nio.ByteBuffer;

/** A snapshot of a single uniform value, including packed std140 array elements. */
public final class UniformValue {
    private final UniformType type;
    private final float[] floats;
    private final int[] ints;
    private final int arrayLength;

    private UniformValue(UniformType type, float[] floats, int[] ints, int arrayLength) {
        this.type = type;
        this.floats = floats;
        this.ints = ints;
        this.arrayLength = arrayLength;
    }

    public static UniformValue of(float... values) {
        UniformType type = switch (values.length) {
            case 1 -> UniformType.FLOAT;
            case 2 -> UniformType.VEC2;
            case 3 -> UniformType.VEC3;
            case 4 -> UniformType.VEC4;
            case 16 -> UniformType.MAT4;
            default -> throw new IllegalArgumentException("Expected 1, 2, 3, 4 or 16 floats, got " + values.length);
        };
        return new UniformValue(type, values.clone(), null, 1);
    }

    public static UniformValue of(int value) {
        return new UniformValue(UniformType.INT, null, new int[]{value}, 1);
    }

    public static UniformValue of(Matrix4fc matrix) {
        return new UniformValue(UniformType.MAT4, matrix.get(new float[16]), null, 1);
    }

    public static UniformValue of(Vector2fc value) {
        return of(value.x(), value.y());
    }

    public static UniformValue of(Vector3fc value) {
        return of(value.x(), value.y(), value.z());
    }

    public static UniformValue of(Vector4fc value) {
        return of(value.x(), value.y(), value.z(), value.w());
    }

    public static UniformValue ofArray(UniformType type, float... values) {
        int components = components(type);
        if (values.length == 0 || values.length % components != 0) {
            throw new IllegalArgumentException("Expected whole " + type + " array elements, got " + values.length + " floats");
        }
        return new UniformValue(type, values.clone(), null, values.length / components);
    }

    public static UniformValue ofArray(UniformType type, int... values) {
        if (type != UniformType.INT) throw new IllegalArgumentException("Integer arrays require INT, got " + type);
        if (values.length == 0) throw new IllegalArgumentException("Uniform arrays cannot be empty");
        return new UniformValue(type, null, values.clone(), values.length);
    }

    public UniformType type() {
        return this.type;
    }

    public int arrayLength() {
        return this.arrayLength;
    }

    public int componentCount() {
        return components(this.type);
    }

    public float component(int index) {
        return this.floats[index];
    }

    public int intComponent(int index) {
        return this.ints[index];
    }

    public int integer() {
        return this.ints[0];
    }

    public float[] packedFloats() {
        return this.floats == null ? null : this.floats.clone();
    }

    public int[] packedInts() {
        return this.ints == null ? null : this.ints.clone();
    }

    /** Writes a scalar or a std140 array at buffer offset zero without changing its position. */
    public void writeTo(ByteBuffer buffer) {
        if (this.arrayLength == 1) {
            writePackedTo(buffer);
            return;
        }
        int components = componentCount();
        boolean matrix = this.type == UniformType.MAT4;
        int stride = matrix ? 64 : 16;
        for (int element = 0; element < this.arrayLength; element++) {
            int destination = element * stride;
            for (int byteIndex = 0; byteIndex < stride; byteIndex++) buffer.put(destination + byteIndex, (byte) 0);
            if (this.ints != null) {
                buffer.putInt(destination, this.ints[element]);
            } else {
                for (int component = 0; component < components; component++) {
                    buffer.putFloat(destination + component * Float.BYTES,
                            this.floats[element * components + component]);
                }
            }
        }
    }

    /** Writes the tightly packed source expected by the Vulkan uniform-field copier. */
    public void writePackedTo(ByteBuffer buffer) {
        if (this.ints != null) {
            for (int index = 0; index < this.ints.length; index++) buffer.putInt(index * Integer.BYTES, this.ints[index]);
            return;
        }
        for (int index = 0; index < this.floats.length; index++) buffer.putFloat(index * Float.BYTES, this.floats[index]);
    }

    private static int components(UniformType type) {
        return switch (type) {
            case FLOAT, INT -> 1;
            case VEC2 -> 2;
            case VEC3 -> 3;
            case VEC4 -> 4;
            case MAT4 -> 16;
        };
    }
}
