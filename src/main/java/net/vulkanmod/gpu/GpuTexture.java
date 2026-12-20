package net.vulkanmod.gpu;

import java.util.Objects;

/**
 * A 2D image owned through {@link GpuDevice}; backends subclass it. Rows are addressed from row 0 of the image
 * data (what {@link CommandEncoder#writeToTexture} writes first), in both backends. Sampling defaults to nearest
 * filtering and clamping.
 */
public abstract class GpuTexture implements AutoCloseable {
    public static final int USAGE_COPY_DST = 1;
    public static final int USAGE_TEXTURE_BINDING = 1 << 1;
    public static final int USAGE_RENDER_ATTACHMENT = 1 << 2;
    public static final int USAGE_COPY_SRC = 1 << 3;
    public static final int USAGE_STORAGE_IMAGE = 1 << 4;

    private final String label;
    private final int usage;
    private final TextureFormat format;
    private final int width;
    private final int height;
    private final int mipLevels;
    private final int sampleCount;
    private boolean useMipmaps;
    private FilterMode minFilter = FilterMode.NEAREST;
    private FilterMode magFilter = FilterMode.NEAREST;
    private AddressMode addressModeU = AddressMode.CLAMP_TO_EDGE;
    private AddressMode addressModeV = AddressMode.CLAMP_TO_EDGE;

    protected GpuTexture(String label, int usage, TextureFormat format, int width, int height, int mipLevels) {
        this(label, usage, format, width, height, mipLevels, 1);
    }

    protected GpuTexture(String label, int usage, TextureFormat format, int width, int height, int mipLevels,
                         int sampleCount) {
        this.label = label;
        this.usage = usage;
        this.format = format;
        this.width = width;
        this.height = height;
        this.mipLevels = mipLevels;
        if (sampleCount <= 0 || Integer.bitCount(sampleCount) != 1) {
            throw new IllegalArgumentException("Sample count must be a positive power of two: " + sampleCount);
        }
        if (sampleCount > 1 && mipLevels != 1) {
            throw new IllegalArgumentException("Multisample textures require exactly one mip level");
        }
        this.sampleCount = sampleCount;
    }

    public String label() {
        return this.label;
    }

    public int usage() {
        return this.usage;
    }

    public TextureFormat format() {
        return this.format;
    }

    public int width() {
        return this.width;
    }

    public int height() {
        return this.height;
    }

    public int mipLevels() {
        return this.mipLevels;
    }

    public int sampleCount() {
        return this.sampleCount;
    }

    public int width(int mipLevel) {
        this.checkMipLevel(mipLevel);
        return Math.max(1, this.width >> mipLevel);
    }

    public int height(int mipLevel) {
        this.checkMipLevel(mipLevel);
        return Math.max(1, this.height >> mipLevel);
    }

    private void checkMipLevel(int mipLevel) {
        if (mipLevel < 0 || mipLevel >= this.mipLevels) {
            throw new IllegalArgumentException("Mip level " + mipLevel + " is outside " + this.label
                    + " (" + this.mipLevels + " levels)");
        }
    }

    public void setTextureFilter(FilterMode minFilter, FilterMode magFilter) {
        this.setTextureFilter(minFilter, magFilter, false);
    }

    public void setTextureFilter(FilterMode minFilter, FilterMode magFilter, boolean useMipmaps) {
        this.checkOpen();
        Objects.requireNonNull(minFilter, "minFilter");
        Objects.requireNonNull(magFilter, "magFilter");
        this.validateFilter(minFilter, magFilter);
        this.minFilter = minFilter;
        this.magFilter = magFilter;
        this.useMipmaps = useMipmaps;
        this.applySampler();
    }

    public boolean useMipmaps() {
        return this.useMipmaps;
    }

    protected void validateFilter(FilterMode minFilter, FilterMode magFilter) {
    }

    public void setAddressMode(AddressMode u, AddressMode v) {
        this.checkOpen();
        Objects.requireNonNull(u, "u");
        Objects.requireNonNull(v, "v");
        this.addressModeU = u;
        this.addressModeV = v;
        this.applySampler();
    }

    public FilterMode minFilter() {
        return this.minFilter;
    }

    public FilterMode magFilter() {
        return this.magFilter;
    }

    public AddressMode addressModeU() {
        return this.addressModeU;
    }

    public AddressMode addressModeV() {
        return this.addressModeV;
    }

    private void checkOpen() {
        if (this.isClosed()) {
            throw new IllegalStateException("Texture is closed: " + this.label);
        }
    }

    /** Makes the backend sample with the current filter and address modes. */
    protected abstract void applySampler();

    public abstract boolean isClosed();

    @Override
    public abstract void close();
}
