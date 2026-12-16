package net.vulkanmod.vulkan.texture;

import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.util.VUtil;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.nio.LongBuffer;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.*;

public abstract class ImageUtil {

    /**
     * Synchronous packed read of one aspect. Caller must complete frame writes and submit pending uploads first.
     * Result is a native direct buffer: caller MUST MemoryUtil.memFree(result), including error exits after return.
     * The image must stay alive for the entire operation.
     * Combined depth/stencil needs separate aspect conversion and is deliberately rejected, never copied as color.
     */
    public static java.nio.ByteBuffer downloadSubresourceTightlyPacked(VulkanImage image, int mip, int baseLayer,
            int layerCount, int x, int y, int z, int width, int height, int depth) {
        image.description().requireHostTransfer();
        if ((image.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) == 0 || Integer.bitCount(image.aspect) != 1)
            throw new IllegalArgumentException("Packed read requires transfer source usage and a single image aspect");
        ImageTransferPlan plan = new ImageTransferPlan(mip,baseLayer,layerCount,x,y,z,width,height,depth);
        plan.validate(image.description(),image.blockInfo);
        int bytes = Math.toIntExact(plan.byteSize(image.formatSize,image.blockInfo));
        int previous = image.getCurrentLayout(mip);
        if (previous == VK_IMAGE_LAYOUT_UNDEFINED) throw new IllegalStateException("Cannot read undefined image contents");
        long buffer = 0, allocation = 0;
        CommandPool.CommandBuffer commands = null;
        boolean submitted = false, completed = false;
        try (MemoryStack stack = stackPush()) {
            LongBuffer pBuffer = stack.mallocLong(1);
            PointerBuffer pAllocation = stack.mallocPointer(1);
            MemoryManager.getInstance().createBuffer(bytes,VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,pBuffer,pAllocation);
            buffer = pBuffer.get(0); allocation = pAllocation.get(0);
            commands = DeviceManager.getGraphicsQueue().beginCommands();
            VkCommandBuffer handle = commands.getHandle();
            image.transitionImageLayout(stack,handle,mip,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            VkBufferImageCopy.Buffer copy = VkBufferImageCopy.calloc(1,stack);
            plan.describe(copy.get(0),image.aspect,0);
            PerformanceProbe.count(PerformanceProbe.Count.IMAGE_READBACKS);
            vkCmdCopyImageToBuffer(handle,image.getId(),VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,buffer,copy);
            VkBufferMemoryBarrier.Buffer host = VkBufferMemoryBarrier.calloc(1,stack);
            host.sType$Default().srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT).dstAccessMask(VK_ACCESS_HOST_READ_BIT)
                .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                .buffer(buffer).offset(0).size(bytes);
            vkCmdPipelineBarrier(handle,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,null,host,null);
            image.transitionImageLayout(stack,handle,mip,previous);
            submitChecked(stack,commands);
            submitted = true;
            checkDepthResult(vkWaitForFences(DeviceManager.vkDevice,commands.getFence(),true,VUtil.UINT64_MAX),"wait packed image download");
            completed = true;
            PointerBuffer mapped = stack.mallocPointer(1);
            checkDepthResult(org.lwjgl.util.vma.Vma.vmaMapMemory(net.vulkanmod.vulkan.Vulkan.getAllocator(),allocation,mapped),"map packed image download");
            try {
                return ImageTransferPlan.copyDownloadedBytes(org.lwjgl.system.MemoryUtil.memByteBuffer(mapped.get(0),bytes));
            } finally { org.lwjgl.util.vma.Vma.vmaUnmapMemory(net.vulkanmod.vulkan.Vulkan.getAllocator(),allocation); }
        } finally {
            if (!submitted) image.setCurrentLayout(mip,previous);
            // A failed wait does not prove that the GPU stopped accessing either resource.
            if (!submitted || completed) {
                if (buffer != 0) MemoryManager.freeBuffer(buffer,allocation);
                recycle(commands);
            }
        }
    }

