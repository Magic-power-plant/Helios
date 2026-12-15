package net.vulkanmod.render.texture;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.mixin.texture.image.NativeImageAccessor;
import net.vulkanmod.render.TextureGpuRouting;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.texture.VTextureSelector;

import static org.lwjgl.vulkan.VK10.*;

/** Fuses vanilla RGBA interpolation and staging. Source sheets may contain multiple rows and columns. */
public final class SpriteInterpolation {
    private SpriteInterpolation() {}

    public static boolean upload(SpriteContents sprite, int x, int y, int columns, int from, int to,
                                 int subFrame, int duration) {
        if (from == to) return true;
        var atlas = VTextureSelector.getBoundTexture();
        if (atlas == null || atlas.format != VK_FORMAT_R8G8B8A8_UNORM || atlas.samples != VK_SAMPLE_COUNT_1_BIT
                || atlas.viewType != VK_IMAGE_VIEW_TYPE_2D || TextureGpuRouting.active(atlas, true)
                || columns <= 0 || from < 0 || to < 0 || duration <= 0 || x < 0 || y < 0) return false;

        NativeImage[] sheets = sprite.byMipLevel;
        int width = sprite.width();
        int height = sprite.height();
        int ax = Math.multiplyExact(from % columns, width);
        int ay = Math.multiplyExact(from / columns, height);
        int bx = Math.multiplyExact(to % columns, width);
        int by = Math.multiplyExact(to / columns, height);
        var staging = Vulkan.getStagingBuffer();
        if (width > atlas.width - x || height > atlas.height - y || (long) width * height * 4 > staging.getBufferSize()) {
            return false;
        }

        // Validate the entire chain before touching staging. Forge allows mips smaller than one sprite.
        int levels = 0;
        while (levels < sheets.length && (width >> levels) > 0 && (height >> levels) > 0) {
            NativeImage sheet = sheets[levels];
            if (levels >= atlas.mipLevels || sheet.format() != NativeImage.Format.RGBA || address(sheet) == 0
                    || (Math.max(ax, bx) >> levels) > sheet.getWidth() - (width >> levels)
                    || (Math.max(ay, by) >> levels) > sheet.getHeight() - (height >> levels)) return false;
            levels++;
        }
        double weight = 1.0 - (double) subFrame / duration;
        VkGlTexture.setUploadParameters(false, false, sheets.length > 1);
        for (int mip = 0; mip < levels; mip++) {
            NativeImage sheet = sheets[mip];
            int w = width >> mip;
            int h = height >> mip;
            long stride = 4L * sheet.getWidth();
            long base = address(sheet);
            long a = base + (ay >> mip) * stride + (ax >> mip) * 4L;
            long b = base + (by >> mip) * stride + (bx >> mip) * 4L;
            staging.align(4);
            long output = staging.reserve((long) w * h * 4);
            SpritePixels.interpolate(a, b, stride, output, w, h, weight);
            ImageUploadHelper.INSTANCE.copyToImage(atlas, staging.getId(), staging.getOffset(), mip, 0,
                    x >> mip, y >> mip, w, h);
        }
        SpriteUpdateUtil.addTransitionedLayout(atlas);
        return true;
    }

    private static long address(NativeImage sheet) {
        return ((NativeImageAccessor) (Object) sheet).getPixels();
    }
}
