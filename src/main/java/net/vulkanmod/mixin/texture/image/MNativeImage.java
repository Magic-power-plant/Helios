package net.vulkanmod.mixin.texture.image;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;
import net.vulkanmod.vulkan.util.ColorUtil;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;
import java.util.Locale;

@Mixin(NativeImage.class)
public abstract class MNativeImage {
    @Shadow private long pixels;
    @Shadow private long size;
    @Shadow @Final private NativeImage.Format format;
    @Shadow @Final private int width;
    @Shadow @Final private int height;

    @Shadow public abstract void close();

    private ByteBuffer vulkanmod$buffer;

    @Inject(method = "<init>(Lcom/mojang/blaze3d/platform/NativeImage$Format;IIZ)V", at = @At("RETURN"))
    private void vulkanmod$cacheBuffer(NativeImage.Format format, int width, int height, boolean useStb, CallbackInfo ci) {
        if (this.pixels != 0L) {
            this.vulkanmod$buffer = MemoryUtil.memByteBuffer(this.pixels, (int) this.size);
        }
    }

    @Inject(method = "<init>(Lcom/mojang/blaze3d/platform/NativeImage$Format;IIZJ)V", at = @At("RETURN"))
    private void vulkanmod$cacheBuffer(NativeImage.Format format, int width, int height, boolean useStb, long pixels, CallbackInfo ci) {
        if (this.pixels != 0L) {
            this.vulkanmod$buffer = MemoryUtil.memByteBuffer(this.pixels, (int) this.size);
        }
    }

    /**
     * @author
     * @reason Upload NativeImage pixel data directly into the bound Vulkan texture image.
     */
    @Overwrite
    private void _upload(int level, int xOffset, int yOffset, int unpackSkipPixels, int unpackSkipRows, int widthIn, int heightIn, boolean blur, boolean clamp, boolean mipmap, boolean autoClose) {
        RenderSystem.assertOnRenderThreadOrInit();
        VkGlTexture.setUploadParameters(blur, clamp, mipmap);

        VulkanImage texture = VTextureSelector.getBoundTexture();
        int sourceComponents = this.format.components();

        boolean api = net.vulkanmod.render.TextureGpuRouting.active(texture, true);
        if (texture != null && texture.formatSize == 4 && sourceComponents != 4) {
            ByteBuffer converted = vulkanmod$convertToRgba(unpackSkipPixels, unpackSkipRows, widthIn, heightIn);

            try {
                if (api) {
                    net.vulkanmod.render.TextureGpuRouting.upload(texture, level, xOffset, yOffset, widthIn, heightIn,
                            converted, widthIn);
                } else {
                    VTextureSelector.uploadSubTexture(level, widthIn, heightIn, xOffset, yOffset, 0, 0, widthIn, converted);
                }
            } finally {
                MemoryUtil.memFree(converted);
            }
        } else if (api) {
            long skip = ((long) unpackSkipRows * this.width + unpackSkipPixels) * sourceComponents;
            net.vulkanmod.render.TextureGpuRouting.upload(texture, level, xOffset, yOffset, widthIn, heightIn,
                    MemoryUtil.memByteBuffer(this.pixels + skip, (int) (this.size - skip)), this.width);
        } else {
            VTextureSelector.uploadSubTexture(level, widthIn, heightIn, xOffset, yOffset, unpackSkipRows, unpackSkipPixels, this.width, this.vulkanmod$buffer);
        }

        if (autoClose) {
            this.close();
        }
    }

    private ByteBuffer vulkanmod$convertToRgba(int unpackSkipPixels, int unpackSkipRows, int widthIn, int heightIn) {
        ByteBuffer converted = MemoryUtil.memAlloc(widthIn * heightIn * 4);
        long srcBase = this.pixels + ((long) unpackSkipRows * this.width + unpackSkipPixels) * this.format.components();
        long dstBase = MemoryUtil.memAddress(converted);

        for (int y = 0; y < heightIn; y++) {
            long srcRow = srcBase + (long) y * this.width * this.format.components();
            long dstRow = dstBase + (long) y * widthIn * 4L;

            for (int x = 0; x < widthIn; x++) {
                long src = srcRow + (long) x * this.format.components();
                long dst = dstRow + (long) x * 4L;

                int r;
                int g;
                int b;
                int a = 0xFF;

                switch (this.format) {
                    case RGB -> {
                        r = MemoryUtil.memGetByte(src) & 0xFF;
                        g = MemoryUtil.memGetByte(src + 1) & 0xFF;
                        b = MemoryUtil.memGetByte(src + 2) & 0xFF;
                    }
                    case LUMINANCE_ALPHA -> {
                        r = g = b = MemoryUtil.memGetByte(src) & 0xFF;
                        a = MemoryUtil.memGetByte(src + 1) & 0xFF;
                    }
                    case LUMINANCE -> {
                        r = g = b = MemoryUtil.memGetByte(src) & 0xFF;
                    }
                    default -> throw new IllegalStateException("Unexpected NativeImage format for RGBA conversion: " + this.format);
                }

                MemoryUtil.memPutByte(dst, (byte) r);
                MemoryUtil.memPutByte(dst + 1, (byte) g);
                MemoryUtil.memPutByte(dst + 2, (byte) b);
                MemoryUtil.memPutByte(dst + 3, (byte) a);
            }
        }

        return converted;
    }

    /**
     * @author
     * @reason Read back texture data from the currently bound Vulkan image instead of a GL texture.
     */
    @Overwrite
    public void downloadTexture(int level, boolean removeAlpha) {
        RenderSystem.assertOnRenderThread();

        if (net.vulkanmod.render.TextureGpuRouting.active(VTextureSelector.getBoundTexture(0), false)) {
            // GL semantics: the requested level, at this image's size.
            net.vulkanmod.render.TextureGpuRouting.read(VTextureSelector.getBoundTexture(0), level, 0, 0,
                    this.width, this.height, this.pixels);
        } else {
            ImageUtil.downloadTexture(VTextureSelector.getBoundTexture(0), this.pixels);
        }

        if (removeAlpha && this.format.hasAlpha()) {
            if (this.format != NativeImage.Format.RGBA) {
                throw new IllegalArgumentException(String.format(Locale.ROOT, "getPixelRGBA only works on RGBA images; have %s", this.format));
            }

            for (long offset = 0; offset < (long) this.width * this.height * 4L; offset += 4) {
                int color = MemoryUtil.memGetInt(this.pixels + offset);
                if (Renderer.getInstance().getSwapChain().isBGRAformat) {
                    color = ColorUtil.BGRAtoRGBA(color);
                }

                color |= 255 << this.format.alphaOffset();
                MemoryUtil.memPutInt(this.pixels + offset, color);
            }
        }
    }
}