    /**
     * Bit-preserving synchronous subresource copy. Complete frame writes/pending uploads before entry.
     * Source/destination must have the same Vulkan format; GL format conversion belongs to the caller.
     * Array layers and 3D depth are validated independently, including 2D-to-one-3D-slice copies.
     */
    public static void copySubresource(VulkanImage source, int sourceMip, int sourceLayer, int sourceX, int sourceY, int sourceZ,
            VulkanImage destination, int destinationMip, int destinationLayer, int destinationX, int destinationY, int destinationZ,
            int width, int height, int depth, int layerCount) {
        if (source.samples != destination.samples || source.format != destination.format || source.aspect != destination.aspect || Integer.bitCount(source.aspect) != 1 ||
                (source.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) == 0 || (destination.usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) == 0)
            throw new IllegalArgumentException("Image copy requires matching single-aspect formats and transfer usage");
        ImageTransferPlan from = new ImageTransferPlan(sourceMip,sourceLayer,layerCount,sourceX,sourceY,sourceZ,width,height,depth);
        ImageTransferPlan to = new ImageTransferPlan(destinationMip,destinationLayer,layerCount,destinationX,destinationY,destinationZ,width,height,depth);
        from.validate(source.description(),source.blockInfo);
        to.validate(destination.description(),destination.blockInfo);
        if (source == destination && from.overlaps(to)) throw new IllegalArgumentException("Image copy regions overlap");
        int previousSource = source.getCurrentLayout(sourceMip), previousDestination = destination.getCurrentLayout(destinationMip);
        if (previousSource == VK_IMAGE_LAYOUT_UNDEFINED) throw new IllegalStateException("Cannot copy undefined source contents");
        int restoreDestination = previousDestination == VK_IMAGE_LAYOUT_UNDEFINED ?
            sampledLayout(destination) : previousDestination;
        boolean sameSubresource = source == destination && sourceMip == destinationMip;
        int sourceLayout = sameSubresource ? VK_IMAGE_LAYOUT_GENERAL : VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
        int destinationLayout = sameSubresource ? VK_IMAGE_LAYOUT_GENERAL : VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        CommandPool.CommandBuffer commands = null;
        boolean submitted = false, completed = false;
        try (MemoryStack stack = stackPush()) {
            commands = DeviceManager.getGraphicsQueue().beginCommands();
            VkCommandBuffer handle = commands.getHandle();
            source.transitionImageLayout(stack,handle,sourceMip,sourceLayout);
            if (!sameSubresource) destination.transitionImageLayout(stack,handle,destinationMip,destinationLayout);
            VkImageCopy.Buffer copy = VkImageCopy.calloc(1,stack);
            ImageTransferPlan.describeCopy(copy.get(0),from,to,source.aspect,destination.aspect);
            VkMemoryBarrier.Buffer before = VkMemoryBarrier.calloc(1,stack);
            ImageTransferPlan.visibility(before.get(0),true);
            vkCmdPipelineBarrier(handle,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,before,null,null);
            vkCmdCopyImage(handle,source.getId(),sourceLayout,destination.getId(),destinationLayout,copy);
            VkMemoryBarrier.Buffer after = VkMemoryBarrier.calloc(1,stack);
            ImageTransferPlan.visibility(after.get(0),false);
            vkCmdPipelineBarrier(handle,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,after,null,null);
            source.transitionImageLayout(stack,handle,sourceMip,previousSource);
            if (!sameSubresource) destination.transitionImageLayout(stack,handle,destinationMip,restoreDestination);
            submitChecked(stack,commands);
            submitted = true;
            checkDepthResult(vkWaitForFences(DeviceManager.vkDevice,commands.getFence(),true,VUtil.UINT64_MAX),"wait image subresource copy");
            completed = true;
        } finally {
            if (!submitted) {
                source.setCurrentLayout(sourceMip,previousSource);
                destination.setCurrentLayout(destinationMip,previousDestination);
            }
            if (!submitted || completed) recycle(commands);
        }
    }

    /** Physical preflight; call for every destination before executing any member of an MRT blit plan. */
    public static boolean canExecuteFramebufferBlit(net.vulkanmod.integration.opengl.GlBlitPlan.Transfer transfer,
                                                    VulkanImage source, VulkanImage destination) {
        return framebufferBlitLimitation(transfer,source,destination)==null;
    }

