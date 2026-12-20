package net.vulkanmod.gpu;

import net.vulkanmod.gpu.backend.CommandEncoderBackend;
import net.vulkanmod.gpu.backend.GpuDeviceBackend;
import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Supplier;

/** Records GPU work. Only one render pass may be open at a time. */
public final class CommandEncoder implements AutoCloseable {
    /** Linear RGBA components. Floating-point targets preserve values outside the normalised range. */
    public record ClearColor(float red, float green, float blue, float alpha) {
        public ClearColor(float[] rgba) {
            this(rgba == null || rgba.length < 3 ? 0.0F : rgba[0],
                    rgba == null || rgba.length < 3 ? 0.0F : rgba[1],
                    rgba == null || rgba.length < 3 ? 0.0F : rgba[2],
                    rgba == null || rgba.length < 3 ? 0.0F : rgba.length > 3 ? rgba[3] : 1.0F);
        }

        public float[] rgba() {
            return new float[] {this.red, this.green, this.blue, this.alpha};
        }

        public int toArgb() {
            return channel(this.alpha) << 24 | channel(this.red) << 16 | channel(this.green) << 8 | channel(this.blue);
        }

        public static ClearColor fromArgb(int argb) {
            return new ClearColor(((argb >> 16) & 0xFF) / 255.0F, ((argb >> 8) & 0xFF) / 255.0F,
                    (argb & 0xFF) / 255.0F, (argb >>> 24) / 255.0F);
        }

        private static int channel(float value) {
            return Math.round(Math.max(0.0F, Math.min(1.0F, value)) * 255.0F);
        }
    }

    private final GpuDeviceBackend device;
    private final CommandEncoderBackend backend;
    private final DebugGroups debugGroups = new DebugGroups();
    private boolean inRenderPass;
    private boolean closed;

    CommandEncoder(GpuDeviceBackend device, CommandEncoderBackend backend) {
        this.device = device;
        this.backend = backend;
    }

    /**
     * Writes tightly packed pixels in the texture's native format at mip level zero.
     * Vulkan uploads run before the frame's draws, so upload before sampling the texture.
     */
    public void writeToTexture(GpuTexture texture, ByteBuffer pixels, int x, int y, int width, int height) {
        this.writeToTexture(texture, pixels, 0, x, y, width, height);
    }

    public void writeToTexture(GpuTexture texture, ByteBuffer pixels, int mipLevel, int x, int y, int width, int height) {
        this.writeToTexture(texture, pixels, mipLevel, x, y, width, height, width);
    }

    /**
     * Like {@link #writeToTexture(GpuTexture, ByteBuffer, int, int, int, int, int)}, reading the region out of a
     * larger image: source rows start {@code rowLength} pixels apart (GL's {@code UNPACK_ROW_LENGTH}).
     */
    public void writeToTexture(GpuTexture texture, ByteBuffer pixels, int mipLevel, int x, int y, int width, int height,
                               int rowLength) {
        this.checkNoRenderPass();
        if (rowLength < width) {
            throw new IllegalArgumentException("Row length " + rowLength + " is shorter than the width " + width);
        }
        checkTexture(texture, GpuTexture.USAGE_COPY_DST, "USAGE_COPY_DST");
        if (texture.format().isDepth()) {
            throw new IllegalArgumentException("Pixel uploads require a colour texture, got " + texture.format());
        }
        checkRegion(texture, mipLevel, x, y, width, height);
        long pixelCount = (long) (height - 1) * rowLength + width;
        int bytesPerPixel = texture.format().bytesPerPixel();
        if (pixelCount > pixels.remaining() / bytesPerPixel) {
            throw new IllegalArgumentException("Expected " + pixelCount + " pixels at " + bytesPerPixel
                    + " bytes each, got " + pixels.remaining() + " bytes");
        }
        ByteBuffer data = pixels.slice();
        data.limit((int) (pixelCount * bytesPerPixel));
        data = GpuDevice.directBuffer(data);
        try (var ignored = this.debugGroups.open(this.device)) {
            this.device.writeToTexture(texture, data, mipLevel, x, y, width, height, rowLength);
        }
    }

