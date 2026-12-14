package test.glsync;

import net.vulkanmod.integration.opengl.GlFrameSync;
import net.vulkanmod.integration.opengl.GlSyncObjects;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.system.MemoryUtil;
import java.nio.IntBuffer;
import static org.lwjgl.opengl.GL32.*;

/** Real sync semantics/error ledger, stub completion boundary; no game, GL context, or GPU. */
public final class SyncSemanticRegressionTest {
    private static int assertions;
    private static void check(boolean test, String message) {
        assertions++;
        if (!test) throw new AssertionError(message);
    }
    private static void error(int expected, String message) {
        int actual = VRenderSystem.getCompatState().errors().getAndClear();
        check(actual == expected, message + ": expected=" + expected + " actual=" + actual);
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        check(GlSyncObjects.glFenceSync(0, 0) == 0, "bad fence condition");
        error(GL_INVALID_ENUM, "condition error");
        check(GlSyncObjects.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 1) == 0, "bad fence flags");
        error(GL_INVALID_VALUE, "fence flags error");
        check(GlFrameSync.finishes == 0, "invalid fences do not submit");
        GlFrameSync.fail = true;
        check(GlSyncObjects.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0) == 0,
                "failed submit never publishes a fence");
        error(GL_INVALID_OPERATION, "completion failure recorded by semantics");
        GlFrameSync.fail = false;
        long first = GlSyncObjects.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        long second = GlSyncObjects.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        check(GlFrameSync.finishes == 3, "every valid fence synchronously finishes");
        check(first != 0 && second != first, "unique nonzero handles");
        check(GlSyncObjects.glIsSync(first) && GlSyncObjects.glIsSync(second), "live handles");
        for (long timeout : new long[]{0, 1, Long.MAX_VALUE, Long.MIN_VALUE, -2, GL_TIMEOUT_IGNORED}) {
            for (int flags : new int[]{0, GL_SYNC_FLUSH_COMMANDS_BIT}) {
                check(GlSyncObjects.glClientWaitSync(first, flags, timeout) == GL_ALREADY_SIGNALED,
                        "all unsigned client timeouts observe completed fence");
            }
        }
        error(GL_NO_ERROR, "unsigned timeouts accepted");
        check(GlFrameSync.finishes == 3, "wait and flush flag do not re-submit");
        check(GlSyncObjects.glClientWaitSync(first, 2, 0) == GL_WAIT_FAILED, "unknown client flag");
        error(GL_INVALID_VALUE, "client flags");
        GlSyncObjects.glWaitSync(first, 0, GL_TIMEOUT_IGNORED);
        error(GL_NO_ERROR, "server wait already completed");
        GlSyncObjects.glWaitSync(first, 1, GL_TIMEOUT_IGNORED);
        error(GL_INVALID_VALUE, "server flags must be zero");
        for (long timeout : new long[]{0, 1, Long.MAX_VALUE, Long.MIN_VALUE, -2}) {
            GlSyncObjects.glWaitSync(first, 0, timeout);
            error(GL_INVALID_VALUE, "server timeout must be TIMEOUT_IGNORED");
        }
        query(first);
        for (long invalid : new long[]{0, Long.MAX_VALUE, Long.MIN_VALUE, -1}) {
            check(!GlSyncObjects.glIsSync(invalid), "unknown handle is not sync");
            error(GL_NO_ERROR, "isSync does not error");
            check(GlSyncObjects.glClientWaitSync(invalid, 0, 0) == GL_WAIT_FAILED, "bad handle wait");
            error(GL_INVALID_VALUE, "bad client handle");
            GlSyncObjects.glWaitSync(invalid, 0, -1);
            error(GL_INVALID_VALUE, "bad server handle");
            GlSyncObjects.glGetSynci(invalid, GL_SYNC_STATUS);
            error(GL_INVALID_VALUE, "bad query handle");
        }
        GlSyncObjects.glDeleteSync(0);
        error(GL_NO_ERROR, "delete zero ignored");
        GlSyncObjects.glDeleteSync(first);
        check(!GlSyncObjects.glIsSync(first), "deleted sync invalid");
        GlSyncObjects.glDeleteSync(first);
        error(GL_INVALID_VALUE, "double delete");
        check(GlSyncObjects.glClientWaitSync(first, 0, 0) == GL_WAIT_FAILED, "deleted wait");
        error(GL_INVALID_VALUE, "deleted wait error");
        long third = GlSyncObjects.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        check(third != first && third != second, "deleted handles never reused");
        var previous = VRenderSystem.current;
        VRenderSystem.current = new VRenderSystem.State();
        GlSyncObjects.glDeleteSync(Long.MAX_VALUE);
        check(previous.errors().peek() == GL_NO_ERROR, "old state untouched");
        error(GL_INVALID_VALUE, "error ledger selected from current state");
        GlSyncObjects.glGetSynci(third, 0);
        GlSyncObjects.glDeleteSync(Long.MAX_VALUE);
        error(GL_INVALID_ENUM, "first error preserved");
        GlSyncObjects.glDeleteSync(second);
        GlSyncObjects.glDeleteSync(third);
        error(GL_NO_ERROR, "cleanup");
        System.out.println("PASS sync semantics assertions=" + assertions);
    }

    private static void query(long sync) {
        int[] pnames = {GL_OBJECT_TYPE, GL_SYNC_CONDITION, GL_SYNC_STATUS, GL_SYNC_FLAGS};
        int[] expected = {GL_SYNC_FENCE, GL_SYNC_GPU_COMMANDS_COMPLETE, GL_SIGNALED, 0};
        IntBuffer values = IntBuffer.allocate(4); values.put(0, 77); values.put(2, 88); values.position(1).limit(3);
        IntBuffer length = IntBuffer.allocate(3); length.position(1).limit(2);
        for (int i = 0; i < pnames.length; i++) {
            check(GlSyncObjects.glGetSynci(sync, pnames[i]) == expected[i], "scalar query");
            GlSyncObjects.glGetSynciv(sync, pnames[i], length, values);
            check(values.get(1) == expected[i] && length.get(1) == 1, "NIO query payload and count");
            check(values.position() == 1 && values.limit() == 3 && length.position() == 1,
                    "NIO bounds preserved");
            check(values.get(0) == 77 && values.get(2) == 88, "query writes one value only");
        }
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, length, IntBuffer.allocate(0));
        check(length.get(1) == 0, "zero-sized query length");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, null, values);
        error(GL_NO_ERROR, "optional NIO length");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, length, values.asReadOnlyBuffer());
        error(GL_INVALID_VALUE, "readonly values rejected");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, IntBuffer.allocate(0), values);
        error(GL_INVALID_VALUE, "empty length rejected");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, length.asReadOnlyBuffer(), values);
        error(GL_INVALID_VALUE, "readonly length rejected");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, null, (IntBuffer) null);
        error(GL_INVALID_VALUE, "null NIO values rejected");
        check(GlSyncObjects.glGetSynci(sync, GL_SYNC_STATUS, length) == GL_SIGNALED
                && length.get(1) == 1 && length.position() == 1, "scalar optional length");
        check(GlSyncObjects.glGetSynci(sync, GL_SYNC_STATUS, null) == GL_SIGNALED, "scalar null length");
        GlSyncObjects.glGetSynci(sync, GL_SYNC_STATUS, IntBuffer.allocate(0));
        error(GL_INVALID_VALUE, "scalar empty length rejected");
        GlSyncObjects.glGetSynci(sync, GL_SYNC_STATUS, length.asReadOnlyBuffer());
        error(GL_INVALID_VALUE, "scalar readonly length rejected");
        int[] arrayLength = {8, 9}; int[] arrayValues = {10, 11};
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, arrayLength, arrayValues);
        check(arrayLength[0] == 1 && arrayLength[1] == 9 && arrayValues[0] == GL_SIGNALED
                && arrayValues[1] == 11, "array query writes one value and count");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, arrayLength, new int[0]);
        check(arrayLength[0] == 0, "empty array query");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, null, arrayValues);
        error(GL_NO_ERROR, "array optional length");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, new int[0], arrayValues);
        error(GL_INVALID_VALUE, "empty array length rejected");
        GlSyncObjects.glGetSynciv(sync, GL_SYNC_STATUS, null, (int[]) null);
        error(GL_INVALID_VALUE, "null array values rejected");
        values.put(1, 123); length.put(1, 124);
        GlSyncObjects.glGetSynciv(sync, 0, length, values);
        error(GL_INVALID_ENUM, "unknown pname");
        check(values.get(1) == 123 && length.get(1) == 124, "invalid query does not write");
        IntBuffer nativeData = MemoryUtil.memAllocInt(4);
        try {
            nativeData.put(0, 21).put(1, 22).put(2, 23).put(3, 24);
            long address = MemoryUtil.memAddress(nativeData);
            GlSyncObjects.nglGetSynciv(sync, GL_SYNC_STATUS, 2, address, address + 4);
            check(nativeData.get(0) == 1 && nativeData.get(1) == GL_SIGNALED
                    && nativeData.get(2) == 23 && nativeData.get(3) == 24, "native count/value exact writes");
            GlSyncObjects.nglGetSynciv(sync, GL_SYNC_STATUS, 0, address, 0);
            check(nativeData.get(0) == 0, "zero bufSize permits null native values");
            GlSyncObjects.nglGetSynciv(sync, GL_SYNC_STATUS, 1, 0, address);
            check(nativeData.get(0) == GL_SIGNALED, "native optional length");
            error(GL_NO_ERROR, "valid native queries");
            GlSyncObjects.nglGetSynciv(sync, GL_SYNC_STATUS, -1, address, address + 4);
            error(GL_INVALID_VALUE, "negative bufSize");
            GlSyncObjects.nglGetSynciv(sync, GL_SYNC_STATUS, 1, address, 0);
            error(GL_INVALID_VALUE, "null nonempty native values");
            GlSyncObjects.nglGetSynciv(sync, 0, 1, address, address + 4);
            error(GL_INVALID_ENUM, "native unknown pname");
        } finally { MemoryUtil.memFree(nativeData); }
    }
}