    public static String framebufferBlitLimitation(net.vulkanmod.integration.opengl.GlBlitPlan.Transfer transfer,
                                                   VulkanImage source, VulkanImage destination) {
        if (transfer==null || source==null || destination==null || source.getId()==0 || destination.getId()==0 ||
                transfer.source()==null || transfer.destination()==null ||
                transfer.source().image()!=source.getId() || transfer.destination().image()!=destination.getId())
            return "Transfer has stale or absent physical images";
        if (DeviceManager.physicalDevice==null || DeviceManager.vkDevice==null) return "Vulkan device is unavailable";
        int sourceFeatures=0,destinationFeatures=0;
        if (transfer.mode()==net.vulkanmod.integration.opengl.GlBlitPlan.Mode.BLIT) {
            try(MemoryStack stack=stackPush()) {
                VkFormatProperties properties=VkFormatProperties.calloc(stack);
                vkGetPhysicalDeviceFormatProperties(DeviceManager.physicalDevice,source.format,properties);
                sourceFeatures=properties.optimalTilingFeatures();
                vkGetPhysicalDeviceFormatProperties(DeviceManager.physicalDevice,destination.format,properties);
                destinationFeatures=properties.optimalTilingFeatures();
            }
        }
        return ImageBlitPlan.limitation(transfer,source.description(),source.format,source.aspect,source.usage,
            destination.description(),destination.format,destination.aspect,destination.usage,sourceFeatures,destinationFeatures);
    }

    /**
     * Executes exactly one prepared GL transfer with a real copy, blit, or color resolve command and waits.
     * Caller must first complete all frame writes and pending uploads. This method never switches MC frames.
     * Source/destination and attachment views must remain alive until return; failed fence waits retain the command buffer.
     */
    public static void executeFramebufferBlit(net.vulkanmod.integration.opengl.GlBlitPlan.Transfer transfer,
                                               VulkanImage source, VulkanImage destination) {
        String limitation=framebufferBlitLimitation(transfer,source,destination);
        if (limitation!=null) throw new IllegalArgumentException(limitation);
        int sourceMip=transfer.source().mip(),destinationMip=transfer.destination().mip();
        int oldSource=source.getCurrentLayout(sourceMip),oldDestination=destination.getCurrentLayout(destinationMip);
        int restoreSource=oldSource==VK_IMAGE_LAYOUT_UNDEFINED?sampledLayout(source):oldSource;
        int restoreDestination=oldDestination==VK_IMAGE_LAYOUT_UNDEFINED?sampledLayout(destination):oldDestination;
        boolean sharedMip=source==destination && sourceMip==destinationMip;
        int sourceLayout=sharedMip?VK_IMAGE_LAYOUT_GENERAL:VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
        int destinationLayout=sharedMip?VK_IMAGE_LAYOUT_GENERAL:VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        CommandPool.CommandBuffer commands=null;
        boolean submitted=false,completed=false;
        try(MemoryStack stack=stackPush()) {
            commands=DeviceManager.getGraphicsQueue().beginCommands();
            VkCommandBuffer handle=commands.getHandle();
            source.transitionImageLayout(stack,handle,sourceMip,sourceLayout);
            if (!sharedMip) destination.transitionImageLayout(stack,handle,destinationMip,destinationLayout);
            VkMemoryBarrier.Buffer before=VkMemoryBarrier.calloc(1,stack);
            ImageTransferPlan.visibility(before.get(0),true);
            vkCmdPipelineBarrier(handle,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,before,null,null);
            switch(transfer.mode()) {
                case COPY -> {
                    VkImageCopy.Buffer region=VkImageCopy.calloc(1,stack);
                    if (!transfer.describeCopy(region.get(0))) throw new IllegalStateException("Copy plan changed");
                    vkCmdCopyImage(handle,source.getId(),sourceLayout,destination.getId(),destinationLayout,region);
                }
                case BLIT -> {
                    VkImageBlit.Buffer region=VkImageBlit.calloc(1,stack);
                    if (!transfer.describeBlit(region.get(0))) throw new IllegalStateException("Blit plan changed");
                    int filter=ImageBlitPlan.vkFilter(transfer.filter());
                    vkCmdBlitImage(handle,source.getId(),sourceLayout,destination.getId(),destinationLayout,region,filter);
                }
                case RESOLVE -> {
                    VkImageResolve.Buffer region=VkImageResolve.calloc(1,stack);
                    if (!transfer.describeResolve(region.get(0))) throw new IllegalStateException("Resolve plan changed");
                    vkCmdResolveImage(handle,source.getId(),sourceLayout,destination.getId(),destinationLayout,region);
                }
            }
            VkMemoryBarrier.Buffer after=VkMemoryBarrier.calloc(1,stack);
            ImageTransferPlan.visibility(after.get(0),false);
            vkCmdPipelineBarrier(handle,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,after,null,null);
            source.transitionImageLayout(stack,handle,sourceMip,restoreSource);
            if (!sharedMip) destination.transitionImageLayout(stack,handle,destinationMip,restoreDestination);
            submitChecked(stack,commands);
            submitted=true;
            checkDepthResult(vkWaitForFences(DeviceManager.vkDevice,commands.getFence(),true,VUtil.UINT64_MAX),"wait framebuffer transfer");
            completed=true;
        } finally {
            if (!submitted) {
                source.setCurrentLayout(sourceMip,oldSource);
                destination.setCurrentLayout(destinationMip,oldDestination);
            }
            if (!submitted || completed) recycle(commands);
        }
    }

