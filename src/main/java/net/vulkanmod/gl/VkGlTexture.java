package net.vulkanmod.gl;

import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.texture.SpriteUpdateUtil;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.texture.SamplerManager;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.vulkan.VK10.*;

@SuppressWarnings("all")
public class VkGlTexture {
    private static int ID_COUNTER = 1;
    private static final Int2ReferenceOpenHashMap<VkGlTexture> map = new Int2ReferenceOpenHashMap<>();
    private static int boundTextureId = 0;
    private static VkGlTexture boundTexture;
    private final GlTextureObjectState objectState = new GlTextureObjectState(VkGlTexture::compatError);
    private boolean genericParameters;
    private int allocatedLevels;
    private static void drawResourceChanged(){net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();}
    private static void compatError(int code) { VRenderSystem.getCompatState().errors().record(code); }

    /** GL names are reserved by GenTextures but become objects only on first binding. */
    public static boolean isTexture(int id) { var texture=map.get(id); return texture!=null && texture.objectState.created(); }
    public int getTarget() { return objectState.target(); }
    public GlTextureObjectState.Level definedLevel(int faceOrTarget,int level) { return objectState.level(faceOrTarget,level); }
    public net.vulkanmod.integration.opengl.GlSamplerParameters samplerParameters() {
        if(genericParameters)return objectState.sampler();
        var p=net.vulkanmod.integration.opengl.GlSamplerParameters.defaults();
        p=p.withScalar(0x2801,minFilter).withScalar(0x2800,magFilter)
                .withScalar(0x2802,clamp?0x812F:0x2901).withScalar(0x2803,clamp?0x812F:0x2901).withScalar(0x8072,clamp?0x812F:0x2901)
                .withScalar(0x813B,maxLod);
        return p;
    }
    public int baseLevel() { return objectState.baseLevel(); }
    public int maxLevel() { return objectState.maxLevel(); }
    public int[] swizzle() { return objectState.swizzle(); }
    public boolean hasIdentitySwizzle() { return objectState.hasIdentitySwizzle(); }
    public static VkGlTexture getBoundTexture(int target) {
        int binding=GlTextureObjectState.bindingTarget(target);
        if(!GlTextureObjectState.supportedTarget(binding) && !GlTextureObjectState.multisample(binding)) { compatError(0x500);return null; }
        return map.get(VRenderSystem.getCompatState().textureBinding(vulkanmod$activeTextureIndex(),binding));
    }
    public static void bindTexture(int target,int id) {
        if(!GlTextureObjectState.bindableTarget(target)){compatError(0x500);return;}
        VkGlTexture texture=null;
        if(id!=0) {
            texture=map.get(id);
            if(texture==null) { texture=new VkGlTexture(id); map.put(id,texture); }
            boolean firstBinding=!texture.objectState.created();
            if(!texture.objectState.bind(target))return;
            if(firstBinding)texture.genericParameters=true;
        }
        if(!VRenderSystem.getCompatState().bindTexture(target,id))return;
        drawResourceChanged();
        if(target==GL11.GL_TEXTURE_2D) { boundTextureId=id;boundTexture=texture; }
        if(target==GL11.GL_TEXTURE_2D)VTextureSelector.bindTexture(vulkanmod$activeTextureIndex(),texture==null?null:texture.vulkanImage);
    }
    public static void bindIdToImage(int id, VulkanImage vulkanImage) {
        VkGlTexture texture = map.get(id);
        texture.setVulkanImage(vulkanImage);
    }

    /** Registers an image whose lifetime belongs to the target that allocated it. */
    public static void bindBorrowedImage(int id, VulkanImage image) {
        map.get(id).setVulkanImage(image, true);
    }

    /**
     * Repoints a borrowed alias name at another externally owned image (the main color alias follows the
     * acquired swapchain image). No GL transfer can be pending on such an alias, so no completion wait;
     * framebuffers that attach it are rebuilt through onImageReplaced.
     */
    public static void retargetBorrowed(int id, VulkanImage image) {
        VkGlTexture texture = map.get(id);
        if (texture == null || image == null || texture.vulkanImage == image) return;
        texture.setVulkanImageAfterCompletion(image, true);
    }

    public static int genTextureId() {
        while (ID_COUNTER != 0 && map.containsKey(ID_COUNTER)) ID_COUNTER++;
        if(ID_COUNTER==0) { compatError(0x505); return 0; }
        int id = ID_COUNTER;
        map.put(id, new VkGlTexture(id));
        ID_COUNTER++;
        return id;
    }

    public static void bindTexture(int id) {
        drawResourceChanged();
        boundTextureId = id;
        boundTexture = map.get(id);

        if (id <= 0) {
            VRenderSystem.getCompatState().bindTexture2D(0);
            VTextureSelector.bindTexture(vulkanmod$activeTextureIndex(), null);
            return;
        }

        if (boundTexture == null) {
            Initializer.LOGGER.error("Invalid id({}) value", id);
            VRenderSystem.getCompatState().errors().record(net.vulkanmod.integration.opengl.GlCompatErrors.GL_INVALID_VALUE);
            VTextureSelector.bindTexture(vulkanmod$activeTextureIndex(), null);
            return;
        }

        if (!boundTexture.objectState.bind(GL11.GL_TEXTURE_2D)) return;
        VRenderSystem.getCompatState().bindTexture2D(id);
        VulkanImage vulkanImage = boundTexture.vulkanImage;
        if (vulkanImage != null) {
            VRenderSystem.getCompatState().bindTexture2D(id);
            VTextureSelector.bindTexture(vulkanmod$activeTextureIndex(), vulkanImage);
        }
    }

    public static void glDeleteTextures(IntBuffer intBuffer) {
        for (int i = intBuffer.position(); i < intBuffer.limit(); i++) {
            glDeleteTextures(intBuffer.get(i));
        }
    }

    public static void glDeleteTextures(int i) {
        VkGlTexture texture=map.get(i);
        if(texture==null)return;
        var state=VRenderSystem.getCompatState();
        int drawId=state.drawFramebuffer(),readId=state.readFramebuffer();
        if(texture.vulkanImage==null){deleteTextureAfterCompletion(i,texture,drawId,readId);return;}
        completeTransfer(() -> {deleteTextureAfterCompletion(i,texture,drawId,readId);return true;},false);
    }
    private static void deleteTextureAfterCompletion(int i,VkGlTexture glTexture,int drawId,int readId) {
        map.remove(i);
        drawResourceChanged();
        net.vulkanmod.integration.opengl.GlTexelBuffers.textureDeleted(i);
        VulkanImage image=glTexture.vulkanImage;
        var state=VRenderSystem.getCompatState();
        for(int unit=0;unit<state.samplers().unitCount();unit++)
            if(glTexture.getTarget()==GL11.GL_TEXTURE_2D&&state.textureBinding(unit,GL11.GL_TEXTURE_2D)==i&&image!=null&&VTextureSelector.getBoundTexture(unit)==image)VTextureSelector.bindTexture(unit,null);
        state.deleteTextureBindings(i);
        if(boundTexture==glTexture){boundTexture=null;boundTextureId=0;}
        VkGlFramebuffer.onGlNamedObjectDeleted(0x1702,i,glTexture,image,!glTexture.borrowedImage,drawId,readId);
    }

    public static VkGlTexture getTexture(int id) {
        if (id == 0)
            return null;

        return map.get(id);
    }

    public static void activeTexture(int i) {
        VRenderSystem.getCompatState().activeTexture(i);
        if (VRenderSystem.getCompatState().activeTexture() == i) {
            VTextureSelector.setActiveTexture(vulkanmod$activeTextureIndex());
        }
    }

