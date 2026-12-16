package net.vulkanmod.vulkan.texture;

import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.render.texture.ImageUploadHelper;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.buffer.StagingBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.KHRSwapchain.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
import static org.lwjgl.vulkan.VK10.*;

public class VulkanImage {
    public static int DefaultFormat = VK_FORMAT_R8G8B8A8_UNORM;

    private static final VkDevice DEVICE = Vulkan.getVkDevice();

    public final String name;
    public final int format;
    public final int aspect;
    public final int arrayLayers;
    public final int mipLevels;
    public final int width;
    public final int height;
    public final int depth;
    public final int formatSize;
    public final int usage;
    public final int viewType;
    /** Actual Vulkan sample-count bit; single-sample is 1, never GL query zero. */
    public final int samples;
    public final long size;
    /** Null for uncompressed formats; formatSize is zero for block-compressed images. */
    public final GlCompressedFormats.BlockInfo blockInfo;
    private final Map<ImageSubresourcePlan.View, Long> subresourceViews = new HashMap<>();

    private long id;
    private long allocation;
    private long mainImageView;
    private long depthSampleImageView;

    private final long[] levelImageViews;

    private long sampler;
    private long depthCompareSampler;
    private boolean samplerClamp;
    private boolean samplerLinearFiltering;
    private boolean depthCompareLinearFiltering;

    private final int[] mipLayouts;
    private long contentRevision;
    private int uploadCount;
    private int lastUploadCommandBufferIdentity;
    private long lastUploadSubmissionSerial = -1L;
    private int lastTransitionCommandBufferIdentity;
    private int lastTransitionFromLayout;
    private int lastTransitionToLayout;
    private String lifecycleSourceKind = "unknown";
    private String lifecycleSource = "<unknown>";

    // Used for already allocated images e.g. swap chain images
    public VulkanImage(String name, long id, int format, int mipLevels, int width, int height, int formatSize, int usage, long imageView) {
        this.id = id;
        this.mainImageView = imageView;

        this.name = name;
        this.arrayLayers = 1;
        this.mipLevels = mipLevels;
        this.width = width;
        this.height = height;
        this.depth = 1;
        this.formatSize = GlCompressedFormats.forVk(format) == null ? formatSize : 0;
        this.format = format;
        this.usage = usage;
        this.aspect = getAspect(this.format);
        this.viewType = VK_IMAGE_VIEW_TYPE_2D;
        this.samples = VK_SAMPLE_COUNT_1_BIT;

        this.blockInfo = GlCompressedFormats.forVk(format);
        this.size = byteSize(width, height, 1, 1, formatSize, blockInfo);
        this.levelImageViews = new long[mipLevels];
        this.mipLayouts = new int[mipLevels]; // VK_IMAGE_LAYOUT_UNDEFINED

        this.sampler = SamplerManager.getDefaultSampler();
        this.depthCompareSampler = SamplerManager.getDepthCompareSampler(false, false, mipLevels - 1);
    }

    private VulkanImage(Builder builder) {
        this.name = builder.name;
        this.mipLevels = builder.mipLevels;
        this.width = builder.width;
        this.height = builder.height;
        this.depth = builder.depth;
        this.arrayLayers = builder.arrayLayers;
        this.formatSize = builder.formatSize;
        this.format = builder.format;
        this.usage = builder.usage;
        this.aspect = getAspect(this.format);
        this.viewType = builder.viewType;
        this.samples = builder.samples;

        this.blockInfo = GlCompressedFormats.forVk(format);
        this.size = Math.multiplyExact(byteSize(width, height, depth, arrayLayers, formatSize, blockInfo), samples);
        this.levelImageViews = new long[builder.mipLevels];
        this.mipLayouts = new int[builder.mipLevels];
    }