    private static int sampledLayout(VulkanImage image) {
        return ImageSubresourcePlan.restingLayout(image.aspect,image.usage);
    }

    private static void submitChecked(MemoryStack stack, CommandPool.CommandBuffer commands) {
        checkDepthResult(vkEndCommandBuffer(commands.getHandle()),"end image transfer");
        checkDepthResult(vkResetFences(DeviceManager.vkDevice,commands.getFence()),"reset image transfer fence");
        VkSubmitInfo submit = VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(stack.pointers(commands.getHandle()));
        checkDepthResult(vkQueueSubmit(DeviceManager.getGraphicsQueue().vkQueue(),submit,commands.getFence()),"submit image transfer");
    }

    private static void recycle(CommandPool.CommandBuffer commands) {
        if (commands == null) return;
        checkDepthResult(vkResetCommandBuffer(commands.getHandle(),0),"reset image transfer command buffer");
        commands.reset();
    }

    public static void copyBufferToImageCmd(MemoryStack stack, VkCommandBuffer commandBuffer, long buffer,
                                            long image, int arrayLayer,
                                            int mipLevel, int width, int height, int xOffset, int yOffset,
                                            int bufferOffset, int bufferRowLenght, int bufferImageHeight) {
        VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
        region.bufferOffset(bufferOffset);
        region.bufferRowLength(bufferRowLenght);
        region.bufferImageHeight(bufferImageHeight);
        region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT);
        region.imageSubresource().mipLevel(mipLevel);
        region.imageSubresource().baseArrayLayer(arrayLayer);
        region.imageSubresource().layerCount(1);
        region.imageOffset().set(xOffset, yOffset, 0);
        region.imageExtent().set(width, height, 1);

        vkCmdCopyBufferToImage(commandBuffer, buffer, image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
    }

    public static void downloadTexture(VulkanImage image, long ptr) {
        downloadRegion(image, 0, 0, 0, image.width, image.height, ptr);
    }

    /** Copies a region of one mip level to {@code ptr} as tightly packed rows, waiting for the copy. */
    public static void downloadRegion(VulkanImage image, int mipLevel, int x, int y, int width, int height, long ptr) {
        if (image.samples != VK_SAMPLE_COUNT_1_BIT || image.blockInfo != null || image.depth != 1 || image.arrayLayers != 1)
            throw new IllegalArgumentException("Use explicit subresource transfer for compressed, array or 3D images");
        try (MemoryStack stack = stackPush()) {
            int prevLayout = image.getCurrentLayout(mipLevel);
            if (prevLayout == VK_IMAGE_LAYOUT_UNDEFINED) {
                prevLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
            }
            CommandPool.CommandBuffer commandBuffer = DeviceManager.getGraphicsQueue().beginCommands();
            image.transitionImageLayout(stack, commandBuffer.getHandle(), mipLevel, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);

            long imageSize = (long) width * height * image.formatSize;

            LongBuffer pStagingBuffer = stack.mallocLong(1);
            PointerBuffer pStagingAllocation = stack.pointers(0L);
            MemoryManager.getInstance().createBuffer(imageSize, VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                                                     VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
                                                     pStagingBuffer, pStagingAllocation);

            copyImageToBufferCmd(stack, commandBuffer.getHandle(), pStagingBuffer.get(0), image.getId(), mipLevel, width,
                              height, x, y, 0, 0, 0);
            image.transitionImageLayout(stack, commandBuffer.getHandle(), mipLevel, prevLayout);

            long fence = DeviceManager.getGraphicsQueue().submitCommands(commandBuffer);
            vkWaitForFences(DeviceManager.vkDevice, fence, true, VUtil.UINT64_MAX);

            MemoryManager.MapAndCopy(pStagingAllocation.get(0),
                                     (data) -> VUtil.memcpy(data.getByteBuffer(0, (int) imageSize), ptr));

            MemoryManager.freeBuffer(pStagingBuffer.get(0), pStagingAllocation.get(0));
        }
    }