    public static void texImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, long pixels) {
        if(target!=GL11.GL_TEXTURE_2D){compatError(0x500);return;}
        if (checkParams(level, width, height))
            return;

        boundTexture.updateParams(level, width, height, internalFormat, type);
        boundTexture.allocateIfNeeded();

        VTextureSelector.bindTexture(vulkanmod$activeTextureIndex(), boundTexture.vulkanImage);

        texSubImage2D(target, level, 0, 0, width, height, format, type, pixels);
    }

    public static void texImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, @Nullable ByteBuffer pixels) {
        if(target!=GL11.GL_TEXTURE_2D){compatError(0x500);return;}
        if (checkParams(level, width, height))
            return;

        boundTexture.updateParams(level, width, height, internalFormat, type);
        boundTexture.allocateIfNeeded();

        VTextureSelector.bindTexture(vulkanmod$activeTextureIndex(), boundTexture.vulkanImage);

        texSubImage2D(target, level, 0, 0, width, height, format, type, pixels);
    }

    /** Uploads a tightly packed full image without inheriting ambient GL_UNPACK skips/row length. */
    public static void texImage2DPacked(int target, int level, int internalFormat, int width, int height,
                                        int border, int format, int type, @Nullable ByteBuffer pixels) {
        var state = VRenderSystem.getCompatState();
        int unpackAlignment = state.unpackAlignment();
        int unpackRowLength = state.unpackRowLength();
        int unpackSkipPixels = state.unpackSkipPixels();
        int unpackSkipRows = state.unpackSkipRows();

        try {
            pixelStoreI(GL11.GL_UNPACK_ALIGNMENT, 1);
            pixelStoreI(GL12.GL_UNPACK_ROW_LENGTH, 0);
            pixelStoreI(GL12.GL_UNPACK_SKIP_PIXELS, 0);
            pixelStoreI(GL12.GL_UNPACK_SKIP_ROWS, 0);
            texImage2D(target, level, internalFormat, width, height, border, format, type, pixels);
        } finally {
            pixelStoreI(GL11.GL_UNPACK_ALIGNMENT, unpackAlignment);
            pixelStoreI(GL12.GL_UNPACK_ROW_LENGTH, unpackRowLength);
            pixelStoreI(GL12.GL_UNPACK_SKIP_PIXELS, unpackSkipPixels);
            pixelStoreI(GL12.GL_UNPACK_SKIP_ROWS, unpackSkipRows);
        }
    }

    /** Uploads a tightly packed subimage without inheriting ambient GL_UNPACK skips/row length. */
    public static void texSubImage2DPacked(int target, int level, int xOffset, int yOffset,
                                           int width, int height, int format, int type,
                                           @Nullable ByteBuffer pixels) {
        var state = VRenderSystem.getCompatState();
        int unpackAlignment = state.unpackAlignment();
        int unpackRowLength = state.unpackRowLength();
        int unpackSkipPixels = state.unpackSkipPixels();
        int unpackSkipRows = state.unpackSkipRows();

        try {
            pixelStoreI(GL11.GL_UNPACK_ALIGNMENT, 1);
            pixelStoreI(GL12.GL_UNPACK_ROW_LENGTH, 0);
            pixelStoreI(GL12.GL_UNPACK_SKIP_PIXELS, 0);
            pixelStoreI(GL12.GL_UNPACK_SKIP_ROWS, 0);
            texSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels);
        } finally {
            pixelStoreI(GL11.GL_UNPACK_ALIGNMENT, unpackAlignment);
            pixelStoreI(GL12.GL_UNPACK_ROW_LENGTH, unpackRowLength);
            pixelStoreI(GL12.GL_UNPACK_SKIP_PIXELS, unpackSkipPixels);
            pixelStoreI(GL12.GL_UNPACK_SKIP_ROWS, unpackSkipRows);
        }
    }

    private static boolean checkParams(int level, int width, int height) {
        if (width == 0 || height == 0)
            return true;

        return false;
    }

    public static void texSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, long pixels) {
        if(target!=GL11.GL_TEXTURE_2D){compatError(0x500);return;}
        if (width == 0 || height == 0)
            return;

        VkGlBuffer glBuffer = VkGlBuffer.getPixelUnpackBufferBound();
        UploadPixels src;
        if (glBuffer != null) {
            ByteBuffer byteBuffer = glBuffer.data.duplicate();
            byteBuffer.position((int) pixels);
            src = prepareUploadPixels(width, height, format, type, byteBuffer);
        } else {
            src = pixels != 0L ? prepareUploadPixels(width, height, format, type, pixels) : UploadPixels.EMPTY;
        }

        if (src.buffer() != null) {
            boundTexture.uploadSubImage(level, xOffset, yOffset, width, height, format, src);
        }
    }

    private static UploadPixels prepareUploadPixels(int width, int height, int format, int type, long pixels) {
        int formatSize = GlUtil.getFormatSize(format, type);
        int rowLength = VRenderSystem.getCompatState().unpackRowLength() != 0
                ? VRenderSystem.getCompatState().unpackRowLength() : width;
        int packedRowSize = width * formatSize;
        int sourceRowSize = vulkanmod$alignRowSize(rowLength * formatSize);
        long srcPtr = pixels + (long) VRenderSystem.getCompatState().unpackSkipRows() * sourceRowSize
                + (long) VRenderSystem.getCompatState().unpackSkipPixels() * formatSize;

        if (rowLength == width && VRenderSystem.getCompatState().unpackSkipPixels() == 0
                && sourceRowSize == packedRowSize) {
            return new UploadPixels(MemoryUtil.memByteBuffer(srcPtr, packedRowSize * height), false);
        }

        ByteBuffer packed = MemoryUtil.memAlloc(packedRowSize * height);
        long dstPtr = MemoryUtil.memAddress(packed);
        for (int row = 0; row < height; row++) {
            MemoryUtil.memCopy(srcPtr + (long) row * sourceRowSize, dstPtr + (long) row * packedRowSize, packedRowSize);
        }

        return new UploadPixels(packed, true);
    }

    public static void texSubImage2D(int target, int level, int xOffset, int yOffset, int width , int height, int format, int type, @Nullable ByteBuffer pixels) {
        if(target!=GL11.GL_TEXTURE_2D){compatError(0x500);return;}
        if (width == 0 || height == 0)
            return;

        VkGlBuffer glBuffer = VkGlBuffer.getPixelUnpackBufferBound();
        UploadPixels src;
        if (glBuffer != null) {
            if (pixels != null) {
                throw new IllegalStateException("Trying to use pixel buffer when there is a Pixel Unpack Buffer bound.");
            }

            src = prepareUploadPixels(width, height, format, type, glBuffer.data.duplicate());
        } else {
            src = prepareUploadPixels(width, height, format, type, pixels);
        }

        if (src.buffer() != null) {
            boundTexture.uploadSubImage(level, xOffset, yOffset, width, height, format, src);
        }
    }

    public static void setUploadParameters(boolean blur, boolean clamp, boolean mipmap) {
        if (boundTexture == null) return;
        int filter = blur ? GL11.GL_LINEAR : GL11.GL_NEAREST;
        int mipFilter = blur ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_NEAREST_MIPMAP_LINEAR;
        // NativeImage always sets both wrap axes together. Resolve the final sampler only once.
        boundTexture.magFilter = filter;
        boundTexture.minFilter = mipmap ? mipFilter : filter;
        boundTexture.clamp = clamp;
        boundTexture.updateSampler();
    }

    public static void texParameteri(int target, int pName, int param) {
        if (target != GL11.GL_TEXTURE_2D) { compatError(0x500); return; }

        if (boundTexture == null)
            return;

        switch (pName) {
            case GL30.GL_TEXTURE_MAX_LEVEL -> boundTexture.setMaxLevel(param);
            case GL30.GL_TEXTURE_MAX_LOD -> boundTexture.setMaxLod(param);
            case GL30.GL_TEXTURE_MIN_LOD -> {}
            case GL30.GL_TEXTURE_LOD_BIAS -> {}

            case GL11.GL_TEXTURE_MAG_FILTER -> boundTexture.setMagFilter(param);
            case GL11.GL_TEXTURE_MIN_FILTER -> boundTexture.setMinFilter(param);

            case GL11.GL_TEXTURE_WRAP_S, GL11.GL_TEXTURE_WRAP_T -> boundTexture.setClamp(param);

            default -> {}
        }

        // NOTE: texture parity work is still pending
    }

    public static void texParameterf(int target, int pName, float param) {
        if (pName == GL30.GL_TEXTURE_MAX_LOD || pName == GL30.GL_TEXTURE_MIN_LOD || pName == GL30.GL_TEXTURE_LOD_BIAS) {
            texParameteri(target, pName, Math.round(param));
            return;
        }

        texParameteri(target, pName, Math.round(param));
    }

    public static int getTexParameteri(int target, int pName) {
        if (target != GL11.GL_TEXTURE_2D) { compatError(0x500); return 0; }

        if (boundTexture == null)
            return -1;

        return switch (pName) {
            case GL11.GL_TEXTURE_INTERNAL_FORMAT -> GlUtil.getGlFormat(boundTexture.vulkanImage.format);
            case GL11.GL_TEXTURE_WIDTH -> boundTexture.vulkanImage.width;
            case GL11.GL_TEXTURE_HEIGHT -> boundTexture.vulkanImage.height;

            case GL30.GL_TEXTURE_MAX_LEVEL -> boundTexture.maxLevel;
            case GL30.GL_TEXTURE_MAX_LOD -> boundTexture.maxLod;

            case GL11.GL_TEXTURE_MAG_FILTER -> boundTexture.magFilter;
            case GL11.GL_TEXTURE_MIN_FILTER -> boundTexture.minFilter;

            default -> -1;
        };
    }

    public static int getTexLevelParameter(int target, int level, int pName) {
        if (target != GL11.GL_TEXTURE_2D) { compatError(0x500); return 0; }

        if (boundTexture == null)
            return -1;

        return switch (pName) {
            case GL11.GL_TEXTURE_INTERNAL_FORMAT -> GlUtil.getGlFormat(boundTexture.vulkanImage.format);
            case GL11.GL_TEXTURE_WIDTH -> boundTexture.vulkanImage.width;
            case GL11.GL_TEXTURE_HEIGHT -> boundTexture.vulkanImage.height;

            default -> -1;
        };
    }

    public static void pixelStoreI(int pName, int value) {
        VRenderSystem.getCompatState().pixelStore(pName, value);
    }

    public static void generateMipmap(int target) {
        if (target != GL11.GL_TEXTURE_2D) { compatError(0x500); return; }

        if (boundTexture == null || boundTexture.vulkanImage == null) {
            return;
        }

        if (boundTexture.vulkanImage.mipLevels <= 1 || VulkanImage.isDepthOrStencilFormat(boundTexture.vulkanImage.format)) {
            return;
        }

        boundTexture.generateMipmaps();
    }

    public static void getTexImage(int tex, int level, int format, int type, long pixels) {
        VulkanImage image = boundTexture.vulkanImage;

        VkGlBuffer buffer = VkGlBuffer.getPixelPackBufferBound();
        long ptr;
        if (buffer != null) {
            buffer.written();
            buffer.data.position((int) pixels);

            ptr = MemoryUtil.memAddress(buffer.data);
        } else {
            ptr = pixels;
        }


        ImageUtil.downloadTexture(image, ptr);
    }

    public static void copyTexSubImage2D(int target, int level, int xOffset, int yOffset, int x, int y, int width, int height) {
        if (target != GL11.GL_TEXTURE_2D) { compatError(0x500); return; }

        if (boundTexture == null || boundTexture.vulkanImage == null || width == 0 || height == 0) {
            return;
        }

        VulkanImage srcImage = VkGlFramebuffer.getReadColorAttachment();
        if (srcImage == null) {
            throw new IllegalStateException("No framebuffer color attachment is available for glCopyTexSubImage2D");
        }

        ImageUtil.copyImage(srcImage, boundTexture.vulkanImage, 0, level, xOffset, yOffset, x, y, width, height);
    }

    public static void setVulkanImage(int id, VulkanImage vulkanImage) {
        VkGlTexture texture = map.get(id);
        texture.setVulkanImage(vulkanImage);
    }

    public static VkGlTexture getBoundTexture() {
        return boundTexture;
    }

    /** Scoped atlas/lightmap state; selectors are saved separately because they also carry mip/view metadata. */
    public static TextureState captureTextureState() {
        var state = VRenderSystem.getCompatState();
        return new TextureState(boundTextureId, boundTexture, state.activeTexture(),
                state.textureBinding2D(0), state.textureBinding2D(1), state.textureBinding2D(2));
    }

    public record TextureState(int id, VkGlTexture texture, int active, int unit0, int unit1, int unit2) {
        public void restore() {
            // Do not bind the global object into the active unit: these may differ at entry.
            boundTextureId = id;
            boundTexture = texture;
            drawResourceChanged();
            var state = VRenderSystem.getCompatState();
            int[] bindings = {unit0, unit1, unit2};
            for (int unit = 0; unit < bindings.length; unit++) {
                state.activeTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0 + unit);
                state.bindTexture2D(bindings[unit]);
            }
            activeTexture(active);
        }
    }


    public final int id;
    VulkanImage vulkanImage;
    private boolean borrowedImage;

    int width, height;
    int vkFormat;

    boolean needsUpdate = false;
    int maxLevel = 0;
    int maxLod = 0;
    int minFilter = GL11.GL_NEAREST, magFilter = GL11.GL_NEAREST;

    boolean clamp = true;

    public VkGlTexture(int id) {
        this.id = id;
    }

    void updateParams(int level, int width, int height, int internalFormat, int type) {
        objectState.bind(GL11.GL_TEXTURE_2D);
        objectState.define(GL11.GL_TEXTURE_2D,level,new GlTextureObjectState.Level(width,height,1,internalFormat,false,0));
        // A storage definition makes this name GL-owned, even when the new size and format match.
        if (this.borrowedImage) this.needsUpdate = true;
        if (level > this.maxLevel) {
            this.maxLevel = level;

            this.needsUpdate = true;
        }

        if (level == 0) {
            int vkFormat = GlUtil.vulkanFormat(internalFormat, type);

            if (this.vulkanImage == null || this.width != width || this.height != height || vkFormat != vulkanImage.format) {
                this.width = width;
                this.height = height;
                this.vkFormat = vkFormat;

                this.needsUpdate = true;
            }
        }
    }

    void allocateIfNeeded() {
        if (needsUpdate) {
            allocateImage(width, height, vkFormat);
            updateSampler();

            needsUpdate = false;
        }
    }

    void allocateImage(int width,int height,int vkFormat) {
        if(vulkanImage==null){allocateImageAfterCompletion(width,height,vkFormat);return;}
        completeTransfer(() -> {allocateImageAfterCompletion(width,height,vkFormat);return true;},false);
    }
    private void allocateImageAfterCompletion(int width, int height, int vkFormat) {
        VulkanImage oldImage = this.vulkanImage;
        VulkanImage newImage;

        if (VulkanImage.isDepthOrStencilFormat(vkFormat)) {
            newImage = VulkanImage.createDepthImage(
                    vkFormat, width, height,
                    VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
                            | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT,
                    false, true);
        }
        else {
            newImage = new VulkanImage.Builder(width, height)
                    .setName(String.format("GlTexture %d", this.id))
                    .setMipLevels(maxLevel + 1)
                    .setFormat(vkFormat)
                    .addUsage(VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT
                            | VK_IMAGE_USAGE_TRANSFER_SRC_BIT
                            | VK_IMAGE_USAGE_TRANSFER_DST_BIT)
                    .createVulkanImage();
        }

        boolean retireOldImage = !this.borrowedImage;
        this.borrowedImage = false;
        this.vulkanImage = newImage;
        drawResourceChanged();
        VkGlFramebuffer.onImageReplaced(oldImage, newImage, retireOldImage);
    }

    void updateSampler() {
        drawResourceChanged();
        if (vulkanImage == null)
            return;

        int addressMode = clamp ? VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE : VK_SAMPLER_ADDRESS_MODE_REPEAT;
        int vkMagFilter, vkMinFilter, mipmapMode;

        switch (minFilter) {
            case GL11.GL_LINEAR_MIPMAP_LINEAR, GL11.GL_LINEAR -> {
                vkMinFilter = VK_FILTER_LINEAR; mipmapMode = VK_SAMPLER_MIPMAP_MODE_LINEAR;
            }
            case GL11.GL_LINEAR_MIPMAP_NEAREST -> {
                vkMinFilter = VK_FILTER_LINEAR; mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
            }
            case GL11.GL_NEAREST_MIPMAP_NEAREST, GL11.GL_NEAREST -> {
                vkMinFilter = VK_FILTER_NEAREST; mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
            }
            case GL11.GL_NEAREST_MIPMAP_LINEAR -> {
                vkMinFilter = VK_FILTER_NEAREST; mipmapMode = VK_SAMPLER_MIPMAP_MODE_LINEAR;
            }
            default -> throw new IllegalStateException("Unexpected min filter value: %d".formatted(minFilter));
        }

        vkMagFilter = switch (magFilter) {
            case GL11.GL_LINEAR -> VK_FILTER_LINEAR;
            case GL11.GL_NEAREST -> VK_FILTER_NEAREST;
            default -> throw new IllegalStateException("Unexpected mag filter value: %d".formatted(magFilter));
        };

        long sampler = SamplerManager.getSampler(addressMode, addressMode, vkMinFilter, vkMagFilter, mipmapMode, maxLod, false, 0, -1);

        vulkanImage.setSampler(sampler);
        drawResourceChanged();
    }

    private void uploadSubImage(int level, int xOffset, int yOffset, int width, int height, int format, UploadPixels uploadPixels) {
        ByteBuffer pixels = uploadPixels.buffer();
        ByteBuffer src;
        if (format == GL11.GL_RGB && vulkanImage.format == VK_FORMAT_R8G8B8A8_UNORM) {
            src = GlUtil.RGBtoRGBA_buffer(pixels);
        } else if ((format == GL30.GL_RG || format == GL11.GL_LUMINANCE_ALPHA) && vulkanImage.format == VK_FORMAT_R8G8B8A8_UNORM) {
            src = vulkanmod$twoChannelToRgba(pixels, format == GL11.GL_LUMINANCE_ALPHA);
        } else if (format == GL11.GL_LUMINANCE && vulkanImage.format == VK_FORMAT_R8G8B8A8_UNORM) {
            src = vulkanmod$luminanceToRgba(pixels);
        } else {
            src = format == GL30.GL_BGRA && vulkanImage.format == VK_FORMAT_R8G8B8A8_UNORM
                    ? GlUtil.BGRAtoRGBA_buffer(pixels)
                    : pixels;
        }

        // texSubImage2D already slices the source ByteBuffer using the current GL unpack state,
        // so the Vulkan upload must treat the provided data as tightly packed just like the older
        // working Forge path did. Reapplying unpackRowLength here corrupts standalone GUI/title textures.
        this.vulkanImage.uploadSubTextureAsync(level, width, height, xOffset, yOffset, 0, 0, 0, src);
        SpriteUpdateUtil.addTransitionedLayout(this.vulkanImage);

        if (src != pixels) {
            MemoryUtil.memFree(src);
        }
        uploadPixels.close();
    }

    private static ByteBuffer vulkanmod$twoChannelToRgba(ByteBuffer in, boolean luminanceAlpha) {
        int outSize = in.remaining() * 2;
        ByteBuffer out = MemoryUtil.memAlloc(outSize);

        for (int src = 0, dst = 0; src < in.remaining(); src += 2, dst += 4) {
            int c0 = in.get(src) & 0xFF;
            int c1 = in.get(src + 1) & 0xFF;

            if (luminanceAlpha) {
                out.put(dst, (byte) c0);
                out.put(dst + 1, (byte) c0);
                out.put(dst + 2, (byte) c0);
                out.put(dst + 3, (byte) c1);
            } else {
                out.put(dst, (byte) c0);
                out.put(dst + 1, (byte) c1);
                out.put(dst + 2, (byte) 0);
                out.put(dst + 3, (byte) 0xFF);
            }
        }

        return out;
    }

    private static ByteBuffer vulkanmod$luminanceToRgba(ByteBuffer in) {
        ByteBuffer out = MemoryUtil.memAlloc(in.remaining() * 4);

        for (int src = 0, dst = 0; src < in.remaining(); src++, dst += 4) {
            byte value = in.get(src);
            out.put(dst, value);
            out.put(dst + 1, value);
            out.put(dst + 2, value);
            out.put(dst + 3, (byte) 0xFF);
        }

        return out;
    }

    private static int vulkanmod$alignRowSize(int rowSize) {
        int alignment = Math.max(VRenderSystem.getCompatState().unpackAlignment(), 1);
        int remainder = rowSize % alignment;
        return remainder == 0 ? rowSize : rowSize + (alignment - remainder);
    }

    private static UploadPixels prepareUploadPixels(int width, int height, int format, int type, @Nullable ByteBuffer pixels) {
        if (pixels == null) {
            return UploadPixels.EMPTY;
        }

        int formatSize = GlUtil.getFormatSize(format, type);
        int rowLength = VRenderSystem.getCompatState().unpackRowLength() != 0
                ? VRenderSystem.getCompatState().unpackRowLength() : width;
        int packedRowSize = width * formatSize;
        int sourceRowSize = vulkanmod$alignRowSize(rowLength * formatSize);

        ByteBuffer source = pixels.duplicate();
        source.position(Math.min(source.limit(), source.position()
                + VRenderSystem.getCompatState().unpackSkipRows() * sourceRowSize
                + VRenderSystem.getCompatState().unpackSkipPixels() * formatSize));

        if (rowLength == width && VRenderSystem.getCompatState().unpackSkipPixels() == 0
                && sourceRowSize == packedRowSize) {
            return new UploadPixels(source.slice(), false);
        }

        ByteBuffer packed = MemoryUtil.memAlloc(packedRowSize * height);
        long srcPtr = MemoryUtil.memAddress(source);
        long dstPtr = MemoryUtil.memAddress(packed);
        for (int row = 0; row < height; row++) {
            MemoryUtil.memCopy(srcPtr + (long) row * sourceRowSize, dstPtr + (long) row * packedRowSize, packedRowSize);
        }

        return new UploadPixels(packed, true);
    }

    private static int vulkanmod$activeTextureIndex() {
        return VRenderSystem.getCompatState().activeTexture() - GL30.GL_TEXTURE0;
    }

    void generateMipmaps() {
        // NOTE: this path still needs targeted coverage
        ImageUtil.generateMipmaps(vulkanImage);
        drawResourceChanged();
    }

    void setMaxLevel(int l) {
        if (l < 0)
            throw new IllegalStateException("max level cannot be < 0.");

        if (maxLevel != l) {
            maxLevel = l;
            needsUpdate = true;
            drawResourceChanged();
        }
    }

    void setMaxLod(int l) {
        if (l < 0)
            throw new IllegalStateException("max level cannot be < 0.");

        if (maxLod != l) {
            maxLod = l;
            updateSampler();
        }
    }

    void setMagFilter(int v) {
        switch (v) {
            case GL11.GL_LINEAR, GL11.GL_NEAREST -> {
            }

            default -> throw new IllegalArgumentException("illegal mag filter value: " + v);
        }

        this.magFilter = v;
        updateSampler();
    }

    void setMinFilter(int v) {
        switch (v) {
            case GL11.GL_LINEAR, GL11.GL_NEAREST,
                 GL11.GL_LINEAR_MIPMAP_LINEAR, GL11.GL_NEAREST_MIPMAP_LINEAR,
                 GL11.GL_LINEAR_MIPMAP_NEAREST, GL11.GL_NEAREST_MIPMAP_NEAREST -> {
            }

            default -> throw new IllegalArgumentException("illegal min filter value: " + v);
        }

        this.minFilter = v;
        updateSampler();
    }

    void setClamp(int v) {
        if (v == GL30.GL_CLAMP_TO_EDGE) {
            this.clamp = true;
        } else {
            this.clamp = false;
        }

        updateSampler();
    }

    public VulkanImage getVulkanImage() {
        return vulkanImage;
    }

    public void setVulkanImage(VulkanImage vulkanImage) {
        this.setVulkanImage(vulkanImage, false);
    }

    private void setVulkanImage(VulkanImage image,boolean borrowed) {
        if(vulkanImage==null||vulkanImage==image){setVulkanImageAfterCompletion(image,borrowed);return;}
        completeTransfer(() -> {setVulkanImageAfterCompletion(image,borrowed);return true;},false);
    }
    private void setVulkanImageAfterCompletion(VulkanImage vulkanImage, boolean borrowed) {
        VulkanImage oldImage = this.vulkanImage;
        boolean retireOldImage = !this.borrowedImage;
        this.borrowedImage = borrowed || (this.borrowedImage && oldImage == vulkanImage);
        this.vulkanImage = vulkanImage;
        drawResourceChanged();
        this.width = vulkanImage.width;
        this.height = vulkanImage.height;
        this.maxLevel = Math.max(vulkanImage.mipLevels - 1, 0);
        this.vkFormat = vulkanImage.format;
        this.allocatedLevels=vulkanImage.mipLevels;
        objectState.bind(GL11.GL_TEXTURE_2D);
        for(int m=0;m<vulkanImage.mipLevels;m++)objectState.define(GL11.GL_TEXTURE_2D,m,new GlTextureObjectState.Level(Math.max(1,vulkanImage.width>>m),Math.max(1,vulkanImage.height>>m),1,GlUtil.getGlFormat(vulkanImage.format),false,0));
        this.updateSampler();
        VkGlFramebuffer.onImageReplaced(oldImage, vulkanImage, retireOldImage);
    }

    // General GL object path. MC's original 2D upload entry points remain above.
    private static VkGlTexture editable(int target) {
        if(!GlTextureObjectState.supportedTarget(GlTextureObjectState.bindingTarget(target))){compatError(0x500);return null;}
        VkGlTexture t=getBoundTexture(target);
        if(t==null){compatError(0x502);return null;}
        return t;
    }
    private static int viewType(int target) {
        return switch(target) { case 0x0DE0->VK_IMAGE_VIEW_TYPE_1D;case 0x806F->VK_IMAGE_VIEW_TYPE_3D;case 0x8C1A->VK_IMAGE_VIEW_TYPE_2D_ARRAY;case 0x8513->VK_IMAGE_VIEW_TYPE_CUBE;default->VK_IMAGE_VIEW_TYPE_2D;};
    }
    private static int imageUsage(int format) {
        int usage=VK_IMAGE_USAGE_SAMPLED_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        if(net.vulkanmod.vulkan.texture.GlCompressedFormats.forVk(format)==null)
            usage|=VulkanImage.isDepthOrStencilFormat(format)?VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT:VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
        return usage;
    }
    public long getSampledView() {
        var view = resolveSampledView();
        return view == null ? 0L : view.handle();
    }

    @Nullable
    public VTextureSelector.SampledView resolveSampledView() {
        if (vulkanImage == null) return null;
        int base = genericParameters ? baseLevel() : 0;
        int last = genericParameters ? Math.min(maxLevel(), vulkanImage.mipLevels - 1) : vulkanImage.mipLevels - 1;
        if (base > last) {
            compatError(GL11.GL_INVALID_OPERATION);
            return null;
        }
        int count = last - base + 1;
        int aspect = VulkanImage.isDepthOrStencilFormat(vulkanImage.format) ? VK_IMAGE_ASPECT_DEPTH_BIT : vulkanImage.aspect;
        int[] s = swizzle();
        try {
            long handle = vulkanImage.getSubresourceView(vulkanImage.viewType, aspect, base, count, 0,
                    vulkanImage.arrayLayers, vkSwizzle(s[0]), vkSwizzle(s[1]), vkSwizzle(s[2]), vkSwizzle(s[3]));
            return new VTextureSelector.SampledView(handle, vulkanImage.getSampler(), base, count, hasIdentitySwizzle());
        } catch (IllegalArgumentException failure) {
            compatError(GL11.GL_INVALID_OPERATION);
            return null;
        }
    }
    private static int vkSwizzle(int value) {
        return switch(value){case 0->VK_COMPONENT_SWIZZLE_ZERO;case 1->VK_COMPONENT_SWIZZLE_ONE;case 0x1903->VK_COMPONENT_SWIZZLE_R;case 0x1904->VK_COMPONENT_SWIZZLE_G;case 0x1905->VK_COMPONENT_SWIZZLE_B;case 0x1906->VK_COMPONENT_SWIZZLE_A;default->VK_COMPONENT_SWIZZLE_IDENTITY;};
    }
    private static int genericFormat(int internal,int format,int type) {
        if (internal == GL30.GL_RGBA16F && format == GL11.GL_RGBA
                && (type == GL11.GL_FLOAT || type == GL30.GL_HALF_FLOAT)) {
            return VK_FORMAT_R16G16B16A16_SFLOAT;
        }
        // 8-bit RGBA channel orders (BGRA, UNSIGNED_INT_8_8_8_8[_REV]) are reordered byte-exactly by reorderRgba.
        if(rgbaTransfer(format,type)&&(internal==0x1908||internal==0x8058||internal==0x8C43)){format=0x1908;type=0x1401;}
        if(type==0x1401) return switch(internal) {
            case 0x1908,0x8058 -> format==0x1908?VK_FORMAT_R8G8B8A8_UNORM:0;
            case 0x1907,0x8051 -> format==0x1907?VK_FORMAT_R8G8B8_UNORM:0;
            case 0x1903,0x8229 -> format==0x1903?VK_FORMAT_R8_UNORM:0;
            case 0x8227,0x822B -> format==0x8227?VK_FORMAT_R8G8_UNORM:0;
            case 0x8C43 -> format==0x1908?VK_FORMAT_R8G8B8A8_SRGB:0;
            case 0x8D7C -> format==0x8D99?VK_FORMAT_R8G8B8A8_UINT:0;
            default -> 0;
        };
        if(type==0x1406) return switch(internal) {
            case 0x8814 -> format==0x1908?VK_FORMAT_R32G32B32A32_SFLOAT:0;
            case 0x822E -> format==0x1903?VK_FORMAT_R32_SFLOAT:0;
            case 0x8230 -> format==0x8227?VK_FORMAT_R32G32_SFLOAT:0;
            case 0x8CAC -> format==0x1902?VK_FORMAT_D32_SFLOAT:0;
            default -> 0;
        };
        if(type==0x1403&&internal==0x81A5&&format==0x1902)return VK_FORMAT_D16_UNORM;
        if(type==0x1405) return switch(internal) {
            case 0x8D70 -> format==0x8D99?VK_FORMAT_R32G32B32A32_UINT:0;
            case 0x8236 -> format==0x8D94?VK_FORMAT_R32_UINT:0;
            default->0;
        };
        if(type==0x1404) return switch(internal) {
            case 0x8D82 -> format==0x8D99?VK_FORMAT_R32G32B32A32_SINT:0;
            case 0x8235 -> format==0x8D94?VK_FORMAT_R32_SINT:0;
            default->0;
        };
        return 0;
    }
    private static boolean rgbaTransfer(int format,int type) {
        return (format==0x1908||format==0x80E1)&&(type==0x1401||type==0x8035||type==0x8367);
    }
    /** Client byte index holding R,G,B,A for an 8-bit RGBA-family transfer; null when memory order is already RGBA. */
    private static int[] rgbaOrder(int format,int type) {
        if(format==0x1908) return type==0x8035?new int[]{3,2,1,0}:null;          // 8_8_8_8 packs R high: bytes A,B,G,R
        if(format==0x80E1) return type==0x8035?new int[]{1,2,3,0}:new int[]{2,1,0,3}; // 8_8_8_8: A,R,G,B; UB/_REV: B,G,R,A
        return null;
    }
    /** In place: client order -> RGBA (upload), or RGBA -> client order (readback). Little-endian host, as LWJGL. */
    private static void reorderRgba(ByteBuffer pixels,int format,int type,boolean toClient) {
        int[] order=pixels==null||!rgbaTransfer(format,type)?null:rgbaOrder(format,type);
        if(order==null)return;
        long base=MemoryUtil.memAddress(pixels);int count=pixels.remaining()/4;byte[] px=new byte[4];
        for(int i=0;i<count;i++) {
            long p=base+i*4L;
            for(int k=0;k<4;k++)px[k]=MemoryUtil.memGetByte(p+k);
            for(int k=0;k<4;k++) {
                if(toClient)MemoryUtil.memPutByte(p+order[k],px[k]);
                else MemoryUtil.memPutByte(p+k,px[order[k]]);
            }
        }
    }
    private static int pixelBytes(int format,int type) {
        if(type==0x8035||type==0x8367) return format==0x1908||format==0x80E1?4:0;
        int components=switch(format){case 0x1903,0x1902,0x8D94->1;case 0x8227,0x8228->2;case 0x1907,0x8D98->3;case 0x1908,0x80E1,0x8D99->4;default->0;};
        int bytes=switch(type){case 0x1400,0x1401->1;case 0x1402,0x1403,0x140B->2;case 0x1404,0x1405,0x1406->4;default->0;};
        return components*bytes;
    }
    private static void texImageAfterCompletion(int target,int level,int internal,int w,int h,int d,int border,int format,int type,long pixels,int dims) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!t.objectState.validateImage(target,level,w,h,d,border,dims))return;
        int vk=genericFormat(internal,format,type);
        if(vk==0){compatError(0x500);return;}
        ByteBuffer packed=packPixels(w,h,d,format,type,pixels,true);
        if(packed==null&&pixels!=0)return;
        if(packed==null&&VkGlBuffer.getPixelUnpackBufferBound()!=null)return;
        try {
            if(!t.allocateGeneric(target,level,w,h,d,vk))return;
            if(packed!=null) {
                prepareUpload(packed, vk, format, type);
                t.uploadGeneric(target,level,0,0,0,w,h,d,packed);
            }
            t.objectState.define(target,level,new GlTextureObjectState.Level(w,h,d,internal,false,0));
            t.genericParameters=true;
        } finally {MemoryUtil.memFree(packed);}
    }
    public static void texImage(int target,int level,int internal,int w,int h,int d,int border,int format,int type,ByteBuffer pixels,int dims) {
        if(VkGlBuffer.getPixelUnpackBufferBound()!=null){compatError(0x502);return;}
        long required=requiredUnpack(w,h,d,format,type);
        if(required<0)return;
        if(pixels!=null&&pixels.remaining()<required){compatError(0x502);return;}
        if(pixels==null){texImage(target,level,internal,w,h,d,border,format,type,0L,dims);return;}
        ByteBuffer nativeInput=MemoryUtil.memAlloc(pixels.remaining());
        try {nativeInput.put(pixels.duplicate()).flip();texImage(target,level,internal,w,h,d,border,format,type,MemoryUtil.memAddress(nativeInput),dims);}
        finally{MemoryUtil.memFree(nativeInput);}
    }
    private static long requiredUnpack(int w,int h,int d,int format,int type) {
        int bytes=pixelBytes(format,type);if(bytes==0){compatError(0x500);return -1;}
        var s=VRenderSystem.getCompatState();
        try {return GlTextureObjectState.unpackBytes(w,h,d,bytes,s.unpackAlignment(),s.unpackRowLength(),s.unpackImageHeight(),s.unpackSkipPixels(),s.unpackSkipRows(),s.unpackSkipImages());}
        catch(ArithmeticException|IllegalArgumentException e){compatError(0x501);return -1;}
    }
    private static ByteBuffer packPixels(int w,int h,int d,int format,int type,long pixels,boolean allowNull) {
        long required=requiredUnpack(w,h,d,format,type);if(required<0)return null;
        var pbo=VkGlBuffer.getPixelUnpackBufferBound();
        if(pbo!=null) {
            if(pbo.isMapped()||pixels<0||pixels>pbo.byteSize()||required>pbo.byteSize()-pixels){compatError(0x502);return null;}
            pixels=MemoryUtil.memAddress(pbo.getData())+pixels;
        } else if(pixels==0) {if(!allowNull&&required!=0)compatError(0x501);return null;}
        int bytes=pixelBytes(format,type);long size;
        try {size=Math.multiplyExact(Math.multiplyExact(Math.multiplyExact((long)w,h),d),bytes);}
        catch(ArithmeticException e){compatError(0x505);return null;}
        if(size>Integer.MAX_VALUE){compatError(0x505);return null;}
        ByteBuffer out;
        try {out=MemoryUtil.memAlloc((int)size);}catch(OutOfMemoryError e){compatError(0x505);return null;}
        var s=VRenderSystem.getCompatState();
        long row=(long)(s.unpackRowLength()==0?w:s.unpackRowLength())*bytes;
        row=(row+s.unpackAlignment()-1)/s.unpackAlignment()*s.unpackAlignment();
        long image=row*(s.unpackImageHeight()==0?h:s.unpackImageHeight());
        long start=pixels+(long)s.unpackSkipImages()*image+(long)s.unpackSkipRows()*row+(long)s.unpackSkipPixels()*bytes;
        if (row == (long) w * bytes && (d == 1 || image == h * row)) {
            MemoryUtil.memCopy(start, MemoryUtil.memAddress(out), size);
        } else {
            for(int z=0;z<d;z++)for(int y=0;y<h;y++)MemoryUtil.memCopy(start+z*image+y*row,MemoryUtil.memAddress(out)+((long)z*h+y)*w*bytes,(long)w*bytes);
        }
        return out;
    }
    private boolean allocateGeneric(int target,int level,int w,int h,int d,int format) {
        if(w==0||h==0||d==0)return true;
        long bw=(long)w<<level,bh=getTarget()==GlTextureObjectState.TEXTURE_1D?1:(long)h<<level,bd=getTarget()==0x806F?(long)d<<level:d;
        if(bw>Integer.MAX_VALUE||bh>Integer.MAX_VALUE||bd>Integer.MAX_VALUE){compatError(0x501);return false;}
        int layers=getTarget()==0x8513?6:getTarget()==0x8C1A?d:1;
        int depth=getTarget()==0x806F?(int)bd:1;
        int levels=Math.max(level+1,allocatedLevels);
        int usage=imageUsage(format);
        if(!VulkanImage.isFormatSupported(format,viewType(getTarget()),usage,(int)bw,(int)bh,depth,layers,levels)){compatError(0x501);return false;}
        VulkanImage old=vulkanImage;
        if(old!=null&&old.width==(int)bw&&old.height==(int)bh&&old.depth==depth&&old.arrayLayers==layers&&old.format==format&&old.mipLevels>=levels)return true;
        if(old!=null&&!borrowedImage&&(old.width!=(int)bw||old.height!=(int)bh||old.depth!=depth||old.arrayLayers!=layers||old.format!=format)&&level!=0){compatError(0x502);return false;}
        VulkanImage replacement=new VulkanImage.Builder((int)bw,(int)bh).setDepth(depth).setArrayLayers(layers).setMipLevels(levels)
                .setFormat(format).setViewType(viewType(getTarget())).setUsage(usage).setName("GlTexture "+id).createVulkanImage();
        try {
            if(old!=null&&old.width==replacement.width&&old.height==replacement.height&&old.depth==replacement.depth&&old.format==replacement.format&&old.arrayLayers==replacement.arrayLayers) {
                for(int m=0;m<Math.min(old.mipLevels,replacement.mipLevels);m++) {
                    int face=getTarget()==0x8513?GlTextureObjectState.POSITIVE_X:getTarget();
                    if(objectState.level(face,m)==null||old.getCurrentLayout(m)==VK_IMAGE_LAYOUT_UNDEFINED)continue;
                    ImageUtil.copySubresource(old,m,0,0,0,0,replacement,m,0,0,0,0,
                        Math.max(1,old.width>>m),Math.max(1,old.height>>m),Math.max(1,old.depth>>m),old.arrayLayers);
                }
            }
        } catch(RuntimeException|Error failure) {
            replacement.free();
            throw failure;
        }
        boolean retire=!borrowedImage;borrowedImage=false;vulkanImage=replacement;allocatedLevels=levels;drawResourceChanged();
        width=replacement.width;height=replacement.height;vkFormat=format;
        VkGlFramebuffer.onImageReplaced(old,replacement,retire);
        if(getTarget()==GL11.GL_TEXTURE_2D)VTextureSelector.bindTexture(vulkanmod$activeTextureIndex(),replacement);
        return true;
    }
    private static void prepareUpload(ByteBuffer packed, int vkFormat, int format, int type) {
        if (vkFormat == VK_FORMAT_R16G16B16A16_SFLOAT && type == GL11.GL_FLOAT) {
            // Pixel store and PBO bounds use client sizes. Narrow only the tightly packed copy.
            int components = packed.remaining() / Float.BYTES;
            for (int i = 0; i < components; i++) {
                packed.putShort(i * Short.BYTES, HalfFloat.encode(packed.getFloat(i * Float.BYTES)));
            }
            packed.limit(components * Short.BYTES);
        } else {
            reorderRgba(packed, format, type, false);
        }
    }

    private void uploadGeneric(int target,int level,int x,int y,int z,int w,int h,int d,ByteBuffer packed) {
        if(w==0||h==0||d==0)return;
        int layer=GlTextureObjectState.cubeFace(target)?GlTextureObjectState.face(target):getTarget()==0x8C1A?z:0;
        int count=getTarget()==0x8C1A?d:1;
        vulkanImage.uploadSubresourceTightlyPacked(level,layer,count,x,y,getTarget()==0x806F?z:0,w,h,getTarget()==0x806F?d:1,packed);
        SpriteUpdateUtil.addTransitionedLayout(vulkanImage);
        drawResourceChanged();
    }
    private static void uploadSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int type,long pixels,int dims, boolean client2D) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!GlTextureObjectState.imageTarget(target,dims)){compatError(0x500);return;}
        if(!t.objectState.subImage(target,level,x,y,z,w,h,d))return;
        var description=t.objectState.level(target,level);
        if(w==0||h==0||d==0)return;
        if(t.vulkanImage==null||description.compressed()||genericFormat(description.internalFormat(),format,type)!=t.vulkanImage.format){compatError(0x502);return;}
        ByteBuffer packed=packPixels(w,h,d,format,type,pixels,false);if(packed==null)return;
        try {
            prepareUpload(packed, t.vulkanImage.format, format, type);
            if (!client2D) {
                t.uploadGeneric(target,level,x,y,z,w,h,d,packed);
            } else if (t.vulkanImage.tryUploadInFrame(level, x, y, w, h, packed)) {
                drawResourceChanged();
            } else {
                completeTransfer(() -> {
                    t.uploadGeneric(target, level, x, y, z, w, h, d, packed);
                    return null;
                }, null);
            }
        } finally {
            MemoryUtil.memFree(packed);
        }
    }
    public static void texSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int type,ByteBuffer pixels,int dims) {
        if(VkGlBuffer.getPixelUnpackBufferBound()!=null){compatError(0x502);return;}
        long required=requiredUnpack(w,h,d,format,type);if(required<0)return;
        if(pixels==null||pixels.remaining()<required){compatError(0x502);return;}
        if (pixels.isDirect()) {
            texSubImage(target,level,x,y,z,w,h,d,format,type,MemoryUtil.memAddress(pixels),dims);
            return;
        }
        ByteBuffer nativeInput=MemoryUtil.memAlloc(pixels.remaining());
        try{nativeInput.put(pixels.duplicate()).flip();texSubImage(target,level,x,y,z,w,h,d,format,type,MemoryUtil.memAddress(nativeInput),dims);}finally{MemoryUtil.memFree(nativeInput);}
    }
    private static void copyTexSubImageAfterCompletion(int target,int level,int xOffset,int yOffset,int zOffset,int x,int y,int w,int h,int dims) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!GlTextureObjectState.imageTarget(target,dims)){compatError(0x500);return;}
        if(!t.objectState.subImage(target,level,xOffset,yOffset,zOffset,w,h,1))return;
        ReadSource source=readSource();
        if(source==null||t.vulkanImage==null){if(source!=null)compatError(0x502);return;}
        if(x<0||y<0||w>source.width-x||h>source.height-y||source.image.format!=t.vulkanImage.format){compatError(0x502);return;}
        int layer=GlTextureObjectState.cubeFace(target)?GlTextureObjectState.face(target):target==0x8C1A?zOffset:0;
        copyRegion(source,x,y,t.vulkanImage,level,layer,xOffset,yOffset,target==0x806F?zOffset:0,w,h);
    }

    public static void textureParameter(int target,int pname,float value) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!GlTextureObjectState.supportedTarget(target)){compatError(0x500);return;}
        if(!t.genericParameters)t.objectState.sampler(t.samplerParameters());
        if(t.objectState.parameter(pname,value)){if(!t.genericParameters)drawResourceChanged();t.genericParameters=true;}
    }
    public static void textureParameteriv(int target,int pname,int[] values,int integerKind) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!GlTextureObjectState.supportedTarget(target)){compatError(0x500);return;}
        if(!t.genericParameters)t.objectState.sampler(t.samplerParameters());
        if(t.objectState.parameterInts(pname,values,integerKind)){if(!t.genericParameters)drawResourceChanged();t.genericParameters=true;}
    }
    public static void textureParameterfv(int target,int pname,float[] values) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!GlTextureObjectState.supportedTarget(target)){compatError(0x500);return;}
        if(!t.genericParameters)t.objectState.sampler(t.samplerParameters());
        if(t.objectState.parameterFloats(pname,values)){if(!t.genericParameters)drawResourceChanged();t.genericParameters=true;}
    }
    public static double[] textureParameter(int target,int pname) {
        if(!GlTextureObjectState.supportedTarget(target)){compatError(0x500);return null;}
        VkGlTexture t=editable(target);return t==null?null:t.objectState.parameter(pname);
    }
    public static boolean getTextureParameteriv(int target,int pname,int[] out,int integerKind) {
        if(!GlTextureObjectState.supportedTarget(target)){compatError(0x500);return false;}
        VkGlTexture t=editable(target);if(t==null)return false;
        double[] values=t.objectState.parameter(pname);if(values==null)return false;
        if(out==null||out.length<values.length){compatError(0x501);return false;}
        var sampler=t.samplerParameters();
        for(int i=0;i<values.length;i++)out[i]=pname==0x1004?integerKind==0?net.vulkanmod.integration.opengl.GlSamplerParameters.denormalizedSigned((float)values[i]):
                sampler.borderKind()==net.vulkanmod.integration.opengl.GlSamplerParameters.BorderKind.FLOAT?(int)values[i]:sampler.borderInteger(i):(int)values[i];
            return true;
    }
    public static boolean getTextureParameterfv(int target,int pname,float[] out) {
        double[] values=textureParameter(target,pname);if(values==null)return false;
        if(out==null||out.length<values.length){compatError(0x501);return false;}
        for(int i=0;i<values.length;i++)out[i]=(float)values[i];
            return true;
    }
    private boolean fixedLocations = true;

    boolean fixedLocations() { return fixedLocations; }

    public static void multisample(int target, int samples, int internal, int width, int height, int layers,
                                   boolean fixed, boolean array) {
        if (target != (array ? 0x9102 : 0x9100)) { compatError(0x500); return; }
        if (samples <= 0 || width < 0 || height < 0 || layers < 0) { compatError(0x501); return; }
        VkGlTexture texture = getBoundTexture(target);
        if (texture == null) { compatError(0x502); return; }
        int format;
        try { format = VkGlRenderbuffer.storageFormat(internal); }
        catch (IllegalArgumentException | IllegalStateException invalid) { compatError(0x500); return; }
        int view = array ? VK_IMAGE_VIEW_TYPE_2D_ARRAY : VK_IMAGE_VIEW_TYPE_2D;
        int usage = imageUsage(format);
        int mask = VulkanImage.supportedSampleCounts(format, view, usage, Math.max(width, 1), Math.max(height, 1),
                1, Math.max(layers, 1), 1);
        // SPIR-V multisampled images require a sample count greater than one.
        int selected = VulkanImage.chooseSupportedSampleCount(samples, mask & ~VK_SAMPLE_COUNT_1_BIT);
        if (selected == 0) { compatError(0x501); return; }
        completeTransfer(() -> {
            VulkanImage replacement = width == 0 || height == 0 || layers == 0 ? null :
                    new VulkanImage.Builder(width, height).setFormat(format).setViewType(view).setSamples(selected)
                            .setArrayLayers(layers).setMipLevels(1).setUsage(usage)
                            .setName("GL multisample texture " + texture.id).createVulkanImage();
            VulkanImage old = texture.vulkanImage;
            texture.vulkanImage = replacement;
            texture.width = width;
            texture.height = height;
            texture.vkFormat = format;
            texture.fixedLocations = fixed;
            texture.allocatedLevels = 1;
            texture.objectState.define(target, 0, new GlTextureObjectState.Level(width, height, layers, internal, false, 0));
            VkGlFramebuffer.onImageReplaced(old, replacement, true);
            return true;
        }, false);
    }

    public static int textureLevelParameter(int target,int level,int pname) {
        Integer value=textureLevelParameterValue(target,level,pname);return value==null?0:value;
    }
    public static Integer textureLevelParameterValue(int target,int level,int pname) {
        if(target==GlTextureObjectState.TEXTURE_BUFFER)return net.vulkanmod.integration.opengl.GlTexelBuffers.levelParameter(level,pname);
        boolean multisample = GlTextureObjectState.multisample(target);
        if (multisample && level != 0) { compatError(0x501); return null; }
        VkGlTexture t = multisample ? getBoundTexture(target) : editable(target);
        if (t == null) return null;
        if (pname == 0x9106) return multisample && t.vulkanImage != null ? t.vulkanImage.samples : 0;
        if (pname == 0x9107) return t.fixedLocations ? 1 : 0;
        if(!multisample&&target!=0x0DE0&&target!=0x0DE1&&target!=0x806F&&target!=0x8C1A&&!GlTextureObjectState.cubeFace(target)){compatError(0x500);return null;}
        if(level<0||level>30){compatError(0x501);return null;}
        var l=t.objectState.level(target,level);
        if(pname==0x1000)return l==null?0:l.width();
        if(pname==0x1001)return l==null?0:l.height();
        if(pname==0x8071)return l==null?0:l.depth();
        if(pname==0x1003)return l==null?GL11.GL_RGBA:l.internalFormat();
        if(pname==0x1005)return 0; // core texture border is always zero
        if(pname==0x86A1)return l!=null&&l.compressed()?1:0;
        if(pname==0x86A0){if(l==null||!l.compressed()){compatError(0x502);return null;}return l.byteSize();}
        // Per-component sizes come from the actual Vulkan storage, never source upload format.
        int vk=t.vulkanImage==null?0:t.vulkanImage.format;
        int component=switch(vk){case VK_FORMAT_R8_UNORM,VK_FORMAT_R8G8_UNORM,VK_FORMAT_R8G8B8_UNORM,VK_FORMAT_R8G8B8A8_UNORM,VK_FORMAT_R8G8B8A8_SRGB,VK_FORMAT_R8G8B8A8_UINT->8;
            case VK_FORMAT_R16G16B16A16_SFLOAT->16;
            case VK_FORMAT_R32_SFLOAT,VK_FORMAT_R32G32_SFLOAT,VK_FORMAT_R32G32B32A32_SFLOAT,VK_FORMAT_R32_UINT,VK_FORMAT_R32_SINT,VK_FORMAT_R32G32B32A32_UINT,VK_FORMAT_R32G32B32A32_SINT->32;default->0;};
        int channels=switch(vk){case VK_FORMAT_R8_UNORM,VK_FORMAT_R32_SFLOAT,VK_FORMAT_R32_UINT,VK_FORMAT_R32_SINT->1;case VK_FORMAT_R8G8_UNORM,VK_FORMAT_R32G32_SFLOAT->2;case VK_FORMAT_R8G8B8_UNORM->3;default->4;};
        if(pname>=0x805C&&pname<=0x805F)return l==null||pname-0x805C>=channels?0:component;
        if(pname==0x884A)return l==null?0:vk==VK_FORMAT_D16_UNORM?16:vk==VK_FORMAT_D32_SFLOAT?32:0;
        if(pname==0x88F1)return 0;
        if(pname>=0x8C10&&pname<=0x8C13){
            if(l==null||pname-0x8C10>=channels)return 0;
            return switch(vk){case VK_FORMAT_R8G8B8A8_UINT,VK_FORMAT_R32G32B32A32_UINT,VK_FORMAT_R32_UINT->0x1405;case VK_FORMAT_R32G32B32A32_SINT,VK_FORMAT_R32_SINT->0x1404;
                case VK_FORMAT_R16G16B16A16_SFLOAT,VK_FORMAT_R32_SFLOAT,VK_FORMAT_R32G32_SFLOAT,VK_FORMAT_R32G32B32A32_SFLOAT->0x1406;default->0x8C17;};
        }
        if(pname==0x8C16)return l==null?0:vk==VK_FORMAT_D16_UNORM?0x8C17:vk==VK_FORMAT_D32_SFLOAT?0x1406:0;
        compatError(0x500);return null;
    }
    public static int[] compressedTextureFormats() {
        return net.vulkanmod.vulkan.texture.GlCompressedFormats.formats().stream().filter(f->VulkanImage.isFormatSupported(f.vkFormat(),VK_IMAGE_VIEW_TYPE_2D,imageUsage(f.vkFormat()),4,4,1,1,1)).mapToInt(f->f.glFormat()).toArray();
    }
    private static void compressedTexImageAfterCompletion(int target,int level,int internal,int w,int h,int d,int border,int imageSize,long data,int dims) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!t.objectState.validateImage(target,level,w,h,d,border,dims))return;
        // Every compressed format here (S3TC/RGTC/BPTC/ETC2) is a 2D block format: none supports 1D images.
        if(dims==1){compatError(0x500);return;}
        var f=net.vulkanmod.vulkan.texture.GlCompressedFormats.forGl(internal);
        if(f==null){compatError(0x500);return;}
        long bytes=compressedBytes(f,w,h,d);
        if(bytes<0||bytes!=imageSize){compatError(0x501);return;}
        ByteBuffer input=compressedInput(data,imageSize,true);if(input==null&&(data!=0||VkGlBuffer.getPixelUnpackBufferBound()!=null))return;
        if(!VulkanImage.isFormatSupported(f.vkFormat(),viewType(t.getTarget()),imageUsage(f.vkFormat()),Math.max(1,w),Math.max(1,h),t.getTarget()==0x806F?Math.max(1,d):1,t.getTarget()==0x8513?6:t.getTarget()==0x8C1A?Math.max(1,d):1,level+1)){compatError(0x500);return;}
        if(!t.allocateGeneric(target,level,w,h,d,f.vkFormat()))return;
        if(input!=null)t.uploadGeneric(target,level,0,0,0,w,h,d,input);
        t.objectState.define(target,level,new GlTextureObjectState.Level(w,h,d,internal,true,imageSize));t.genericParameters=true;
    }
    private static long compressedBytes(net.vulkanmod.vulkan.texture.GlCompressedFormats.BlockInfo f,int w,int h,int d) {
        try {return Math.multiplyExact(Math.multiplyExact(Math.multiplyExact(((long)w+f.blockWidth()-1)/f.blockWidth(),((long)h+f.blockHeight()-1)/f.blockHeight()),((long)d+f.blockDepth()-1)/f.blockDepth()),f.bytesPerBlock());}
        catch(ArithmeticException e){compatError(0x501);return -1;}
    }
    private static ByteBuffer compressedInput(long data,int size,boolean allowNull) {
        if(size<0){compatError(0x501);return null;}
        var pbo=VkGlBuffer.getPixelUnpackBufferBound();
        if(pbo!=null){if(pbo.isMapped()||data<0||data>pbo.byteSize()||size>pbo.byteSize()-data){compatError(0x502);return null;}return MemoryUtil.memByteBuffer(MemoryUtil.memAddress(pbo.getData())+data,size);}
        if(data==0){if(!allowNull&&size>0)compatError(0x501);return null;}
        return MemoryUtil.memByteBuffer(data,size);
    }
    private static void compressedTexSubImageAfterCompletion(int target,int level,int x,int y,int z,int w,int h,int d,int format,int imageSize,long data,int dims) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!GlTextureObjectState.imageTarget(target,dims)){compatError(0x500);return;}
        if(!t.objectState.subImage(target,level,x,y,z,w,h,d))return;
        var l=t.objectState.level(target,level);
        var f=net.vulkanmod.vulkan.texture.GlCompressedFormats.forGl(format);
        if(f==null){compatError(0x500);return;}
        if(!l.compressed()||l.internalFormat()!=format){compatError(0x502);return;}
        if(x%f.blockWidth()!=0||y%f.blockHeight()!=0||z%f.blockDepth()!=0||w%f.blockWidth()!=0&&x+w!=l.width()||h%f.blockHeight()!=0&&y+h!=l.height()||d%f.blockDepth()!=0&&z+d!=l.depth()){compatError(0x502);return;}
        long bytes=compressedBytes(f,w,h,d);if(bytes<0||bytes!=imageSize){compatError(0x501);return;}
        ByteBuffer input=compressedInput(data,imageSize,false);if(input!=null)t.uploadGeneric(target,level,x,y,z,w,h,d,input);
    }
    private static boolean getCompressedTexImageAfterCompletion(int target,int level,long destination) {
        if(!imageQueryTarget(target,level))return false;
        VkGlTexture t=editable(target);if(t==null)return false;
        var l=t.objectState.level(target,level);
        if(l==null||!l.compressed()||t.vulkanImage==null){compatError(0x502);return false;}
        int layer=GlTextureObjectState.cubeFace(target)?GlTextureObjectState.face(target):0;
        int count=t.getTarget()==0x8C1A?l.depth():1;
        ByteBuffer bytes=nativeDownload(t.vulkanImage,level,layer,count,0,0,0,l.width(),l.height(),t.getTarget()==0x806F?l.depth():1);
        try{
            var pbo=VkGlBuffer.getPixelPackBufferBound();long ptr=destination;
            if(pbo!=null){if(pbo.isMapped()||destination<0||destination>pbo.byteSize()||bytes.remaining()>pbo.byteSize()-destination){compatError(0x502);return false;}ptr=MemoryUtil.memAddress(pbo.getData())+destination;}
            else if(ptr==0&&bytes.remaining()!=0){compatError(0x501);return false;}
            MemoryUtil.memCopy(MemoryUtil.memAddress(bytes),ptr,bytes.remaining());
        }finally{MemoryUtil.memFree(bytes);}
            return true;
    }

    private static boolean getTextureImageAfterCompletion(int target,int level,int format,int type,long destination) {
        VkGlTexture t=editable(target);if(t==null)return false;
        if(target!=0x0DE0&&target!=0x0DE1&&target!=0x806F&&target!=0x8C1A&&!GlTextureObjectState.cubeFace(target)){compatError(0x500);return false;}
        if(level<0||level>30){compatError(0x501);return false;}
        var l=t.objectState.level(target,level);
        if(l==null||t.vulkanImage==null||l.compressed()){compatError(0x502);return false;}
        if(genericFormat(l.internalFormat(),format,type)!=t.vulkanImage.format){compatError(0x502);return false;}
        long required=requiredPack(l.width(),l.height(),l.depth(),format,type);if(required<0)return false;
        var pbo=VkGlBuffer.getPixelPackBufferBound();long ptr=destination;
        if(pbo!=null){if(pbo.isMapped()||destination<0||destination>pbo.byteSize()||required>pbo.byteSize()-destination){compatError(0x502);return false;}ptr=MemoryUtil.memAddress(pbo.getData())+destination;}
        else if(ptr==0&&required!=0){compatError(0x501);return false;}
        int layer=GlTextureObjectState.cubeFace(target)?GlTextureObjectState.face(target):0;
        int count=t.getTarget()==0x8C1A?l.depth():1;
        ByteBuffer bytes=nativeDownload(t.vulkanImage,level,layer,count,0,0,0,l.width(),l.height(),t.getTarget()==0x806F?l.depth():1);
        try {
            reorderRgba(bytes,format,type,true);
            var s=VRenderSystem.getCompatState();int pixel=pixelBytes(format,type);
            long row=(long)(s.getInteger(0x0D02)==0?l.width():s.getInteger(0x0D02))*pixel;
            row=(row+s.packAlignment()-1)/s.packAlignment()*s.packAlignment();
            long image=row*(s.packImageHeight()==0?l.height():s.packImageHeight());
            long start=ptr+(long)s.packSkipImages()*image+(long)s.getInteger(0x0D03)*row+(long)s.getInteger(0x0D04)*pixel;
            boolean expandHalf = t.vulkanImage.format == VK_FORMAT_R16G16B16A16_SFLOAT && type == GL11.GL_FLOAT;
            long source = MemoryUtil.memAddress(bytes);
            long rowBytes = (long) l.width() * pixel;
            for (int z = 0; z < l.depth(); z++) {
                for (int y = 0; y < l.height(); y++) {
                    long output = start + z * image + y * row;
                    if (expandHalf) {
                        for (long offset = 0; offset < rowBytes; offset += Float.BYTES) {
                            MemoryUtil.memPutFloat(output + offset, HalfFloat.decode(MemoryUtil.memGetShort(source)));
                            source += Short.BYTES;
                        }
                    } else {
                        MemoryUtil.memCopy(source, output, rowBytes);
                        source += rowBytes;
                    }
                }
            }
        }finally{MemoryUtil.memFree(bytes);}
            return true;
    }
    private static long requiredPack(int w,int h,int d,int format,int type) {
        int pixel=pixelBytes(format,type);if(pixel==0){compatError(0x500);return -1;}
        var s=VRenderSystem.getCompatState();
        try{return GlTextureObjectState.unpackBytes(w,h,d,pixel,s.packAlignment(),s.getInteger(0x0D02),s.packImageHeight(),s.getInteger(0x0D04),s.getInteger(0x0D03),s.packSkipImages());}
        catch(ArithmeticException|IllegalArgumentException e){compatError(0x501);return -1;}
    }
    public static boolean getTextureImage(int target,int level,int format,int type,ByteBuffer destination) {
        if(!imageQueryTarget(target,level))return false;
        if(VkGlBuffer.getPixelPackBufferBound()!=null){compatError(0x502);return false;}
        VkGlTexture t=editable(target);if(t==null)return false;
        var l=t.objectState.level(target,level);if(l==null){compatError(0x502);return false;}
        long required=requiredPack(l.width(),l.height(),l.depth(),format,type);if(required<0)return false;
        if(destination==null||destination.isReadOnly()||destination.remaining()<required){compatError(0x502);return false;}
        ByteBuffer copy=MemoryUtil.memAlloc(destination.remaining());
        try{copy.put(destination.duplicate()).flip();if(!getTextureImage(target,level,format,type,MemoryUtil.memAddress(copy)))return false;destination.duplicate().put(copy);}
        finally{MemoryUtil.memFree(copy);}
            return true;
    }
    public static void compressedTexImage(int target,int level,int internal,int w,int h,int d,int border,int imageSize,ByteBuffer data,int dims) {
        if(VkGlBuffer.getPixelUnpackBufferBound()!=null){compatError(0x502);return;}
        if(data==null||imageSize<0||data.remaining()<imageSize){compatError(0x501);return;}
        ByteBuffer copy=MemoryUtil.memAlloc(imageSize);
        try{copy.put(data.duplicate().limit(data.position()+imageSize)).flip();compressedTexImage(target,level,internal,w,h,d,border,imageSize,MemoryUtil.memAddress(copy),dims);}
        finally{MemoryUtil.memFree(copy);}
    }
    public static void compressedTexSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int imageSize,ByteBuffer data,int dims) {
        if(VkGlBuffer.getPixelUnpackBufferBound()!=null){compatError(0x502);return;}
        if(data==null||imageSize<0||data.remaining()<imageSize){compatError(0x501);return;}
        ByteBuffer copy=MemoryUtil.memAlloc(imageSize);
        try{copy.put(data.duplicate().limit(data.position()+imageSize)).flip();compressedTexSubImage(target,level,x,y,z,w,h,d,format,imageSize,MemoryUtil.memAddress(copy),dims);}
        finally{MemoryUtil.memFree(copy);}
    }
    public static boolean getCompressedTexImage(int target,int level,ByteBuffer destination) {
        if(!imageQueryTarget(target,level))return false;
        if(VkGlBuffer.getPixelPackBufferBound()!=null){compatError(0x502);return false;}
        VkGlTexture t=editable(target);if(t==null)return false;
        var l=t.objectState.level(target,level);
        if(l==null||!l.compressed()){compatError(0x502);return false;}
        if(destination==null||destination.isReadOnly()||destination.remaining()<l.byteSize()){compatError(0x502);return false;}
        ByteBuffer copy=MemoryUtil.memAlloc(l.byteSize());
        try{if(!getCompressedTexImage(target,level,MemoryUtil.memAddress(copy)))return false;destination.duplicate().put(copy);}
        finally{MemoryUtil.memFree(copy);}
            return true;
    }
    private static int parameterComponents(int pname){return pname==0x1004||pname==0x8E46?4:1;}
    public static void textureParameteriv(int target,int pname,IntBuffer values,int kind){
        int n=parameterComponents(pname);if(values==null||values.remaining()<n){compatError(0x501);return;}
        int[] a=new int[n];for(int i=0;i<n;i++)a[i]=values.get(values.position()+i);textureParameteriv(target,pname,a,kind);
    }
    public static void textureParameterfv(int target,int pname,java.nio.FloatBuffer values){
        int n=parameterComponents(pname);if(values==null||values.remaining()<n){compatError(0x501);return;}
        float[] a=new float[n];for(int i=0;i<n;i++)a[i]=values.get(values.position()+i);textureParameterfv(target,pname,a);
    }
    public static boolean getTextureParameteriv(int target,int pname,IntBuffer values,int kind){
        if(textureParameter(target,pname)==null)return false;int n=parameterComponents(pname);
        if(values==null||values.isReadOnly()||values.remaining()<n){compatError(0x501);return false;}
        int[] a=new int[n];if(!getTextureParameteriv(target,pname,a,kind))return false;for(int i=0;i<n;i++)values.put(values.position()+i,a[i]);
            return true;
    }
    public static boolean getTextureParameterfv(int target,int pname,java.nio.FloatBuffer values){
        double[] a=textureParameter(target,pname);if(a==null)return false;
        if(values==null||values.isReadOnly()||values.remaining()<a.length){compatError(0x501);return false;}
        for(int i=0;i<a.length;i++)values.put(values.position()+i,(float)a[i]);
            return true;
    }
    public static void textureParameteriv(int target,int pname,long values,int kind){
        if(textureParameter(target,pname)==null)return;
        if(values==0){compatError(0x501);return;}int[] a=new int[parameterComponents(pname)];for(int i=0;i<a.length;i++)a[i]=MemoryUtil.memGetInt(values+4L*i);textureParameteriv(target,pname,a,kind);
    }
    public static void textureParameterfv(int target,int pname,long values){
        if(textureParameter(target,pname)==null)return;
        if(values==0){compatError(0x501);return;}float[] a=new float[parameterComponents(pname)];for(int i=0;i<a.length;i++)a[i]=MemoryUtil.memGetFloat(values+4L*i);textureParameterfv(target,pname,a);
    }
    public static boolean getTextureParameteriv(int target,int pname,long values,int kind){
        if(textureParameter(target,pname)==null)return false;if(values==0){compatError(0x501);return false;}int[] a=new int[parameterComponents(pname)];if(!getTextureParameteriv(target,pname,a,kind))return false;for(int i=0;i<a.length;i++)MemoryUtil.memPutInt(values+4L*i,a[i]);
            return true;
    }
    public static boolean getTextureParameterfv(int target,int pname,long values){
        double[] a=textureParameter(target,pname);if(a==null)return false;if(values==0){compatError(0x501);return false;}for(int i=0;i<a.length;i++)MemoryUtil.memPutFloat(values+4L*i,(float)a[i]);
            return true;
    }

    public boolean samplingComplete(net.vulkanmod.integration.opengl.GlSamplerParameters effective) {
        if (GlTextureObjectState.multisample(getTarget())) return vulkanImage != null;
        int base=genericParameters?baseLevel():0;
        int max=genericParameters?maxLevel():Math.max(0,vulkanImage==null?0:vulkanImage.mipLevels-1);
        if(vulkanImage==null||base>max)return false;
        int face=getTarget()==0x8513?GlTextureObjectState.POSITIVE_X:getTarget();
        var first=objectState.level(face,base);
        if(first==null||first.width()==0||first.height()==0||first.depth()==0)return false;
        int last=base;
        if(effective.minFilter()>=0x2700&&effective.minFilter()<=0x2703) {
            int size=Math.max(first.width(),first.height());if(getTarget()==0x806F)size=Math.max(size,first.depth());
            last=Math.min(max,base+(31-Integer.numberOfLeadingZeros(size)));
        }
        if(last>=vulkanImage.mipLevels)return false;
        for(int level=base;level<=last;level++) {
            var l=objectState.level(face,level);
            if(l==null||l.width()!=Math.max(1,first.width()>>(level-base))||l.height()!=Math.max(1,first.height()>>(level-base))
                    ||l.depth()!=(getTarget()==0x806F?Math.max(1,first.depth()>>(level-base)):first.depth())||l.internalFormat()!=first.internalFormat())return false;
            if(getTarget()==0x8513&&!objectState.cubeComplete(level))return false;
        }
        return true;
    }
    /** Return -1 after recording an error. Includes pack skips and alignment. */
    public static long textureImageByteCount(int target,int level,int format,int type) {
        if(!imageQueryTarget(target,level))return -1;
        VkGlTexture t=editable(target);if(t==null)return -1;
        if(level<0||level>30){compatError(0x501);return -1;}
        var l=t.objectState.level(target,level);if(l==null||l.compressed()){compatError(0x502);return -1;}
        return requiredPack(l.width(),l.height(),l.depth(),format,type);
    }
    public static int compressedTextureImageByteCount(int target,int level) {
        if(!imageQueryTarget(target,level))return -1;
        VkGlTexture t=editable(target);if(t==null)return -1;
        if(level<0||level>30){compatError(0x501);return -1;}
        var l=t.objectState.level(target,level);if(l==null||!l.compressed()){compatError(0x502);return -1;}return l.byteSize();
    }

    private static ByteBuffer nativeDownload(VulkanImage image,int level,int layer,int count,int x,int y,int z,int w,int h,int d) {
        ByteBuffer result=ImageUtil.downloadSubresourceTightlyPacked(image,level,layer,count,x,y,z,w,h,d);
        if(result.isDirect())return result;
        ByteBuffer nativeCopy=MemoryUtil.memAlloc(result.remaining());nativeCopy.put(result.duplicate()).flip();return nativeCopy;
    }
    public static boolean getTextureLevelParameteriv(int target,int level,int pname,long out) {
        Integer value=textureLevelParameterValue(target,level,pname);if(value==null)return false;
        if(out==0){compatError(0x501);return false;}MemoryUtil.memPutInt(out,value);return true;
    }
    public static boolean getTextureLevelParameterfv(int target,int level,int pname,long out) {
        Integer value=textureLevelParameterValue(target,level,pname);if(value==null)return false;
        if(out==0){compatError(0x501);return false;}MemoryUtil.memPutFloat(out,value.floatValue());return true;
    }
    public static boolean getTextureLevelParameteriv(int target,int level,int pname,int[] out) {
        Integer value=textureLevelParameterValue(target,level,pname);if(value==null)return false;
        if(out==null||out.length<1){compatError(0x501);return false;}out[0]=value;return true;
    }
    public static boolean getTextureLevelParameterfv(int target,int level,int pname,float[] out) {
        Integer value=textureLevelParameterValue(target,level,pname);if(value==null)return false;
        if(out==null||out.length<1){compatError(0x501);return false;}out[0]=value;return true;
    }
    public static boolean getTextureLevelParameteriv(int target,int level,int pname,IntBuffer out) {
        Integer value=textureLevelParameterValue(target,level,pname);if(value==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<1){compatError(0x501);return false;}out.put(out.position(),value);return true;
    }
    public static boolean getTextureLevelParameterfv(int target,int level,int pname,java.nio.FloatBuffer out) {
        Integer value=textureLevelParameterValue(target,level,pname);if(value==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<1){compatError(0x501);return false;}out.put(out.position(),value);return true;
    }

    /**
     * Copies a read-framebuffer region into a texture subresource of the same format. vkCmdCopyImage cannot
     * pair a 1D image with a 2D one, so differing image types go through a packed host round trip instead.
     */
    private static void copyRegion(ReadSource source,int x,int y,VulkanImage destination,int level,int layer,int dx,int dy,int dz,int w,int h) {
        boolean sourceOneD=source.image.viewType==VK_IMAGE_VIEW_TYPE_1D,destinationOneD=destination.viewType==VK_IMAGE_VIEW_TYPE_1D;
        if(sourceOneD==destinationOneD) {
            ImageUtil.copySubresource(source.image,source.mip,source.layer,x,y,source.z,destination,level,layer,dx,dy,dz,w,h,1,1);
            return;
        }
        ByteBuffer packed=ImageUtil.downloadSubresourceTightlyPacked(source.image,source.mip,source.layer,1,x,y,source.z,w,h,1);
        try {destination.uploadSubresourceTightlyPacked(level,layer,1,dx,dy,dz,w,h,1,packed);SpriteUpdateUtil.addTransitionedLayout(destination);}
        finally {MemoryUtil.memFree(packed);}
    }
    private record ReadSource(VulkanImage image,int mip,int layer,int z,int width,int height) { }
    private static ReadSource readSource() {
        var selection=VkGlFramebuffer.getReadColorSelection();
        if(selection==null || !(selection.identity() instanceof VulkanImage image)) {compatError(0x502);return null;}
        if(selection.samples()!=0) {compatError(0x502);return null;}
        int layer=selection.layered()?0:selection.layer();
        boolean volume=selection.textureTarget()==GlTextureObjectState.TEXTURE_3D;
        return new ReadSource(image,selection.mip(),volume?0:layer,volume?layer:0,selection.width(),selection.height());
    }

    private static void copyTexImageAfterCompletion(int target,int level,int internal,int x,int y,int w,int h,int border,int dims) {
        VkGlTexture t=editable(target);if(t==null)return;
        if(!t.objectState.validateImage(target,level,w,h,1,border,dims))return;
        ReadSource source=readSource();
        if(source==null)return;
        int base=switch(internal){case 0x1908,0x8058,0x8C43,0x8814,GL30.GL_RGBA16F->0x1908;case 0x1907,0x8051->0x1907;case 0x1903,0x8229,0x822E->0x1903;case 0x8227,0x822B,0x8230->0x8227;default->0;};
        int type=switch(internal){case 0x8814,GL30.GL_RGBA16F,0x822E,0x8230->0x1406;default->0x1401;};
        int format=genericFormat(internal,base,type);
        if(format==0){compatError(0x500);return;}
        if(format!=source.image.format||x<0||y<0||x>source.width||y>source.height||w>source.width-x||h>source.height-y){compatError(0x502);return;}
        if(!t.allocateGeneric(target,level,w,h,1,format))return;
        if(w!=0&&h!=0)copyRegion(source,x,y,t.vulkanImage,level,GlTextureObjectState.face(target),0,0,0,w,h);
        t.objectState.define(target,level,new GlTextureObjectState.Level(w,h,1,internal,false,0));t.genericParameters=true;
    }
    private static void generateTextureMipmapAfterCompletion(int target) {
        if(!GlTextureObjectState.supportedTarget(target)){compatError(0x500);return;}
        VkGlTexture t=editable(target);if(t==null)return;
        int base=t.genericParameters?t.baseLevel():0;
        int face=target==0x8513?GlTextureObjectState.POSITIVE_X:target;
        var l=t.objectState.level(face,base);
        if(l==null||l.width()==0||l.height()==0||l.depth()==0||base!=0||target==0x8513&&!t.objectState.cubeComplete(base)) {compatError(0x502);return;}
        if(l.compressed()||t.vulkanImage==null||!ImageUtil.canGenerateMipmaps(t.vulkanImage)){compatError(0x502);return;}
        int size=Math.max(l.width(),l.height());if(target==0x806F)size=Math.max(size,l.depth());
        int end=Math.min(t.maxLevel(),31-Integer.numberOfLeadingZeros(size));
        if(end<=base)return;
        int oldLevels=t.allocatedLevels;t.allocatedLevels=end+1;
        boolean allocated=false;
        try {allocated=t.allocateGeneric(face,0,l.width(),l.height(),l.depth(),t.vulkanImage.format);if(!allocated)return;}
        finally{if(!allocated)t.allocatedLevels=oldLevels;}
        ImageUtil.generateMipmaps(t.vulkanImage);
        drawResourceChanged();
        for(int m=base+1;m<=end;m++) {
            var generated=new GlTextureObjectState.Level(Math.max(1,l.width()>>m),Math.max(1,l.height()>>m),target==0x806F?Math.max(1,l.depth()>>m):l.depth(),l.internalFormat(),false,0);
            if(target==0x8513)for(int f=GlTextureObjectState.POSITIVE_X;f<=GlTextureObjectState.NEGATIVE_Z;f++)t.objectState.define(f,m,generated);
            else t.objectState.define(target,m,generated);
        }
    }

    /** Blocking correctness boundary shared by redirect and native-provider routes.
     * GlFrameSync submits ImageUploadHelper uploads in and outside frames before running this callback.
     */
    private static <T> T completeTransfer(java.util.function.Supplier<T> operation,T failureValue) {
        try{return net.vulkanmod.integration.opengl.GlFrameSync.submitAndWait(operation);}
        catch(IllegalArgumentException|IllegalStateException failure){compatError(0x502);return failureValue;}
        catch(OutOfMemoryError failure){compatError(0x505);return failureValue;}
    }
    public static void texImage(int target,int level,int internal,int w,int h,int d,int border,int format,int type,long pixels,int dims) { completeTransfer(() -> { texImageAfterCompletion(target,level,internal,w,h,d,border,format,type,pixels,dims);return null; },null); }
    public static void texSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int type,long pixels,int dims) {
        // VkGlBuffer unpack stores are CPU-owned. packPixels checks mapping and offset
        // bounds and snapshots the bytes before the caller can recycle a PBO.
        if (target == GL11.GL_TEXTURE_2D && dims == 2 && z == 0 && d == 1) {
            try {
                uploadSubImage(target,level,x,y,z,w,h,d,format,type,pixels,dims,true);
            } catch (IllegalArgumentException | IllegalStateException failure) {
                compatError(0x502);
            } catch (OutOfMemoryError failure) {
                compatError(0x505);
            }
            return;
        }
        completeTransfer(() -> {
            uploadSubImage(target,level,x,y,z,w,h,d,format,type,pixels,dims,false);
            return null;
        }, null);
    }
    public static void copyTexSubImage(int target,int level,int xOffset,int yOffset,int zOffset,int x,int y,int w,int h,int dims) { completeTransfer(() -> { copyTexSubImageAfterCompletion(target,level,xOffset,yOffset,zOffset,x,y,w,h,dims);return null; },null); }
    public static void compressedTexImage(int target,int level,int internal,int w,int h,int d,int border,int imageSize,long data,int dims) { completeTransfer(() -> { compressedTexImageAfterCompletion(target,level,internal,w,h,d,border,imageSize,data,dims);return null; },null); }
    public static void compressedTexSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int imageSize,long data,int dims) { completeTransfer(() -> { compressedTexSubImageAfterCompletion(target,level,x,y,z,w,h,d,format,imageSize,data,dims);return null; },null); }
    public static boolean getCompressedTexImage(int target,int level,long destination) {
        if(!imageQueryTarget(target,level))return false; return completeTransfer(() -> getCompressedTexImageAfterCompletion(target,level,destination),false); }
    public static boolean getTextureImage(int target,int level,int format,int type,long destination) {
        if(!imageQueryTarget(target,level))return false; return completeTransfer(() -> getTextureImageAfterCompletion(target,level,format,type,destination),false); }
    // Boolean forms (false = 2D family, true = 3D family) kept for existing callers.
    public static void texImage(int target,int level,int internal,int w,int h,int d,int border,int format,int type,ByteBuffer pixels,boolean threeD){texImage(target,level,internal,w,h,d,border,format,type,pixels,threeD?3:2);}
    public static void texImage(int target,int level,int internal,int w,int h,int d,int border,int format,int type,long pixels,boolean threeD){texImage(target,level,internal,w,h,d,border,format,type,pixels,threeD?3:2);}
    public static void texSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int type,ByteBuffer pixels,boolean threeD){texSubImage(target,level,x,y,z,w,h,d,format,type,pixels,threeD?3:2);}
    public static void texSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int type,long pixels,boolean threeD){texSubImage(target,level,x,y,z,w,h,d,format,type,pixels,threeD?3:2);}
    public static void copyTexSubImage(int target,int level,int xOffset,int yOffset,int zOffset,int x,int y,int w,int h,boolean threeD){copyTexSubImage(target,level,xOffset,yOffset,zOffset,x,y,w,h,threeD?3:2);}
    public static void compressedTexImage(int target,int level,int internal,int w,int h,int d,int border,int imageSize,ByteBuffer data,boolean threeD){compressedTexImage(target,level,internal,w,h,d,border,imageSize,data,threeD?3:2);}
    public static void compressedTexImage(int target,int level,int internal,int w,int h,int d,int border,int imageSize,long data,boolean threeD){compressedTexImage(target,level,internal,w,h,d,border,imageSize,data,threeD?3:2);}
    public static void compressedTexSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int imageSize,ByteBuffer data,boolean threeD){compressedTexSubImage(target,level,x,y,z,w,h,d,format,imageSize,data,threeD?3:2);}
    public static void compressedTexSubImage(int target,int level,int x,int y,int z,int w,int h,int d,int format,int imageSize,long data,boolean threeD){compressedTexSubImage(target,level,x,y,z,w,h,d,format,imageSize,data,threeD?3:2);}
    /** GL 1.1 CopyTexImage1D / CopyTexSubImage1D: one row of the read framebuffer. */
    public static void copyTexImage1D(int target,int level,int internal,int x,int y,int w,int border) { completeTransfer(() -> { copyTexImageAfterCompletion(target,level,internal,x,y,w,1,border,1);return null; },null); }
    public static void copyTexImage2D(int target,int level,int internal,int x,int y,int w,int h,int border) { completeTransfer(() -> { copyTexImageAfterCompletion(target,level,internal,x,y,w,h,border,2);return null; },null); }
    public static void generateTextureMipmap(int target) { completeTransfer(() -> { generateTextureMipmapAfterCompletion(target);return null; },null); }

    private static boolean imageQueryTarget(int target,int level) {
        if(target!=0x0DE0&&target!=0x0DE1&&target!=0x806F&&target!=0x8C1A&&!GlTextureObjectState.cubeFace(target)){compatError(0x500);return false;}
        if(level<0||level>30){compatError(0x501);return false;}return true;
    }

    private record UploadPixels(@Nullable ByteBuffer buffer, boolean freeOnClose) {
        private static final UploadPixels EMPTY = new UploadPixels(null, false);

        private void close() {
            if (this.freeOnClose && this.buffer != null) {
                MemoryUtil.memFree(this.buffer);
            }
        }
    }

}
