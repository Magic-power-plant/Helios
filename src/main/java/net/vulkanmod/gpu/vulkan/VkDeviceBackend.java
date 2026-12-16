package net.vulkanmod.gpu.vulkan;

import net.minecraft.server.packs.resources.ResourceProvider;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.TextureFormat;
import net.vulkanmod.gpu.backend.CommandEncoderBackend;
import net.vulkanmod.gpu.backend.GpuDeviceBackend;
import net.vulkanmod.gpu.backend.ShaderPipelineCache;
import org.jetbrains.annotations.Nullable;

import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.render.texture.ImageUploadHelper;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.texture.ImageUtil;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkBufferMemoryBarrier;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkImageCopy;
import org.lwjgl.vulkan.VkImageFormatProperties;
import org.lwjgl.vulkan.VkDebugUtilsLabelEXT;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.lwjgl.vulkan.EXTDebugUtils.*;
import static org.lwjgl.vulkan.VK10.*;

/**
 * Vulkan backend: records into VulkanMod's current frame, using its Vulkan images, framebuffers and render passes,
 * and the Vulkan pipelines VulkanMod builds from the game's shader programs.
 */
public final class VkDeviceBackend implements GpuDeviceBackend {
    private final ShaderPipelineCache<VkCustomPipeline> customPipelines =
            new ShaderPipelineCache<>(VkCustomPipeline::new, VkCustomPipeline::retire, VkCustomPipeline::close);
    private final List<VkTarget> targets = new ArrayList<>();
    /** The live backend, for wrapped textures (which have none of their own) to drop cached targets. */
    private static VkDeviceBackend current;

    {
        current = this;
    }

    static void onExternalTextureClosed(VkTexture texture) {
        if (current != null && !current.closed) {
            current.onTextureClosed(texture);
        }
    }
    private boolean closed;

    @Override
    public String getBackendName() {
        return "Vulkan";
    }

    @Override
    public net.vulkanmod.gpu.GpuDeviceInfo getDeviceInfo() {
        return readDeviceInfo();
    }

    /** Reads the existing device only: no command encoder, cache, or renderer is created. */
    public static net.vulkanmod.gpu.GpuDeviceInfo readDeviceInfo() {
        var device = DeviceManager.device;
        if (device == null || DeviceManager.deviceProperties == null) {
            throw new IllegalStateException("Vulkan device information is not available before device initialisation");
        }
        var limits = DeviceManager.deviceProperties.limits();
        return new net.vulkanmod.gpu.GpuDeviceInfo("Vulkan", device.vendorIdString, device.deviceName,
                device.vkVersion, device.driverVersion, "Vulkan " + device.vkVersion + ", " + device.vendorIdString,
                "Vulkan GLSL", limits.maxImageDimension2D(), limits.minUniformBufferOffsetAlignment());
    }

    @Override
    public CommandEncoderBackend createCommandEncoder() {
        return (colors, clearColors, depth, clearDepth) -> {
            if (colors.size() > 1) {
                throw new UnsupportedOperationException("Vulkan backend currently supports one colour attachment");
            }
            GpuTextureView color = colors.isEmpty() ? null : colors.get(0);
            java.util.OptionalInt clearColor = clearColors.isEmpty() ? java.util.OptionalInt.empty() : clearColors.get(0);
            return color == null
                    ? new VkRenderPassBackend(this)
                    : new VkRenderPassBackend(this, this.target((VkTexture) color.texture(),
                            depth == null ? null : (VkTexture) depth.texture(), color.baseMipLevel()), clearColor, clearDepth);
        };
    }

    @Override
    public int maxColorAttachments() {
        return 1;
    }