    /**
     * Synchronous depth-aspect-only copy. Caller must first submit all rendering that writes this image.
     * Combined depth/stencil formats copy only the depth plane (D32 -> 4 bytes, D24 -> 4, D16 -> 2).
     * Coordinates are Vulkan image coordinates, not GL coordinates. No renderer/pass is started here.
     */
    public static java.nio.ByteBuffer downloadDepthPixel(VulkanImage image, int x, int y) {
        if (image == null || image.samples != VK_SAMPLE_COUNT_1_BIT || (image.aspect & VK_IMAGE_ASPECT_DEPTH_BIT) == 0)
            throw new IllegalArgumentException("A real depth image is required");
        if ((image.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) == 0)
            throw new IllegalStateException("Depth image lacks TRANSFER_SRC usage: " + image.name);
        if (x < 0 || y < 0 || x >= image.width || y >= image.height)
            throw new IndexOutOfBoundsException("Depth pixel is outside the image");
        int bytes = switch (image.format) {
            case VK_FORMAT_D32_SFLOAT, VK_FORMAT_D32_SFLOAT_S8_UINT, VK_FORMAT_D24_UNORM_S8_UINT -> 4;
            case VK_FORMAT_D16_UNORM -> 2;
            default -> throw new UnsupportedOperationException("Unsupported depth copy format: " + image.format);
        };
        int previousLayout = image.getCurrentLayout(0);
        if (previousLayout == VK_IMAGE_LAYOUT_UNDEFINED)
            throw new IllegalStateException("Cannot read undefined depth image contents");
        long buffer = 0L;
        long allocation = 0L;
        CommandPool.CommandBuffer commands = null;
        boolean submitted = false;
        boolean completed = false;
        try (MemoryStack stack = stackPush()) {
            LongBuffer pBuffer = stack.mallocLong(1);
            PointerBuffer pAllocation = stack.mallocPointer(1);
            MemoryManager.getInstance().createBuffer(bytes, VK_BUFFER_USAGE_TRANSFER_DST_BIT,
                    VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, pBuffer, pAllocation);
            buffer = pBuffer.get(0);
            allocation = pAllocation.get(0);
            commands = DeviceManager.getGraphicsQueue().beginCommands();
            VkCommandBuffer commandBuffer = commands.getHandle();
            // Combined depth/stencil layout transitions cover both aspects, while the copy covers DEPTH only.
            image.transitionImageLayout(stack, commandBuffer, 0, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
            region.bufferOffset(0).bufferRowLength(0).bufferImageHeight(0);
            region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            region.imageOffset().set(x, y, 0);
            region.imageExtent().set(1, 1, 1);
            PerformanceProbe.count(PerformanceProbe.Count.IMAGE_READBACKS);
            vkCmdCopyImageToBuffer(commandBuffer, image.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buffer, region);
            VkBufferMemoryBarrier.Buffer hostBarrier = VkBufferMemoryBarrier.calloc(1, stack);
            hostBarrier.sType$Default().srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT).dstAccessMask(VK_ACCESS_HOST_READ_BIT)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .buffer(buffer).offset(0).size(bytes);
            vkCmdPipelineBarrier(commandBuffer, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
                    0, null, hostBarrier, null);
            image.transitionImageLayout(stack, commandBuffer, 0, previousLayout);
            checkDepthResult(vkEndCommandBuffer(commandBuffer), "end depth copy command buffer");
            checkDepthResult(vkResetFences(DeviceManager.vkDevice, commands.getFence()), "reset depth copy fence");
            VkSubmitInfo submit = VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(stack.pointers(commandBuffer));
            checkDepthResult(vkQueueSubmit(DeviceManager.getGraphicsQueue().vkQueue(), submit, commands.getFence()),
                    "submit depth copy");
            submitted = true;
            checkDepthResult(vkWaitForFences(DeviceManager.vkDevice, commands.getFence(), true, VUtil.UINT64_MAX),
                    "wait depth copy fence");
            completed = true;
            PointerBuffer mapped = stack.mallocPointer(1);
            checkDepthResult(org.lwjgl.util.vma.Vma.vmaMapMemory(net.vulkanmod.vulkan.Vulkan.getAllocator(), allocation, mapped),
                    "map depth staging");
            try {
                java.nio.ByteBuffer result = java.nio.ByteBuffer.allocate(bytes).order(java.nio.ByteOrder.nativeOrder());
                result.put(org.lwjgl.system.MemoryUtil.memByteBuffer(mapped.get(0), bytes)).flip();
                return result;
            } finally {
                org.lwjgl.util.vma.Vma.vmaUnmapMemory(net.vulkanmod.vulkan.Vulkan.getAllocator(), allocation);
            }
        } finally {
            // Never free a staging allocation or recycle a command buffer while a submitted copy may still use it.
            // A failed fence wait is fatal; retain those resources for device teardown rather than use-after-free.
            if (!submitted || completed) {
                if (buffer != 0L) MemoryManager.freeBuffer(buffer, allocation);
                if (commands != null) {
                    vkResetCommandBuffer(commands.getHandle(), 0);
                    commands.reset();
                }
            }
        }
    }

