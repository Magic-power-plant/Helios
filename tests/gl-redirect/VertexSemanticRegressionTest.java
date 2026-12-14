package test.glredirect;

import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.gl.VkGlVertexArray;
import net.vulkanmod.integration.opengl.GlVertexDraw;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.VertexInputLayout;
import org.lwjgl.vulkan.VkVertexInputAttributeDescription;
import org.lwjgl.vulkan.VkVertexInputBindingDescription;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL32.*;
import static org.lwjgl.vulkan.VK10.*;

/** Real VAO/CPU stores, draw packing and native layout structs; no game, GL context or GPU.
 * Compile with buffer-stubs, real VkGlBuffer/GlBufferLimits/VkGlVertexArray/GlCompatErrors/
 * GlVertexDraw/VertexInputLayout and cached lwjgl, lwjgl-opengl, lwjgl-vulkan 3.3.1 jars.
 * Run test.glredirect.VertexSemanticRegressionTest with the cached LWJGL Windows natives jar.
 */
public final class VertexSemanticRegressionTest {
    private static int assertions;
    private static final List<GlVertexDraw.Input> POSITION = List.of(new GlVertexDraw.Input(0, "vec4"));

    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    private static void error(int expected, String message) {
        int actual = VRenderSystem.getCompatState().errors().getAndClear();
        check(actual == expected, message + ": expected GL error 0x" + Integer.toHexString(expected)
                + ", got 0x" + Integer.toHexString(actual));
    }
    private static ByteBuffer data(int size) { return ByteBuffer.allocate(size).order(ByteOrder.nativeOrder()); }
    private static ByteBuffer floats(float... values) {
        ByteBuffer bytes = data(values.length * 4);
        for (int i = 0; i < values.length; i++) bytes.putFloat(i * 4, values[i]);
        return bytes;
    }
    /** Scope owns names, not implementation internals; duplicate deletion is deliberately legal. */
    private static final class Scope implements AutoCloseable {
        final List<Integer> vaos = new ArrayList<>(), buffers = new ArrayList<>();
        int vao() { int id = VkGlVertexArray.gen(); vaos.add(id); VkGlVertexArray.bind(id); return id; }
        int buffer(int target, ByteBuffer bytes) {
            int id = VkGlBuffer.glGenBuffers(); buffers.add(id);
            VkGlBuffer.glBindBuffer(target, id); VkGlBuffer.glBufferData(target, bytes, GL_STATIC_DRAW);
            return id;
        }
        int attribute(int location, int size, int type, boolean normalized, boolean integer,
                      int stride, long offset, ByteBuffer bytes) {
            int id = buffer(GL_ARRAY_BUFFER, bytes);
            VkGlVertexArray.pointer(location, size, type, normalized, integer, stride, offset);
            VkGlVertexArray.enable(location, true);
            return id;
        }
        @Override public void close() {
            for (int id : vaos) VkGlVertexArray.delete(id);
            for (int id : buffers) VkGlBuffer.glDeleteBuffers(id);
            VkGlVertexArray.bind(0); VkGlBuffer.glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }
    private static GlVertexDraw.Packet draw(List<GlVertexDraw.Input> inputs, int mode, int first, int count,
                                            boolean indexed, int type, long offset, int instances, int base) {
        return GlVertexDraw.prepare(inputs, true, mode, first, count, indexed, type, offset, instances, base);
    }
    private static GlVertexDraw.Packet arrays(List<GlVertexDraw.Input> inputs, int first, int count, int instances) {
        return draw(inputs, GL_POINTS, first, count, false, 0, 0, instances, 0);
    }
    private static GlVertexDraw.Packet valid(GlVertexDraw.Packet packet, String message) {
        check(packet != null, message + ": packet must exist"); error(GL_NO_ERROR, message); return packet;
    }
    private static void rejected(GlVertexDraw.Packet packet, int code, String message) {
        if (packet != null) packet.close();
        check(packet == null, message + ": no packet may escape"); error(code, message);
    }
    private static void vector(ByteBuffer bytes, int offset, String message, float... expected) {
        for (int i = 0; i < expected.length; i++) {
            float actual = bytes.getFloat(offset + i * 4);
            check(Float.floatToIntBits(actual) == Float.floatToIntBits(expected[i])
                    || (Float.isFinite(actual) && Float.isFinite(expected[i]) && expected[i] != 0
                    && Math.abs(actual - expected[i]) <= Math.abs(expected[i]) * 0.000001f),
                    message + " component " + i + ": expected " + expected[i] + ", got " + actual);
        }
    }
    private static void integers(ByteBuffer bytes, int offset, String message, int... expected) {
        for (int i = 0; i < expected.length; i++) check(bytes.getInt(offset + i * 4) == expected[i],
                message + " component " + i + ": exact integer bit pattern");
    }
    private static void indices(GlVertexDraw.Packet packet, String message, int... expected) {
        check(packet.indexCount == expected.length, message + ": index count");
        int width = packet.indexType == VK_INDEX_TYPE_UINT16 ? 2 : 4;
        check(packet.indices != null && packet.indices.remaining() == width * expected.length, message + ": index bytes");
        for (int i = 0; i < expected.length; i++) {
            int actual = width == 2 ? Short.toUnsignedInt(packet.indices.getShort(i * 2)) : packet.indices.getInt(i * 4);
            check(actual == expected[i], message + " index " + i + ": expected " + expected[i] + ", got " + actual);
        }
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        testVaoOwnershipAndLifetime();
        testInvalidStateIsAtomic();
        testDefaultElementSlot();
        testInterleavedAndFreshStores();
        testScalarConversions();
        testInstancesAndNativeLayout();
        testIndicesAndTopology();
        testDisabledDefaults();
        testCurrentConstants();
        testConstantVectorsAndQueries();
        testProvokingConventions();
        testPrimitiveRestartPacking();
        testMutationVersions();
        testDrawValidation();
        testLayoutValueSemantics();
        error(GL_NO_ERROR, "no unexpected pending errors after cleanup");
        System.out.println("PASS real vertex/VAO/layout semantics assertions=" + assertions);
    }