    /** Writes a whole RGBA {@link NativeImage} at (x, y). */
    public void writeToTexture(GpuTexture texture, NativeImage image, int x, int y) {
        this.writeToTexture(texture, image, 0, x, y);
    }

    public void writeToTexture(GpuTexture texture, NativeImage image, int mipLevel, int x, int y) {
        if (texture.format() != TextureFormat.RGBA8) {
            throw new IllegalArgumentException("NativeImage uploads require RGBA8, got " + texture.format());
        }
        if (image.format() != NativeImage.Format.RGBA) {
            throw new IllegalArgumentException("Only RGBA images can be written, not " + image.format());
        }
        int[] abgr = image.getPixelsRGBA();
        ByteBuffer pixels = MemoryUtil.memAlloc(abgr.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        try {
            // NativeImage packs RGBA bytes as little-endian ABGR ints.
            pixels.asIntBuffer().put(abgr);
            this.writeToTexture(texture, pixels, mipLevel, x, y, image.getWidth(), image.getHeight());
        } finally {
            MemoryUtil.memFree(pixels);
        }
    }

    /**
     * Copies a region between two textures of the same format. Ordered with the draws around it: the
     * copy sees what earlier passes rendered into the source.
     */
    public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int srcX, int srcY, int dstX, int dstY,
                                     int width, int height) {
        this.copyTextureToTexture(source, destination, 0, srcX, srcY, dstX, dstY, width, height);
    }

