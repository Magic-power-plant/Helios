package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.texture.VulkanImage;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/** Real synchronous depth readback for LDLib's unconditional 1x1 depth picking path. */
public final class GlDepthReadback {
    private static final int DEPTH_COMPONENT = 0x1902, FLOAT = 0x1406;
    private static final int D16 = 124, D32 = 126, D24S8 = 129, D32S8 = 130;
    private static final AtomicLong COMPLETED = new AtomicLong(), FAILED = new AtomicLong(), OUT_OF_BOUNDS = new AtomicLong();
    private static volatile ReadResult lastRead;

    private GlDepthReadback() {}

    /** Writes at dest.position(), without changing position/limit. Unsupported contracts never fall through to JNI. */
    public static void readPixels(int x, int y, int width, int height, int format, int type, FloatBuffer dest) {
        try {
            validateContract(width, height, format, type, dest);
            if (!RenderSystem.isOnRenderThread()) throw new IllegalStateException("Depth readback requires the render thread");
            Renderer renderer = Renderer.getInstance();
            if (renderer == null) throw new IllegalStateException("Renderer is not initialized");
            GlCompatState state = VRenderSystem.getCompatState();
            if (net.vulkanmod.gl.VkGlBuffer.getPixelPackBufferBound() != null)
                throw new UnsupportedOperationException("Depth FloatBuffer readback with a pixel-pack buffer is unsupported");
            if (state.getInteger(0x0D03) != 0 || state.getInteger(0x0D04) != 0)
                throw new UnsupportedOperationException("Depth readback with PACK_SKIP_ROWS/PIXELS is unsupported");
            VulkanImage image = VkGlFramebuffer.getReadDepthAttachment();
            if (image == null) throw new IllegalStateException("Current read framebuffer has no depth attachment");
            int vkY;
            try {
                int flippedY = vulkanY(x, y, image.width, image.height);
                vkY = VkGlFramebuffer.readUsesGlRows() ? y : flippedY;
            } catch (IndexOutOfBoundsException outside) {
                OUT_OF_BOUNDS.incrementAndGet();
                // GL defines out-of-image pixel values as undefined. Leave caller storage untouched;
                // do not clamp, synthesize a depth, flush, or claim a completed GPU read.
                return;
            }
            int readId = state.readFramebuffer();
            // Submits and waits all recorded scene draws, reads, then restores the GL-visible render state.
            float depth = GlFrameSync.submitAndWait(
                    () -> decodeDepth(ImageUtil.downloadDepthPixel(image, x, vkY), image.format));
            dest.put(dest.position(), depth);
            long sequence = COMPLETED.incrementAndGet();
            lastRead = new ReadResult(sequence, readId, image.getId(), image.format, image.width, image.height,
                    x, y, vkY, depth, renderer.getFrameSerial());
        } catch (RuntimeException failure) {
            FAILED.incrementAndGet();
            throw failure;
        }
    }

    static void validateContract(int width, int height, int format, int type, FloatBuffer dest) {
        if (width != 1 || height != 1 || format != DEPTH_COMPONENT || type != FLOAT)
            throw new UnsupportedOperationException("Only 1x1 GL_DEPTH_COMPONENT / GL_FLOAT readback is implemented");
        Objects.requireNonNull(dest, "Depth destination");
        if (dest.isReadOnly()) throw new IllegalArgumentException("Depth destination is read-only");
        if (dest.remaining() < 1) throw new IllegalArgumentException("Depth destination has no remaining float");
    }

    static int vulkanY(int x, int y, int width, int height) {
        if (x < 0 || y < 0 || x >= width || y >= height)
            throw new IndexOutOfBoundsException("Depth read pixel (" + x + ',' + y + ") is outside " + width + 'x' + height);
        return height - 1 - y;
    }

    /** Vulkan depth-aspect buffer representation, independent of the combined stencil plane. */
    static float decodeDepth(ByteBuffer bytes, int format) {
        ByteBuffer data = bytes.duplicate().order(ByteOrder.nativeOrder());
        return switch (format) {
            case D32, D32S8 -> data.getFloat(data.position());
            case D24S8 -> (float) ((data.getInt(data.position()) & 0x00ff_ffffL) / 16777215.0);
            case D16 -> (data.getShort(data.position()) & 0xffff) / 65535.0f;
            default -> throw new UnsupportedOperationException("Unsupported depth format " + format);
        };
    }

    public static Map<String, Long> diagnostics() {
        return Map.of("readsCompleted", COMPLETED.get(), "failed", FAILED.get(), "outOfBounds", OUT_OF_BOUNDS.get());
    }

    /** Last completed real GPU read, null before any completion; failures never replace it with a fake depth. */
    public static ReadResult lastRead() { return lastRead; }

    public record ReadResult(long sequence, int readFramebuffer, long imageId, int vkFormat,
                             int imageWidth, int imageHeight, int x, int glY, int vkY, float depth, long frameSerial) {}
}