    private static void testVaoOwnershipAndLifetime() {
        try (Scope s = new Scope()) {
            int a = s.vao(); VkGlVertexArray objectA = VkGlVertexArray.current();
            int vertex = s.attribute(0, 1, GL_FLOAT, false, false, 0, 0, floats(7, 8, 9));
            VkGlBuffer retained = VkGlBuffer.getBuffer(vertex);
            int elementA = s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(3).put(0, (byte) 2).put(1, (byte) 1).put(2, (byte) 0));
            VkGlBuffer retainedElement = VkGlBuffer.getBuffer(elementA);
            int b = s.vao();
            check(VkGlVertexArray.elementBuffer() == null && VRenderSystem.getCompatState().elementArrayBuffer() == 0,
                    "new VAO does not inherit ELEMENT binding");
            int other = s.attribute(0, 1, GL_FLOAT, false, false, 0, 0, floats(40, 50, 60));
            int elementB = s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(2));
            VkGlVertexArray.bind(a);
            check(VkGlVertexArray.current() == objectA && objectA.attribute(0).buffer == retained,
                    "switch restores attribute object identity");
            check(VRenderSystem.getCompatState().arrayBuffer() == other, "ARRAY binding is global, not restored by VAO");
            check(VkGlVertexArray.elementBuffer() == retainedElement
                    && VRenderSystem.getCompatState().elementArrayBuffer() == elementA, "switch restores VAO-owned ELEMENT binding");
            VkGlVertexArray.bind(b);
            check(VRenderSystem.getCompatState().elementArrayBuffer() == elementB, "second VAO owns independent ELEMENT");
            VkGlBuffer.glDeleteBuffers(vertex); VkGlBuffer.glDeleteBuffers(elementA);
            check(VkGlBuffer.getBuffer(vertex) == null && VkGlBuffer.getBuffer(elementA) == null, "deleted names disappear immediately");
            check(retained.byteSize() == 12 && retainedElement.byteSize() == 3, "unbound VAO retains deleted stores");
            VkGlVertexArray.bind(a);
            try (var p = valid(draw(POSITION, GL_TRIANGLES, 0, 3, true, GL_UNSIGNED_BYTE, 0, 1, 0), "draw with retained deleted objects")) {
                vector(p.vertices, 32, "retained CPU vertex data", 9, 0, 0, 1);
                indices(p, "retained ELEMENT data and provoking vertex", 0, 2, 1);
            }
            VkGlVertexArray.delete(a);
            check(VkGlVertexArray.current() == null && VRenderSystem.getCompatState().vertexArray() == 0
                    && VRenderSystem.getCompatState().elementArrayBuffer() == 0, "delete current VAO binds zero");
            check(retained.byteSize() == 0 && retained.getData() == null && retainedElement.getData() == null,
                    "VAO deletion releases final references to deleted stores");
            VkGlVertexArray.bind(b);
            VkGlBuffer currentStore = VkGlBuffer.getBuffer(other);
            VkGlBuffer.glDeleteBuffers(other); VkGlBuffer.glDeleteBuffers(elementB);
            check(VkGlVertexArray.current().attribute(0).buffer == null && VkGlVertexArray.elementBuffer() == null,
                    "buffer deletion detaches attributes and ELEMENT from current VAO");
            check(currentStore.getData() == null && VRenderSystem.getCompatState().arrayBuffer() == 0
                    && VRenderSystem.getCompatState().elementArrayBuffer() == 0, "current deletion unbinds generic state and frees unreferenced store");
            rejected(arrays(POSITION, 0, 1, 1), GL_INVALID_OPERATION, "detached enabled attribute cannot draw");
        }
        try (Scope s = new Scope()) {
            int a = s.vao();
            int name = s.attribute(0, 1, GL_FLOAT, false, false, 0, 0, floats(123));
            VkGlBuffer shared = VkGlBuffer.getBuffer(name);
            int b = s.vao();
            VkGlVertexArray.pointer(0, 1, GL_FLOAT, false, false, 0, 0); VkGlVertexArray.enable(0, true);
            s.vao(); // Neither owner is current when the buffer name is deleted.
            VkGlBuffer.glDeleteBuffers(name);
            VkGlVertexArray.delete(a);
            check(shared.byteSize() == 4, "deleting one VAO does not free another VAO's shared deleted buffer");
            VkGlVertexArray.bind(b);
            try (var p = valid(arrays(POSITION, 0, 1, 1), "second VAO retains shared deleted buffer")) {
                vector(p.vertices, 0, "last shared reference remains readable", 123, 0, 0, 1);
            }
            VkGlVertexArray.delete(b);
            check(shared.getData() == null, "last shared VAO deletion frees deleted buffer");
        }
        error(GL_NO_ERROR, "VAO ownership cleanup");
    }

    private static void testInvalidStateIsAtomic() {
        try (Scope s = new Scope()) {
            int vao = s.vao();
            s.attribute(0, 2, GL_FLOAT, false, false, 8, 0, floats(3, 4));
            VkGlVertexArray.Attribute a = VkGlVertexArray.current().attribute(0);
            VkGlBuffer source = a.buffer;
            VkGlBuffer.glBindBuffer(GL_ARRAY_BUFFER, 0);
            VkGlVertexArray.pointer(0, 4, GL_UNSIGNED_BYTE, true, false, 4, 1);
            error(GL_INVALID_OPERATION, "Pointer without ARRAY buffer");
            check(a.buffer == source && a.size == 2 && a.type == GL_FLOAT && a.stride == 8
                    && a.offset == 0 && !a.normalized && !a.integer && a.enabled, "failed Pointer preserves all captured fields");
            VkGlVertexArray.bind(Integer.MAX_VALUE); error(GL_INVALID_OPERATION, "unknown VAO name");
            check(VRenderSystem.getCompatState().vertexArray() == vao, "failed VAO bind preserves selection");
            VkGlVertexArray.bind(0);
            VkGlVertexArray.enable(0, false); error(GL_INVALID_OPERATION, "Enable with VAO zero");
            VkGlVertexArray.divisor(0, 2); error(GL_INVALID_OPERATION, "Divisor with VAO zero");
            VkGlVertexArray.pointer(0, 1, GL_FLOAT, false, false, 0, 0); error(GL_INVALID_OPERATION, "Pointer with VAO zero");
            int element = s.buffer(GL_ARRAY_BUFFER, data(4));
            VkGlBuffer.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, element); error(GL_NO_ERROR, "ELEMENT binding with VAO zero");
            check(VRenderSystem.getCompatState().elementArrayBuffer() == element, "default ELEMENT bind updates effective state");
            rejected(arrays(POSITION, 0, 1, 1), GL_INVALID_OPERATION, "draw with VAO zero");
            VkGlVertexArray.bind(vao);
            check(a.enabled && a.divisor == 0 && a.buffer == source, "VAO-zero operations do not mutate saved VAO");
            int[][] invalid = {{0, GL_FLOAT, -1}, {5, GL_FLOAT, 0}, {2, GL_FLOAT, -1}, {2, 0x7fffffff, 0}};
            for (int[] spec : invalid) {
                VkGlVertexArray.pointer(0, spec[0], spec[1], true, false, spec[2], 0);
                error(spec[1] == GL_FLOAT ? GL_INVALID_VALUE : GL_INVALID_ENUM, "invalid pointer size/type/stride");
                check(a.buffer == source && a.size == 2 && a.type == GL_FLOAT && a.stride == 8 && !a.normalized,
                        "invalid pointer declaration leaves previous description intact");
            }
            VkGlVertexArray.pointer(0, 2, GL_FLOAT, false, false, 0, -1); error(GL_INVALID_VALUE, "negative pointer offset");
            VkGlVertexArray.pointer(0, 2, GL_FLOAT, false, true, 0, 0); error(GL_INVALID_ENUM, "IPointer rejects floating source type");
            VkGlVertexArray.enable(16, true); error(GL_INVALID_VALUE, "attribute upper bound");
            VkGlVertexArray.divisor(-1, 1); error(GL_INVALID_VALUE, "negative attribute location");
        }
    }

    /** The default slot is a buffer binding, not a drawable VAO or an inherited VAO field. */
    private static void testDefaultElementSlot() {
        try (Scope s = new Scope()) {
            VkGlVertexArray.bind(0);
            int name = s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(8).putInt(0, 17).putInt(4, 29));
            VkGlBuffer object = VkGlBuffer.getBuffer(name);
            VkGlBuffer.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, name); // Same object must not retain twice.
            int[] read = new int[2];
            VkGlBuffer.glGetBufferSubData(GL_ELEMENT_ARRAY_BUFFER, 0, read);
            check(read[0] == 17 && read[1] == 29, "default ELEMENT upload and readback without VAO");
            check(VRenderSystem.getCompatState().elementArrayBuffer() == name && VkGlVertexArray.elementBuffer() == object,
                    "default effective query and buffer resolver agree");
            VkGlBuffer.glBufferSubData(GL_ELEMENT_ARRAY_BUFFER, 4, new int[]{41});
            ByteBuffer mapped = VkGlBuffer.glMapBuffer(GL_ELEMENT_ARRAY_BUFFER, GL_READ_WRITE);
            check(mapped != null && mapped.getInt(4) == 41, "default ELEMENT SubData and Map resolve same store");
            mapped.putInt(0, 53);
            check(VkGlBuffer.glUnmapBuffer(GL_ELEMENT_ARRAY_BUFFER), "default ELEMENT unmap");
            VkGlBuffer.glGetBufferSubData(GL_ELEMENT_ARRAY_BUFFER, 0, read);
            check(read[0] == 53 && read[1] == 41, "default mapped writes visible to readback");
            error(GL_NO_ERROR, "default buffer operations accepted");
            rejected(arrays(List.of(), 0, 1, 1), GL_INVALID_OPERATION, "VAO zero cannot draw arrays with default slot");
            rejected(draw(List.of(), GL_POINTS, 0, 1, true, GL_UNSIGNED_BYTE, 0, 1, 0), GL_INVALID_OPERATION,
                    "VAO zero cannot draw elements from valid default store");
            int vao = s.vao();
            check(VkGlVertexArray.elementBuffer() == null && VRenderSystem.getCompatState().elementArrayBuffer() == 0,
                    "new VAO does not inherit default ELEMENT");
            int own = s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(4).putInt(0, 67));
            VkGlVertexArray.bind(0);
            check(VRenderSystem.getCompatState().elementArrayBuffer() == name, "VAO to zero restores default query");
            VkGlVertexArray.bind(vao);
            check(VRenderSystem.getCompatState().elementArrayBuffer() == own, "zero to VAO restores own query");
            VkGlBuffer.glDeleteBuffers(name); // Default is hidden by a different current VAO binding.
            check(object.getData() == null, "hidden default deletion releases repeated binding exactly once");
            check(VRenderSystem.getCompatState().elementArrayBuffer() == own && VkGlVertexArray.elementBuffer() == VkGlBuffer.getBuffer(own),
                    "hidden default deletion does not change current VAO binding");
            VkGlVertexArray.bind(0);
            check(VkGlVertexArray.elementBuffer() == null && VRenderSystem.getCompatState().elementArrayBuffer() == 0,
                    "hidden default deletion persists when zero rebound");
            int sharedName = s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(4).putInt(0, 79));
            VkGlBuffer shared = VkGlBuffer.getBuffer(sharedName);
            VkGlVertexArray.bind(vao); VkGlBuffer.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, sharedName);
            VkGlVertexArray.bind(0); VkGlBuffer.glDeleteBuffers(sharedName);
            check(VkGlVertexArray.elementBuffer() == null && VRenderSystem.getCompatState().elementArrayBuffer() == 0,
                    "deleting active default clears default query");
            check(shared.byteSize() == 4, "unbound VAO retains shared deleted default object");
            VkGlVertexArray.bind(vao);
            check(VkGlVertexArray.elementBuffer() == shared && VRenderSystem.getCompatState().elementArrayBuffer() == sharedName,
                    "unbound VAO retained identity is not default slot");
            VkGlVertexArray.delete(vao);
            check(shared.getData() == null, "last VAO reference release frees deleted shared store");
            int replacement = s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(4));
            VkGlBuffer replaced = VkGlBuffer.getBuffer(replacement);
            int finalDefault = s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(4));
            VkGlBuffer.glDeleteBuffers(replacement);
            check(replaced.getData() == null, "replacing default binding releases previous reference");
            int temporaryVao = s.vao();
            VkGlVertexArray.delete(temporaryVao);
            check(VRenderSystem.getCompatState().elementArrayBuffer() == finalDefault,
                    "deleting current VAO restores nonzero default slot");
            VkGlBuffer.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
            VkGlBuffer finalObject = VkGlBuffer.getBuffer(finalDefault);
            VkGlBuffer.glDeleteBuffers(finalDefault);
            check(finalObject.getData() == null && VRenderSystem.getCompatState().elementArrayBuffer() == 0,
                    "default unbind releases its reference before name deletion");
            int both = s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(4));
            VkGlBuffer bothObject = VkGlBuffer.getBuffer(both);
            s.vao(); VkGlBuffer.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, both);
            VkGlBuffer.glDeleteBuffers(both);
            check(bothObject.getData() == null && VRenderSystem.getCompatState().elementArrayBuffer() == 0,
                    "deletion clears shared default and current VAO without duplicate reference leaks");
            VkGlVertexArray.bind(0);
            check(VRenderSystem.getCompatState().elementArrayBuffer() == 0, "deleted shared default cannot reappear");
            error(GL_NO_ERROR, "default binding lifecycle cleanup");
        }
    }

    private static void testInterleavedAndFreshStores() {
        try (Scope s = new Scope()) {
            s.vao();
            ByteBuffer records = data(40);
            records.putFloat(4, 1).putFloat(8, 2).put(12, (byte) 0).put(13, (byte) 127).put(14, (byte) 255);
            records.putFloat(20, 3).putFloat(24, 4).put(28, (byte) 255).put(29, (byte) 0).put(30, (byte) 64);
            int id = s.attribute(0, 2, GL_FLOAT, false, false, 16, 4, records);
            VkGlVertexArray.pointer(2, 3, GL_UNSIGNED_BYTE, true, false, 16, 12); VkGlVertexArray.enable(2, true);
            s.attribute(5, 1, GL_SHORT, false, true, 0, 0, data(4).putShort(0, (short) -123).putShort(2, (short) 456));
            List<GlVertexDraw.Input> inputs = List.of(new GlVertexDraw.Input(0, "vec2"), new GlVertexDraw.Input(2, "vec3"), new GlVertexDraw.Input(5, "int"));
            try (var p = valid(arrays(inputs, 0, 2, 1), "interleaved, offset and separate-buffer packing")) {
                check(p.vertices.remaining() == 96 && p.firstVertex == 0 && p.vertexCount == 2, "two vertices contain three expanded vec4 records");
                vector(p.vertices, 0, "first position", 1, 2, 0, 1);
                vector(p.vertices, 48, "second position", 3, 4, 0, 1);
                vector(p.vertices, 16, "normalized RGB", 0, 127f / 255, 1, 1);
                vector(p.vertices, 64, "second normalized RGB", 1, 0, 64f / 255, 1);
                integers(p.vertices, 32, "integer scalar defaults", -123, 0, 0, 1);
                integers(p.vertices, 80, "stride-zero advances by scalar width", 456, 0, 0, 1);
            }
            VkGlBuffer.glBindBuffer(GL_ARRAY_BUFFER, id);
            VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 4, new float[]{91, 92});
            try (var p = valid(arrays(inputs, 0, 1, 1), "draw resolves latest SubData")) { vector(p.vertices, 0, "updated position", 91, 92, 0, 1); }
            records.putFloat(4, -7).putFloat(8, -8);
            VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, records, GL_DYNAMIC_DRAW);
            VkGlBuffer.getBuffer(id).getData().position(36).limit(40);
            try (var p = valid(arrays(inputs, 0, 1, 1), "draw resolves replacement store independently of backing bounds")) {
                vector(p.vertices, 0, "replacement position", -7, -8, 0, 1);
            }
        }
    }

    private static void testScalarConversions() {
        // Fixed GL conversion answers, not a second implementation of the packing algorithm.
        scalar(GL_BYTE, false, data(2).put(0, (byte) -128).put(1, (byte) 127), -128, 127);
        scalar(GL_BYTE, true, data(2).put(0, (byte) -128).put(1, (byte) 127), -1, 1);
        scalar(GL_UNSIGNED_BYTE, false, data(2).put(0, (byte) 0).put(1, (byte) 255), 0, 255);
        scalar(GL_UNSIGNED_BYTE, true, data(2).put(0, (byte) 0).put(1, (byte) 255), 0, 1);
        scalar(GL_SHORT, true, data(4).putShort(0, Short.MIN_VALUE).putShort(2, Short.MAX_VALUE), -1, 1);
        scalar(GL_UNSIGNED_SHORT, true, data(4).putShort(0, (short) 0).putShort(2, (short) -1), 0, 1);
        scalar(GL_INT, true, data(8).putInt(0, Integer.MIN_VALUE).putInt(4, Integer.MAX_VALUE), -1, 1);
        scalar(GL_BYTE, true, data(2).put(0,(byte)0).put(1,(byte)-1),1f/255,-1f/255);
        scalar(GL_SHORT, true, data(4).putShort(0,(short)0).putShort(2,(short)-1),1f/65535,-1f/65535);
        scalar(GL_INT, true, data(8).putInt(0,0).putInt(4,-1),1f/4294967295.0f,-1f/4294967295.0f);
        scalar(GL_UNSIGNED_INT, true, data(8).putInt(0, 0).putInt(4, -1), 0, 1);
        scalar(GL_INT, false, data(8).putInt(0, -123456).putInt(4, 123456), -123456, 123456);
        scalar(GL_UNSIGNED_INT, false, data(8).putInt(0, -1).putInt(4, 17), 4294967296f, 17);
        scalar(GL_FLOAT, false, floats(-0.5f, 2.25f), -0.5f, 2.25f);
        scalar(GL_DOUBLE, false, data(16).putDouble(0, 1.25).putDouble(8, -2.5), 1.25f, -2.5f);
        scalar(GL_HALF_FLOAT, false, data(4).putShort(0, (short) 0x3c00).putShort(2, (short) 0xc000), 1, -2);
        scalar(GL_HALF_FLOAT, false, data(4).putShort(0, (short) 1).putShort(2, (short) 0x8001), Math.scalb(1f, -24), -Math.scalb(1f, -24));
        scalar(GL_HALF_FLOAT, false, data(4).putShort(0, (short) 0x8000).putShort(2, (short) 0x7c00), -0.0f, Float.POSITIVE_INFINITY);
        scalar(GL_HALF_FLOAT, false, data(4).putShort(0, (short) 0xfc00).putShort(2, (short) 0x7e00), Float.NEGATIVE_INFINITY, Float.NaN);
        scalar(GL_FLOAT, false, floats(-0.0f, Float.NaN), -0.0f, Float.NaN);
        integerSourceCase(GL_BYTE, "int", data(1).put(0, (byte) -1), -1);
        integerSourceCase(GL_BYTE, "uint", data(1).put(0, (byte) -1), -1);
        integerSourceCase(GL_UNSIGNED_BYTE, "int", data(1).put(0, (byte) 255), 255);
        integerSourceCase(GL_UNSIGNED_BYTE, "uint", data(1).put(0, (byte) 255), 255);
        integerSourceCase(GL_SHORT, "int", data(2).putShort(0, (short) -1), -1);
        integerSourceCase(GL_SHORT, "uint", data(2).putShort(0, (short) -1), -1);
        integerSourceCase(GL_UNSIGNED_SHORT, "int", data(2).putShort(0, (short) 65535), 65535);
        integerSourceCase(GL_UNSIGNED_SHORT, "uint", data(2).putShort(0, (short) 65535), 65535);
        integerSourceCase(GL_INT, "int", data(4).putInt(0, -1), -1);
        integerSourceCase(GL_INT, "uint", data(4).putInt(0, -1), -1);
        integerSourceCase(GL_UNSIGNED_INT, "int", data(4).putInt(0, -1), -1);
        integerSourceCase(GL_UNSIGNED_INT, "uint", data(4).putInt(0, -1), -1);
    }
    private static void integerSourceCase(int type, String shaderType, ByteBuffer source, int expected) {
        try (Scope s = new Scope()) {
            s.vao(); s.attribute(0, 1, type, false, true, 0, 0, source);
            try (var p = valid(arrays(List.of(new GlVertexDraw.Input(0, shaderType)), 0, 1, 1),
                    "integer source " + type + " to " + shaderType)) {
                integers(p.vertices, 0, "integer source bit pattern", expected, 0, 0, 1);
                int expectedFormat = shaderType.equals("uint") ? VK_FORMAT_R32G32B32A32_UINT : VK_FORMAT_R32G32B32A32_SINT;
                check(p.layout.attributes().get(0).format() == expectedFormat, "integer shader format follows destination category");
            }
        }
    }
    private static void scalar(int type, boolean normalized, ByteBuffer source, float first, float second) {
        try (Scope s = new Scope()) {
            s.vao(); s.attribute(0, 1, type, normalized, false, 0, 0, source);
            try (var p = valid(arrays(POSITION, 0, 2, 1), "scalar conversion type=" + type + " normalized=" + normalized)) {
                vector(p.vertices, 0, "scalar first record", first, 0, 0, 1);
                vector(p.vertices, 16, "scalar second record", second, 0, 0, 1);
            }
        }
    }

    private static void testInstancesAndNativeLayout() {
        try (Scope s = new Scope()) {
            s.vao(); s.attribute(3, 1, GL_FLOAT, false, false, 0, 0, floats(2, 4));
            s.attribute(4, 1, GL_FLOAT, false, false, 0, 0, floats(10, 20, 30, 40, 50)); VkGlVertexArray.divisor(4, 1);
            s.attribute(7, 1, GL_FLOAT, false, false, 0, 0, floats(100, 200, 300)); VkGlVertexArray.divisor(7, 2);
            s.attribute(9, 1, GL_FLOAT, false, false, 0, 0, floats(999)); VkGlVertexArray.divisor(9, -1);
            List<GlVertexDraw.Input> inputs = List.of(new GlVertexDraw.Input(4, "float"), new GlVertexDraw.Input(3, "float"),
                    new GlVertexDraw.Input(7, "float"), new GlVertexDraw.Input(9, "float"));
            try (var p = valid(arrays(inputs, 0, 2, 5), "divisors one, two and unsigned 0xffffffff")) {
                check(p.instanceCount == 5 && p.instances.remaining() == 240 && p.vertices.remaining() == 32, "split vertex/instance streams");
                float[] repeated = {100, 100, 200, 200, 300};
                for (int i = 0; i < 5; i++) {
                    vector(p.instances, i * 48, "divisor one instance " + i, 10 * (i + 1), 0, 0, 1);
                    vector(p.instances, i * 48 + 16, "divisor two instance " + i, repeated[i], 0, 0, 1);
                    vector(p.instances, i * 48 + 32, "unsigned-large divisor instance " + i, 999, 0, 0, 1);
                }
                check(p.layout.bindings().equals(List.of(new VertexInputLayout.Binding(0, 16, VK_VERTEX_INPUT_RATE_VERTEX),
                        new VertexInputLayout.Binding(1, 48, VK_VERTEX_INPUT_RATE_INSTANCE))), "layout splits binding rates with packed strides");
                check(p.layout.attributes().equals(List.of(new VertexInputLayout.Attribute(4, 1, VK_FORMAT_R32G32B32A32_SFLOAT, 0),
                        new VertexInputLayout.Attribute(3, 0, VK_FORMAT_R32G32B32A32_SFLOAT, 0),
                        new VertexInputLayout.Attribute(7, 1, VK_FORMAT_R32G32B32A32_SFLOAT, 16),
                        new VertexInputLayout.Attribute(9, 1, VK_FORMAT_R32G32B32A32_SFLOAT, 32))), "shader locations remain independent of buffer bindings");
                nativeLayout(p.layout);
            }
        }
    }
    private static void nativeLayout(VertexInputLayout layout) {
        try (var bindings = VkVertexInputBindingDescription.calloc(layout.bindings().size() + 2);
             var attributes = VkVertexInputAttributeDescription.calloc(layout.attributes().size() + 2)) {
            bindings.get(0).stride(12345); attributes.get(0).location(12345);
            bindings.position(1).limit(1 + layout.bindings().size());
            attributes.position(1).limit(1 + layout.attributes().size());
            layout.fillBindings(bindings); layout.fillAttributes(attributes);
            check(bindings.position() == 1 && bindings.remaining() == layout.bindings().size(), "fillBindings preserves caller bounds");
            check(attributes.position() == 1 && attributes.remaining() == layout.attributes().size(), "fillAttributes preserves caller bounds");
            for (int i = 0; i < layout.bindings().size(); i++) {
                var expected = layout.bindings().get(i); var actual = bindings.get(i + 1);
                check(actual.binding() == expected.binding() && actual.stride() == expected.stride()
                        && actual.inputRate() == expected.inputRate(), "native binding fields " + i);
            }
            for (int i = 0; i < layout.attributes().size(); i++) {
                var expected = layout.attributes().get(i); var actual = attributes.get(i + 1);
                check(actual.location() == expected.location() && actual.binding() == expected.binding()
                        && actual.format() == expected.format() && actual.offset() == expected.offset(), "native attribute fields " + i);
            }
            bindings.clear(); attributes.clear();
            check(bindings.get(0).stride() == 12345 && attributes.get(0).location() == 12345, "native fills do not overwrite before target position");
            check(bindings.get(bindings.capacity() - 1).stride() == 0 && attributes.get(attributes.capacity() - 1).location() == 0,
                    "native fills do not overwrite after target limit");
            expectIllegal(() -> layout.fillBindings(bindings), "mismatched native binding count rejected");
            expectIllegal(() -> layout.fillAttributes(attributes), "mismatched native attribute count rejected");
        }
    }

    private static void testIndicesAndTopology() {
        try (Scope s = new Scope()) {
            s.vao(); s.attribute(0, 1, GL_FLOAT, false, false, 0, 0, floats(0, 10, 20, 30, 40, 50, 60, 70));
            s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(5).put(0, (byte) 99).put(1, (byte) 2).put(2, (byte) 0).put(3, (byte) 1));
            try (var p = valid(draw(POSITION, GL_TRIANGLES, 0, 3, true, GL_UNSIGNED_BYTE, 1, 1, 2), "u8 plus positive baseVertex")) {
                check(p.indexType == VK_INDEX_TYPE_UINT16, "u8 indices promoted to Vulkan u16"); indices(p, "positive signed baseVertex and last provoking vertex", 3, 4, 2);
                vector(p.vertices, 64, "baseVertex fetches actual vertex", 40, 0, 0, 1);
            }
            VkGlBuffer.glBufferData(GL_ELEMENT_ARRAY_BUFFER, data(6).putShort(0, (short) 4).putShort(2, (short) 2).putShort(4, (short) 3), GL_STATIC_DRAW);
            try (var p = valid(draw(POSITION, GL_TRIANGLES, 0, 3, true, GL_UNSIGNED_SHORT, 0, 1, -2), "u16 plus negative baseVertex")) {
                indices(p, "negative signed baseVertex and last provoking vertex", 1, 2, 0);
            }
            VkGlBuffer.glBufferData(GL_ELEMENT_ARRAY_BUFFER, new int[]{2, 0, 1}, GL_STATIC_DRAW);
            try (var p = valid(draw(POSITION, GL_TRIANGLES, 0, 3, true, GL_UNSIGNED_INT, 0, 1, 0), "u32 source type retained")) {
                check(p.indexType == VK_INDEX_TYPE_UINT32, "u32 draw is not silently narrowed"); indices(p, "u32 triangle cyclic order", 1, 2, 0);
            }
            try (var p = valid(draw(POSITION, GL_TRIANGLE_STRIP, 2, 5, false, 0, 0, 1, 0), "triangle strip with nonzero first")) {
                indices(p, "strip preserves GL alternating winding and last provoking vertex", 4, 2, 3, 5, 4, 3, 6, 4, 5);
                check(p.firstVertex == 0 && p.topology == VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST, "converted strip uses explicit indices and triangle list");
                vector(p.vertices, 64, "absolute indices preserve first and gl_VertexID", 40, 0, 0, 1);
            }
            try (var p = valid(draw(POSITION, GL_TRIANGLE_FAN, 2, 5, false, 0, 0, 1, 0), "triangle fan with nonzero first")) {
                indices(p, "fan anchor, winding and last provoking vertex", 4, 2, 3, 5, 2, 4, 6, 2, 5);
            }
            try (var p = valid(draw(POSITION, GL_LINE_STRIP, 2, 4, false, 0, 0, 1, 0), "line strip")) {
                indices(p, "line strip adjacency and last provoking vertex", 3, 2, 4, 3, 5, 4);
                check(p.topology == VK_PRIMITIVE_TOPOLOGY_LINE_LIST, "line strip lowered to line list");
            }
            VkGlBuffer.glBufferData(GL_ELEMENT_ARRAY_BUFFER, new int[]{6, 2, 5, 3, 4}, GL_STATIC_DRAW);
            try (var p = valid(draw(POSITION, GL_TRIANGLE_STRIP, 0, 5, true, GL_UNSIGNED_INT, 0, 1, -1), "indexed strip and signed base")) {
                indices(p, "indexed strip winding and provoking vertex use source order", 4, 5, 1, 2, 4, 1, 3, 4, 2);
            }
            try (var p = valid(draw(POSITION, GL_POINTS, 2, 3, false, 0, 0, 1, 0), "direct points")) {
                check(p.indices == null && p.firstVertex == 2 && p.vertexCount == 3, "points preserve first/count without inventing indices");
                check(p.topology == VK_PRIMITIVE_TOPOLOGY_POINT_LIST, "points topology");
            }
            try (var p = valid(draw(POSITION, GL_LINES, 2, 5, false, 0, 0, 1, 0), "line list with incomplete tail")) {
                indices(p, "line list reverses endpoints for flat shading and discards odd tail", 3, 2, 5, 4);
                check(p.firstVertex == 0, "converted line list uses absolute vertex IDs");
            }
            try (var p = valid(draw(POSITION, GL_TRIANGLES, 2, 5, false, 0, 0, 1, 0), "triangle list with incomplete tail")) {
                indices(p, "triangle list rotates last to first without changing winding and discards tail", 4, 2, 3);
                check(p.firstVertex == 0, "converted triangle list uses absolute vertex IDs");
            }
            for (int mode : new int[]{GL_TRIANGLE_STRIP, GL_TRIANGLE_FAN}) {
                try (var p = valid(draw(POSITION, mode, 0, 2, false, 0, 0, 1, 0), "incomplete primitive")) {
                    check(p.indexCount == 0 && p.empty(), "fewer than three vertices produce no triangle");
                }
            }
        }
        try (Scope s = new Scope()) {
            s.vao(); s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(1).put(0, (byte) 255));
            try (var p = valid(draw(List.of(), GL_POINTS, 0, 1, true, GL_UNSIGNED_BYTE, 0, 1, 65281), "baseVertex crosses u16 boundary")) {
                check(p.indexType == VK_INDEX_TYPE_UINT32, "adjusted value 65536 requires u32"); indices(p, "no truncation after u8 plus base", 65536);
            }
        }
    }

    private static void testDisabledDefaults() {
        try (Scope s = new Scope()) {
            s.vao();
            List<GlVertexDraw.Input> inputs = List.of(new GlVertexDraw.Input(0, "vec4"), new GlVertexDraw.Input(1, "ivec4"), new GlVertexDraw.Input(2, "uvec4"));
            try (var p = valid(arrays(inputs, 0, 2, 1), "disabled attributes use initial current values without ARRAY buffers")) {
                for (int i = 0; i < 2; i++) {
                    vector(p.vertices, i * 48, "disabled float default", 0, 0, 0, 1);
                    integers(p.vertices, i * 48 + 16, "disabled signed default", 0, 0, 0, 1);
                    integers(p.vertices, i * 48 + 32, "disabled unsigned default", 0, 0, 0, 1);
                }
                check(p.layout.attributes().get(1).format() == VK_FORMAT_R32G32B32A32_SINT
                        && p.layout.attributes().get(2).format() == VK_FORMAT_R32G32B32A32_UINT, "integer shader defaults use integer Vulkan formats");
                nativeLayout(p.layout);
            }
            s.attribute(0, 1, GL_FLOAT, false, false, 0, 0, floats(77)); VkGlVertexArray.enable(0, false); VkGlVertexArray.divisor(0, 2);
            try (var p = valid(arrays(POSITION, 0, 1, 3), "disabled array ignores stored pointer and divisor")) {
                vector(p.vertices, 0, "disabled pointer is not fetched", 0, 0, 0, 1);
                check(p.layout.bindings().size() == 1 && p.layout.bindings().get(0).inputRate() == VK_VERTEX_INPUT_RATE_VERTEX,
                        "disabled divisor must not create instance binding");
            }
        }
    }

    private static void testCurrentConstants() {
        var c=VRenderSystem.getCompatState().vertexAttributes();c.reset();
        try(Scope s=new Scope()) {
            int first=s.vao();
            c.set(0,1.25,-2.5,7);c.setInteger(1,false,Integer.MIN_VALUE,-17,23);c.setInteger(2,true,0xffffffff,0x80000000,3);
            List<GlVertexDraw.Input> inputs=List.of(new GlVertexDraw.Input(0,"vec4"),new GlVertexDraw.Input(1,"ivec4"),new GlVertexDraw.Input(2,"uvec4"));
            try(var p=valid(arrays(inputs,0,2,3),"configured current constants")) {
                for(int i=0;i<2;i++) {vector(p.vertices,i*48,"floating constants",1.25f,-2.5f,7,1);integers(p.vertices,i*48+16,"signed constants",Integer.MIN_VALUE,-17,23,1);integers(p.vertices,i*48+32,"uint constants preserve high bits",-1,Integer.MIN_VALUE,3,1);}
                check(p.layout.attributes().get(2).format()==VK_FORMAT_R32G32B32A32_UINT,"uvec current uses UINT format");
                check(p.instances.remaining()==0&&p.layout.bindings().size()==1,"constants do not create instanced stream");
            }
            int second=s.vao();VkGlVertexArray.bind(first);VkGlVertexArray.delete(first);VkGlVertexArray.bind(second);
            try(var p=valid(arrays(POSITION,0,1,1),"constants survive switching and deleting VAO")){vector(p.vertices,0,"context owned constant",1.25f,-2.5f,7,1);}
            check(!VkGlVertexArray.current().attribute(0).enabled&&VkGlVertexArray.current().attribute(0).size==4,"constant write does not change VAO format");
            s.attribute(0,1,GL_FLOAT,false,false,0,0,floats(55));
            try(var p=valid(arrays(POSITION,0,1,1),"enabled buffer still overrides current")){vector(p.vertices,0,"enabled buffer",55,0,0,1);}
            VkGlVertexArray.enable(0,false);
            try(var p=valid(arrays(POSITION,0,1,1),"disabled buffer reveals retained current")){vector(p.vertices,0,"retained current",1.25f,-2.5f,7,1);}
            c.set(0,(double)1.0000000001);check(c.doubleValue(0,0)==1.0000000001,"double current retains precision");
            try(var p=valid(arrays(POSITION,0,1,1),"double constant converted for float shader")){vector(p.vertices,0,"double to float",1,0,0,1);}
            c.setInteger(0,true,-1);
            try(var p=valid(arrays(POSITION,0,1,1),"unsigned value converts numerically for float shader")){vector(p.vertices,0,"uint numeric conversion",4294967295.0f,0,0,1);}
            int[] types={GL_BYTE,GL_UNSIGNED_BYTE,GL_SHORT,GL_UNSIGNED_SHORT,GL_INT,GL_UNSIGNED_INT};
            long[] lo={-128,0,-32768,0,Integer.MIN_VALUE,0},hi={127,255,32767,65535,Integer.MAX_VALUE,0xffffffffL};
            for(int i=0;i<types.length;i++) {
                c.setNormalized(0,types[i],lo[i],hi[i]);error(0,"normalized integer set");
                try(var p=valid(arrays(POSITION,0,1,1),"normalized integer endpoint "+types[i])){vector(p.vertices,0,"normalized endpoints",i%2==0?-1:0,1,0,1);}
            }
            for(int n=1;n<=4;n++) {
                int word=1023|(512<<10)|(17<<20)|(3<<30);c.setPacked(0,n,0x8368,true,word);
                try(var p=valid(arrays(POSITION,0,1,1),"unsigned normalized packed "+n)){vector(p.vertices,0,"packed and defaults",1,n>=2?512f/1023:0,n>=3?17f/1023:0,n==4?1:1);}
            }
            int signed=512|(511<<10)|(1023<<20)|(2<<30);c.setPacked(0,4,0x8D9F,false,signed);
            try(var p=valid(arrays(POSITION,0,1,1),"signed packed sign extension")){vector(p.vertices,0,"packed signed components",-512,511,-1,-2);}
            c.setPacked(0,4,0x8D9F,true,signed);
            try(var p=valid(arrays(POSITION,0,1,1),"signed normalized packed endpoints")){vector(p.vertices,0,"packed signed normalized",-1,1,-1f/1023,-1);}
            c.set(0,9);c.setPackedPointer(-1,4,0x8368,false,1L);error(GL_INVALID_VALUE,"invalid packed index never reads pointer");
            c.setPackedPointer(0,4,0x8C3B,false,1L);error(GL_INVALID_ENUM,"invalid packed type never reads pointer");
            c.setPackedPointer(0,0,0x8368,false,1L);error(GL_INVALID_VALUE,"invalid packed size never reads pointer");
            c.set(0,9);c.setPacked(0,4,0x8C3B,false,0);error(GL_INVALID_ENUM,"GL4 packed float type refused");
            c.setPacked(0,0,0x8368,false,0);error(GL_INVALID_VALUE,"invalid packed size refused");
            c.set(-1,2);error(GL_INVALID_VALUE,"negative index refused");c.set(16,2);error(GL_INVALID_VALUE,"upper index refused");
            c.set(0,new double[0]);error(GL_INVALID_VALUE,"zero component set refused");
            try(var p=valid(arrays(POSITION,0,1,1),"failed setters atomic")){vector(p.vertices,0,"failed sets leave previous current",9,0,0,1);}
        }finally{c.reset();}
        error(0,"constant context cleanup");
    }
    private static void testConstantVectorsAndQueries() {
        var c=VRenderSystem.getCompatState().vertexAttributes();c.reset();
        try(Scope s=new Scope();var stack=org.lwjgl.system.MemoryStack.stackPush()) {
            VkGlVertexArray.bind(0);
            c.setVector(3,3,GL_SHORT,false,false,new short[]{-3,4,5});error(0,"ordinary short vector no VAO");
            double[] doubles={-9,-9,-9,-9};check(VkGlVertexArray.query(3,0x8626,1,doubles),"current query without VAO");
            check(doubles[0]==-3&&doubles[1]==4&&doubles[2]==5&&doubles[3]==1,"short numeric conversion with default w");
            java.nio.FloatBuffer fv=java.nio.FloatBuffer.wrap(new float[]{99,2,3,4,88});fv.position(1);fv.limit(4);
            c.setVector(3,3,GL_FLOAT,false,false,fv.asReadOnlyBuffer());check(fv.position()==1&&fv.limit()==4,"set vector preserves NIO range");
            java.nio.DoubleBuffer out=java.nio.DoubleBuffer.wrap(new double[]{99,99,99,99,99,99});out.position(1);out.limit(5);
            check(VkGlVertexArray.query(3,0x8626,1,out),"NIO current query");check(out.position()==1&&out.limit()==5&&out.get(0)==99&&out.get(1)==2&&out.get(4)==1,"query preserves position limit sentinel");
            check(!VkGlVertexArray.query(3,0x8626,1,out.asReadOnlyBuffer()),"readonly query rejected");error(GL_INVALID_VALUE,"readonly output");
            c.setVector(3,4,GL_FLOAT,false,false,new float[]{11});error(GL_INVALID_VALUE,"short input rejected");
            c.setVector(3,2,GL_INT,false,false,new float[]{8,9});error(GL_INVALID_VALUE,"wrong typed vector rejected");
            c.setVector(3,2,GL_FLOAT,false,false,0L);error(GL_INVALID_VALUE,"null raw pointer rejected");
            c.setVector(3,2,GL_FLOAT,true,false,new float[]{1,2});error(GL_INVALID_ENUM,"float normalized source rejected");
            c.setVector(3,2,GL_DOUBLE,false,true,new double[]{1,2});error(GL_INVALID_ENUM,"integer double source rejected");
            long raw=stack.nmalloc(8,32);org.lwjgl.system.MemoryUtil.memPutInt(raw,-1);org.lwjgl.system.MemoryUtil.memPutInt(raw+4,0x80000000);
            c.setVector(3,2,GL_UNSIGNED_INT,false,true,raw);error(0,"raw uint pointer");
            int[] iv={7,7,7,7};check(VkGlVertexArray.query(3,0x8626,4,iv),"uint current query");check(iv[0]==-1&&iv[1]==Integer.MIN_VALUE&&iv[2]==0&&iv[3]==1,"uint query raw bits and default fill");
            check(VkGlVertexArray.query(3,0x8626,1,doubles)&&doubles[0]==4294967295.0&&doubles[1]==2147483648.0,"uint query to double numerical not signed");
            for(int type:new int[]{GL_BYTE,GL_UNSIGNED_BYTE,GL_SHORT,GL_UNSIGNED_SHORT,GL_INT,GL_UNSIGNED_INT,GL_FLOAT,GL_DOUBLE}) {
                Object array=switch(type){case GL_BYTE,GL_UNSIGNED_BYTE->new byte[]{-1,2,3,4};case GL_SHORT,GL_UNSIGNED_SHORT->new short[]{-1,2,3,4};case GL_INT,GL_UNSIGNED_INT->new int[]{-1,2,3,4};case GL_FLOAT->new float[]{-1,2,3,4};default->new double[]{-1,2,3,4};};
                for(int n=1;n<=4;n++){c.setVector(3,n,type,false,false,array);error(0,"all ordinary typed vectors");check(c.doubleValue(3,3)==(n==4?4:1),"vector default w");}
            }
            c.set(3,2.75,-2.75,3.5,1);check(VkGlVertexArray.query(3,0x8626,2,iv),"ordinary int current query");check(iv[0]==3&&iv[1]==-3,"ordinary int query nearest rounding");
            c.set(3,4294967296.0,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NaN);
            check(VkGlVertexArray.query(3,0x8626,2,iv),"ordinary integer query saturates unrepresentable values");
            check(iv[0]==Integer.MAX_VALUE&&iv[1]==Integer.MAX_VALUE&&iv[2]==Integer.MIN_VALUE&&iv[3]==0,"large and infinite values do not wrap; NaN deterministic zero");
            c.set(3,2147483646.75,-2147483647.75,2147483647.25,-2147483648.25);
            check(VkGlVertexArray.query(3,0x8626,2,iv)&&iv[0]==Integer.MAX_VALUE&&iv[1]==Integer.MIN_VALUE&&iv[2]==Integer.MAX_VALUE&&iv[3]==Integer.MIN_VALUE,"ordinary nearest conversion saturates near both boundaries");
            c.set(3,2.75,-2.75,3.5,1);check(VkGlVertexArray.query(3,0x8626,3,iv)&&iv[0]==2&&iv[1]==-2,"integer query floating current truncates");
            java.util.Arrays.fill(iv,123);check(VkGlVertexArray.query(0,0x8626,2,iv),"original 3.3 core retains index zero current state");error(0,"index zero original core rule");check(iv[0]==0&&iv[3]==1,"index zero current defaults");
            java.util.Arrays.fill(iv,123);check(!VkGlVertexArray.query(16,0x8626,2,iv),"invalid current index");error(GL_INVALID_VALUE,"invalid current index rule");check(iv[0]==123&&iv[3]==123,"failed current query leaves output");
            check(!VkGlVertexArray.query(16,0x8626,2,iv),"out of range current");error(GL_INVALID_VALUE,"index query range");
            check(!VkGlVertexArray.query(3,0x1234,2,iv),"unknown pname");error(GL_INVALID_ENUM,"unknown pname");
            check(!VkGlVertexArray.query(3,0x8622,2,iv),"format requires bound VAO");error(GL_INVALID_OPERATION,"format no VAO");
            check(!VkGlVertexArray.queryPointer(3,0x8645,new long[]{99}),"pointer requires VAO");error(GL_INVALID_OPERATION,"pointer no VAO");
            s.vao();int buffer=s.attribute(3,2,GL_SHORT,true,false,12,6,data(20));VkGlVertexArray.divisor(3,-1);
            int[] names={0x8622,0x8623,0x8624,0x8625,0x886A,0x88FD,0x889F};int[] expected={1,2,12,GL_SHORT,1,0,buffer};
            for(int i=0;i<names.length;i++) {check(VkGlVertexArray.query(3,names[i],2,iv),"format query "+names[i]);check(iv[0]==expected[i],"format field "+names[i]);}
            check(VkGlVertexArray.query(3,0x88FE,1,doubles)&&doubles[0]==4294967295.0,"divisor unsigned numeric query");
            check(VkGlVertexArray.pointer(3,0x8645)==6,"raw pointer offset getter");
            long[] pointer={99};check(VkGlVertexArray.queryPointer(3,0x8645,pointer)&&pointer[0]==6,"pointer array query");
            check(VkGlVertexArray.queryPointer(3,0x8645,raw)&&org.lwjgl.system.MemoryUtil.memGetAddress(raw)==6,"native pointer query");
            var pb=stack.mallocPointer(2);pb.put(0,99);pb.position(1);check(VkGlVertexArray.queryPointer(3,0x8645,pb)&&pb.position()==1&&pb.get(0)==99&&pb.get(1)==6,"PointerBuffer position range preserved");
            check(!VkGlVertexArray.queryPointer(3,0x8626,pointer),"invalid pointer pname");error(GL_INVALID_ENUM,"pointer pname");check(pointer[0]==6,"failed pointer output stable");
            check(!VkGlVertexArray.query(3,0x8626,2,new int[3]),"short current output rejected");error(GL_INVALID_VALUE,"current needs four outputs");
            check(!VkGlVertexArray.query(3,0x8622,2,0L),"null query pointer rejected");error(GL_INVALID_VALUE,"null query output");
            c.setPacked(3,2,0x8368,false,new int[]{1|(2<<10)});check(c.doubleValue(3,0)==1&&c.doubleValue(3,1)==2&&c.doubleValue(3,3)==1,"packed array input");
            c.setPackedPointer(3,1,0x8368,false,raw);check(c.doubleValue(3,0)==6,"packed pointer input");
        }finally{c.reset();}
        error(0,"vector/query cleanup");
    }

    private static void testProvokingConventions() {
        var state=VRenderSystem.getCompatState();state.vertexAttributes().reset();
        try(Scope s=new Scope()) {
            s.vao();s.attribute(0,1,GL_FLOAT,false,false,0,0,floats(0,1,2,3,4,5));
            ByteBuffer ids=data(24);for(int i=0;i<6;i++)ids.putInt(i*4,100+i);
            s.attribute(1,1,GL_INT,false,true,0,0,ids);state.vertexAttributes().setInteger(2,false,17);
            var inputs=List.of(new GlVertexDraw.Input(0,"float"),new GlVertexDraw.Input(1,"int"),new GlVertexDraw.Input(2,"int"));
            int[] modes={GL_LINES,GL_LINE_STRIP,GL_TRIANGLES,GL_TRIANGLE_STRIP,GL_TRIANGLE_FAN};
            int[][] first={{0,1,2,3,4,5},{0,1,1,2,2,3,3,4,4,5},{0,1,2,3,4,5},{0,1,2,1,3,2,2,3,4,3,5,4},{1,2,0,2,3,0,3,4,0,4,5,0}};
            int[][] last={{1,0,3,2,5,4},{1,0,2,1,3,2,4,3,5,4},{2,0,1,5,3,4},{2,0,1,3,2,1,4,2,3,5,4,3},{2,0,1,3,0,2,4,0,3,5,0,4}};
            for(int convention:new int[]{0x8E4D,0x8E4E}) {
                state.provokingConvention=convention;
                try(var p=valid(draw(inputs,GL_POINTS,0,6,false,0,0,1,0),"point provoking convention")) {
                    check(p.indices==null,"point conventions require no index conversion");
                    for(int i=0;i<6;i++)check(p.vertices.getInt(i*48+16)==100+i&&p.vertices.getInt(i*48+32)==17,"point varying and current constant data");
                }
                for(int m=0;m<modes.length;m++) {
                    int[] expected=convention==0x8E4D?first[m]:last[m];
                    try(var p=valid(draw(inputs,modes[m],0,6,false,0,0,1,0),"provoking mode="+modes[m]+" convention="+convention)) {
                        indices(p,"GL3.3 table2.14 actual source indices",expected);
                        int width=m<2?2:3;
                        for(int i=0;i<expected.length;i+=width) {
                            int source=Short.toUnsignedInt(p.indices.getShort(i*2));
                            check(p.vertices.getInt(source*48+16)==100+expected[i],"Vulkan FIRST consumes GL selected flat integer source");
                            check(p.vertices.getInt(source*48+32)==17,"flat current constant independent of selected source");
                        }
                    }
                }
                s.buffer(GL_ELEMENT_ARRAY_BUFFER,data(6).put(0,(byte)5).put(1,(byte)4).put(2,(byte)3).put(3,(byte)2).put(4,(byte)1).put(5,(byte)0));
                try(var p=valid(draw(inputs,GL_TRIANGLE_FAN,0,6,true,GL_UNSIGNED_BYTE,0,1,0),"indexed fan provoking convention")) {
                    int[] order=convention==0x8E4D?first[4]:last[4],expected=new int[order.length];for(int i=0;i<order.length;i++)expected[i]=5-order[i];
                    indices(p,"indexed provoking selects original input order",expected);
                }
            }
        } finally {state.provokingConvention=0x8E4E;state.vertexAttributes().reset();}
        error(0,"provoking cleanup");
    }

    private static ByteBuffer elementValues(int type,int... values) {
        int width=type==GL_UNSIGNED_BYTE?1:type==GL_UNSIGNED_SHORT?2:4;
        ByteBuffer out=data(width*values.length);
        for(int i=0;i<values.length;i++)if(width==1)out.put(i,(byte)values[i]);else if(width==2)out.putShort(i*2,(short)values[i]);else out.putInt(i*4,values[i]);
        return out;
    }
    private static void testPrimitiveRestartPacking() {
        var state=VRenderSystem.getCompatState();state.restartEnabled=true;state.provokingConvention=0x8E4E;
        try(Scope s=new Scope()) {
            s.vao();s.attribute(0,1,GL_FLOAT,false,false,0,0,floats(100,101,102,103,104,105,106,107));
            for(int type:new int[]{GL_UNSIGNED_BYTE,GL_UNSIGNED_SHORT,GL_UNSIGNED_INT}) {
                int marker=type==GL_UNSIGNED_BYTE?255:type==GL_UNSIGNED_SHORT?65535:-1;state.restartIndex=marker;
                s.buffer(GL_ELEMENT_ARRAY_BUFFER,elementValues(type,1,marker,2));
                try(var p=valid(draw(POSITION,GL_POINTS,0,3,true,type,0,2,1),"restart before baseVertex type="+type)) {
                    indices(p,"only real vertices survive restart",2,3);
                    vector(p.vertices,32,"baseVertex real payload",102,0,0,1);vector(p.vertices,48,"second surviving payload",103,0,0,1);
                    check(p.instanceCount==2,"restart retains instance count");
                }
                state.restartIndex=0;s.buffer(GL_ELEMENT_ARRAY_BUFFER,elementValues(type,0,2,0,3));
                try(var p=valid(draw(POSITION,GL_POINTS,0,4,true,type,0,1,-1),"restart excluded before negative baseVertex")){indices(p,"zero marker not adjusted to negative vertex",1,2);}
                if(type!=GL_UNSIGNED_INT) {
                    state.restartIndex=type==GL_UNSIGNED_BYTE?257:65537;s.buffer(GL_ELEMENT_ARRAY_BUFFER,elementValues(type,1));
                    try(var p=valid(draw(POSITION,GL_POINTS,0,1,true,type,0,1,0),"oversized restart index never narrows")){indices(p,"raw index one is not truncated sentinel",1);}
                }
                state.restartIndex=marker;s.buffer(GL_ELEMENT_ARRAY_BUFFER,elementValues(type,marker,marker,marker));
                try(var p=valid(draw(POSITION,GL_POINTS,0,3,true,type,0,1,0),"all markers empty")){check(p.empty()&&p.indexCount==0&&p.vertices==null,"all markers cause no vertex fetch allocation");}
                try(var p=valid(draw(POSITION,GL_POINTS,0,0,true,type,0,1,0),"zero source count restart")){check(p.empty(),"count zero remains no-op");}
                try(var p=valid(draw(POSITION,GL_POINTS,0,3,true,type,0,0,0),"zero instances restart")){check(p.empty(),"instance zero remains no-op");}
            }
            state.restartIndex=9;s.buffer(GL_ELEMENT_ARRAY_BUFFER,elementValues(GL_UNSIGNED_BYTE,0,1,2,9,3,4,5,6));
            for(int convention:new int[]{0x8E4D,0x8E4E}) {
                state.provokingConvention=convention;
                try(var p=valid(draw(POSITION,GL_TRIANGLE_STRIP,0,8,true,GL_UNSIGNED_BYTE,0,1,0),"strip parity restarts")) {
                    if(convention==0x8E4D)indices(p,"strip FIRST after odd length segment",0,1,2,3,4,5,4,6,5);
                    else indices(p,"strip LAST after odd length segment",2,0,1,5,3,4,6,5,4);
                }
                try(var p=valid(draw(POSITION,GL_TRIANGLE_FAN,0,8,true,GL_UNSIGNED_BYTE,0,1,0),"fan anchor restarts")) {
                    if(convention==0x8E4D)indices(p,"fan FIRST new anchor and provoking",1,2,0,4,5,3,5,6,3);
                    else indices(p,"fan LAST new anchor and provoking",2,0,1,5,3,4,6,3,5);
                }
                try(var p=valid(draw(POSITION,GL_LINE_STRIP,0,8,true,GL_UNSIGNED_BYTE,0,1,0),"line strip restarts")) {
                    if(convention==0x8E4D)indices(p,"line strip FIRST no boundary connection",0,1,1,2,3,4,4,5,5,6);
                    else indices(p,"line strip LAST no boundary connection",1,0,2,1,4,3,5,4,6,5);
                }
            }
            state.provokingConvention=0x8E4E;s.buffer(GL_ELEMENT_ARRAY_BUFFER,elementValues(GL_UNSIGNED_BYTE,9,0,9,1,2,9,3,4,5,9,9));
            try(var p=valid(draw(POSITION,GL_LINES,0,11,true,GL_UNSIGNED_BYTE,0,1,0),"line list discards each incomplete tail")){indices(p,"line list no cross-marker primitive",2,1,4,3);}
            try(var p=valid(draw(POSITION,GL_TRIANGLES,0,11,true,GL_UNSIGNED_BYTE,0,1,0),"triangle list discards each incomplete tail")){indices(p,"triangles no cross-marker primitive",5,3,4);}
            state.restartIndex=1;
            try(var p=valid(arrays(POSITION,0,3,1),"nonindexed restart ignored")){check(p.indices==null&&p.vertexCount==3,"nonindexed points retain all vertices");vector(p.vertices,16,"nonindexed sentinel value still fetched",101,0,0,1);}
            rejected(draw(POSITION,GL_POINTS,0,-1,true,GL_UNSIGNED_BYTE,0,1,0),GL_INVALID_VALUE,"restart negative count still rejected");
            rejected(draw(POSITION,GL_POINTS,0,1,true,GL_UNSIGNED_BYTE,0,-1,0),GL_INVALID_VALUE,"restart negative instances rejected");
            VkGlBuffer.glMapBuffer(GL_ELEMENT_ARRAY_BUFFER,GL_READ_ONLY);
            rejected(draw(POSITION,GL_POINTS,0,1,true,GL_UNSIGNED_BYTE,0,1,0),GL_INVALID_OPERATION,"restart mapped EBO still rejected");VkGlBuffer.glUnmapBuffer(GL_ELEMENT_ARRAY_BUFFER);
            rejected(draw(POSITION,GL_POINTS,0,12,true,GL_UNSIGNED_BYTE,0,1,0),GL_INVALID_OPERATION,"restart EBO bounds still checked");
        }finally{state.restartEnabled=false;state.restartIndex=0;state.provokingConvention=0x8E4E;}
        error(0,"restart cleanup");
    }
    private static void testMutationVersions() {
        final int[] changes={0};var constants=new net.vulkanmod.integration.opengl.GlVertexAttributeConstants(16,VRenderSystem.getCompatState().errors()::record,()->changes[0]++);
        int initial=changes[0];constants.set(2,7);check(changes[0]==initial+1,"successful current mutation invokes context callback");
        constants.set(16,7);error(GL_INVALID_VALUE,"invalid callback set");check(changes[0]==initial+1,"failed current mutation does not invoke callback");
        constants.reset();check(changes[0]==initial+2,"current reset invalidates context token");
        try(Scope s=new Scope()) {
            long before=net.vulkanmod.integration.opengl.GlDrawStateVersion.resourcesVersion();s.vao();
            check(net.vulkanmod.integration.opengl.GlDrawStateVersion.resourcesVersion()>before,"VAO change advances actual resource generation");
            int id=s.buffer(GL_ARRAY_BUFFER,floats(1));before=net.vulkanmod.integration.opengl.GlDrawStateVersion.resourcesVersion();
            VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER,0,new float[]{2});check(net.vulkanmod.integration.opengl.GlDrawStateVersion.resourcesVersion()>before,"CPU buffer write advances resource generation");
            before=net.vulkanmod.integration.opengl.GlDrawStateVersion.resourcesVersion();VkGlBuffer.glGetBufferParameteri(GL_ARRAY_BUFFER,GL_BUFFER_SIZE);VkGlVertexArray.pointer(1,0x8645);VkGlBuffer.getBuffer(id);
            check(net.vulkanmod.integration.opengl.GlDrawStateVersion.resourcesVersion()==before,"buffer and VAO read-only queries do not invalidate token");
        }
        error(0,"mutation version cleanup");
    }

    private static void testDrawValidation() {
        try (Scope s = new Scope()) {
            s.vao(); int source = s.attribute(0, 1, GL_FLOAT, false, false, 0, 0, floats(1, 2, 3));
            rejected(GlVertexDraw.prepare(POSITION, false, GL_TRIANGLES, 0, 1, false, 0, 0, 1, 0), GL_INVALID_OPERATION, "missing linked program");
            for (int mode : new int[]{GL_LINE_LOOP, GL_QUADS, GL_POLYGON, -1})
                rejected(draw(POSITION, mode, 0, 1, false, 0, 0, 1, 0), GL_INVALID_ENUM, "unsupported mode " + mode);
            rejected(arrays(POSITION, -1, 1, 1), GL_INVALID_VALUE, "negative first");
            rejected(arrays(POSITION, 0, -1, 1), GL_INVALID_VALUE, "negative count");
            rejected(arrays(POSITION, 0, 1, -1), GL_INVALID_VALUE, "negative instances");
            rejected(arrays(POSITION, 2, 2, 1), GL_INVALID_OPERATION, "vertex range exceeds store");
            rejected(arrays(POSITION, Integer.MAX_VALUE, 2, 1), GL_INVALID_OPERATION, "first plus count must not overflow");
            VkGlBuffer.glMapBuffer(GL_ARRAY_BUFFER, GL_READ_ONLY);
            rejected(arrays(POSITION, 0, 1, 1), GL_INVALID_OPERATION, "mapped vertex source");
            check(VkGlBuffer.glUnmapBuffer(GL_ARRAY_BUFFER), "vertex map cleanup");
            s.attribute(12, 1, GL_FLOAT, false, false, 0, 0, floats(1));
            rejected(arrays(POSITION, 0, 2, 1), GL_INVALID_OPERATION, "all enabled arrays checked even when shader does not consume them");
            VkGlVertexArray.enable(12, false);
            VkGlBuffer.glBindBuffer(GL_ARRAY_BUFFER, source);
            VkGlVertexArray.pointer(0, 1, GL_FLOAT, false, false, Integer.MAX_VALUE, Long.MAX_VALUE - 4);
            rejected(arrays(POSITION, 0, 2, 1), GL_INVALID_OPERATION, "offset plus stride overflow rejected");
            VkGlVertexArray.pointer(0, 1, GL_FLOAT, false, false, 0, 0);
            rejected(arrays(List.of(new GlVertexDraw.Input(0, "ivec4")), 0, 1, 1), GL_INVALID_OPERATION, "float Pointer cannot feed ivec input");
            rejected(arrays(List.of(new GlVertexDraw.Input(0, "vec4"), new GlVertexDraw.Input(0, "float")), 0, 1, 1), GL_INVALID_OPERATION, "duplicate shader location");
            rejected(arrays(List.of(new GlVertexDraw.Input(16, "vec4")), 0, 1, 1), GL_INVALID_OPERATION, "shader location outside VAO limit");
            rejected(arrays(List.of(new GlVertexDraw.Input(0, "mat4")), 0, 1, 1), GL_INVALID_OPERATION, "unexpanded matrix shader input");
            VkGlVertexArray.pointer(0, 1, GL_INT, false, true, 0, 0);
            rejected(arrays(POSITION, 0, 1, 1), GL_INVALID_OPERATION, "IPointer cannot feed float input");
            try (var p = valid(arrays(List.of(new GlVertexDraw.Input(0, "uint")), 0, 1, 1), "signed integer source feeds unsigned shader input")) {
                integers(p.vertices, 0, "signed source raw bits retained", Float.floatToRawIntBits(1), 0, 0, 1);
            }
            VkGlVertexArray.pointer(0, 1, GL_FLOAT, false, false, 0, 0);
            rejected(draw(POSITION, GL_TRIANGLES, 0, 1, true, GL_UNSIGNED_SHORT, 0, 1, 0), GL_INVALID_OPERATION, "indexed draw without ELEMENT");
            s.buffer(GL_ELEMENT_ARRAY_BUFFER, data(4).putInt(0, -1));
            rejected(draw(POSITION, GL_TRIANGLES, 0, 1, true, GL_FLOAT, 0, 1, 0), GL_INVALID_ENUM, "unsupported index type");
            rejected(draw(POSITION, GL_TRIANGLES, 0, 1, true, GL_UNSIGNED_BYTE, -1, 1, 0), GL_INVALID_VALUE, "negative index offset");
            rejected(draw(POSITION, GL_TRIANGLES, 0, 2, true, GL_UNSIGNED_SHORT, 1, 1, 0), GL_INVALID_OPERATION, "ELEMENT byte range exceeds store");
            rejected(draw(POSITION, GL_TRIANGLES, 0, 1, true, GL_UNSIGNED_SHORT, Long.MAX_VALUE, 1, 0), GL_INVALID_OPERATION, "ELEMENT offset cannot wrap");
            rejected(draw(POSITION, GL_TRIANGLES, 0, 1, true, GL_UNSIGNED_INT, 0, 1, 0), GL_INVALID_OPERATION, "unsigned u32 index cannot become negative Java vertex");
            VkGlBuffer.glBufferData(GL_ELEMENT_ARRAY_BUFFER, new int[]{0}, GL_STATIC_DRAW);
            rejected(draw(POSITION, GL_TRIANGLES, 0, 1, true, GL_UNSIGNED_INT, 0, 1, -1), GL_INVALID_OPERATION, "negative adjusted baseVertex");
            rejected(draw(POSITION, GL_TRIANGLES, 0, 1, true, GL_UNSIGNED_INT, 0, 1, Integer.MAX_VALUE), GL_INVALID_OPERATION, "adjusted baseVertex cannot overflow vertex domain");
            VkGlBuffer.glBufferData(GL_ELEMENT_ARRAY_BUFFER, new int[]{3}, GL_STATIC_DRAW);
            try(var p=valid(draw(POSITION,GL_TRIANGLES,0,1,true,GL_UNSIGNED_INT,0,1,0),"incomplete triangle has no vertex fetch")) {
                check(p.empty()&&p.vertices==null,"one-index triangle tail is discarded without source fetch");
            }
            VkGlBuffer.glBufferData(GL_ELEMENT_ARRAY_BUFFER, new int[]{3,0,1}, GL_STATIC_DRAW);
            rejected(draw(POSITION, GL_TRIANGLES, 0, 3, true, GL_UNSIGNED_INT, 0, 1, 0), GL_INVALID_OPERATION, "valid ELEMENT read but referenced vertex out of bounds");
            VkGlBuffer.glMapBuffer(GL_ELEMENT_ARRAY_BUFFER, GL_READ_ONLY);
            rejected(draw(POSITION, GL_TRIANGLES, 0, 1, true, GL_UNSIGNED_INT, 0, 1, 0), GL_INVALID_OPERATION, "mapped ELEMENT source");
            check(VkGlBuffer.glUnmapBuffer(GL_ELEMENT_ARRAY_BUFFER), "ELEMENT map cleanup");
            try (var p = valid(arrays(POSITION, 0, 0, 1), "zero count")) { check(p.empty() && p.vertices == null, "zero count creates empty allocation-free packet"); }
            try (var p = valid(arrays(POSITION, 0, 3, 0), "zero instances")) { check(p.empty() && p.instances == null, "zero instances creates empty allocation-free packet"); }
            try (var p = valid(arrays(POSITION, 0, 1, 1), "valid draw after every rejected call")) {
                vector(p.vertices, 0, "rejected draws preserve source state", 1, 0, 0, 1);
            }
        }
        try (Scope s = new Scope()) {
            s.vao();
            check(GlVertexDraw.MAX_PACKET_BYTES == 256L * 1024 * 1024, "packet resource limit is exactly 256 MiB");
            rejected(arrays(List.of(), 0, (int) (GlVertexDraw.MAX_PACKET_BYTES / 4) + 1, 1), GL_OUT_OF_MEMORY, "index workspace budget guarded before allocating huge arrays");
            // Disabled defaults need no source allocation: ask for one vec4 beyond the packet budget.
            rejected(arrays(POSITION, 0, (int) (GlVertexDraw.MAX_PACKET_BYTES / 16) + 1, 1), GL_OUT_OF_MEMORY, "expanded vertex budget rejected before native allocation");
            s.attribute(0, 1, GL_FLOAT, false, false, 0, 0, floats(1)); VkGlVertexArray.divisor(0, -1);
            rejected(arrays(POSITION, 0, 1, (int) (GlVertexDraw.MAX_PACKET_BYTES / 16) + 1), GL_OUT_OF_MEMORY, "expanded instance budget rejected before allocation");
            VkGlVertexArray.divisor(0, 2);
            rejected(arrays(POSITION, 0, 1, 3), GL_INVALID_OPERATION, "instance divisor range checked at last fetched record");
        }
    }

    private static void expectIllegal(Runnable action, String message) {
        boolean thrown = false;
        try { action.run(); } catch (IllegalArgumentException expected) { thrown = true; }
        check(thrown, message);
    }
    private static void testLayoutValueSemantics() {
        var bindings = new ArrayList<>(List.of(new VertexInputLayout.Binding(2, 32, VK_VERTEX_INPUT_RATE_VERTEX)));
        var attrs = new ArrayList<>(List.of(new VertexInputLayout.Attribute(5, 2, VK_FORMAT_R32G32B32A32_SFLOAT, 16)));
        var layout = new VertexInputLayout(bindings, attrs); bindings.clear(); attrs.clear();
        check(layout.bindings().size() == 1 && layout.attributes().size() == 1, "layout snapshots mutable input lists");
        check(layout.equals(new VertexInputLayout(List.of(new VertexInputLayout.Binding(2, 32, 0)),
                List.of(new VertexInputLayout.Attribute(5, 2, VK_FORMAT_R32G32B32A32_SFLOAT, 16)))), "equivalent layout is a value key");
        boolean immutable = false;
        try { layout.bindings().clear(); } catch (UnsupportedOperationException expected) { immutable = true; }
        check(immutable, "layout exposes immutable binding list");
        expectIllegal(() -> new VertexInputLayout(List.of(new VertexInputLayout.Binding(0, 16, 0), new VertexInputLayout.Binding(0, 32, 1)), List.of()), "duplicate layout binding");
        expectIllegal(() -> new VertexInputLayout(List.of(), List.of(new VertexInputLayout.Attribute(0, 1, VK_FORMAT_R32_SFLOAT, 0))), "attribute references missing binding");
        expectIllegal(() -> new VertexInputLayout(List.of(new VertexInputLayout.Binding(0, 16, 0)),
                List.of(new VertexInputLayout.Attribute(0, 0, VK_FORMAT_R32_SFLOAT, 0), new VertexInputLayout.Attribute(0, 0, VK_FORMAT_R32_SFLOAT, 4))), "duplicate layout location");
        expectIllegal(() -> new VertexInputLayout.Binding(0, -1, 0), "negative binding stride");
        expectIllegal(() -> new VertexInputLayout.Binding(0, 16, 2), "unsupported binding rate");
        expectIllegal(() -> new VertexInputLayout.Attribute(0, 0, VK_FORMAT_R32_SFLOAT, -1), "negative attribute offset");
        nativeLayout(layout);
    }
}