    private static void checkDepthResult(int result, String operation) {
        if (result != VK_SUCCESS) throw new IllegalStateException(operation + " failed with VkResult " + result);
    }

    public static void copyImageToBuffer(VulkanImage image, Buffer buffer, int mipLevel,
                                         int width, int height, int xOffset, int yOffset,
                                         int bufferOffset, int bufferRowLength, int bufferImageHeight) {
        if (image.samples != VK_SAMPLE_COUNT_1_BIT || image.blockInfo != null || image.depth != 1 || image.arrayLayers != 1)
            throw new IllegalArgumentException("Use explicit subresource transfer for compressed, array or 3D images");
        try (MemoryStack stack = stackPush()) {
            int prevLayout = image.getCurrentLayout(mipLevel);
            CommandPool.CommandBuffer commandBuffer = DeviceManager.getGraphicsQueue().beginCommands();
            image.transitionImageLayout(stack, commandBuffer.getHandle(), mipLevel, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);

            copyImageToBufferCmd(stack, commandBuffer.getHandle(), buffer.getId(), image.getId(), mipLevel, width,
                                 height, xOffset, yOffset, bufferOffset, bufferRowLength, bufferImageHeight);
            image.transitionImageLayout(stack, commandBuffer.getHandle(), mipLevel, prevLayout);

            long fence = DeviceManager.getGraphicsQueue().submitCommands(commandBuffer);
            vkWaitForFences(DeviceManager.vkDevice, fence, true, VUtil.UINT64_MAX);
        }
    }

    public static void copyImageToBufferCmd(MemoryStack stack, VkCommandBuffer commandBuffer, long buffer, long image,
                                            int mipLevel, int width, int height, int xOffset, int yOffset, int bufferOffset,
                                            int bufferRowLength, int bufferImageHeight) {
        VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
        region.bufferOffset(bufferOffset);
        region.bufferRowLength(bufferRowLength);
        region.bufferImageHeight(bufferImageHeight);
        region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT);
        region.imageSubresource().mipLevel(mipLevel);
        region.imageSubresource().baseArrayLayer(0);
        region.imageSubresource().layerCount(1);
        region.imageOffset().set(xOffset, yOffset, 0);
        region.imageExtent().set(width, height, 1);