    public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int mipLevel,
                                     int srcX, int srcY, int dstX, int dstY, int width, int height) {
        this.copyTextureToTexture(source, destination, mipLevel, mipLevel, srcX, srcY, dstX, dstY, width, height);
    }

    public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int sourceMipLevel, int destinationMipLevel,
                                     int srcX, int srcY, int dstX, int dstY, int width, int height) {
        this.checkNoRenderPass();
        checkTexture(source, GpuTexture.USAGE_COPY_SRC, "USAGE_COPY_SRC");
        checkTexture(destination, GpuTexture.USAGE_COPY_DST, "USAGE_COPY_DST");
        if (source == destination) {
            throw new IllegalArgumentException("Source and destination are the same texture");
        }
        if (source.format() != destination.format()) {
            throw new IllegalArgumentException("Copies need textures of one format: "
                    + source.format() + " -> " + destination.format());
        }
        checkRegion(source, sourceMipLevel, srcX, srcY, width, height);
        checkRegion(destination, destinationMipLevel, dstX, dstY, width, height);
        try (var ignored = this.debugGroups.open(this.device)) {
            this.device.copyTextureToTexture(source, destination, sourceMipLevel, destinationMipLevel,
                    srcX, srcY, dstX, dstY, width, height);
        }
    }

    /** Resolves a multisample attachment into a matching single-sample texture. */
    public void resolveTexture(GpuTexture source, GpuTexture destination) {
        this.checkNoRenderPass();
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(destination, "destination");
        checkTexture(source, GpuTexture.USAGE_COPY_SRC, "USAGE_COPY_SRC");
        checkTexture(destination, GpuTexture.USAGE_COPY_DST, "USAGE_COPY_DST");
        if (source == destination || source.format() != destination.format()
                || source.width() != destination.width() || source.height() != destination.height()) {
            throw new IllegalArgumentException("Resolve source and destination must match in format and extent");
        }
        if (source.sampleCount() <= 1 || destination.sampleCount() != 1) {
            throw new IllegalArgumentException("Resolve requires a multisample source and a single-sample destination");
        }
        try (var ignored = this.debugGroups.open(this.device)) {
            this.backend.resolveTexture(source, destination);
        }
    }

    /** Generates all remaining mip levels from mip zero, between render passes. */
    public void generateMipmaps(GpuTexture texture) {
        this.checkNoRenderPass();
        Objects.requireNonNull(texture, "texture");
        if (texture.isClosed()) {
            throw new IllegalArgumentException("Texture is closed: " + texture.label());
        }
        if (texture.mipLevels() <= 1) {
            return;
        }
        checkTexture(texture, GpuTexture.USAGE_COPY_DST, "USAGE_COPY_DST");
        try (var ignored = this.debugGroups.open(this.device)) {
            this.backend.generateMipmaps(texture);
        }
    }

    /**
     * Asynchronously copies tightly packed rows in texture storage order and native component byte order. The destination accepts one in-flight readback at a time. On completion,
     * {@code onDone} runs on the render thread and may read or reuse the buffer. Keep it open to read the result.
     * Call on the render thread, during a frame and between render passes.
     */
    public void copyTextureToBuffer(GpuTexture src, GpuBuffer dst, long offset, Runnable onDone,
                                    int x, int y, int width, int height) {
        this.copyTextureToBuffer(src, dst, offset, onDone, 0, x, y, width, height);
    }

    public void copyTextureToBuffer(GpuTexture src, GpuBuffer dst, long offset, Runnable onDone,
                                    int mipLevel, int x, int y, int width, int height) {
        RenderSystem.assertOnRenderThread();
        this.checkNoRenderPass();
        Objects.requireNonNull(onDone, "onDone");
        checkTexture(src, GpuTexture.USAGE_COPY_SRC, "USAGE_COPY_SRC");
        checkRegion(src, mipLevel, x, y, width, height);
        if (dst.isClosed() || (dst.usage() & (GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ))
                != (GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ)) {
            throw new IllegalArgumentException("Readback requires an open USAGE_COPY_DST | USAGE_MAP_READ buffer");
        }
        int bytesPerPixel = src.format().bytesPerPixel();
        int alignment = Math.max(Integer.BYTES, bytesPerPixel);
        if (offset < 0 || offset % alignment != 0 || offset > dst.size()
                || (long) width * height > (dst.size() - offset) / bytesPerPixel) {
            throw new IllegalArgumentException("Readback needs a " + alignment + "-byte-aligned range inside the buffer");
        }
        dst.checkNoPendingReadback();
        dst.beginReadback();
        try (var ignored = this.debugGroups.open(this.device)) {
            this.device.copyTextureToBuffer(src, dst, offset, () -> dst.notifyReadback(onDone),
                    dst::finishReadback, mipLevel, x, y, width, height);
        } catch (RuntimeException | Error exception) {
            dst.finishReadback();
            throw exception;
        }
    }

    /**
     * Reads a region back right away into {@code destination}: tightly packed rows in texture storage order and
     * native component byte order. This waits for the GPU (on Vulkan it submits the frame recorded so far), so
     * keep it to legacy callers that must return pixels synchronously, such as screenshots; prefer
     * {@link #copyTextureToBuffer}. Render thread, between render passes.
     */
    public void readTexture(GpuTexture source, int mipLevel, int x, int y, int width, int height, ByteBuffer destination) {
        RenderSystem.assertOnRenderThread();
        this.checkNoRenderPass();
        Objects.requireNonNull(destination, "destination");
        if (destination.isReadOnly()) {
            throw new IllegalArgumentException("Readback destination must be writable");
        }
        checkTexture(source, GpuTexture.USAGE_COPY_SRC, "USAGE_COPY_SRC");
        checkRegion(source, mipLevel, x, y, width, height);
        long byteCount = (long) width * height * source.format().bytesPerPixel();
        if (byteCount > destination.remaining()) {
            throw new IllegalArgumentException("Readback needs a writable buffer of " + byteCount + " bytes");
        }
        ByteBuffer target = GpuDevice.directBuffer(destination);
        try (var ignored = this.debugGroups.open(this.device)) {
            this.device.readTexture(source, mipLevel, x, y, width, height, target);
            if (target != destination) {
                target.position(0);
                target.limit(Math.toIntExact(byteCount));
                destination.put(target);
            }
        }
    }

    private static void checkBuffer(GpuBuffer buffer, int usage, String usageName) {
        if (buffer.isClosed()) {
            throw new IllegalArgumentException("Buffer is closed");
        }
        if ((buffer.usage() & usage) == 0) {
            throw new IllegalArgumentException("Buffer was not created with " + usageName);
        }
    }

    private static void checkTexture(GpuTexture texture, int usage, String usageName) {
        if (texture.isClosed()) {
            throw new IllegalArgumentException("Texture is closed: " + texture.label());
        }
        if ((texture.usage() & usage) == 0) {
            throw new IllegalArgumentException("Texture was not created with " + usageName + ": " + texture.label());
        }
    }

    private static void checkRegion(GpuTexture texture, int mipLevel, int x, int y, int width, int height) {
        int mipWidth = texture.width(mipLevel);
        int mipHeight = texture.height(mipLevel);
        if (x < 0 || y < 0 || width <= 0 || height <= 0 || x > mipWidth - width || y > mipHeight - height) {
            throw new IllegalArgumentException("Region " + x + "," + y + " " + width + "x" + height + " is outside "
                    + texture.label() + " mip " + mipLevel + " (" + mipWidth + "x" + mipHeight + ")");
        }
    }

    private void checkNoRenderPass() {
        if (this.closed) {
            throw new IllegalStateException("Command encoder is closed");
        }
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the render pass first");
        }
    }

    public void pushDebugGroup(Supplier<String> label) {
        this.checkNoRenderPass();
        this.debugGroups.push(label);
    }

    public void popDebugGroup() {
        this.checkNoRenderPass();
        this.debugGroups.pop();
    }

    /** Records a compute dispatch between render passes. */
    public void dispatch(ComputeDispatch dispatch) {
        this.checkNoRenderPass();
        Objects.requireNonNull(dispatch, "dispatch");
        if (dispatch.groupsX() <= 0 || dispatch.groupsY() <= 0 || dispatch.groupsZ() <= 0) {
            throw new IllegalArgumentException("Compute dispatch groups must be positive: "
                    + dispatch.groupsX() + "x" + dispatch.groupsY() + "x" + dispatch.groupsZ());
        }
        ComputePipeline pipeline = dispatch.pipeline();
        if (!dispatch.uniforms().keySet().equals(pipeline.uniforms().keySet())) {
            throw new IllegalArgumentException("Compute uniforms must match pipeline declarations: " + pipeline.location());
        }
        pipeline.uniforms().forEach((name, type) -> {
            UniformValue value = dispatch.uniforms().get(name);
            if (value.type() != type) {
                throw new IllegalArgumentException("Compute uniform '" + name + "' expects " + type + ", got " + value.type());
            }
        });
        if (!dispatch.samplers().keySet().equals(pipeline.samplers())) {
            throw new IllegalArgumentException("Compute samplers must match pipeline declarations: " + pipeline.location());
        }
        if (!dispatch.storageBuffers().keySet().equals(new java.util.HashSet<>(pipeline.storageBuffers()))) {
            throw new IllegalArgumentException("Compute storage buffers must match pipeline declarations: " + pipeline.location());
        }
        if (!dispatch.storageImages().keySet().equals(pipeline.storageImages())) {
            throw new IllegalArgumentException("Compute storage images must match pipeline declarations: " + pipeline.location());
        }
        dispatch.samplers().values().forEach(view -> checkTexture(view.texture(), GpuTexture.USAGE_TEXTURE_BINDING,
                "USAGE_TEXTURE_BINDING"));
        dispatch.storageImages().values().forEach(view -> {
            checkTexture(view.texture(), GpuTexture.USAGE_STORAGE_IMAGE, "USAGE_STORAGE_IMAGE");
            if (view.texture().format().isDepth()) {
                throw new IllegalArgumentException("Depth textures cannot be storage images: " + view.texture().label());
            }
            if (view.mipLevelCount() != 1) {
                throw new IllegalArgumentException("Storage image views must select exactly one mip level: "
                        + view.texture().label());
            }
        });
        long alignment = Math.max(1L, this.device.storageBufferOffsetAlignment());
        dispatch.storageBuffers().values().forEach(slice -> {
            slice.validateOpen();
            checkBuffer(slice.buffer(), GpuBuffer.USAGE_STORAGE, "USAGE_STORAGE");
            if (slice.offset() % alignment != 0) {
                throw new IllegalArgumentException("Storage buffer offset " + slice.offset()
                        + " is not aligned to " + alignment + " bytes");
            }
        });
        try (var ignored = this.debugGroups.open(this.device)) {
            this.backend.dispatch(dispatch);
        }
    }

    /** Optional lifecycle check for callers that use encoder debug groups. */
    @Override
    public void close() {
        if (!this.closed) {
            this.checkNoRenderPass();
            this.debugGroups.checkBalanced();
            this.closed = true;
        }
    }

    /**
     * Replaces {@code data.remaining()} bytes of the buffer at {@code offset}. Not allowed while a render pass is
     * open; draws recorded earlier still see the old contents.
     */
    public void writeToBuffer(GpuBuffer buffer, long offset, ByteBuffer data) {
        this.checkNoRenderPass();
        if (buffer.isClosed()) {
            throw new IllegalArgumentException("Buffer is closed");
        }
        if ((buffer.usage() & GpuBuffer.USAGE_COPY_DST) == 0) {
            throw new IllegalArgumentException("Buffer was not created with USAGE_COPY_DST");
        }
        buffer.checkNoPendingReadback();
        if (offset < 0 || offset > buffer.size() - data.remaining()) {
            throw new IllegalArgumentException("Write of " + data.remaining() + " bytes at " + offset
                    + " is outside the buffer (" + buffer.size() + " bytes)");
        }
        if (data.hasRemaining()) {
            ByteBuffer directData = GpuDevice.directBuffer(data);
            try (var ignored = this.debugGroups.open(this.device)) {
                this.device.writeToBuffer(buffer, offset, directData);
            }
        }
    }

    /** Writes at the start of {@code destination}, bounded by the slice length. */
    public void writeToBuffer(GpuBufferSlice destination, ByteBuffer data) {
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(data, "data");
        destination.validateOpen();
        if (data.remaining() > destination.length()) {
            throw new IllegalArgumentException("Write of " + data.remaining() + " bytes exceeds slice length "
                    + destination.length());
        }
        this.writeToBuffer(destination.buffer(), destination.offset(), data);
    }

    /**
     * Opens a render pass drawing into the framebuffer that is currently bound, for drawing into vanilla's own
     * targets (main target, GUI) from legacy rendering code.
     */
    public RenderPass createRenderPass(Supplier<String> label) {
        return this.open(label, List.of(), List.of(), null, OptionalDouble.empty());
    }

    /**
     * A pass into the current framebuffer without a debug group of its own, for adapters that open one pass per
     * legacy draw. Encoder debug groups still apply.
     */
    public RenderPass createRenderPass() {
        return this.open(null, List.of(), List.of(), null, OptionalDouble.empty());
    }

    public RenderPass createRenderPass(Supplier<String> label, GpuTextureView colorTexture, OptionalInt clearColor) {
        return this.createRenderPass(label, colorTexture, clearColor, null, OptionalDouble.empty());
    }

    public RenderPass createRenderPass(Supplier<String> label, GpuTextureView colorTexture,
                                       Optional<ClearColor> clearColor) {
        return this.createRenderPass(label, colorTexture, clearColor, null, OptionalDouble.empty());
    }

    /**
     * Opens a render pass drawing into the given textures. Clear values are ARGB colour and depth; attachments
     * without one keep their contents. The previously bound framebuffer is restored when the pass closes.
     */
    public RenderPass createRenderPass(Supplier<String> label, GpuTextureView colorTexture, OptionalInt clearColor,
                                       @Nullable GpuTextureView depthTexture, OptionalDouble clearDepth) {
        return this.createRenderPass(label, List.of(colorTexture), List.of(clearColor), depthTexture, clearDepth);
    }

    public RenderPass createRenderPass(Supplier<String> label, GpuTextureView colorTexture,
                                       Optional<ClearColor> clearColor, @Nullable GpuTextureView depthTexture,
                                       OptionalDouble clearDepth) {
        return this.createRenderPassWithFloatColors(label, List.of(colorTexture), List.of(clearColor),
                depthTexture, clearDepth);
    }

    /**
     * Opens a pass with one or more colour attachments. A missing clear value loads that attachment's existing
     * contents. Colour attachments must have matching dimensions and mip levels.
     */
    public RenderPass createRenderPass(Supplier<String> label, List<GpuTextureView> colorTextures,
                                       List<OptionalInt> clearColors, @Nullable GpuTextureView depthTexture,
                                       OptionalDouble clearDepth) {
        return this.createRenderPassWithFloatColors(label, colorTextures,
                CommandEncoderBackend.toFloatClears(clearColors), depthTexture, clearDepth);
    }

    /** Floating-point colour clears, without ARGB quantisation or clamping. */
    public RenderPass createRenderPassWithFloatColors(Supplier<String> label, List<GpuTextureView> colorTextures,
                                       List<Optional<ClearColor>> clearColors, @Nullable GpuTextureView depthTexture,
                                       OptionalDouble clearDepth) {
        colorTextures = List.copyOf(Objects.requireNonNull(colorTextures, "colorTextures"));
        clearColors = List.copyOf(Objects.requireNonNull(clearColors, "clearColors"));
        Objects.requireNonNull(clearDepth, "clearDepth");
        if (colorTextures.isEmpty() && depthTexture == null) {
            throw new IllegalArgumentException("A render pass needs at least one attachment");
        }
        if (colorTextures.size() > this.device.maxColorAttachments()) {
            throw new UnsupportedOperationException(this.device.getBackendName() + " supports at most "
                    + this.device.maxColorAttachments() + " colour attachments");
        }
        if (clearColors.size() != colorTextures.size()) {
            throw new IllegalArgumentException("Expected one clear value per colour attachment");
        }
        GpuTextureView extent = colorTextures.isEmpty() ? depthTexture : colorTextures.get(0);
        java.util.Set<GpuTexture> uniqueColors = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (GpuTextureView colorTexture : colorTextures) {
            checkAttachment(colorTexture, false);
            if (!uniqueColors.add(colorTexture.texture())) {
                throw new IllegalArgumentException("A texture cannot occupy multiple colour attachment slots");
            }
            if (colorTexture.width() != extent.width() || colorTexture.height() != extent.height()
                    || colorTexture.baseMipLevel() != extent.baseMipLevel()) {
                throw new IllegalArgumentException("Colour attachments must select the same mip and dimensions");
            }
        }
        if (depthTexture != null) {
            checkAttachment(depthTexture, true);
            if (depthTexture.baseMipLevel() != extent.baseMipLevel()
                    || depthTexture.width() != extent.width() || depthTexture.height() != extent.height()) {
                throw new IllegalArgumentException("Colour and depth attachments differ in mip or size");
            }
        } else if (clearDepth.isPresent()) {
            throw new IllegalArgumentException("Depth clear value given without a depth attachment");
        }
        for (Optional<ClearColor> clearColor : clearColors) {
            Objects.requireNonNull(clearColor, "clearColors contains null");
        }
        return this.open(label, colorTextures, clearColors, depthTexture, clearDepth);
    }

    private RenderPass open(Supplier<String> label, List<GpuTextureView> colors, List<Optional<ClearColor>> clearColors,
                            @Nullable GpuTextureView depth, OptionalDouble clearDepth) {
        this.checkNoRenderPass();
        String name = label == null ? null : DebugGroups.label(label);
        DebugGroups.Scope scope = this.debugGroups.open(this.device);
        try {
            if (name != null) {
                scope.push(this.device, name);
            }
            var pass = this.backend.createRenderPassWithFloatColors(
                    List.copyOf(colors), List.copyOf(clearColors), depth, clearDepth);
            this.inRenderPass = true;
            return new RenderPass(pass, this.device, () -> {
                try {
                    scope.close();
                } finally {
                    this.inRenderPass = false;
                }
            }, colors, depth);
        } catch (RuntimeException | Error failure) {
            scope.close();
            throw failure;
        }
    }

    private static void checkAttachment(GpuTextureView view, boolean depth) {
        GpuTexture texture = view.texture();
        if (texture.isClosed()) {
            throw new IllegalArgumentException("Attachment texture is closed: " + texture.label());
        }
        if ((texture.usage() & GpuTexture.USAGE_RENDER_ATTACHMENT) == 0) {
            throw new IllegalArgumentException("Texture was not created with USAGE_RENDER_ATTACHMENT: " + texture.label());
        }
        if (texture.format().isDepth() != depth) {
            throw new IllegalArgumentException((depth ? "Depth" : "Colour") + " attachment has format " + texture.format());
        }
    }
}
