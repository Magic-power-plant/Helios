package net.vulkanmod.integration.opengl;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** CPU tests only: no Vulkan initialization or fake GPU success assertions. */
public final class GlDepthConversionTest {
    private static int assertions;
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        ByteBuffer bytes = ByteBuffer.allocate(16).order(ByteOrder.nativeOrder());
        for (int format : new int[]{126, 130}) {
            for (float value : new float[]{0f, .125f, .5f, .875f, 1f}) {
                bytes.putFloat(4, value).position(4);
                check(GlDepthReadback.decodeDepth(bytes, format) == value, "D32 depth plane float " + value);
                check(bytes.position() == 4, "source position unchanged");
            }
        }
        bytes.position(0);
        for (int bits : new int[]{0, 1, 0x7fffff, 0x800000, 0xffffff}) {
            bytes.putInt(0, bits | 0xab000000);
            float expected = (float) ((bits & 0xffffffL) / 16777215.0);
            check(GlDepthReadback.decodeDepth(bytes, 129) == expected, "D24 UNORM excludes high unused bits");
        }
        for (int bits : new int[]{0, 1, 32767, 32768, 65535}) {
            bytes.putShort(0, (short) bits);
            check(GlDepthReadback.decodeDepth(bytes, 124) == bits / 65535f, "D16 UNORM unsigned");
        }
        check(GlDepthReadback.vulkanY(0, 0, 9, 7) == 6, "bottom-left maps to last Vk row");
        check(GlDepthReadback.vulkanY(8, 6, 9, 7) == 0, "top-right maps to first Vk row");
        check(GlDepthReadback.vulkanY(0, 0, 1, 1) == 0, "1x1 coordinate");
        expect(IndexOutOfBoundsException.class, () -> GlDepthReadback.vulkanY(-1, 0, 9, 7));
        expect(IndexOutOfBoundsException.class, () -> GlDepthReadback.vulkanY(9, 0, 9, 7));
        expect(IndexOutOfBoundsException.class, () -> GlDepthReadback.vulkanY(0, -1, 9, 7));
        expect(IndexOutOfBoundsException.class, () -> GlDepthReadback.vulkanY(0, 7, 9, 7));
        expect(IndexOutOfBoundsException.class, () -> GlDepthReadback.vulkanY(Integer.MAX_VALUE, Integer.MAX_VALUE, 9, 7));
        FloatBuffer dest = FloatBuffer.allocate(4); dest.position(2).limit(3);
        GlDepthReadback.validateContract(1, 1, 0x1902, 0x1406, dest);
        check(dest.position() == 2 && dest.limit() == 3, "validation preserves destination position/limit");
        expect(UnsupportedOperationException.class, () -> GlDepthReadback.validateContract(2, 1, 0x1902, 0x1406, dest));
        expect(UnsupportedOperationException.class, () -> GlDepthReadback.validateContract(1, 0, 0x1902, 0x1406, dest));
        expect(UnsupportedOperationException.class, () -> GlDepthReadback.validateContract(1, 1, 0x1908, 0x1406, dest));
        expect(UnsupportedOperationException.class, () -> GlDepthReadback.validateContract(1, 1, 0x1902, 0x1405, dest));
        expect(IllegalArgumentException.class, () -> GlDepthReadback.validateContract(1, 1, 0x1902, 0x1406, FloatBuffer.allocate(0)));
        expect(IllegalArgumentException.class, () -> GlDepthReadback.validateContract(1, 1, 0x1902, 0x1406, dest.asReadOnlyBuffer()));
        expect(NullPointerException.class, () -> GlDepthReadback.validateContract(1, 1, 0x1902, 0x1406, null));
        expect(UnsupportedOperationException.class, () -> GlDepthReadback.decodeDepth(bytes, 37));
        check(GlDepthReadback.diagnostics().get("readsCompleted") == 0, "CPU conversion is not GPU read completion");
        check(GlDepthReadback.lastRead() == null, "CPU conversion cannot fabricate latest GPU result");
        var before = GlDepthReadback.diagnostics();
        var previousRead = GlDepthReadback.lastRead();
        FloatBuffer untouched = FloatBuffer.allocate(4);
        untouched.put(0, -123f).put(1, .375f).put(2, -456f).put(3, -789f);
        untouched.position(1).limit(2);
        int[][] outside = {{590,480}, {-1,0}, {854,0}, {0,-1}, {Integer.MAX_VALUE,Integer.MAX_VALUE}};
        for (int[] coordinate : outside) {
            GlDepthReadback.readPixels(coordinate[0], coordinate[1], 1, 1, 0x1902, 0x1406, untouched);
            check(untouched.position() == 1 && untouched.limit() == 2, "OOB preserves buffer position/limit");
            FloatBuffer all = untouched.duplicate().clear();
            check(all.get(0) == -123f && all.get(1) == .375f && all.get(2) == -456f && all.get(3) == -789f,
                    "OOB leaves every destination float untouched");
            check(GlDepthReadback.lastRead() == previousRead, "OOB preserves latest real GPU metadata");
        }
        var after = GlDepthReadback.diagnostics();
        check(after.get("outOfBounds") - before.get("outOfBounds") == outside.length, "OOB increments only OOB count");
        check(after.get("failed").equals(before.get("failed")), "GL undefined OOB is not a failed GPU read");
        check(after.get("readsCompleted").equals(before.get("readsCompleted")), "OOB never claims GPU completion");
        System.out.println("PASS " + assertions + " depth CPU conversion/contract assertions; GPU NOT exercised");
    }
    private static void check(boolean value, String message) { assertions++; if (!value) throw new AssertionError(message); }
    private static void expect(Class<? extends Throwable> kind, Runnable action) {
        try { action.run(); throw new AssertionError("Expected " + kind.getName()); }
        catch (Throwable failure) { if (!kind.isInstance(failure)) throw new AssertionError("Wrong exception", failure); assertions++; }
    }
}
