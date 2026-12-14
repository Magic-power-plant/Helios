package test.glredirect;

import net.vulkanmod.gl.GlBufferLimits;
import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.integration.opengl.GlBufferUniformBlock;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.system.MemoryUtil;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.ShortBuffer;
import java.nio.DoubleBuffer;
import org.lwjgl.PointerBuffer;
import java.util.Arrays;

import static org.lwjgl.opengl.GL32.*;

/** Real CPU stores and real compatibility UBO.update; no game, GL context or GPU is created. */
public final class BufferSemanticRegressionTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    private static void error(int expected, String message) {
        int actual = VRenderSystem.getCompatState().errors().getAndClear();
        check(actual == expected, message + ": expected 0x" + Integer.toHexString(expected)
                + ", actual 0x" + Integer.toHexString(actual));
    }
    private static int store(int target, int size) {
        int id = VkGlBuffer.glGenBuffers();
        VkGlBuffer.glBindBuffer(target, id);
        VkGlBuffer.glBufferData(target, size, GL_DYNAMIC_DRAW);
        return id;
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        testTransfersAndErrors();
        testIndexedBindingsAndUploads();
        testMapping();
        testRangeMapping();
        testCopyAndQueries();
        testAdditionalOverloads();
        testTypedRawByteOrder();
        testLegacyTargets();
        testIdentificationStrings();
        error(GL_NO_ERROR, "no unexpected pending errors");
        System.out.println("PASS real buffer/UBO semantics assertions=" + assertions);
    }

    /** One answer for both paths (native provider and call-site dispatch); unknown names are rejected. */
    private static void testIdentificationStrings() {
        check(net.vulkanmod.integration.opengl.GlCompatStrings.get(0x1F02).equals("2.1 Helios Compatibility"), "GL_VERSION");
        check(net.vulkanmod.integration.opengl.GlCompatStrings.get(0x1F00).equals("Helios"), "GL_VENDOR");
        check(net.vulkanmod.integration.opengl.GlCompatStrings.get(0x1F01) != null, "GL_RENDERER");
        check(net.vulkanmod.integration.opengl.GlCompatStrings.get(0x8B8C).startsWith("3.30"), "GL_SHADING_LANGUAGE_VERSION");
        check(net.vulkanmod.integration.opengl.GlCompatStrings.get(0x1F03).equals("GL_ARB_shader_bit_encoding"), "only reviewed extensions advertised");
        check("GL_ARB_shader_bit_encoding".equals(net.vulkanmod.integration.opengl.GlCompatStrings.extension(0))
                && net.vulkanmod.integration.opengl.GlCompatStrings.extension(1) == null, "glGetStringi extension index range");
        check(net.vulkanmod.integration.opengl.GlCompatStrings.get(0x1F04) == null
                && net.vulkanmod.integration.opengl.GlCompatStrings.get(0) == null, "unknown names rejected");
    }

    private static void testTransfersAndErrors() {
        VkGlBuffer.glBufferData(-1, 16, GL_STATIC_DRAW);
        error(GL_INVALID_ENUM, "invalid target");
        VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, -1, GL_STATIC_DRAW);
        error(GL_INVALID_VALUE, "negative allocation before binding");
        VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, 8, GL_STATIC_DRAW);
        error(GL_INVALID_OPERATION, "missing binding");
        VkGlBuffer.glBindBuffer(GL_UNIFORM_BUFFER, -1);
        error(GL_INVALID_OPERATION, "unknown unsigned name");
        int id = store(GL_UNIFORM_BUFFER, 32);
        ByteBuffer source = MemoryUtil.memAlloc(40).order(ByteOrder.nativeOrder());
        ByteBuffer output = MemoryUtil.memAlloc(40).order(ByteOrder.nativeOrder());
        try {
            for (int i = 0; i < source.capacity(); i++) source.put(i, (byte) (i + 1));
            source.position(4).limit(36);
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, source, GL_STATIC_DRAW);
            check(source.position() == 4 && source.limit() == 36, "BufferData preserves source bounds");
            check(VkGlBuffer.getBuffer(id).getData().capacity() == 32, "BufferData uses remaining bytes");
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, 32, MemoryUtil.memAddress(output));
            check(output.get(0) == 5 && output.get(31) == 36, "native-address readback");
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 8, 4, MemoryUtil.memAddress(source));
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 8, 4, MemoryUtil.memAddress(output));
            check(output.get(0) == 5 && output.get(3) == 8, "pointer SubData writes exact requested slice");
            error(GL_NO_ERROR, "valid transfers");

            byte[] before = new byte[32]; VkGlBuffer.getBuffer(id).getData().duplicate().get(before);
            long[][] bad = {{-1, 1}, {31, 2}, {Long.MAX_VALUE, 8}, {1, Long.MAX_VALUE}, {0, -1}};
            for (long[] range : bad) {
                VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, range[0], range[1], MemoryUtil.memAddress(source));
                error(GL_INVALID_VALUE, "invalid SubData range " + Arrays.toString(range));
                byte[] after = new byte[32]; VkGlBuffer.getBuffer(id).getData().duplicate().get(after);
                check(Arrays.equals(before, after), "failed SubData does not reallocate or modify bytes");
            }
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 0, 4, 0);
            error(GL_INVALID_VALUE, "null nonempty client source rejected");
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 31, 2, MemoryUtil.memAddress(output));
            error(GL_INVALID_VALUE, "readback range checked");
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, 4, 0);
            error(GL_INVALID_VALUE, "null nonempty output rejected");
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 32, 0, 0);
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 32, 0, 0);
            error(GL_NO_ERROR, "empty transfer at end is valid");
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, (long) Integer.MAX_VALUE + 1, GL_STATIC_DRAW);
            error(GL_OUT_OF_MEMORY, "valid size beyond CPU store capacity is allocation failure, without truncation");
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, 48, -1);
            error(GL_INVALID_ENUM, "usage is an enum, not a value error");
            check(VkGlBuffer.getBuffer(id).getData().capacity() == 32, "failed allocation leaves store intact");

            float nan = Float.intBitsToFloat(0x7fc01234);
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, new float[]{1.25f, nan, -0.0f, 4.5f}, GL_DYNAMIC_DRAW);
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 12, new float[]{9.5f});
            float[] floats = new float[4]; VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, floats);
            check(floats[0] == 1.25f && Float.floatToRawIntBits(floats[1]) == 0x7fc01234
                    && Float.floatToRawIntBits(floats[2]) == 0x80000000 && floats[3] == 9.5f,
                    "float arrays preserve native bytes including NaN and signed zero");
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, new int[]{11, 22, 33, 44}, GL_DYNAMIC_DRAW);
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 4, new int[]{55, 66});
            int[] ints = new int[4]; VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, ints);
            check(Arrays.equals(ints, new int[]{11, 55, 66, 44}), "int array data/subdata/readback");
            ByteBuffer bytes = ByteBuffer.allocate(24).order(ByteOrder.nativeOrder()); bytes.position(4).limit(20);
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, bytes);
            check(bytes.position() == 4 && bytes.limit() == 20 && bytes.getInt(4) == 11 && bytes.getInt(16) == 44,
                    "ByteBuffer readback respects and preserves destination remaining");
            IntBuffer intBuffer = IntBuffer.allocate(6); intBuffer.position(1).limit(5);
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, intBuffer);
            check(intBuffer.position() == 1 && intBuffer.get(1) == 11 && intBuffer.get(4) == 44, "IntBuffer readback");
            FloatBuffer floatBuffer = FloatBuffer.allocate(6); floatBuffer.position(1).limit(5);
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, floatBuffer);
            check(floatBuffer.position() == 1 && Float.floatToRawIntBits(floatBuffer.get(1)) == 11, "FloatBuffer readback");
            error(GL_NO_ERROR, "typed transfers");
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, bytes.asReadOnlyBuffer());
            error(GL_INVALID_VALUE, "readonly ByteBuffer never written via address");
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, floatBuffer.asReadOnlyBuffer());
            error(GL_INVALID_VALUE, "readonly FloatBuffer rejected");
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, intBuffer.asReadOnlyBuffer());
            error(GL_INVALID_VALUE, "readonly IntBuffer rejected");
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 0, (float[]) null);
            error(GL_INVALID_VALUE, "null array rejected");
            // Every GL usage enum is accepted even though this CPU implementation ignores the performance hint.
            for (int usage : new int[]{GL_STREAM_DRAW, GL_STREAM_READ, GL_STREAM_COPY, GL_STATIC_DRAW,
                    GL_STATIC_READ, GL_STATIC_COPY, GL_DYNAMIC_DRAW, GL_DYNAMIC_READ, GL_DYNAMIC_COPY}) {
                VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, 0, usage);
                error(GL_NO_ERROR, "supported usage " + usage);
            }
        } finally {
            VkGlBuffer.glDeleteBuffers(id); MemoryUtil.memFree(source); MemoryUtil.memFree(output);
        }
    }

    private static void testIndexedBindingsAndUploads() {
        int first = store(GL_UNIFORM_BUFFER, 64);
        int second = store(GL_UNIFORM_BUFFER, 64);
        ByteBuffer output = MemoryUtil.memAlloc(32).order(ByteOrder.nativeOrder());
        int[] selected = {2};
        GlBufferUniformBlock block = new GlBufferUniformBlock("real-update", 4, 0, 16, () -> selected[0]);
        try {
            VkGlBuffer.glBindBuffer(GL_UNIFORM_BUFFER, first);
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 16, new int[]{101, 102, 103, 104});
            VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER, 2, first, 16, 16);
            check(VkGlBuffer.getUniformBufferBinding() == first, "indexed range updates generic target binding");
            check(block.validate(), "range binding provides proven block size");
            block.update(MemoryUtil.memAddress(output));
            check(output.getInt(0) == 101 && output.getInt(12) == 104, "real UBO.update starts at range offset");
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 16, new int[]{201, 202, 203, 204});
            block.update(MemoryUtil.memAddress(output));
            check(output.getInt(0) == 201 && output.getInt(12) == 204, "second UBO.update sees latest SubData, not cached bytes");
            check(!VkGlBuffer.validateUniformBinding(2, 32), "range size restricts required data");
            error(GL_INVALID_OPERATION, "undersized range at draw");
            VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER, 2, first, 1, 16);
            error(GL_INVALID_VALUE, "range offset alignment");
            VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER, 2, first, 64, 16);
            error(GL_INVALID_VALUE, "range exceeds store");
            VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER, 2, first, 0, 0);
            error(GL_INVALID_VALUE, "nonzero buffer range must have positive size");
            VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER, 2, first, Long.MAX_VALUE - 15, 32);
            error(GL_INVALID_VALUE, "range addition cannot overflow");
            block.update(MemoryUtil.memAddress(output));
            check(output.getInt(0) == 201, "invalid range bind preserves previous binding");

            VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER, 3, second);
            check(VkGlBuffer.getUniformBufferBinding() == second, "base updates generic target binding");
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, new int[]{301, 302, 303, 304}, GL_STATIC_DRAW);
            selected[0] = 3;
            block.update(MemoryUtil.memAddress(output));
            check(output.getInt(0) == 301, "same UBO resolves changed GL block binding point");
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, 8, GL_STATIC_DRAW);
            check(!block.validate(), "base follows shrink below block size"); error(GL_INVALID_OPERATION, "shrunk base");
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, new int[]{401, 402, 403, 404, 405, 406, 407, 408}, GL_STATIC_DRAW);
            check(VkGlBuffer.validateUniformBinding(3, 32), "base follows enlarged store");
            block.update(MemoryUtil.memAddress(output));
            check(output.getInt(0) == 401, "same UBO resolves reallocated CPU address and bytes");
            VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER, 3, second, 16, 16);
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, 64, GL_STATIC_DRAW);
            check(!VkGlBuffer.validateUniformBinding(3, 32), "range stays fixed after store growth");
            error(GL_INVALID_OPERATION, "range fixed size");
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 16, new int[]{501, 502, 503, 504});
            // The texture pack path may change the backing buffer position; buffer semantics are capacity-based.
            VkGlBuffer.getBuffer(second).getData().position(48).limit(52);
            block.update(MemoryUtil.memAddress(output));
            check(output.getInt(0) == 501, "upload ignores legacy backing position/limit");
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, 16, GL_STATIC_DRAW);
            check(!block.validate(), "fixed range beyond replacement store is not readable");
            error(GL_INVALID_OPERATION, "range invalidated by storage shrink");

            int capacity=VkGlBuffer.getUniformBufferBindingCount();
            check(capacity>=36&&capacity==GlBufferLimits.UNIFORM_BUFFER_BINDINGS,"actual indexed UBO storage meets 36-slot minimum");
            VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER,35,first);
            check(VkGlBuffer.getUniformBindingInfo(35).buffer()==first&&VkGlBuffer.validateUniformBinding(35,16),"index35 is actual usable binding, not merely reported capacity");
            VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER,35,first,16,16);
            GlBufferUniformBlock lastBlock=new GlBufferUniformBlock("minimum-last-slot",4,0,16,()->35);
            check(lastBlock.validate(),"index35 range accepted by real UBO validator");lastBlock.update(MemoryUtil.memAddress(output));
            check(output.getInt(0)==201&&output.getInt(12)==204,"index35 real UBO upload resolves authoritative range bytes");
            VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER,36,first);error(GL_INVALID_VALUE,"index36 is outside implemented 36-slot storage");
            check(VkGlBuffer.getUniformBindingInfo(35).buffer()==first,"rejected upper bind preserves highest valid slot");
            VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER, VkGlBuffer.getUniformBufferBindingCount(), first); error(GL_INVALID_VALUE, "actual index upper bound");
            VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER, -1, first); error(GL_INVALID_VALUE, "negative index");
            VkGlBuffer.glBindBufferBase(GL_ARRAY_BUFFER, 0, first); error(GL_INVALID_ENUM, "indexed target must be UBO");
            check(!VkGlBuffer.validateUniformBinding(0, GlBufferLimits.MAX_UNIFORM_BLOCK_SIZE + 1), "64KiB block bound");
            error(GL_INVALID_VALUE, "block bound error");
            VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER, 2, 0, -1, -1);
            check(VkGlBuffer.getUniformBufferBinding() == 0, "range zero unbind ignores range args and updates generic target");
            check(!VkGlBuffer.validateUniformBinding(2, 16), "unbound indexed range rejected");
            error(GL_INVALID_OPERATION, "unbound block error");
            VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER, 2, first);
            check(!VkGlBuffer.copyUniformBinding(2, 16, 0), "null copy destination rejected");
            error(GL_INVALID_VALUE, "null copy destination");
            VkGlBuffer.glDeleteBuffers(first);
            check(VkGlBuffer.getUniformBufferBinding() == 0 && VkGlBuffer.getBuffer(first) == null, "delete removes object and generic bind");
            check(!VkGlBuffer.validateUniformBinding(2, 16), "delete removes all indexed references");
            error(GL_INVALID_OPERATION, "deleted binding error");
            check(!VkGlBuffer.validateUniformBinding(35,16),"delete clears newly supported highest UBO slot");error(GL_INVALID_OPERATION,"index35 deleted binding");
            selected[0] = 2;
            output.putInt(0, 0x12345678);
            boolean uploadFailed = false;
            try { block.update(MemoryUtil.memAddress(output)); }
            catch (IllegalStateException expected) { uploadFailed = true; }
            check(uploadFailed && output.getInt(0) == 0x12345678, "real UBO.update rejects missing binding without fabricated bytes");
            error(GL_INVALID_OPERATION, "actual failed upload records GL error");
            int unallocated = VkGlBuffer.glGenBuffers();
            VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER, 0, unallocated);
            error(GL_NO_ERROR, "base bind is legal before store allocation");
            check(!VkGlBuffer.validateUniformBinding(0, 16), "unallocated base cannot satisfy a block");
            error(GL_INVALID_OPERATION, "unallocated draw binding");
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 0, new int[0]);
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, new float[0]);
            error(GL_NO_ERROR, "zero array transfers on a zero-sized store are safe");
            VkGlBuffer.glDeleteBuffers(unallocated);
            VkGlBuffer.glDeleteBuffers(first); VkGlBuffer.glDeleteBuffers(0); VkGlBuffer.glDeleteBuffers(-1);
            error(GL_NO_ERROR, "deleting absent names is ignored");
        } finally { VkGlBuffer.glDeleteBuffers(first); VkGlBuffer.glDeleteBuffers(second); MemoryUtil.memFree(output); }
    }

    private static void testMapping() {
        int id = store(GL_UNIFORM_BUFFER, 16);
        VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER, 0, id);
        ByteBuffer output = MemoryUtil.memAlloc(16);
        try {
            check(VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, -1) == null, "invalid access returns null");
            error(GL_INVALID_ENUM, "invalid map access");
            check(VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_WRITE_ONLY, -1, null) == null, "negative map view length rejected");
            error(GL_INVALID_VALUE, "negative map length");
            check(VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_WRITE_ONLY, 17, null) == null, "oversize map view length rejected");
            error(GL_INVALID_VALUE, "oversize map length");
            ByteBuffer shortMap = VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_READ_WRITE, 8, ByteBuffer.allocate(1));
            check(shortMap.capacity() == 8 && shortMap.remaining() == 8, "length limits returned mapping view without oldBuffer reuse");
            check(VkGlBuffer.glUnmapBuffer(GL_UNIFORM_BUFFER), "invalid length did not mark mapped and short view maps whole store");
            ByteBuffer emptyMap = VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_READ_WRITE, 0, null);
            check(emptyMap.capacity() == 0, "zero view length valid for nonempty mapped store");
            check(VkGlBuffer.glUnmapBuffer(GL_UNIFORM_BUFFER), "zero view still maps whole store");
            ByteBuffer mapped = VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_WRITE_ONLY);
            mapped.putInt(0, 12345);
            check(VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_READ_WRITE) == null, "double map rejected");
            error(GL_INVALID_OPERATION, "double map error");
            VkGlBuffer.glBufferSubData(GL_UNIFORM_BUFFER, 0, new int[]{99}); error(GL_INVALID_OPERATION, "mapped SubData rejected");
            VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, 4, MemoryUtil.memAddress(output));
            error(GL_INVALID_OPERATION, "mapped readback rejected");
            check(!VkGlBuffer.copyUniformBinding(0, 16, MemoryUtil.memAddress(output)), "mapped UBO upload rejected");
            error(GL_INVALID_OPERATION, "mapped upload error");
            check(VkGlBuffer.glUnmapBuffer(GL_UNIFORM_BUFFER), "valid unmap succeeds");
            int[] value = new int[1]; VkGlBuffer.glGetBufferSubData(GL_UNIFORM_BUFFER, 0, value);
            check(value[0] == 12345, "mapped write retained after unmap");
            check(!VkGlBuffer.glUnmapBuffer(GL_UNIFORM_BUFFER), "unmap when not mapped rejected");
            error(GL_INVALID_OPERATION, "not mapped error");
            check(VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_READ_ONLY).isReadOnly(), "read-only mapping Java view is readonly");
            check(VkGlBuffer.glUnmapBuffer(GL_UNIFORM_BUFFER), "read-only unmap succeeds");
            VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_READ_WRITE);
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, 32, GL_STATIC_DRAW);
            check(!VkGlBuffer.glUnmapBuffer(GL_UNIFORM_BUFFER), "store replacement implicitly ends old mapping");
            error(GL_INVALID_OPERATION, "replacement unmap state");
            check(VkGlBuffer.validateUniformBinding(0, 32), "replacement no longer marked mapped");
            VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER, 0, GL_STATIC_DRAW);
            ByteBuffer zeroStore = VkGlBuffer.glMapBuffer(GL_UNIFORM_BUFFER, GL_READ_WRITE);
            check(zeroStore != null && zeroStore.capacity() == 0 && MemoryUtil.memAddress(zeroStore) != 0,
                    "GL3.3 original permits mapping zero-sized store with non-null empty view");
            check(VkGlBuffer.glGetBufferParameteri64(GL_UNIFORM_BUFFER, GL_BUFFER_MAP_LENGTH) == 0
                    && VkGlBuffer.glGetBufferParameteri(GL_UNIFORM_BUFFER, GL_BUFFER_MAPPED) == 1,
                    "zero-sized store records an active zero-length map");
            check(VkGlBuffer.glUnmapBuffer(GL_UNIFORM_BUFFER), "zero-sized store unmap succeeds without byte copy");
            error(GL_NO_ERROR, "zero-sized store mapping has no GL3.3 original error");
            VkGlBuffer.glDeleteBuffers(id);
            check(!VkGlBuffer.glUnmapBuffer(GL_UNIFORM_BUFFER), "unbound unmap returns false");
            error(GL_INVALID_OPERATION, "unbound unmap error");
            check(VkGlBuffer.glMapBuffer(-1, GL_READ_ONLY) == null, "invalid map target returns null");
            error(GL_INVALID_ENUM, "map target enum");
        } finally { VkGlBuffer.glDeleteBuffers(id); MemoryUtil.memFree(output); }
    }

    private static void testRangeMapping() {
        int id = store(GL_ARRAY_BUFFER, 32);
        try {
            VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, new int[]{10,20,30,40,50,60,70,80}, GL_DYNAMIC_COPY);
            for (int flags : new int[]{0, GL_MAP_READ_BIT | GL_MAP_INVALIDATE_RANGE_BIT,
                    GL_MAP_READ_BIT | GL_MAP_INVALIDATE_BUFFER_BIT, GL_MAP_READ_BIT | GL_MAP_UNSYNCHRONIZED_BIT,
                    GL_MAP_READ_BIT | GL_MAP_FLUSH_EXPLICIT_BIT}) {
                check(VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, 4, 16, flags) == null, "illegal mapping flags rejected " + flags);
                error(GL_INVALID_OPERATION, "illegal access combination");
            }
            check(VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, 0, 4, 0x40 | GL_MAP_WRITE_BIT) == null, "unknown flags rejected");
            error(GL_INVALID_VALUE, "unknown map access bit");
            for (long[] range : new long[][]{{-1,4},{0,-1},{30,4},{Long.MAX_VALUE,4},{1,Long.MAX_VALUE}}) {
                check(VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, range[0], range[1], GL_MAP_WRITE_BIT) == null, "bad mapping bounds");
                error(GL_INVALID_VALUE, "mapping range cannot overflow");
            }
            ByteBuffer empty = VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, 32, 0, GL_MAP_WRITE_BIT);
            check(empty != null && empty.isDirect() && empty.capacity() == 0 && empty.remaining() == 0,
                    "GL3.3 original permits empty mapping at store end");
            check(MemoryUtil.memAddress(empty) != 0 && VkGlBuffer.glGetBufferPointer(GL_ARRAY_BUFFER, GL_BUFFER_MAP_POINTER)
                    == MemoryUtil.memAddress(empty), "empty map has real non-null queried pointer");
            check(VkGlBuffer.glGetBufferParameteri64(GL_ARRAY_BUFFER, GL_BUFFER_MAP_LENGTH) == 0
                    && VkGlBuffer.glGetBufferParameteri64(GL_ARRAY_BUFFER, GL_BUFFER_MAP_OFFSET) == 32
                    && VkGlBuffer.glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_MAPPED) == 1,
                    "empty map retains exact offset and active metadata");
            check(VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, 0, 0, GL_MAP_WRITE_BIT) == null,
                    "empty map still prevents a second mapping");
            error(GL_INVALID_OPERATION, "duplicate empty map rejected");
            check(VkGlBuffer.glUnmapBuffer(GL_ARRAY_BUFFER), "empty write map unmaps without copying");
            check(VkGlBuffer.glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_ACCESS) == GL_WRITE_ONLY
                    && VkGlBuffer.glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_ACCESS_FLAGS) == 0
                    && VkGlBuffer.glGetBufferParameteri64(GL_ARRAY_BUFFER, GL_BUFFER_MAP_OFFSET) == 0
                    && VkGlBuffer.glGetBufferPointer(GL_ARRAY_BUFFER, GL_BUFFER_MAP_POINTER) == 0,
                    "empty unmap clears mapping fields and retains last access enum");
            error(GL_NO_ERROR, "empty mapping follows GL3.3 original policy");
            ByteBuffer mapping = VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, 4, 16, GL_MAP_WRITE_BIT | GL_MAP_FLUSH_EXPLICIT_BIT);
            check(mapping.capacity() == 16 && mapping.isDirect(), "mapping exposes exactly requested range");
            check(VkGlBuffer.glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_ACCESS) == GL_WRITE_ONLY, "range access mode");
            check(VkGlBuffer.glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_ACCESS_FLAGS) == (GL_MAP_WRITE_BIT | GL_MAP_FLUSH_EXPLICIT_BIT), "exact access flags");
            check(VkGlBuffer.glGetBufferParameteri64(GL_ARRAY_BUFFER, GL_BUFFER_MAP_OFFSET) == 4
                    && VkGlBuffer.glGetBufferParameteri64(GL_ARRAY_BUFFER, GL_BUFFER_MAP_LENGTH) == 16, "mapping range query");
            check(VkGlBuffer.glGetBufferPointer(GL_ARRAY_BUFFER, GL_BUFFER_MAP_POINTER) == MemoryUtil.memAddress(mapping), "pointer query points to mapped range, not store");
            mapping.putInt(0, 200).putInt(4, 300).putInt(8, 400).putInt(12, 500);
            check(VkGlBuffer.getBuffer(id).getData().getInt(4) == 20, "unflushed mapping never aliases authoritative store");
            VkGlBuffer.glFlushMappedBufferRange(GL_ARRAY_BUFFER, 4, 4);
            check(VkGlBuffer.getBuffer(id).getData().getInt(8) == 300 && VkGlBuffer.getBuffer(id).getData().getInt(4) == 20,
                    "flush offset is relative to mapping and publishes only selected bytes");
            mapping.putInt(4, 301);
            VkGlBuffer.glFlushMappedBufferRange(GL_ARRAY_BUFFER, 12, 4);
            for (long[] range : new long[][]{{-1,0},{0,-1},{15,2},{Long.MAX_VALUE,2}}) {
                VkGlBuffer.glFlushMappedBufferRange(GL_ARRAY_BUFFER, range[0], range[1]);
                error(GL_INVALID_VALUE, "flush bounds checked");
            }
            VkGlBuffer.glFlushMappedBufferRange(GL_ARRAY_BUFFER, 16, 0);
            error(GL_NO_ERROR, "empty flush at mapping end");
            check(VkGlBuffer.glUnmapBuffer(GL_ARRAY_BUFFER), "explicit unmap succeeds");
            int[] read = new int[8]; VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, read);
            check(Arrays.equals(read, new int[]{10,20,300,40,500,60,70,80}), "unmap preserves only flushed snapshots, not post-flush edits");
            check(VkGlBuffer.glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_MAPPED) == 0
                    && VkGlBuffer.glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_ACCESS_FLAGS) == 0
                    && VkGlBuffer.glGetBufferParameteri64(GL_ARRAY_BUFFER, GL_BUFFER_MAP_LENGTH) == 0
                    && VkGlBuffer.glGetBufferParameteri64(GL_ARRAY_BUFFER, GL_BUFFER_MAP_OFFSET) == 0
                    && VkGlBuffer.glGetBufferPointer(GL_ARRAY_BUFFER, GL_BUFFER_MAP_POINTER) == 0, "unmap clears mapping metadata and pointer");
            VkGlBuffer.glFlushMappedBufferRange(GL_ARRAY_BUFFER, 0, 0); error(GL_INVALID_OPERATION, "unmapped flush rejected");
            mapping = VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, 8, 8, GL_MAP_READ_BIT | GL_MAP_WRITE_BIT, null);
            check(mapping.getInt(0) == 300, "read-write range starts at offset");
            mapping.putInt(0, 900).putInt(4, 901);
            VkGlBuffer.glFlushMappedBufferRange(GL_ARRAY_BUFFER, 0, 4); error(GL_INVALID_OPERATION, "non-explicit map cannot flush");
            VkGlBuffer.glUnmapBuffer(GL_ARRAY_BUFFER);
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, read);
            check(read[2] == 900 && read[3] == 901, "non-explicit unmap publishes entire mapped range");
            mapping = VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, 0, 4, GL_MAP_READ_BIT);
            check(mapping.isReadOnly() && mapping.getInt(0) == 10, "range readonly mapping");
            VkGlBuffer.glUnmapBuffer(GL_ARRAY_BUFFER);
            for (int flags : new int[]{GL_MAP_WRITE_BIT | GL_MAP_INVALIDATE_RANGE_BIT, GL_MAP_WRITE_BIT | GL_MAP_INVALIDATE_BUFFER_BIT,
                    GL_MAP_WRITE_BIT | GL_MAP_UNSYNCHRONIZED_BIT, GL_MAP_WRITE_BIT | GL_MAP_INVALIDATE_BUFFER_BIT | GL_MAP_UNSYNCHRONIZED_BIT}) {
                mapping = VkGlBuffer.glMapBufferRange(GL_ARRAY_BUFFER, 24, 4, flags);
                check(mapping != null, "valid invalidate/unsynchronized combination");
                mapping.putInt(0, flags); VkGlBuffer.glUnmapBuffer(GL_ARRAY_BUFFER);
                check(VkGlBuffer.getBuffer(id).getData().getInt(24) == flags, "invalidate/unsynchronized write retained");
            }
            error(GL_NO_ERROR, "range maps complete");
        } finally { VkGlBuffer.glDeleteBuffers(id); }
    }

    private static void testCopyAndQueries() {
        int generated = VkGlBuffer.glGenBuffers();
        check(!VkGlBuffer.glIsBuffer(0) && !VkGlBuffer.glIsBuffer(-1) && !VkGlBuffer.glIsBuffer(generated), "reserved names are not created buffers");
        VkGlBuffer.glBindBuffer(-1, generated); error(GL_INVALID_ENUM, "invalid bind does not create object");
        check(!VkGlBuffer.glIsBuffer(generated), "failed bind preserves reserved state");
        VkGlBuffer.glBindBuffer(GL_COPY_READ_BUFFER, generated);
        check(VkGlBuffer.glIsBuffer(generated), "first successful binding creates object");
        check(VkGlBuffer.glGetBufferParameteri(GL_COPY_READ_BUFFER, GL_BUFFER_USAGE) == GL_STATIC_DRAW
                && VkGlBuffer.glGetBufferParameteri(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE) == 0
                && VkGlBuffer.glGetBufferParameteri(GL_COPY_READ_BUFFER, GL_BUFFER_ACCESS) == GL_READ_WRITE, "new object query defaults");
        ByteBuffer freshEmpty = VkGlBuffer.glMapBufferRange(GL_COPY_READ_BUFFER, 0, 0,
                GL_MAP_WRITE_BIT | GL_MAP_FLUSH_EXPLICIT_BIT);
        check(freshEmpty != null && freshEmpty.capacity() == 0 && MemoryUtil.memAddress(freshEmpty) != 0,
                "first-bound unallocated store supports non-null empty range without null-store address access");
        VkGlBuffer.glFlushMappedBufferRange(GL_COPY_READ_BUFFER, 0, 0);
        check(VkGlBuffer.glUnmapBuffer(GL_COPY_READ_BUFFER), "fresh empty explicit map flush/unmap");
        error(GL_NO_ERROR, "empty explicit mapping of unallocated store");
        VkGlBuffer.glBufferData(GL_COPY_READ_BUFFER, new int[]{1,2,3,4,5,6,7,8}, GL_STREAM_COPY);
        int second = store(GL_COPY_WRITE_BUFFER, 32);
        ByteBuffer out = MemoryUtil.memAlloc(16);
        try {
            int vao = net.vulkanmod.gl.VkGlVertexArray.gen();
            net.vulkanmod.gl.VkGlVertexArray.bind(vao);
            check(VkGlBuffer.getCopyReadBufferBinding() == generated && VkGlBuffer.getCopyWriteBufferBinding() == second, "copy bindings belong to context, not VAO");
            net.vulkanmod.gl.VkGlVertexArray.delete(vao);
            VkGlBuffer.glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 4, 8, 12);
            int[] read = new int[3]; VkGlBuffer.glGetBufferSubData(GL_COPY_WRITE_BUFFER, 8, read);
            check(Arrays.equals(read, new int[]{2,3,4}), "copy transfers exact source/destination range");
            VkGlBuffer.glBindBuffer(GL_COPY_WRITE_BUFFER, generated);
            VkGlBuffer.glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, 16, 16);
            int[] all = new int[8]; VkGlBuffer.glGetBufferSubData(GL_COPY_READ_BUFFER, 0, all);
            check(Arrays.equals(all, new int[]{1,2,3,4,1,2,3,4}), "same buffer non-overlapping copy");
            VkGlBuffer.glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, 4, 8);
            error(GL_INVALID_VALUE, "same buffer overlap rejected");
            VkGlBuffer.glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, 0, 4);
            error(GL_INVALID_VALUE, "identical nonempty range overlaps");
            VkGlBuffer.glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 32, 32, 0);
            error(GL_NO_ERROR, "zero copy at end does not overlap");
            for (long[] bad : new long[][]{{-1,0,1},{0,-1,1},{0,0,-1},{31,0,2},{0,31,2},{Long.MAX_VALUE,0,4},{0,0,Long.MAX_VALUE}}) {
                VkGlBuffer.glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, bad[0], bad[1], bad[2]);
                error(GL_INVALID_VALUE, "copy rejects invalid ranges");
            }
            VkGlBuffer.glMapBufferRange(GL_COPY_READ_BUFFER, 0, 4, GL_MAP_READ_BIT);
            VkGlBuffer.glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, 16, 4);
            error(GL_INVALID_OPERATION, "mapped copy source rejected");
            VkGlBuffer.glUnmapBuffer(GL_COPY_READ_BUFFER);
            VkGlBuffer.glBindBuffer(GL_COPY_WRITE_BUFFER, second);
            VkGlBuffer.glMapBufferRange(GL_COPY_WRITE_BUFFER, 0, 4, GL_MAP_WRITE_BIT);
            VkGlBuffer.glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, 16, 4);
            error(GL_INVALID_OPERATION, "mapped copy destination rejected");
            VkGlBuffer.glUnmapBuffer(GL_COPY_WRITE_BUFFER);
            int[] ints = {99}; long[] longs = {99};
            IntBuffer ib = IntBuffer.allocate(3); ib.position(1);
            LongBuffer lb = LongBuffer.allocate(3); lb.position(1);
            VkGlBuffer.glGetBufferParameteriv(GL_COPY_READ_BUFFER, GL_BUFFER_USAGE, ints);
            VkGlBuffer.glGetBufferParameteriv(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE, ib);
            VkGlBuffer.glGetBufferParameteri64v(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE, longs);
            VkGlBuffer.glGetBufferParameteri64v(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE, lb);
            VkGlBuffer.glGetBufferParameteriv(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE, MemoryUtil.memAddress(out));
            check(ints[0] == GL_STREAM_COPY && ib.get(1) == 32 && ib.position() == 1 && longs[0] == 32
                    && lb.get(1) == 32 && lb.position() == 1 && out.getInt(0) == 32, "query overloads share true state and preserve positions");
            VkGlBuffer.glGetBufferParameteri64v(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE, MemoryUtil.memAddress(out));
            check(out.getLong(0) == 32, "raw int64 query writes full width");
            VkGlBuffer.glGetBufferParameteriv(GL_COPY_READ_BUFFER, -1, ints); error(GL_INVALID_ENUM, "unknown buffer pname");
            check(ints[0] == GL_STREAM_COPY, "failed query leaves output unchanged");
            VkGlBuffer.glGetBufferParameteriv(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE, new int[0]); error(GL_INVALID_VALUE, "empty integer output");
            VkGlBuffer.glGetBufferParameteri64v(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE, lb.asReadOnlyBuffer()); error(GL_INVALID_VALUE, "readonly int64 output");
            ByteBuffer mapping = VkGlBuffer.glMapBufferRange(GL_COPY_READ_BUFFER, 4, 8, GL_MAP_READ_BIT);
            PointerBuffer pointers = MemoryUtil.memAllocPointer(2);
            try {
                pointers.position(1); VkGlBuffer.glGetBufferPointerv(GL_COPY_READ_BUFFER, GL_BUFFER_MAP_POINTER, pointers);
                check(pointers.position() == 1 && pointers.get(1) == MemoryUtil.memAddress(mapping), "pointer buffer query preserves position");
                VkGlBuffer.glGetBufferPointerv(GL_COPY_READ_BUFFER, GL_BUFFER_MAP_POINTER, MemoryUtil.memAddress(out));
                check(MemoryUtil.memGetAddress(MemoryUtil.memAddress(out)) == MemoryUtil.memAddress(mapping), "raw pointer query");
                VkGlBuffer.glGetBufferPointerv(GL_COPY_READ_BUFFER, -1, pointers); error(GL_INVALID_ENUM, "unknown pointer pname");
            } finally { MemoryUtil.memFree(pointers); }
            VkGlBuffer.glDeleteBuffers(generated);
            check(!VkGlBuffer.glIsBuffer(generated) && VkGlBuffer.getCopyReadBufferBinding() == 0, "delete ends map and copy binding");
            VkGlBuffer.glGetBufferParameteriv(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE, ints); error(GL_INVALID_OPERATION, "unbound query rejected");
            check(ints[0] == GL_STREAM_COPY, "unbound query preserves output");
            error(GL_NO_ERROR, "copy/query operations complete");
        } finally { VkGlBuffer.glDeleteBuffers(generated); VkGlBuffer.glDeleteBuffers(second); MemoryUtil.memFree(out); }
        check(VkGlBuffer.getCopyWriteBufferBinding() == 0, "delete clears write binding");
    }

    private static void testAdditionalOverloads() {
        int readBinding = VkGlBuffer.getCopyReadBufferBinding();
        int writeBinding = VkGlBuffer.getCopyWriteBufferBinding();
        int created = VkGlBuffer.glCreateBuffers();
        check(VkGlBuffer.glIsBuffer(created), "DSA creation immediately creates buffer object");
        check(VkGlBuffer.getCopyReadBufferBinding() == readBinding
                && VkGlBuffer.getCopyWriteBufferBinding() == writeBinding, "DSA creation preserves copy bindings");
        VkGlBuffer.glDeleteBuffers(created);
        check(!VkGlBuffer.glIsBuffer(created), "DSA created object deletion");
        int[] names = new int[2]; VkGlBuffer.glGenBuffers(names);
        check(names[0] != 0 && names[1] != names[0] && !VkGlBuffer.glIsBuffer(names[0]), "array generation reserves unique names");
        VkGlBuffer.glBindBuffer(GL_ARRAY_BUFFER, names[0]);
        try {
            VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, new short[]{1,2,3,4}, GL_STATIC_DRAW);
            VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 2, new short[]{7,8});
            short[] shorts = new short[4]; VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, shorts);
            check(Arrays.equals(shorts, new short[]{1,7,8,4}), "short array exact bytes");
            ShortBuffer sb = ShortBuffer.allocate(6); sb.position(1).limit(5);
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, sb);
            check(sb.position() == 1 && sb.get(2) == 7, "short buffer readback preserves position");
            VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, new double[]{1.5,-0.0,Double.longBitsToDouble(0x7ff8000000000034L)}, GL_STATIC_DRAW);
            VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 0, new double[]{2.5});
            double[] doubles = new double[3]; VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, doubles);
            check(doubles[0] == 2.5 && Double.doubleToRawLongBits(doubles[1]) == Long.MIN_VALUE
                    && Double.doubleToRawLongBits(doubles[2]) == 0x7ff8000000000034L, "double arrays preserve raw NaN and signed zero");
            DoubleBuffer db = DoubleBuffer.allocate(5); db.position(1).limit(4);
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, db);
            check(db.position() == 1 && db.get(1) == 2.5, "double buffer destination bounds");
            VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, db, GL_DYNAMIC_DRAW);
            VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 0, DoubleBuffer.wrap(new double[]{7.5}));
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, doubles);
            check(db.position() == 1 && doubles[0] == 7.5, "heap typed double input and subdata");
            long[] bits = {Long.MIN_VALUE, 0x7fff123456789abcL, -1L};
            VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, bits, GL_STATIC_DRAW);
            VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 8, new long[]{0x1234567887654321L});
            long[] longs = new long[3]; VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, longs);
            check(longs[0] == Long.MIN_VALUE && longs[1] == 0x1234567887654321L && longs[2] == -1L, "long arrays preserve all bits");
            LongBuffer input = LongBuffer.wrap(new long[]{99,Long.MIN_VALUE,0xabcdef0123456789L,88});
            input.position(1).limit(3);
            VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, input.asReadOnlyBuffer(), GL_DYNAMIC_DRAW);
            check(input.position() == 1 && input.limit() == 3, "long buffer input bounds preserved");
            VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 8, LongBuffer.wrap(new long[]{-7L}));
            LongBuffer output = LongBuffer.allocate(4); output.position(1).limit(3);
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, output);
            check(output.position() == 1 && output.limit() == 3 && output.get(1) == Long.MIN_VALUE && output.get(2) == -7L, "long buffer transfer preserves bounds and bits");
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, output.asReadOnlyBuffer());
            error(GL_INVALID_VALUE, "readonly long output rejected");
            long[] sentinel = {123L,456L,789L};
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, sentinel);
            error(GL_INVALID_VALUE, "oversized long array output rejected");
            check(Arrays.equals(sentinel, new long[]{123L,456L,789L}), "failed long read preserves complete output");
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, db.asReadOnlyBuffer()); error(GL_INVALID_VALUE, "readonly double output");
            VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, sb.asReadOnlyBuffer()); error(GL_INVALID_VALUE, "readonly short output");
            error(GL_NO_ERROR, "additional overloads");
        } finally { VkGlBuffer.glDeleteBuffers(names); }
        IntBuffer namesBuffer = IntBuffer.allocate(3); namesBuffer.position(1);
        VkGlBuffer.glGenBuffers(namesBuffer);
        check(namesBuffer.position() == 1 && namesBuffer.get(1) != 0 && namesBuffer.get(2) != 0, "buffer generation preserves bounds");
        VkGlBuffer.glDeleteBuffers(namesBuffer);
        ByteBuffer nativeNames = MemoryUtil.memAlloc(8);
        try {
            VkGlBuffer.glGenBuffers(2, MemoryUtil.memAddress(nativeNames));
            check(nativeNames.getInt(0) != 0 && nativeNames.getInt(4) != 0, "raw bulk generation");
            VkGlBuffer.glDeleteBuffers(2, MemoryUtil.memAddress(nativeNames));
            VkGlBuffer.glGenBuffers(-1, 0); error(GL_INVALID_VALUE, "negative generation count");
            VkGlBuffer.glDeleteBuffers(-1, 0); error(GL_INVALID_VALUE, "negative deletion count");
        } finally { MemoryUtil.memFree(nativeNames); }
    }

    /** LWJGL typed arguments carry void* bytes, even when their Java order is non-native. */
    private static void testTypedRawByteOrder() {
        ByteOrder reversed = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        for (boolean direct : new boolean[]{true, false}) for (int kind = 0; kind < 5; kind++) {
            int width = new int[]{2, 4, 8, 4, 8}[kind];
            ByteBuffer sourceBytes = (direct ? MemoryUtil.memAlloc(width * 4) : ByteBuffer.allocate(width * 4)).order(reversed);
            ByteBuffer destinationBytes = (direct ? MemoryUtil.memAlloc(width * 4) : ByteBuffer.allocate(width * 4)).order(reversed);
            int id = store(GL_ARRAY_BUFFER, width * 2);
            String label = (direct ? "direct" : "heap") + " typed kind " + kind;
            try {
                for (int i = 0; i < sourceBytes.capacity(); i++) {
                    sourceBytes.put(i, (byte) (i * 7 + 3));
                    destinationBytes.put(i, (byte) 0x5a);
                }
                if (kind == 3) sourceBytes.putInt(width, 0x7fc01234).putInt(width * 2, 0x80000000);
                if (kind == 4) sourceBytes.putLong(width, 0x7ff8123456789abcL).putLong(width * 2, Long.MIN_VALUE);
                Buffer source = typedView(sourceBytes, kind);
                source.position(1).limit(3);
                uploadTyped(source);
                check(source.position() == 1 && source.limit() == 3, label + " Data preserves bounds");
                assertStoredBytes(id, sourceBytes, width, width * 2, label + " Data copies original memory including NaN payload");

                // Change a complete floating NaN payload (or integer bit pattern) and
                // republish through SubData; compare bytes rather than numerical equality.
                if (kind == 3) sourceBytes.putInt(width, 0x7fc05678);
                else if (kind == 4) sourceBytes.putLong(width, 0x7ff8fedcba987654L);
                else sourceBytes.put(width, (byte) (sourceBytes.get(width) ^ 0x55));
                patchTyped(source);
                check(source.position() == 1 && source.limit() == 3, label + " SubData preserves bounds");
                assertStoredBytes(id, sourceBytes, width, width * 2, label + " SubData preserves raw bytes");

                Buffer destination = typedView(destinationBytes, kind);
                destination.position(1).limit(3);
                readTyped(destination);
                check(destination.position() == 1 && destination.limit() == 3, label + " readback preserves bounds");
                for (int i = 0; i < width * 2; i++)
                    check(destinationBytes.get(width + i) == sourceBytes.get(width + i), label + " readback raw byte " + i);
                for (int i = 0; i < width; i++)
                    check(destinationBytes.get(i) == (byte) 0x5a && destinationBytes.get(width * 3 + i) == (byte) 0x5a,
                            label + " readback leaves prefix/suffix byte " + i);
                error(GL_NO_ERROR, label + " raw byte transfers");
            } finally {
                VkGlBuffer.glDeleteBuffers(id);
                if (direct) { MemoryUtil.memFree(sourceBytes); MemoryUtil.memFree(destinationBytes); }
            }
        }
    }
    private static Buffer typedView(ByteBuffer bytes, int kind) {
        return switch (kind) {
            case 0 -> bytes.asShortBuffer();
            case 1 -> bytes.asIntBuffer();
            case 2 -> bytes.asLongBuffer();
            case 3 -> bytes.asFloatBuffer();
            case 4 -> bytes.asDoubleBuffer();
            default -> throw new AssertionError("typed kind");
        };
    }
    private static void assertStoredBytes(int id, ByteBuffer expected, int offset, int length, String message) {
        ByteBuffer actual = VkGlBuffer.getBuffer(id).getData();
        check(actual.capacity() == length, message + " byte size");
        for (int i = 0; i < length; i++) check(actual.get(i) == expected.get(offset + i), message + " byte " + i);
    }
    private static void uploadTyped(Buffer data) {
        if (data instanceof ShortBuffer v) VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, v, GL_DYNAMIC_DRAW);
        else if (data instanceof IntBuffer v) VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, v, GL_DYNAMIC_DRAW);
        else if (data instanceof LongBuffer v) VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, v, GL_DYNAMIC_DRAW);
        else if (data instanceof FloatBuffer v) VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, v, GL_DYNAMIC_DRAW);
        else if (data instanceof DoubleBuffer v) VkGlBuffer.glBufferData(GL_ARRAY_BUFFER, v, GL_DYNAMIC_DRAW);
        else throw new AssertionError("typed source");
    }
    private static void patchTyped(Buffer data) {
        if (data instanceof ShortBuffer v) VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else if (data instanceof IntBuffer v) VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else if (data instanceof LongBuffer v) VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else if (data instanceof FloatBuffer v) VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else if (data instanceof DoubleBuffer v) VkGlBuffer.glBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else throw new AssertionError("typed source");
    }
    private static void readTyped(Buffer data) {
        if (data instanceof ShortBuffer v) VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else if (data instanceof IntBuffer v) VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else if (data instanceof LongBuffer v) VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else if (data instanceof FloatBuffer v) VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else if (data instanceof DoubleBuffer v) VkGlBuffer.glGetBufferSubData(GL_ARRAY_BUFFER, 0, v);
        else throw new AssertionError("typed destination");
    }

    private static void testLegacyTargets() {
        net.vulkanmod.gl.VkGlVertexArray.bind(net.vulkanmod.gl.VkGlVertexArray.gen());
        int id = VkGlBuffer.glGenBuffers();
        for (int target : new int[]{GL_ARRAY_BUFFER, GL_ELEMENT_ARRAY_BUFFER, GL_PIXEL_PACK_BUFFER, GL_PIXEL_UNPACK_BUFFER}) {
            VkGlBuffer.glBindBuffer(target, id);
            VkGlBuffer.glBufferData(target, new int[]{17, 18}, GL_STREAM_DRAW);
            int[] read = new int[2]; VkGlBuffer.glGetBufferSubData(target, 0, read);
            check(Arrays.equals(read, new int[]{17, 18}), "legacy target store/readback " + target);
        }
        check(VkGlBuffer.getPixelPackBufferBound() == VkGlBuffer.getBuffer(id)
                && VkGlBuffer.getPixelUnpackBufferBound() == VkGlBuffer.getBuffer(id), "PBO getters preserved");
        check(VRenderSystem.getCompatState().arrayBuffer() == id && VRenderSystem.getCompatState().elementArrayBuffer() == id,
                "legacy compat state synchronized");
        VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER, 1, id);
        VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER, 31, id);
        VkGlBuffer.glDeleteBuffers(id);
        check(VkGlBuffer.getPixelPackBufferBound() == null && VkGlBuffer.getPixelUnpackBufferBound() == null
                && VRenderSystem.getCompatState().arrayBuffer() == 0 && VRenderSystem.getCompatState().elementArrayBuffer() == 0,
                "delete unbinds all legacy targets");
        check(!VkGlBuffer.validateUniformBinding(1, 4), "delete removes first indexed reference"); error(GL_INVALID_OPERATION, "index 1 removed");
        check(!VkGlBuffer.validateUniformBinding(31, 4), "delete removes last indexed reference"); error(GL_INVALID_OPERATION, "index 31 removed");
        for (int target : new int[]{GL_ARRAY_BUFFER, GL_ELEMENT_ARRAY_BUFFER, GL_PIXEL_PACK_BUFFER, GL_PIXEL_UNPACK_BUFFER}) {
            VkGlBuffer.glBufferSubData(target, 0, 0, 0); error(GL_INVALID_OPERATION, "all legacy unbound targets checked");
        }
    }
}
