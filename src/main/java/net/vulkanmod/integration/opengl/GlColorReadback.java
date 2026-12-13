package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Synchronous {@code glReadPixels} of the current read framebuffer's colour attachment into client memory:
 * 8-bit RGBA/BGRA from an 8-bit four-channel image. Every recorded draw is submitted and waited for first
 * ({@link GlFrameSync#submitAndWait}), so the read observes everything issued before it, as GL requires.
 * Contracts outside that surface throw instead of falling through to JNI.
 */
public final class GlColorReadback {
    private static final int RGBA = 0x1908, BGRA = 0x80E1, UNSIGNED_BYTE = 0x1401;
    private static final int R8G8B8A8_UNORM = 37, R8G8B8A8_SRGB = 43, B8G8R8A8_UNORM = 44, B8G8R8A8_SRGB = 50;
    private static final AtomicLong COMPLETED = new AtomicLong(), FAILED = new AtomicLong();

    private GlColorReadback() {}

    /** Writes from dest.position() using the GL pack state; position and limit are left unchanged. */
    public static void readPixels(int x, int y, int width, int height, int format, int type, ByteBuffer dest) {
        try {
            read(x, y, width, height, format, type, dest);
        } catch (RuntimeException failure) {
            FAILED.incrementAndGet();
            throw failure;
        }
    }

    /**
     * Client bytes a 4-byte-per-pixel read of width x height touches under the current pack state; this is
     * the extent the native provider path wraps around a raw destination pointer.
     */
    public static long packedByteCount(int width, int height) {
        if (width <= 0 || height <= 0) return 0L;
        GlCompatState state = VRenderSystem.getCompatState();
        long rowBytes = rowBytes(state, width);
        long start = (long) state.getInteger(0x0D03) * rowBytes + (long) state.getInteger(0x0D04) * 4L;
        return start + (long) (height - 1) * rowBytes + (long) width * 4L;
    }

    private static long rowBytes(GlCompatState state, int width) {
        int rowLength = state.getInteger(0x0D02);
        // 4-byte pixels: every row is already a multiple of any legal GL_PACK_ALIGNMENT (1, 2, 4, 8 needs rows of 8).
        long rowBytes = (long) (rowLength == 0 ? width : rowLength) * 4L;
        int alignment = state.packAlignment();
        return (rowBytes + alignment - 1) / alignment * alignment;
    }

    private static void read(int x, int y, int width, int height, int format, int type, ByteBuffer dest) {
        GlCompatState state = VRenderSystem.getCompatState();
        if (width < 0 || height < 0) { state.errors().record(GlCompatErrors.GL_INVALID_VALUE); return; }
        if ((format != RGBA && format != BGRA) || type != UNSIGNED_BYTE)
            throw new UnsupportedOperationException("Colour readback implements GL_RGBA/GL_BGRA + GL_UNSIGNED_BYTE only, got format 0x"
                    + Integer.toHexString(format) + " type 0x" + Integer.toHexString(type));
        if (!RenderSystem.isOnRenderThread()) throw new IllegalStateException("Colour readback requires the render thread");
        if (VkGlBuffer.getPixelPackBufferBound() != null)
            throw new UnsupportedOperationException("Colour ByteBuffer readback with a pixel-pack buffer bound is unsupported");
        if (width == 0 || height == 0) return;

        long rowBytes = rowBytes(state, width);
        long start = (long) state.getInteger(0x0D03) * rowBytes + (long) state.getInteger(0x0D04) * 4L;
        long required = start + (long) (height - 1) * rowBytes + (long) width * 4L;
        if (dest == null || dest.isReadOnly() || dest.remaining() < required) {
            state.errors().record(GlCompatErrors.GL_INVALID_OPERATION);
            return;
        }

        VulkanImage image = VkGlFramebuffer.getReadColorAttachment();
        if (image == null) { state.errors().record(GlCompatErrors.GL_INVALID_OPERATION); return; }
        boolean imageBgra = switch (image.format) {
            case R8G8B8A8_UNORM, R8G8B8A8_SRGB -> false;
            case B8G8R8A8_UNORM, B8G8R8A8_SRGB -> true;
            default -> throw new UnsupportedOperationException("Colour readback from Vulkan format " + image.format + " is unsupported");
        };

        // GL leaves pixels outside the attachment undefined: read the intersection, leave the rest of dest untouched.
        int x0 = Math.max(x, 0), y0 = Math.max(y, 0);
        int x1 = (int) Math.min((long) x + width, image.width), y1 = (int) Math.min((long) y + height, image.height);
        if (x0 >= x1 || y0 >= y1) return;
        int readWidth = x1 - x0, readHeight = y1 - y0;
        // A viewport left inverted means the target is drawn in GL row order (row 0 = bottom); the regular flipped
        // viewport stores rows top-down, so GL row y lives at image row height - 1 - y.
        boolean glRowOrder = VkGlFramebuffer.readUsesGlRows();
        int imageY = glRowOrder ? y0 : image.height - y1;

        ByteBuffer staging = MemoryUtil.memAlloc(Math.multiplyExact(Math.multiplyExact(readWidth, readHeight), 4));
        try {
            long stagingAddress = MemoryUtil.memAddress(staging);
            GlFrameSync.submitAndWait(() -> {
                ImageUtil.downloadRegion(image, 0, x0, imageY, readWidth, readHeight, stagingAddress);
                return null;
            });
            boolean swap = imageBgra != (format == BGRA);
            int base = dest.position();
            byte[] row = new byte[readWidth * 4];
            for (int r = 0; r < readHeight; r++) {
                int sourceRow = glRowOrder ? r : readHeight - 1 - r;
                staging.get(sourceRow * readWidth * 4, row);
                if (swap) for (int i = 0; i < row.length; i += 4) { byte b = row[i]; row[i] = row[i + 2]; row[i + 2] = b; }
                long offset = base + start + (long) (y0 - y + r) * rowBytes + (long) (x0 - x) * 4L;
                dest.put(Math.toIntExact(offset), row);
            }
        } finally {
            MemoryUtil.memFree(staging);
        }
        COMPLETED.incrementAndGet();
    }

    public static Map<String, Long> diagnostics() {
        return Map.of("readsCompleted", COMPLETED.get(), "failed", FAILED.get());
    }
}