        PerformanceProbe.count(PerformanceProbe.Count.IMAGE_READBACKS);
        vkCmdCopyImageToBuffer(commandBuffer, image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buffer, region);
    }

    public static void copyImage(VulkanImage srcImage, VulkanImage dstImage, int mipLevel,
                                 int dstX, int dstY, int srcX, int srcY, int width, int height) {
        copyImage(srcImage, dstImage, mipLevel, mipLevel, dstX, dstY, srcX, srcY, width, height);
    }

    public static void copyImage(VulkanImage srcImage, VulkanImage dstImage, int srcMipLevel, int dstMipLevel,
                                 int dstX, int dstY, int srcX, int srcY, int width, int height) {
        if (srcImage.samples != VK_SAMPLE_COUNT_1_BIT || dstImage.samples != VK_SAMPLE_COUNT_1_BIT)
            throw new IllegalArgumentException("Legacy copy interface requires single-sample images; use explicit MSAA transfer plan");
        CommandPool.CommandBuffer commandBuffer = DeviceManager.getGraphicsQueue().beginCommands();
        recordCopy(commandBuffer.getHandle(), srcImage, dstImage, srcMipLevel, dstMipLevel,
                dstX, dstY, srcX, srcY, width, height, srcImage.aspect, dstImage.aspect);
        long fence = DeviceManager.getGraphicsQueue().submitCommands(commandBuffer);
        net.vulkanmod.vulkan.Synchronization.waitFence(fence);
        recycle(commandBuffer);
    }

    public static boolean tryCopyDepthInFrame(VulkanImage source, VulkanImage destination, int width, int height) {
        Renderer renderer = Renderer.getInstance();
        if (renderer == null || source == destination || width <= 0 || height <= 0
                || width > Math.min(source.width, destination.width) || height > Math.min(source.height, destination.height)
                || source.format != destination.format || source.samples != VK_SAMPLE_COUNT_1_BIT
                || destination.samples != VK_SAMPLE_COUNT_1_BIT || (source.aspect & VK_IMAGE_ASPECT_DEPTH_BIT) == 0
                || (source.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) == 0
                || (destination.usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) == 0) return false;
        // A combined depth/stencil image transitions as a unit, but copyDepthFrom only writes depth.
        return renderer.tryRecordTransfer(commands -> recordCopy(commands, source, destination,
                0, 0, 0, 0, 0, 0, width, height, VK_IMAGE_ASPECT_DEPTH_BIT, VK_IMAGE_ASPECT_DEPTH_BIT));
    }

    private static void recordCopy(VkCommandBuffer vkCommandBuffer, VulkanImage srcImage, VulkanImage dstImage,
                                   int srcMipLevel, int dstMipLevel, int dstX, int dstY, int srcX, int srcY,
                                   int width, int height, int srcAspect, int dstAspect) {
        try (MemoryStack stack = stackPush()) {
            int srcPrevLayout = srcImage.getCurrentLayout(srcMipLevel);
            int dstPrevLayout = dstImage.getCurrentLayout(dstMipLevel);

            srcImage.transitionImageLayout(stack, vkCommandBuffer, srcMipLevel, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            dstImage.transitionImageLayout(stack, vkCommandBuffer, dstMipLevel, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);

            VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
            region.srcSubresource()
                  .aspectMask(srcAspect)
                  .mipLevel(srcMipLevel)
                  .baseArrayLayer(0)
                  .layerCount(1);
            region.srcOffset().set(srcX, srcY, 0);

            region.dstSubresource()
                  .aspectMask(dstAspect)
                  .mipLevel(dstMipLevel)
                  .baseArrayLayer(0)
                  .layerCount(1);
            region.dstOffset().set(dstX, dstY, 0);
            region.extent().set(width, height, 1);

            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.COPIES);
            vkCmdCopyImage(vkCommandBuffer,
                           srcImage.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                           dstImage.getId(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                           region);

            srcImage.transitionImageLayout(stack, vkCommandBuffer, srcMipLevel,
                    srcPrevLayout == VK_IMAGE_LAYOUT_UNDEFINED ? sampledLayout(srcImage) : srcPrevLayout);
            dstImage.transitionImageLayout(stack, vkCommandBuffer, dstMipLevel,
                    dstPrevLayout == VK_IMAGE_LAYOUT_UNDEFINED ? sampledLayout(dstImage) : dstPrevLayout);
        }
    }

    public static void blitFramebuffer(VulkanImage dstImage, int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1) {
        if (dstImage.samples != VK_SAMPLE_COUNT_1_BIT)
            throw new IllegalArgumentException("Legacy blit does not resolve multisample images");
        try (MemoryStack stack = stackPush()) {

            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();

            Renderer.getInstance().endRenderPass(commandBuffer);

            dstImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);

            // NOTE: source image selection is still hardcoded here
            VulkanImage srcImage = Renderer.getInstance().getSwapChain().getColorAttachment();
            if (srcImage.samples != VK_SAMPLE_COUNT_1_BIT) throw new IllegalArgumentException("Legacy framebuffer blit source must be single-sample");

            srcImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);

            VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
            blit.srcOffsets(0, VkOffset3D.calloc(stack).set(0, 0, 0));
            blit.srcOffsets(1, VkOffset3D.calloc(stack).set(srcImage.width, srcImage.height, 1));
            blit.srcSubresource()
                .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT)
                .mipLevel(0)
                .baseArrayLayer(0)
                .layerCount(1);

            blit.dstOffsets(0, VkOffset3D.calloc(stack).set(0, 0, 0));
            blit.dstOffsets(1, VkOffset3D.calloc(stack).set(dstImage.width, dstImage.height, 1));
            blit.dstSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0)
                .layerCount(1);

            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.BLITS);
            vkCmdBlitImage(commandBuffer, srcImage.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                           dstImage.getId(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, VK_FILTER_LINEAR);

            dstImage.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

            Renderer.getInstance().getMainPass().rebindMainTarget();

        }
    }

    /** Device blit/filter check, not a promise that every compressed format can generate mips. */
    public static boolean canGenerateMipmaps(VulkanImage image) {
        if (image.samples != VK_SAMPLE_COUNT_1_BIT || image.blockInfo != null || (image.usage & (VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT)) !=
                (VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT)) return false;
        if (image.mipLevels <= 1) return true;
        if (DeviceManager.physicalDevice == null || Integer.bitCount(image.aspect) != 1) return false;
        try (MemoryStack stack = stackPush()) {
            VkFormatProperties properties = VkFormatProperties.calloc(stack);
            vkGetPhysicalDeviceFormatProperties(DeviceManager.physicalDevice,image.format,properties);
            int needed = VK_FORMAT_FEATURE_BLIT_SRC_BIT | VK_FORMAT_FEATURE_BLIT_DST_BIT;
            if (image.aspect == VK_IMAGE_ASPECT_COLOR_BIT && !VulkanImage.isIntegerFormat(image.format))
                needed |= VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT;
            return (properties.optimalTilingFeatures() & needed) == needed;
        }
    }

    public static void generateMipmaps(VulkanImage image) {
        if (!canGenerateMipmaps(image)) throw new IllegalArgumentException("Device/image format cannot generate mipmaps by blit");
        try (MemoryStack stack = stackPush()) {
            CommandPool.CommandBuffer commandBuffer = DeviceManager.getGraphicsQueue().beginCommands();
            generateMipmapsCmd(stack, commandBuffer.getHandle(), image);
            long fence = DeviceManager.getGraphicsQueue().submitCommands(commandBuffer);
            vkWaitForFences(DeviceManager.vkDevice, fence, true, VUtil.UINT64_MAX);
        }
    }

    public static void generateMipmapsCmd(MemoryStack stack, VkCommandBuffer commandBuffer, VulkanImage image) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.COPY_SETUP);
        int perfGpu = PerformanceProbe.gpuStart(PerformanceProbe.ENABLED && PerformanceProbe.DETAIL ? "mipmaps_" + image.name : "");
        try {

        if (!canGenerateMipmaps(image)) throw new IllegalArgumentException("Device/image format cannot generate mipmaps by blit");
        boolean depthStencil = (image.aspect & (VK_IMAGE_ASPECT_DEPTH_BIT | VK_IMAGE_ASPECT_STENCIL_BIT)) != 0;
        int sampledLayout = depthStencil ? VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL
                : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        // Vulkan depth/stencil blits require nearest filtering, independently of the sampling filter.
        int blitFilter = depthStencil || VulkanImage.isIntegerFormat(image.format) ? VK_FILTER_NEAREST : VK_FILTER_LINEAR;
        if (image.mipLevels <= 1) {
            image.transitionImageLayout(stack, commandBuffer, sampledLayout);
            return;
        }

        image.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);

        for (int level = 1; level < image.mipLevels; level++) {
            int previousLevel = level - 1;
            image.transitionImageLayout(stack, commandBuffer, previousLevel, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);

            VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
            blit.srcOffsets(0, VkOffset3D.calloc(stack).set(0, 0, 0));
            blit.srcOffsets(1, VkOffset3D.calloc(stack).set(
                    Math.max(1, image.width >> previousLevel),
                    Math.max(1, image.height >> previousLevel), Math.max(1, image.depth >> previousLevel)));
            blit.srcSubresource()
                    .aspectMask(image.aspect)
                    .mipLevel(previousLevel)
                    .baseArrayLayer(0)
                    .layerCount(image.arrayLayers);

            blit.dstOffsets(0, VkOffset3D.calloc(stack).set(0, 0, 0));
            blit.dstOffsets(1, VkOffset3D.calloc(stack).set(
                    Math.max(1, image.width >> level),
                    Math.max(1, image.height >> level), Math.max(1, image.depth >> level)));
            blit.dstSubresource()
                    .aspectMask(image.aspect)
                    .mipLevel(level)
                    .baseArrayLayer(0)
                    .layerCount(image.arrayLayers);

            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.BLITS);
            vkCmdBlitImage(commandBuffer, image.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    image.getId(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, blit, blitFilter);
        }

        image.transitionImageLayout(stack, commandBuffer, sampledLayout);
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.COPY_SETUP, perfStart);
            PerformanceProbe.gpuStop(perfGpu);
        }
    }

}