    public static VulkanImage createTextureImage(Builder builder) {
        VulkanImage image = new VulkanImage(builder);

        try {
            image.createImage();
            image.mainImageView = createImageView(image.id, image.viewType, image.format, image.aspect, image.arrayLayers, 0, image.mipLevels);

            image.samplerClamp = builder.clamp;
            // Keep legacy MC sampler defaults; GL sampler overrides are resolved by the descriptor path.
            boolean linearFiltering = usesLinearFiltering(builder.format, builder.linearFiltering);
            image.samplerLinearFiltering = linearFiltering;
            image.depthCompareLinearFiltering = builder.depthCompareLinearFiltering;
            image.sampler = SamplerManager.getSampler(builder.clamp, linearFiltering, builder.mipLevels - 1);
            return image;
        } catch (RuntimeException | Error failure) {
            if (image.id != 0L) {
                try { image.doFree(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
    }

    public static VulkanImage createDepthImage(int format, int width, int height, int usage, boolean blur, boolean clamp) {
        VulkanImage image = VulkanImage.builder(width, height)
                                       .setFormat(format)
                                       .setUsage(usage)
                                       .setLinearFiltering(blur)
                                       .setClamp(clamp)
                                       .createVulkanImage();

        return image;
    }

    public static VulkanImage createWhiteTexture() {
        return createWhiteTexture(1, 1);
    }

    public static VulkanImage createWhiteTexture(int width, int height) {
        try (MemoryStack stack = stackPush()) {
            int i = 0xFFFFFFFF;
            ByteBuffer buffer = stack.malloc(width * height * 4);
            for (int pixel = 0; pixel < width * height; pixel++) {
                buffer.putInt(pixel * 4, i);
            }

            VulkanImage image = VulkanImage.builder(width, height)
                                           .setFormat(DefaultFormat)
                                           .setUsage(VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT)
                                           .setLinearFiltering(false)
                                           .setClamp(false)
                                           .createVulkanImage();
            image.uploadSubTextureAsync(0, 0, image.width, image.height, 0, 0, 0, 0, 0, buffer);
            return image;
        }
    }

    private void createImage() {
        try (MemoryStack stack = stackPush()) {
            LongBuffer pTextureImage = stack.mallocLong(1);
            PointerBuffer pAllocation = stack.pointers(0L);

            ImageSubresourcePlan.Image description = description();
            int flags = description.flags();
            int imageType = description.type();

            MemoryManager.getInstance()
                         .createImage(width, height, depth, imageType, arrayLayers, mipLevels,
                                      format, VK_IMAGE_TILING_OPTIMAL,
                                      usage, flags, samples,
                                      VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT,
                                      pTextureImage,
                                      pAllocation);

            id = pTextureImage.get(0);
            allocation = pAllocation.get(0);

            MemoryManager.addImage(this);

            if (this.name != null) {
                Vulkan.setDebugLabel(stack, VK_OBJECT_TYPE_IMAGE, pTextureImage.get(), this.name);
            }
        }
    }

    public static int getAspect(int format) {
        return switch (format) {
            case VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_D32_SFLOAT_S8_UINT ->
                    VK_IMAGE_ASPECT_DEPTH_BIT | VK_IMAGE_ASPECT_STENCIL_BIT;

            case VK_FORMAT_S8_UINT -> VK_IMAGE_ASPECT_STENCIL_BIT;

            case VK_FORMAT_X8_D24_UNORM_PACK32, VK_FORMAT_D32_SFLOAT,
                 VK_FORMAT_D16_UNORM -> VK_IMAGE_ASPECT_DEPTH_BIT;

            default -> VK_IMAGE_ASPECT_COLOR_BIT;
        };
    }

    public static boolean isDepthFormat(int format) {
        return switch (format) {
            case VK_FORMAT_X8_D24_UNORM_PACK32, VK_FORMAT_D24_UNORM_S8_UINT,
                 VK_FORMAT_D32_SFLOAT, VK_FORMAT_D32_SFLOAT_S8_UINT,
                 VK_FORMAT_D16_UNORM -> true;
            default -> false;
        };
    }

    public static boolean isStencilFormat(int format) {
        return switch (format) {
            case VK_FORMAT_S8_UINT, VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_D32_SFLOAT_S8_UINT -> true;
            default -> false;
        };
    }

    public static boolean isDepthStencilFormat(int format) {
        return switch (format) {
            case VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_D32_SFLOAT_S8_UINT -> true;
            default -> false;
        };
    }

    public static boolean isDepthOrStencilFormat(int format) {
        return isDepthFormat(format) || isStencilFormat(format);
    }

    /** Whether a color format has integer texels and therefore cannot use linear filtering or blending. */
    public static boolean isIntegerFormat(int format) {
        return switch (format) {
            case VK_FORMAT_R8_UINT, VK_FORMAT_R8_SINT,
                    VK_FORMAT_R8G8_UINT, VK_FORMAT_R8G8_SINT,
                    VK_FORMAT_R8G8B8_UINT, VK_FORMAT_R8G8B8_SINT,
                    VK_FORMAT_B8G8R8_UINT, VK_FORMAT_B8G8R8_SINT,
                    VK_FORMAT_R8G8B8A8_UINT, VK_FORMAT_R8G8B8A8_SINT,
                    VK_FORMAT_B8G8R8A8_UINT, VK_FORMAT_B8G8R8A8_SINT,
                    VK_FORMAT_A8B8G8R8_UINT_PACK32, VK_FORMAT_A8B8G8R8_SINT_PACK32,
                    VK_FORMAT_A2R10G10B10_UINT_PACK32, VK_FORMAT_A2R10G10B10_SINT_PACK32,
                    VK_FORMAT_A2B10G10R10_UINT_PACK32, VK_FORMAT_A2B10G10R10_SINT_PACK32,
                    VK_FORMAT_R16_UINT, VK_FORMAT_R16_SINT,
                    VK_FORMAT_R16G16_UINT, VK_FORMAT_R16G16_SINT,
                    VK_FORMAT_R16G16B16_UINT, VK_FORMAT_R16G16B16_SINT,
                    VK_FORMAT_R16G16B16A16_UINT, VK_FORMAT_R16G16B16A16_SINT,
                    VK_FORMAT_R32_UINT, VK_FORMAT_R32_SINT,
                    VK_FORMAT_R32G32_UINT, VK_FORMAT_R32G32_SINT,
                    VK_FORMAT_R32G32B32_UINT, VK_FORMAT_R32G32B32_SINT,
                    VK_FORMAT_R32G32B32A32_UINT, VK_FORMAT_R32G32B32A32_SINT,
                    VK_FORMAT_R64_UINT, VK_FORMAT_R64_SINT,
                    VK_FORMAT_R64G64_UINT, VK_FORMAT_R64G64_SINT,
                    VK_FORMAT_R64G64B64_UINT, VK_FORMAT_R64G64B64_SINT,
                    VK_FORMAT_R64G64B64A64_UINT, VK_FORMAT_R64G64B64A64_SINT -> true;
            default -> false;
        };
    }

    /** Applies Vulkan's sampled-integer filtering restriction to pack intent. */
    public static boolean usesLinearFiltering(int format, boolean requested) {
        return requested && !isIntegerFormat(format);
    }

    public static long createImageView(long image, int format, int aspectFlags, int arrayLayers, int mipLevels) {
        return createImageView(image, VK_IMAGE_VIEW_TYPE_2D, format, aspectFlags, arrayLayers, 0, mipLevels);
    }

    public static long createImageView(long image, int viewType, int format, int aspectFlags, int arrayLayers, int baseMipLevel, int mipLevels) {
        try (MemoryStack stack = stackPush()) {
            VkImageViewCreateInfo viewInfo = VkImageViewCreateInfo.calloc(stack);
            viewInfo.sType(VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO);
            viewInfo.image(image);
            viewInfo.viewType(viewType);
            viewInfo.format(format);
            viewInfo.subresourceRange().aspectMask(aspectFlags);
            viewInfo.subresourceRange().baseMipLevel(baseMipLevel);
            viewInfo.subresourceRange().levelCount(mipLevels);
            viewInfo.subresourceRange().baseArrayLayer(0);
            viewInfo.subresourceRange().layerCount(arrayLayers);

            LongBuffer pImageView = stack.mallocLong(1);

            PerformanceProbe.count(PerformanceProbe.Count.IMAGE_VIEW_CREATE);
            if (vkCreateImageView(DEVICE, viewInfo, null, pImageView) != VK_SUCCESS) {
                throw new RuntimeException("Failed to create texture image view");
            }

            return pImageView.get(0);
        }
    }

    public void uploadSubTextureAsync(int mipLevel,
                                      int width, int height,
                                      int xOffset, int yOffset,
                                      int unpackSkipRows, int unpackSkipPixels, int unpackRowLength,
                                      ByteBuffer buffer)
    {
        requireLegacy2DTransfer();
        UploadSourceRange.requireAvailable(buffer, width, height,
                unpackSkipRows, unpackSkipPixels, unpackRowLength, this.formatSize);
        if (!buffer.isDirect()) {
            ByteBuffer nativeBuffer = copyToNativeBuffer(buffer);
            try {
                this.uploadSubTextureAsync(mipLevel, width, height,
                        xOffset, yOffset, unpackSkipRows, unpackSkipPixels, unpackRowLength, nativeBuffer);
            } finally {
                MemoryUtil.memFree(nativeBuffer);
            }
            return;
        }

        this.uploadSubTextureAsync(mipLevel, 0, width, height,
                                   xOffset, yOffset,
                                   unpackSkipRows, unpackSkipPixels, unpackRowLength,
                                   MemoryUtil.memAddress(buffer));
    }

    public void uploadSubTextureAsync(int mipLevel, int arrayLayer,
                                      int width, int height,
                                      int xOffset, int yOffset,
                                      int unpackSkipRows, int unpackSkipPixels, int unpackRowLength,
                                      ByteBuffer buffer)
    {
        requireLegacy2DTransfer();
        UploadSourceRange.requireAvailable(buffer, width, height,
                unpackSkipRows, unpackSkipPixels, unpackRowLength, this.formatSize);
        if (!buffer.isDirect()) {
            ByteBuffer nativeBuffer = copyToNativeBuffer(buffer);
            try {
                this.uploadSubTextureAsync(mipLevel, arrayLayer, width, height,
                        xOffset, yOffset, unpackSkipRows, unpackSkipPixels, unpackRowLength, nativeBuffer);
            } finally {
                MemoryUtil.memFree(nativeBuffer);
            }
            return;
        }

        this.uploadSubTextureAsync(mipLevel, arrayLayer, width, height,
                                   xOffset, yOffset,
                                   unpackSkipRows, unpackSkipPixels, unpackRowLength,
                                   MemoryUtil.memAddress(buffer));
    }

    public void uploadSubTextureAsync(int mipLevel, int arrayLayer,
                                      int width, int height,
                                      int xOffset, int yOffset,
                                      int unpackSkipRows, int unpackSkipPixels, int unpackRowLength,
                                      long srcPtr)
    {
        requireLegacy2DTransfer();
        int rowLength = unpackRowLength != 0 ? unpackRowLength : width;
        int rowBytes = Math.multiplyExact(width, this.formatSize);
        long sourceRowStride = (long) rowLength * this.formatSize;
        long uploadSize = (long) rowBytes * height;

        StagingBuffer stagingBuffer = Vulkan.getStagingBuffer();

        // Use a temporary staging buffer if the upload size is greater than
        // the default staging buffer
        if (uploadSize > stagingBuffer.getBufferSize()) {
            stagingBuffer = new StagingBuffer(uploadSize);
            stagingBuffer.scheduleFree();
        }

        srcPtr += ((long) rowLength * unpackSkipRows + unpackSkipPixels) * this.formatSize;

        stagingBuffer.align(this.formatSize);
        if (rowLength == width) {
            stagingBuffer.copyBuffer((int) uploadSize, srcPtr);
        } else {
            stagingBuffer.copyBufferRows(rowBytes, height, sourceRowStride, srcPtr);
        }

        ImageUploadHelper.INSTANCE.copyToImage(this, stagingBuffer.getId(), stagingBuffer.getOffset(),
                mipLevel, arrayLayer, xOffset, yOffset, width, height);
    }

    /** Uploads tightly packed base-level bytes; existing single-layer semantics are retained. */
    public void uploadTextureAsync(ByteBuffer buffer) {
        if (arrayLayers != 1) throw new IllegalArgumentException("Whole legacy upload requires one layer");
        uploadSubresourceTightlyPacked(0, 0, 1, 0, 0, 0, width, height, depth, buffer);
    }

    /** Host descriptor, without a device call. Layouts are intentionally tracked per whole mip. */
    public ImageSubresourcePlan.Image description() {
        return new ImageSubresourcePlan.Image(width, height, depth, arrayLayers, mipLevels, viewType, samples);
    }

    private static long byteSize(int w, int h, int d, int layers, int texelBytes, GlCompressedFormats.BlockInfo block) {
        return block != null ? block.byteSize(w,h,d,layers) :
            Math.multiplyExact(Math.multiplyExact(Math.multiplyExact(Math.multiplyExact((long)w,h),d),layers),texelBytes);
    }

    private void requireLegacy2DTransfer() {
        if (blockInfo != null || depth != 1 || samples != VK_SAMPLE_COUNT_1_BIT)
            throw new IllegalArgumentException("Legacy host upload requires single-sample uncompressed 2D image");
    }

    /**
     * Copies caller bytes into staging before returning, records an async upload on ImageUploadHelper.
     * Caller must submit/complete prior frame writes before calling, and retain the image until queued work retires.
     * Source position/limit are never changed. Arrays use baseLayer/layerCount; 3D uses z/depth with layer 0/count 1.
     * Packed compressed bytes are transferred verbatim; unsupported device formats fail at image allocation.
     */
    public void uploadSubresourceTightlyPacked(int mip, int baseLayer, int layerCount, int x, int y, int z,
                                              int width, int height, int depth, ByteBuffer bytes) {
        description().requireHostTransfer();
        if ((usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) == 0 || Integer.bitCount(aspect) != 1)
            throw new IllegalArgumentException("Transfer destination requires one supported image aspect");
        ImageTransferPlan region = new ImageTransferPlan(mip,baseLayer,layerCount,x,y,z,width,height,depth);
        region.validate(description(), blockInfo);
        int length = Math.toIntExact(region.byteSize(formatSize, blockInfo));
        if (bytes == null || bytes.remaining() < length) throw new IllegalArgumentException("Insufficient tightly packed source bytes");
        ByteBuffer source = bytes.duplicate();
        source.limit(source.position()+length);
        ByteBuffer owned = source.isDirect() ? null : copyToNativeBuffer(source);
        try {
            if (owned != null) source = owned;
            StagingBuffer staging = Vulkan.getStagingBuffer();
            if (length > staging.getBufferSize()) { staging = new StagingBuffer(length); staging.scheduleFree(); }
            staging.align(ImageTransferPlan.stagingAlignment(formatSize,blockInfo));
            staging.copyBuffer(length, MemoryUtil.memAddress(source));
            VkCommandBuffer commands = ImageUploadHelper.INSTANCE.getOrStartCommandBuffer().getHandle();
            try (MemoryStack stack = stackPush()) {
                transitionImageLayout(stack,commands,mip,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                VkBufferImageCopy.Buffer copy = VkBufferImageCopy.calloc(1,stack);
                region.describe(copy.get(0),aspect,staging.getOffset());
                // Consecutive subimage uploads may overlap while remaining in TRANSFER_DST layout.
                VkMemoryBarrier.Buffer visibility = VkMemoryBarrier.calloc(1,stack);
                ImageTransferPlan.visibility(visibility.get(0),true);
                vkCmdPipelineBarrier(commands,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,visibility,null,null);
                vkCmdCopyBufferToImage(commands,staging.getId(),id,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,copy);
                ImageUploadHelper.INSTANCE.recordUpload(this);
            }
        } finally { if (owned != null) MemoryUtil.memFree(owned); }
    }

    /** Upload a client-memory GL update between the draws that see the old and new contents. */
    public boolean tryUploadInFrame(int mip, int x, int y, int w, int h, ByteBuffer pixels) {
        Renderer renderer = Renderer.getInstance();
        if (renderer == null || !Renderer.isRecording() || !isSampledOnly() || samples != VK_SAMPLE_COUNT_1_BIT
                || aspect != VK_IMAGE_ASPECT_COLOR_BIT || blockInfo != null || viewType != VK_IMAGE_VIEW_TYPE_2D
                || (usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) == 0) return false;
        ImageTransferPlan region = new ImageTransferPlan(mip, 0, 1, x, y, 0, w, h, 1);
        region.validate(description(), null);
        if (pixels.remaining() != region.byteSize(formatSize, null)) return false;
        return renderer.tryRecordTransfer(commands -> {
            var staging = Renderer.getDrawer().stageTexture(pixels, ImageTransferPlan.stagingAlignment(formatSize, null));
            try (MemoryStack stack = stackPush()) {
                transitionImageLayout(stack, commands, mip, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
                VkBufferImageCopy.Buffer copy = VkBufferImageCopy.malloc(1, stack);
                region.describe(copy.get(0), aspect, staging.getOffset());
                vkCmdCopyBufferToImage(commands, staging.getId(), id, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, copy);
                transitionImageLayout(stack, commands, mip, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            }
        });
    }

    /** Immutable cached view. Owned by this image and destroyed only with its deferred image retirement. */
    public long getSubresourceView(int requestedViewType, int requestedAspect, int baseMip, int levelCount,
                                   int baseLayer, int layerCount, int r, int g, int b, int a) {
        if (id == 0) throw new IllegalStateException("Image is released");
        if ((requestedAspect & aspect) != requestedAspect) throw new IllegalArgumentException("Image lacks requested aspect");
        ImageSubresourcePlan.View key = new ImageSubresourcePlan.View(requestedViewType,requestedAspect,baseMip,levelCount,baseLayer,layerCount,r,g,b,a);
        key.validate(description());
        return subresourceViews.computeIfAbsent(key, view -> {
            try (MemoryStack stack = stackPush()) {
                VkImageViewCreateInfo info = view.describe(VkImageViewCreateInfo.calloc(stack),description(),id,format);
                LongBuffer result = stack.mallocLong(1);
                PerformanceProbe.count(PerformanceProbe.Count.IMAGE_VIEW_CREATE);
                int status = vkCreateImageView(DEVICE,info,null,result);
                if (status != VK_SUCCESS) throw new IllegalStateException("Subresource view creation failed: " + status);
                return result.get(0);
            }
        });
    }

    /** Real device query; false is not a fallback allocation or an advertised GL capability. */
    public static boolean isFormatSupported(int format, int viewType, int usage, int width, int height, int depth,
                                             int layers, int mips) {
        ImageSubresourcePlan.Image image;
        try { image = new ImageSubresourcePlan.Image(width,height,depth,layers,mips,viewType); }
        catch (IllegalArgumentException exception) { return false; }
        if (net.vulkanmod.vulkan.device.DeviceManager.physicalDevice == null ||
                !GlCompressedFormats.compressionEnabled(format,
                    net.vulkanmod.vulkan.device.DeviceManager.textureCompressionBCEnabled(),
                    net.vulkanmod.vulkan.device.DeviceManager.textureCompressionETC2Enabled())) return false;
        try (MemoryStack stack = stackPush()) {
            VkImageFormatProperties props = VkImageFormatProperties.calloc(stack);
            int status = vkGetPhysicalDeviceImageFormatProperties(net.vulkanmod.vulkan.device.DeviceManager.physicalDevice,
                format,image.type(),VK_IMAGE_TILING_OPTIMAL,usage,image.flags(),props);
            return status == VK_SUCCESS && width <= props.maxExtent().width() && height <= props.maxExtent().height()
                && depth <= props.maxExtent().depth() && layers <= props.maxArrayLayers() && mips <= props.maxMipLevels()
                && (props.sampleCounts() & VK_SAMPLE_COUNT_1_BIT) != 0;
        }
    }

    public static int chooseSupportedSampleCount(int requested, int supportedMask) {
        return ImageSubresourcePlan.chooseSampleCount(requested,supportedMask);
    }

    /** Actual optimal-tiling support for 2D images with precisely the supplied usage. */
    public static int supportedSampleCounts(int format, int usage) {
        return supportedSampleCounts(format,VK_IMAGE_VIEW_TYPE_2D,usage,1,1,1,1,1);
    }

    public static int supportedSampleCounts(int format, int viewType, int usage, int width, int height, int depth, int layers, int mips) {
        ImageSubresourcePlan.Image image;
        try { image=new ImageSubresourcePlan.Image(width,height,depth,layers,mips,viewType); }
        catch (IllegalArgumentException failure) { return 0; }
        if (net.vulkanmod.vulkan.device.DeviceManager.physicalDevice == null ||
                !GlCompressedFormats.compressionEnabled(format,
                    net.vulkanmod.vulkan.device.DeviceManager.textureCompressionBCEnabled(),
                    net.vulkanmod.vulkan.device.DeviceManager.textureCompressionETC2Enabled())) return 0;
        try (MemoryStack stack=stackPush()) {
            VkImageFormatProperties properties=VkImageFormatProperties.calloc(stack);
            if (vkGetPhysicalDeviceImageFormatProperties(net.vulkanmod.vulkan.device.DeviceManager.physicalDevice,
                    format,image.type(),VK_IMAGE_TILING_OPTIMAL,usage,image.flags(),properties)!=VK_SUCCESS ||
                    width>properties.maxExtent().width() || height>properties.maxExtent().height() || depth>properties.maxExtent().depth() ||
                    layers>properties.maxArrayLayers() || mips>properties.maxMipLevels()) return 0;
            int supported=properties.sampleCounts();
            if (image.type()!=VK_IMAGE_TYPE_2D || mips!=1 ||
                    viewType==VK_IMAGE_VIEW_TYPE_CUBE || viewType==VK_IMAGE_VIEW_TYPE_CUBE_ARRAY || GlCompressedFormats.forVk(format)!=null)
                supported &= VK_SAMPLE_COUNT_1_BIT;
            return supported;
        }
    }

    /** Copies a Java-heap buffer to native memory before an API uses MemoryUtil.memAddress. */
    private static ByteBuffer copyToNativeBuffer(ByteBuffer source) {
        ByteBuffer nativeBuffer = MemoryUtil.memAlloc(source.remaining());
        try {
            nativeBuffer.put(source.duplicate()).flip();
            return nativeBuffer;
        } catch (RuntimeException | Error exception) {
            MemoryUtil.memFree(nativeBuffer);
            throw exception;
        }
    }

    private void transferDstLayout(MemoryStack stack, VkCommandBuffer commandBuffer) {
        transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    }

    /** Clears every color subresource to zero outside a render pass, then makes it shader-accessible. */
    public void clearToZero(MemoryStack stack, VkCommandBuffer commandBuffer) {
        if (this.samples != VK_SAMPLE_COUNT_1_BIT || this.blockInfo != null || this.aspect != VK_IMAGE_ASPECT_COLOR_BIT || (this.usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) == 0) {
            throw new IllegalStateException("Color clear requires a transfer-destination color image");
        }
        transferDstLayout(stack, commandBuffer);

        // Zero has the same representation for float, signed integer and unsigned integer clears.
        VkClearColorValue color = VkClearColorValue.calloc(stack);
        VkImageSubresourceRange.Buffer range = VkImageSubresourceRange.calloc(1, stack);
        range.aspectMask(VK_IMAGE_ASPECT_COLOR_BIT);
        range.baseMipLevel(0);
        range.levelCount(this.mipLevels);
        range.baseArrayLayer(0);
        range.layerCount(this.arrayLayers);
        vkCmdClearColorImage(commandBuffer, this.id, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, color, range);

        transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_GENERAL);
    }

    public void readOnlyLayout() {
        readOnlyLayout(readOnlyLayoutForFormat());
    }

    public void readOnlyLayout(int layout) {
        if (hasLayout(layout))
            return;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            // During a render pass, finish legacy texture uploads on the upload command buffer.
            VkCommandBuffer commandBuffer = Renderer.isRecording()
                    && Renderer.getInstance().getBoundRenderPass() == null
                    ? Renderer.getCommandBuffer()
                    : ImageUploadHelper.INSTANCE.getOrStartCommandBuffer().getHandle();
            readOnlyLayout(stack, commandBuffer, layout);
        }
    }

    /** Prepares only the levels exposed through a facade texture view. */
    public void readOnlyMipLayout(int layout, int baseLevel, int levelCount) {
        try (MemoryStack stack = stackPush()) {
            VkCommandBuffer commandBuffer = null;
            for (int level = baseLevel; level < baseLevel + levelCount; level++) {
                if (this.getCurrentLayout(level) == layout) {
                    continue;
                }
                if (commandBuffer == null) {
                    commandBuffer = Renderer.isRecording() && Renderer.getInstance().getBoundRenderPass() == null
                            ? Renderer.getCommandBuffer() : ImageUploadHelper.INSTANCE.getOrStartCommandBuffer().getHandle();
                }
                this.transitionImageLayout(stack, commandBuffer, level, layout);
            }
        }
    }

    public void readOnlyLayout(MemoryStack stack, VkCommandBuffer commandBuffer) {
        readOnlyLayout(stack, commandBuffer, readOnlyLayoutForFormat());
    }

    public void readOnlyLayout(MemoryStack stack, VkCommandBuffer commandBuffer, int layout) {
        transitionImageLayout(stack, commandBuffer, layout);
    }

    private int readOnlyLayoutForFormat() {
        return isDepthOrStencilFormat(this.format)
                ? VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL
                : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    }

    public void setSampler(long sampler) {
        this.sampler = sampler;
    }

    public void transitionImageLayout(MemoryStack stack, VkCommandBuffer commandBuffer, int newLayout) {
        transitionImageLayout(stack, commandBuffer, this, newLayout);
    }

    public static void transitionImageLayout(MemoryStack stack, VkCommandBuffer commandBuffer, VulkanImage image, int newLayout) {
        for (int level = 0; level < image.mipLevels; level++) {
            image.transitionImageLayout(stack, commandBuffer, level, newLayout);
        }
    }

    /** Transitions only the selected mip, across all array layers. */
    public void transitionImageLayout(MemoryStack stack, VkCommandBuffer commandBuffer, int level, int newLayout) {
        VulkanImage image = this;
        int oldLayout = image.getCurrentLayout(level);
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.TRANSITIONS);
        try {

        PerformanceProbe.count(PerformanceProbe.Count.TRANSITION_REQUESTS);
        PerformanceProbe.transition(image,newLayout);
        if (oldLayout == newLayout) {
            return;
        }
        if (oldLayout == VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL) {
            ImageUploadHelper.INSTANCE.flushCopies();
        }

        int sourceStage, srcAccessMask, destinationStage, dstAccessMask = 0;

        switch (oldLayout) {
            case VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR -> {
                srcAccessMask = 0;
                sourceStage = VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT;
            }
            case VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL -> {
                srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                sourceStage = VK_PIPELINE_STAGE_TRANSFER_BIT;
            }
            case VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL -> {
                srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
                sourceStage = VK_PIPELINE_STAGE_TRANSFER_BIT;
            }
            case VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL -> {
                srcAccessMask = VK_ACCESS_SHADER_READ_BIT;
                sourceStage = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
            }
            case VK_IMAGE_LAYOUT_GENERAL -> {
                srcAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT;
                sourceStage = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
            }
            case VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL -> {
                srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
                sourceStage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
            }
            case VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL -> {
                srcAccessMask = VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
                sourceStage = VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;
            }
            case VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL -> {
                srcAccessMask = VK_ACCESS_SHADER_READ_BIT;
                sourceStage = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
            }
            default -> throw new RuntimeException("Unexpected value:" + oldLayout);
        }

        switch (newLayout) {
            case VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL -> {
                dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                destinationStage = VK_PIPELINE_STAGE_TRANSFER_BIT;
            }
            case VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL -> {
                dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
                destinationStage = VK_PIPELINE_STAGE_TRANSFER_BIT;
            }
            case VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL -> {
                dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
                destinationStage = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
            }
            case VK_IMAGE_LAYOUT_GENERAL -> {
                dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT;
                destinationStage = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
            }
            case VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL -> {
                dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_COLOR_ATTACHMENT_READ_BIT;
                destinationStage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
            }
            case VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL -> {
                dstAccessMask = VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
                destinationStage = VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;
            }
            case VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL -> {
                dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
                destinationStage = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
            }
            case VK_IMAGE_LAYOUT_PRESENT_SRC_KHR -> {
                destinationStage = VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT;
            }
            default -> throw new RuntimeException("Unexpected value:" + newLayout);
        }

        transitionMipLayout(stack, commandBuffer, image, level, oldLayout, newLayout,
                         sourceStage, srcAccessMask, destinationStage, dstAccessMask);
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.TRANSITIONS, perfStart);
        }
    }

    public static void transitionLayout(MemoryStack stack, VkCommandBuffer commandBuffer, VulkanImage image, int oldLayout, int newLayout,
                                        int sourceStage, int srcAccessMask, int destinationStage, int dstAccessMask) {
        transitionLayout(stack, commandBuffer, image, 0, oldLayout, newLayout,
                         sourceStage, srcAccessMask, destinationStage, dstAccessMask);
    }

    public static void transitionLayout(MemoryStack stack, VkCommandBuffer commandBuffer, VulkanImage image, int baseLevel, int oldLayout, int newLayout,
                                        int sourceStage, int srcAccessMask, int destinationStage, int dstAccessMask) {

        // Explicit masks remain useful for callers synchronizing GENERAL accesses.
        // A different tracked old layout requires that mip's own source dependency.
        for (int level = baseLevel; level < image.mipLevels; level++) {
            if (image.getCurrentLayout(level) == oldLayout) {
                transitionMipLayout(stack, commandBuffer, image, level, oldLayout, newLayout,
                        sourceStage, srcAccessMask, destinationStage, dstAccessMask);
            } else {
                image.transitionImageLayout(stack, commandBuffer, level, newLayout);
            }
        }
    }

    private static void transitionMipLayout(MemoryStack stack, VkCommandBuffer commandBuffer, VulkanImage image,
                                            int level, int oldLayout, int newLayout,
                                            int sourceStage, int srcAccessMask, int destinationStage, int dstAccessMask) {

        VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack);
        barrier.sType(VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER);
        barrier.oldLayout(oldLayout);
        barrier.newLayout(newLayout);
        barrier.srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
        barrier.dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED);
        barrier.image(image.getId());

        barrier.subresourceRange().baseMipLevel(level);
        barrier.subresourceRange().levelCount(1);
        barrier.subresourceRange().baseArrayLayer(0);
        barrier.subresourceRange().layerCount(VK_REMAINING_ARRAY_LAYERS);

        barrier.subresourceRange().aspectMask(image.aspect);

        barrier.srcAccessMask(srcAccessMask);
        barrier.dstAccessMask(dstAccessMask);

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.BARRIERS);
        { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_BARRIER);
        try { vkCmdPipelineBarrier(commandBuffer,
                             sourceStage, destinationStage,
                             0,
                             null,
                             null,
                             barrier); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_BARRIER, commandStart); } }

        image.setCurrentLayout(level, newLayout);
        image.lastTransitionCommandBufferIdentity = System.identityHashCode(commandBuffer);
        image.lastTransitionFromLayout = oldLayout;
        image.lastTransitionToLayout = newLayout;
    }

    /** The GPU API's wrapper of this image, see {@code net.vulkanmod.gpu.vulkan.VulkanTextures#texture}. */
    private Object gpuTexture;

    public Object gpuTexture() {
        return this.gpuTexture;
    }

    public void setGpuTexture(Object gpuTexture) {
        this.gpuTexture = gpuTexture;
    }

    public void free() {
        MemoryManager.getInstance().addToFreeable(this);
    }

    public void doFree() {
        if (this.id == 0L)
            return;

        // Every release path ends here (GL attachment retirement calls addToFreeable directly).
        if (this.gpuTexture instanceof AutoCloseable wrapper) {
            this.gpuTexture = null;
            try {
                wrapper.close();
            } catch (Exception e) {
                throw new IllegalStateException("Failed to close the GPU API wrapper of " + this.name, e);
            }
        }

        destroyViews();
        MemoryManager.freeImage(this.id, this.allocation);
        this.id = 0L;
        this.allocation = 0L;
    }

    /** Swapchain images also own views created by GL framebuffer queries. */
    public void destroyViews() {
        net.vulkanmod.integration.opengl.GlDrawStateVersion.attachmentStorageChanged();
        vkDestroyImageView(Vulkan.getVkDevice(), this.mainImageView, null);
        this.mainImageView = 0L;

        if (this.levelImageViews != null)
            for (int i = 0; i < this.levelImageViews.length; i++) {
                long imageView = this.levelImageViews[i];
                if (imageView != 0L) {
                    vkDestroyImageView(Vulkan.getVkDevice(), imageView, null);
                    this.levelImageViews[i] = 0L;
                }
            }

        if (this.depthSampleImageView != 0L) {
            vkDestroyImageView(Vulkan.getVkDevice(), this.depthSampleImageView, null);
            this.depthSampleImageView = 0L;
        }
        for (long view : this.subresourceViews.values()) vkDestroyImageView(Vulkan.getVkDevice(), view, null);
        this.subresourceViews.clear();
    }

    /** Legacy callers inspect the base mip; this does not imply uniform mip layouts. */
    public int getCurrentLayout() {
        return getCurrentLayout(0);
    }

    public int getCurrentLayout(int level) {
        return this.mipLayouts[level];
    }

    public boolean isSampledOnly() {
        return (this.usage & VK_IMAGE_USAGE_SAMPLED_BIT) != 0
                && (this.usage & VK_IMAGE_USAGE_STORAGE_BIT) == 0;
    }

    public void markUploadRecorded(int commandBufferIdentity) {
        this.uploadCount++;
        this.lastUploadCommandBufferIdentity = commandBufferIdentity;
        this.lastUploadSubmissionSerial = -1L;
    }

    public void markUploadSubmitted(long submissionSerial, int commandBufferIdentity) {
        this.lastUploadSubmissionSerial = submissionSerial;
        this.lastUploadCommandBufferIdentity = commandBufferIdentity;
    }

    public int getUploadCount() {
        return this.uploadCount;
    }

    public int getLastUploadCommandBufferIdentity() {
        return this.lastUploadCommandBufferIdentity;
    }

    public long getLastUploadSubmissionSerial() {
        return this.lastUploadSubmissionSerial;
    }

    public int getLastTransitionCommandBufferIdentity() {
        return this.lastTransitionCommandBufferIdentity;
    }

    public int getLastTransitionFromLayout() {
        return this.lastTransitionFromLayout;
    }

    public int getLastTransitionToLayout() {
        return this.lastTransitionToLayout;
    }

    public void setLifecycleSource(String sourceKind, String source) {
        this.lifecycleSourceKind = sourceKind == null ? "unknown" : sourceKind;
        this.lifecycleSource = source == null ? "<unknown>" : source;
    }

    public String getLifecycleSourceKind() {
        return this.lifecycleSourceKind;
    }

    public String getLifecycleSource() {
        return this.lifecycleSource;
    }

    /** Records an externally performed whole-image transition. */
    public void setCurrentLayout(int currentLayout) {
        contentRevision++;
        Arrays.fill(this.mipLayouts, currentLayout);
    }

    public void setCurrentLayout(int level, int currentLayout) {
        contentRevision++;
        this.mipLayouts[level] = currentLayout;
    }

    /** Layout changes cover transfers. Attachment writes can also occur without a transition. */
    public void markAttachmentUse() {
        contentRevision++;
    }

    public long contentRevision() {
        return contentRevision;
    }

    private boolean hasLayout(int layout) {
        for (int mipLayout : this.mipLayouts) {
            if (mipLayout != layout) {
                return false;
            }
        }
        return true;
    }

    public long getId() {
        return id;
    }

    public long getAllocation() {
        return allocation;
    }

    public long getImageView() {
        return mainImageView;
    }

    public long getLevelImageView(int i) {
        if (this.id == 0L) {
            throw new IllegalStateException("Cannot create an attachment view for released image " + this.name);
        }
        if (this.levelImageViews[i] == 0L) {
            this.levelImageViews[i] = createImageView(this.id, this.viewType, this.format, this.aspect, this.arrayLayers, i, 1);
        }
        return levelImageViews[i];
    }

    public long getDepthSampleImageView() {
        if (!isDepthFormat(this.format)) {
            return getImageView();
        }
        if (this.depthSampleImageView == 0L) {
            this.depthSampleImageView = createImageView(this.id, this.viewType, this.format,
                    VK_IMAGE_ASPECT_DEPTH_BIT, this.arrayLayers, 0, this.mipLevels);
        }
        return this.depthSampleImageView;
    }

    public long[] getLevelImageViews() {
        return levelImageViews;
    }

    public long getSampler() {
        return sampler;
    }

    /** DEV post-pass diagnostics only. */
    public boolean isSamplerClamp() {
        return samplerClamp;
    }

    /** DEV post-pass diagnostics only. */
    public boolean isSamplerLinearFiltering() {
        return samplerLinearFiltering;
    }

    public long getDepthCompareSampler() {
        if (this.depthCompareSampler == 0L) {
            this.depthCompareSampler = SamplerManager.getDepthCompareSampler(this.samplerClamp,
                    this.depthCompareLinearFiltering, this.mipLevels - 1);
        }
        return this.depthCompareSampler;
    }

    public static Builder builder(int width, int height) {
        return new Builder(width, height);
    }

    public static class Builder {
        final int width;
        final int height;
        int depth = 1;

        String name;
        int format = VulkanImage.DefaultFormat;
        int formatSize;
        int arrayLayers = 1;
        int mipLevels = 1;
        int usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        int viewType = VK_IMAGE_VIEW_TYPE_2D;
        int samples = VK_SAMPLE_COUNT_1_BIT;

        // Sampler settings
        boolean linearFiltering = false;
        boolean depthCompareLinearFiltering = false;
        boolean clamp = false;
        int reductionMode = -1;

        public Builder(int width, int height) {
            this.width = width;
            this.height = height;
        }

        public Builder setDepth(int depth) {
            this.depth = depth;
            return this;
        }

        public Builder setName(String name) {
            this.name = name;
            return this;
        }

        public Builder setFormat(int format) {
            this.format = format;
            return this;
        }

        public Builder setArrayLayers(int n) {
            this.arrayLayers = n;
            return this;
        }

        public Builder setMipLevels(int n) {
            this.mipLevels = n;
            return this;
        }

        public Builder setUsage(int usage) {
            this.usage = usage;
            return this;
        }

        public Builder addUsage(int usage) {
            this.usage |= usage;
            return this;
        }

        public Builder setViewType(int viewType) {
            this.viewType = viewType;
            return this;
        }

        public Builder setSamples(int samples) {
            if (!ImageSubresourcePlan.validSamples(samples)) throw new IllegalArgumentException("Invalid Vulkan sample count");
            this.samples = samples;
            return this;
        }

        public Builder setLinearFiltering(boolean b) {
            this.linearFiltering = b;
            return this;
        }

        public Builder setDepthCompareLinearFiltering(boolean b) {
            this.depthCompareLinearFiltering = b;
            return this;
        }

        public Builder setClamp(boolean b) {
            this.clamp = b;
            return this;
        }

        public Builder setSamplerReductionMode(int reductionMode) {
            this.reductionMode = reductionMode;
            return this;
        }

        public VulkanImage createVulkanImage() {
            new ImageSubresourcePlan.Image(width, height, depth, arrayLayers, mipLevels, viewType, samples);
            if (samples != VK_SAMPLE_COUNT_1_BIT && GlCompressedFormats.forVk(format) != null)
                throw new IllegalArgumentException("Compressed formats cannot be multisampled");
            this.formatSize = GlCompressedFormats.forVk(format) == null ? formatSize(this.format) : 0;
            if (!GlCompressedFormats.compressionEnabled(format,
                    net.vulkanmod.vulkan.device.DeviceManager.textureCompressionBCEnabled(),
                    net.vulkanmod.vulkan.device.DeviceManager.textureCompressionETC2Enabled()))
                throw new IllegalArgumentException("Compressed format requires an enabled logical-device feature");

            return VulkanImage.createTextureImage(this);
        }

        private static int formatSize(int format) {
            return switch (format) {
                case VK_FORMAT_R8_UNORM, VK_FORMAT_R8_SNORM,
                     VK_FORMAT_R8_UINT, VK_FORMAT_R8_SINT,
                     VK_FORMAT_S8_UINT -> 1;
                case VK_FORMAT_R8G8_UNORM, VK_FORMAT_R8G8_SNORM,
                     VK_FORMAT_R8G8_UINT, VK_FORMAT_R8G8_SINT,
                     VK_FORMAT_R16_UNORM, VK_FORMAT_R16_SNORM,
                     VK_FORMAT_R16_UINT, VK_FORMAT_R16_SINT,
                     VK_FORMAT_R16_SFLOAT, VK_FORMAT_D16_UNORM -> 2;
                case VK_FORMAT_R8G8B8_UNORM, VK_FORMAT_R8G8B8_SNORM, VK_FORMAT_R8G8B8_UINT,
                      VK_FORMAT_R8G8B8_SINT, VK_FORMAT_R8G8B8_SRGB,
                      VK_FORMAT_B8G8R8_UNORM, VK_FORMAT_B8G8R8_SNORM, VK_FORMAT_B8G8R8_UINT,
                      VK_FORMAT_B8G8R8_SINT, VK_FORMAT_B8G8R8_SRGB -> 3;
                case VK_FORMAT_R8G8B8A8_UNORM, VK_FORMAT_R8G8B8A8_SNORM, VK_FORMAT_R8G8B8A8_SRGB,
                     VK_FORMAT_B8G8R8A8_UNORM, VK_FORMAT_R8G8B8A8_UINT,
                     VK_FORMAT_R8G8B8A8_SINT, VK_FORMAT_R16G16_UNORM,
                     VK_FORMAT_R16G16_SNORM, VK_FORMAT_R16G16_UINT,
                     VK_FORMAT_R16G16_SINT, VK_FORMAT_R16G16_SFLOAT,
                     VK_FORMAT_R32_UINT, VK_FORMAT_R32_SINT,
                     VK_FORMAT_R32_SFLOAT, VK_FORMAT_D32_SFLOAT,
                      VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_X8_D24_UNORM_PACK32,
                      VK_FORMAT_B10G11R11_UFLOAT_PACK32,
                     VK_FORMAT_A2B10G10R10_UNORM_PACK32,
                     VK_FORMAT_A2B10G10R10_UINT_PACK32 -> 4;
                case VK_FORMAT_R16G16B16_UNORM, VK_FORMAT_R16G16B16_SNORM, VK_FORMAT_R16G16B16_UINT,
                     VK_FORMAT_R16G16B16_SINT, VK_FORMAT_R16G16B16_SFLOAT -> 6;
                case VK_FORMAT_R16G16B16A16_UNORM, VK_FORMAT_R16G16B16A16_SNORM,
                     VK_FORMAT_R16G16B16A16_UINT, VK_FORMAT_R16G16B16A16_SINT,
                     VK_FORMAT_R16G16B16A16_SFLOAT, VK_FORMAT_R32G32_UINT,
                     VK_FORMAT_R32G32_SINT, VK_FORMAT_R32G32_SFLOAT,
                     VK_FORMAT_D32_SFLOAT_S8_UINT -> 8;
                case VK_FORMAT_R32G32B32A32_UINT, VK_FORMAT_R32G32B32A32_SINT,
                     VK_FORMAT_R32G32B32A32_SFLOAT -> 16;

                default -> throw new IllegalArgumentException(String.format("Unexpected format: %s", format));
            };
        }
    }
}
