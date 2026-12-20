package net.vulkanmod.gpu.opengl;

import com.mojang.blaze3d.platform.GlStateManager;
import net.vulkanmod.gpu.AddressMode;
import net.vulkanmod.gpu.FilterMode;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.TextureFormat;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL32;

import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

final class GlTexture extends GpuTexture {
    final int id;
    private final GlDeviceBackend device;
    private final Map<MipRange, MipCopy> mipCopies = new HashMap<>();
    private long revision;
    private boolean closed;

    GlTexture(GlDeviceBackend device, String label, int usage, TextureFormat format, int width, int height, int mipLevels) {
        this(device, label, usage, format, width, height, mipLevels, 1);
    }

    GlTexture(GlDeviceBackend device, String label, int usage, TextureFormat format, int width, int height,
              int mipLevels, int sampleCount) {
        super(label, usage, format, width, height, mipLevels, sampleCount);
        this.device = device;
        device.checkOpen();
        int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousMultisample = sampleCount > 1
                ? GL11.glGetInteger(GL32.GL_TEXTURE_BINDING_2D_MULTISAMPLE) : 0;
        int unpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        this.id = GlStateManager._genTexture();
        boolean success = false;
        try {
            if (this.id == 0) {
                throw new IllegalStateException("Could not create an OpenGL texture");
            }
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GlTextureFormat glFormat = GlTextureFormat.of(format);
            if (sampleCount > 1) {
                GL11.glBindTexture(GL32.GL_TEXTURE_2D_MULTISAMPLE, this.id);
                GL32.glTexImage2DMultisample(GL32.GL_TEXTURE_2D_MULTISAMPLE, sampleCount,
                        glFormat.internalFormat(), width, height, false);
            } else {
                GlStateManager._bindTexture(this.id);
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, mipLevels - 1);
                this.setSamplerParameters();
                for (int level = 0; level < mipLevels; level++) {
                    GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, level, glFormat.internalFormat(),
                            this.width(level), this.height(level), 0, glFormat.pixelFormat(), glFormat.pixelType(), (IntBuffer) null);
                }
            }
            success = true;
        } finally {
            GlStateManager._bindTexture(previous);
            if (sampleCount > 1) GL11.glBindTexture(GL32.GL_TEXTURE_2D_MULTISAMPLE, previousMultisample);
            GlStateManager._activeTexture(previousActive);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
            if (!success && this.id != 0) {
                GlStateManager._deleteTexture(this.id);
            }
        }
    }

    @Override
    protected void applySampler() {
        this.checkOpen();
        if (this.sampleCount() > 1) return;
        int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(this.id);
            this.setSamplerParameters();
        } finally {
            GlStateManager._bindTexture(previous);
            GlStateManager._activeTexture(previousActive);
        }
        for (MipCopy copy : this.mipCopies.values()) {
            this.configureCopy(copy.texture);
        }
    }

    void markWritten() {
        this.revision++;
    }

    int samplingId(GpuTextureView view) {
        this.checkOpen();
        if (this.sampleCount() > 1) {
            throw new IllegalStateException("Multisample texture must be resolved before sampling: " + this.label());
        }
        if (view.baseMipLevel() == 0 && view.mipLevelCount() == this.mipLevels()) {
            return this.id;
        }
        // GL 3.2 has no texture views. Independent copies allow overlapping ranges to be sampled simultaneously.
        MipRange range = new MipRange(view.baseMipLevel(), view.mipLevelCount());
        MipCopy copy = this.mipCopies.computeIfAbsent(range, key -> {
            GlTexture texture = new GlTexture(this.device, this.label() + " mip view", this.usage(), this.format(),
                    view.width(), view.height(), key.count());
            try {
                this.configureCopy(texture);
                return new MipCopy(texture);
            } catch (RuntimeException | Error failure) {
                texture.close();
                throw failure;
            }
        });
        if (copy.revision != this.revision) {
            for (int level = 0; level < range.count(); level++) {
                int sourceLevel = range.base() + level;
                this.device.copyTextureToTexture(this, copy.texture, sourceLevel, level, 0, 0, 0, 0,
                        this.width(sourceLevel), this.height(sourceLevel));
            }
            copy.revision = this.revision;
        }
        return copy.texture.id;
    }

    private void configureCopy(GlTexture copy) {
        copy.setTextureFilter(this.minFilter(), this.magFilter(), this.useMipmaps());
        copy.setAddressMode(this.addressModeU(), this.addressModeV());
    }

    @Override
    protected void validateFilter(FilterMode minFilter, FilterMode magFilter) {
        if (!GlTextureFormat.of(this.format()).linearFiltering()
                && (minFilter == FilterMode.LINEAR || magFilter == FilterMode.LINEAR)) {
            throw new IllegalArgumentException("OpenGL backend does not guarantee linear sampling for " + this.format());
        }
    }

    private void setSamplerParameters() {
        if (this.sampleCount() > 1) return;
        int min = filter(this.minFilter());
        if (this.useMipmaps() && this.mipLevels() > 1) {
            min = this.minFilter() == FilterMode.LINEAR ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_NEAREST_MIPMAP_NEAREST;
        }
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, min);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter(this.magFilter()));
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, wrap(this.addressModeU()));
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, wrap(this.addressModeV()));
    }

    private static int filter(FilterMode mode) {
        return mode == FilterMode.LINEAR ? GL11.GL_LINEAR : GL11.GL_NEAREST;
    }

    private static int wrap(AddressMode mode) {
        return mode == AddressMode.REPEAT ? GL11.GL_REPEAT : GL12.GL_CLAMP_TO_EDGE;
    }

    @Override
    public boolean isClosed() {
        return this.closed;
    }

    @Override
    public void close() {
        if (!this.closed) {
            this.closed = true;
            this.mipCopies.values().forEach(copy -> copy.texture.close());
            this.mipCopies.clear();
            this.device.onTextureClosed(this);
            if (!this.device.isClosed() && this.device.isContextCurrent()) {
                GlStateManager._deleteTexture(this.id);
            }
        }
    }

    private void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException("Texture is closed: " + this.label());
        }
        this.device.checkOpen();
    }

    private record MipRange(int base, int count) {}

    private static final class MipCopy {
        final GlTexture texture;
        long revision = -1;

        MipCopy(GlTexture texture) {
            this.texture = texture;
        }
    }
}
