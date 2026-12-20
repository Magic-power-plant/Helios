package net.vulkanmod.gpu.vulkan;

import net.minecraft.server.packs.resources.ResourceProvider;
import net.vulkanmod.gpu.ComputeDispatch;
import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.CommandEncoder;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.TextureFormat;
import net.vulkanmod.gpu.backend.CommandEncoderBackend;
import net.vulkanmod.gpu.backend.ComputeShaderPipelineCache;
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
    private final ComputeShaderPipelineCache<VkComputeProgram> computePrograms =
            new ComputeShaderPipelineCache<>(VkComputeProgram::new, VkComputeProgram::retire, VkComputeProgram::close);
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
        return new CommandEncoderBackend() {
            @Override
            public net.vulkanmod.gpu.backend.RenderPassBackend createRenderPass(List<GpuTextureView> colorTextures,
                    List<java.util.OptionalInt> clearColors, @Nullable GpuTextureView depthTexture,
                    java.util.OptionalDouble clearDepth) {
                return this.createRenderPassWithFloatColors(colorTextures,
                        CommandEncoderBackend.toFloatClears(clearColors), depthTexture, clearDepth);
            }

            @Override
            public net.vulkanmod.gpu.backend.RenderPassBackend createRenderPassWithFloatColors(List<GpuTextureView> colorTextures,
                    List<java.util.Optional<CommandEncoder.ClearColor>> clearColors, @Nullable GpuTextureView depthTexture,
                    java.util.OptionalDouble clearDepth) {
                return colorTextures.isEmpty() && depthTexture == null
                        ? new VkRenderPassBackend(VkDeviceBackend.this)
                        : new VkRenderPassBackend(VkDeviceBackend.this,
                                VkDeviceBackend.this.target(colorTextures.stream().map(view -> (VkTexture) view.texture()).toList(),
                                        depthTexture == null ? null : (VkTexture) depthTexture.texture(),
                                        colorTextures.isEmpty() ? depthTexture.baseMipLevel() : colorTextures.get(0).baseMipLevel(),
                                        clearColors, clearDepth.isPresent()), clearDepth);
            }

            @Override
            public void dispatch(ComputeDispatch dispatch) {
                VkComputeProgram program = VkDeviceBackend.this.computeProgram(dispatch.pipeline());
                if (program == null) {
                    throw new IllegalStateException("Compute pipeline " + dispatch.pipeline().location()
                            + " is unavailable; call prepareComputePipeline before dispatching");
                }
                program.dispatch(dispatch);
            }

            @Override
            public void generateMipmaps(GpuTexture texture) {
                VkTexture vkTexture = (VkTexture) texture;
                if (!ImageUtil.canGenerateMipmaps(vkTexture.image)) {
                    throw new UnsupportedOperationException("Vulkan cannot generate mipmaps for " + texture.label());
                }
                if (!Renderer.isRecording()) {
                    ImageUtil.generateMipmaps(vkTexture.image);
                    for (int level = 0; level < texture.mipLevels(); level++) vkTexture.markWritten(level);
                    return;
                }
                ImageUploadHelper.INSTANCE.submitCommands();
                boolean recorded = Renderer.getInstance().tryRecordTransfer(commandBuffer -> {
                    try (MemoryStack stack = MemoryStack.stackPush()) {
                        ImageUtil.generateMipmapsCmd(stack, commandBuffer, vkTexture.image);
                    }
                });
                if (!recorded) {
                    throw new IllegalStateException("Could not safely record mipmap generation for " + texture.label());
                }
                for (int level = 0; level < texture.mipLevels(); level++) vkTexture.markWritten(level);
            }

            @Override
            public void resolveTexture(GpuTexture source, GpuTexture destination) {
                VkTexture src = (VkTexture) source;
                VkTexture dst = (VkTexture) destination;
                ImageUploadHelper.INSTANCE.submitCommands();
                if (!Renderer.isRecording()) {
                    try (MemoryStack stack = MemoryStack.stackPush()) {
                        var commands = DeviceManager.getGraphicsQueue().beginCommands();
                        resolveImage(stack, commands.getHandle(), src, dst);
                        DeviceManager.getGraphicsQueue().submitAndWait(commands);
                    }
                    dst.markWritten(0);
                    return;
                }
                boolean recorded = Renderer.getInstance().tryRecordTransfer(commandBuffer -> {
                    try (MemoryStack stack = MemoryStack.stackPush()) {
                        resolveImage(stack, commandBuffer, src, dst);
                    }
                });
                if (!recorded) {
                    throw new IllegalStateException("Could not safely record multisample resolve for " + source.label());
                }
                dst.markWritten(0);
            }
        };
    }

    private static void resolveImage(MemoryStack stack, VkCommandBuffer commandBuffer, VkTexture src, VkTexture dst) {
        int srcLayout = restingLayout(src, 0);
        int dstLayout = restingLayout(dst, 0);
        src.image.transitionImageLayout(stack, commandBuffer, 0, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
        dst.image.transitionImageLayout(stack, commandBuffer, 0, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
        org.lwjgl.vulkan.VkImageResolve.Buffer resolve = org.lwjgl.vulkan.VkImageResolve.calloc(1, stack);
        resolve.srcSubresource().aspectMask(src.image.aspect).mipLevel(0).baseArrayLayer(0).layerCount(1);
        resolve.dstSubresource().aspectMask(dst.image.aspect).mipLevel(0).baseArrayLayer(0).layerCount(1);
        resolve.extent().set(src.width(), src.height(), 1);
        vkCmdResolveImage(commandBuffer, src.image.getId(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                dst.image.getId(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, resolve);
        src.image.transitionImageLayout(stack, commandBuffer, 0, srcLayout);
        dst.image.transitionImageLayout(stack, commandBuffer, 0, dstLayout);
    }

    @Override
    public int maxColorAttachments() {
        return DeviceManager.deviceProperties == null ? 1
                : Math.max(1, DeviceManager.deviceProperties.limits().maxColorAttachments());
    }

    @Override
    public boolean supportsTexture(TextureFormat format, int usage, int width, int height, int mipLevels) {
        return supportsTexture(format, usage, width, height, mipLevels, 1);
    }

    @Override
    public boolean supportsTexture(TextureFormat format, int usage, int width, int height, int mipLevels,
                                   int sampleCount) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var properties = VkImageFormatProperties.calloc(stack);
            int result = vkGetPhysicalDeviceImageFormatProperties(DeviceManager.physicalDevice, VkTexture.format(format),
                    VK_IMAGE_TYPE_2D, VK_IMAGE_TILING_OPTIMAL, VkTexture.usage(format, usage), sampleCount, properties);
            return result == VK_SUCCESS && width <= properties.maxExtent().width()
                    && height <= properties.maxExtent().height() && mipLevels <= properties.maxMipLevels()
                    && (properties.sampleCounts() & sampleCount) != 0;
        }
    }

    @Override
    public GpuTexture createTexture(String label, int usage, TextureFormat format, int width, int height, int mipLevels) {
        return createTexture(label, usage, format, width, height, mipLevels, 1);
    }

    @Override
    public GpuTexture createTexture(String label, int usage, TextureFormat format, int width, int height,
                                    int mipLevels, int sampleCount) {
        return new VkTexture(this, label, usage, format, width, height, mipLevels, sampleCount);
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

    @Nullable
    VkComputeProgram computeProgram(ComputePipeline pipeline) {
        return this.computePrograms.get(pipeline);
    }

    @Override
    public boolean prepareComputePipeline(ComputePipeline pipeline) {
        return this.computeProgram(pipeline) != null;
    }

    @Override
    public void discardComputePipeline(ComputePipeline pipeline) {
        this.computePrograms.discard(pipeline);
    }

    @Override
    public void reloadShaders(ResourceProvider resources) {
        this.customPipelines.reload(resources);
        this.computePrograms.reload(resources);
    }

    @Override
    public void close() {
        this.closed = true;
        this.customPipelines.close();
        this.computePrograms.close();
        this.targets.forEach(VkTarget::close);
        this.targets.clear();
    }

    static @Nullable VkTarget compatibilityTarget(@Nullable VkTexture color, @Nullable VkTexture depth) {
        return current == null || current.closed ? null
                : current.target(color == null ? List.of() : List.of(color), depth, 0,
                        color == null ? List.of()
                                : CommandEncoderBackend.toFloatClears(List.of(java.util.OptionalInt.empty())), false);
    }

    private VkTarget target(List<VkTexture> colors, @Nullable VkTexture depth, int level,
                            List<java.util.Optional<CommandEncoder.ClearColor>> clearColors, boolean clearDepth) {
        for (VkTarget target : this.targets) {
            if (target.matches(colors, depth, level, clearColors, clearDepth)) {
                return target;
            }
        }
        VkTarget target = new VkTarget(colors, depth, level, clearColors, clearDepth);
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