    @Override
    public boolean supportsTexture(TextureFormat format, int usage, int width, int height, int mipLevels) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var properties = VkImageFormatProperties.calloc(stack);
            int result = vkGetPhysicalDeviceImageFormatProperties(DeviceManager.physicalDevice, VkTexture.format(format),
                    VK_IMAGE_TYPE_2D, VK_IMAGE_TILING_OPTIMAL, VkTexture.usage(format, usage), 0, properties);
            return result == VK_SUCCESS && width <= properties.maxExtent().width()
                    && height <= properties.maxExtent().height() && mipLevels <= properties.maxMipLevels();
        }
    }

    @Override
    public GpuTexture createTexture(String label, int usage, TextureFormat format, int width, int height, int mipLevels) {
        return new VkTexture(this, label, usage, format, width, height, mipLevels);
    }

    @Override
    public boolean supportsStorageBuffers() {
        return true;
    }

    @Override
    public boolean supportsIndependentSamplers() {
        return true;
    }

    @Override
    public long storageBufferOffsetAlignment() {
        return DeviceManager.deviceProperties.limits().minStorageBufferOffsetAlignment();
    }

    @Override
    public boolean supportsDebugGroups() {
        return DeviceManager.physicalDevice.getInstance().getCapabilities().VK_EXT_debug_utils;
    }

    @Override
    public Runnable beginDebugGroup(String label) {
        if (!this.supportsDebugGroups() || !Renderer.isRecording()) {
            return () -> {};
        }
        VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
        long submission = Renderer.getInstance().getSubmissionSerial();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var debugLabel = VkDebugUtilsLabelEXT.calloc(stack).sType$Default().pLabelName(stack.UTF8(label));
            vkCmdBeginDebugUtilsLabelEXT(commandBuffer, debugLabel);
        }
        return () -> {
            if (Renderer.isRecording() && Renderer.getCommandBuffer() == commandBuffer
                    && Renderer.getInstance().getSubmissionSerial() == submission) {
                vkCmdEndDebugUtilsLabelEXT(commandBuffer);
            }
        };
    }

    @Override
    public GpuBuffer createBuffer(@Nullable Supplier<String> label, int usage, ByteBuffer data) {
        return (usage & GpuBuffer.USAGE_MAP_READ) != 0
                ? new VkReadbackBuffer(usage, data)
                : new VkGpuBuffer(usage, data);
    }

    @Override
    public void writeToTexture(GpuTexture texture, ByteBuffer pixels, int mipLevel, int x, int y, int width, int height,
                               int rowLength) {
        VkTexture vkTexture = (VkTexture) texture;
        vkTexture.image.uploadSubTextureAsync(mipLevel, width, height, x, y, 0, 0, rowLength, pixels);
        if (vkTexture.external()) {
            // As VTextureSelector's uploads: the owner's image goes back to shader-read before it is sampled.
            net.vulkanmod.render.texture.SpriteUpdateUtil.addTransitionedLayout(vkTexture.image);
        }
        vkTexture.markWritten(mipLevel);
    }

    /**
     * Submits pending uploads and, during a frame, everything recorded so far (as VulkanMod's screenshots do),
     * then copies and waits. The interrupted render target is resumed afterwards.
     */
    @Override
    public void readTexture(GpuTexture source, int mipLevel, int x, int y, int width, int height, ByteBuffer destination) {
        VkTexture src = (VkTexture) source;
        ImageUploadHelper.INSTANCE.submitCommands();
        if (Renderer.isRecording()) {
            VkGlFramebuffer previous = VkGlFramebuffer.getBoundFramebuffer();
            Renderer.Scissor scissor = Renderer.getScissor();
            Renderer.getInstance().flushCmds();
            VkRenderPassBackend.resume(previous);
            Renderer.restoreScissor(scissor);
        }
        ImageUtil.downloadRegion(src.image, mipLevel, x, y, width, height, MemoryUtil.memAddress(destination));
    }

    /**
     * Recorded into the frame between render passes (like VulkanMod's framebuffer blits), so it is ordered with
     * the draws before and after it; the interrupted render target is resumed afterwards.
     */
    @Override
    public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int sourceMipLevel, int destinationMipLevel,
                                     int srcX, int srcY, int dstX, int dstY, int width, int height) {
        VkTexture src = (VkTexture) source;
        VkTexture dst = (VkTexture) destination;
        ImageUploadHelper.INSTANCE.submitCommands();
        if (!Renderer.isRecording()) {
            ImageUtil.copyImage(src.image, dst.image, sourceMipLevel, destinationMipLevel, dstX, dstY, srcX, srcY, width, height);
            dst.markWritten(destinationMipLevel);
            return;
        }
        VkGlFramebuffer previous = VkGlFramebuffer.getBoundFramebuffer();
        Renderer.Scissor scissor = Renderer.getScissor();
        Renderer.getInstance().endRenderPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
            int srcLayout = restingLayout(src, sourceMipLevel);
            int dstLayout = restingLayout(dst, destinationMipLevel);
            src.image.transitionImageLayout(stack, commandBuffer, sourceMipLevel, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            dst.image.transitionImageLayout(stack, commandBuffer, destinationMipLevel, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);

            VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
            region.srcSubresource().aspectMask(src.image.aspect).mipLevel(sourceMipLevel).baseArrayLayer(0).layerCount(1);
            region.srcOffset().set(srcX, srcY, 0);
            region.dstSubresource().aspectMask(dst.image.aspect).mipLevel(destinationMipLevel).baseArrayLayer(0).layerCount(1);
            region.dstOffset().set(dstX, dstY, 0);
            region.extent().set(width, height, 1);
            vkCmdCopyImage(commandBuffer, src.image.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    dst.image.getId(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);

            src.image.transitionImageLayout(stack, commandBuffer, sourceMipLevel, srcLayout);
            dst.image.transitionImageLayout(stack, commandBuffer, destinationMipLevel, dstLayout);
            dst.markWritten(destinationMipLevel);
        } finally {
            VkRenderPassBackend.resume(previous);
            Renderer.restoreScissor(scissor);
        }
    }

    private static int restingLayout(VkTexture texture, int mipLevel) {
        int layout = texture.image.getCurrentLayout(mipLevel);
        return layout == VK_IMAGE_LAYOUT_UNDEFINED ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : layout;
    }

    @Override
    public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable onDone,
                                    Runnable onCancel, int mipLevel, int x, int y, int width, int height) {
        if (!Renderer.isRecording()) {
            throw new IllegalStateException("Texture readback requires an active Vulkan frame");
        }
        VkTexture src = (VkTexture) source;
        VkReadbackBuffer dst = (VkReadbackBuffer) destination;
        ImageUploadHelper.INSTANCE.submitCommands();
        VkGlFramebuffer previous = VkGlFramebuffer.getBoundFramebuffer();
        Renderer.Scissor scissor = Renderer.getScissor();
        Renderer renderer = Renderer.getInstance();
        renderer.endRenderPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
            int previousLayout = restingLayout(src, mipLevel);
            src.image.transitionImageLayout(stack, commandBuffer, mipLevel, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);

            VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
            region.bufferOffset(offset);
            region.imageSubresource().aspectMask(src.image.aspect).mipLevel(mipLevel).baseArrayLayer(0).layerCount(1);
            region.imageOffset().set(x, y, 0);
            region.imageExtent().set(width, height, 1);
            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.IMAGE_READBACKS);
            vkCmdCopyImageToBuffer(commandBuffer, src.image.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    dst.id(), region);
            VkBufferMemoryBarrier.Buffer barrier = VkBufferMemoryBarrier.calloc(1, stack)
                    .sType$Default().srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT).dstAccessMask(VK_ACCESS_HOST_READ_BIT)
                    .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                    .buffer(dst.id()).offset(offset).size((long) width * height * source.format().bytesPerPixel());
            vkCmdPipelineBarrier(commandBuffer, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
                    0, null, barrier, null);

            src.image.transitionImageLayout(stack, commandBuffer, mipLevel, previousLayout);
            MemoryManager.getInstance().addSubmissionOp(renderer.getSubmissionSerial(), () -> {
                try {
                    if (this.closed) {
                        onCancel.run();
                    } else {
                        onDone.run();
                    }
                } finally {
                    dst.releaseIfClosed();
                }
            });
        } finally {
            VkRenderPassBackend.resume(previous);
            Renderer.restoreScissor(scissor);
        }
    }

    @Override
    public void writeToBuffer(GpuBuffer buffer, long offset, ByteBuffer data) {
        if (buffer instanceof VkReadbackBuffer readback) {
            readback.write(offset, data);
        } else {
            ((VkGpuBuffer) buffer).write(offset, data);
        }
    }

    @Nullable
    VkCustomPipeline customPipeline(RenderPipeline pipeline) {
        return this.customPipelines.get(pipeline);
    }

    @Override
    public boolean preparePipeline(RenderPipeline pipeline) {
        return this.customPipelines.get(pipeline) != null;
    }

    @Override
    public void discardPipeline(RenderPipeline pipeline) {
        this.customPipelines.discard(pipeline);
    }

    @Override
    public void reloadShaders(ResourceProvider resources) {
        this.customPipelines.reload(resources);
    }

    @Override
    public void close() {
        this.closed = true;
        this.customPipelines.close();
        this.targets.forEach(VkTarget::close);
        this.targets.clear();
    }

    static @Nullable VkTarget compatibilityTarget(@Nullable VkTexture color, @Nullable VkTexture depth) {
        return current == null || current.closed ? null : current.target(color, depth, 0);
    }

    private VkTarget target(@Nullable VkTexture color, @Nullable VkTexture depth, int level) {
        for (VkTarget target : this.targets) {
            if (target.color == color && target.depth == depth && target.mipLevel == level) {
                return target;
            }
        }
        VkTarget target = new VkTarget(color, depth, level);
        this.targets.add(target);
        return target;
    }

    void onTextureClosed(VkTexture texture) {
        this.targets.removeIf(target -> {
            if (target.uses(texture)) {
                target.close();
                return true;
            }
            return false;
        });
    }
}
