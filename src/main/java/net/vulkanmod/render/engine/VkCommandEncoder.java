package net.vulkanmod.render.engine;

import net.vulkanmod.integration.blaze3d.buffers.GpuBuffer;
import net.vulkanmod.integration.blaze3d.buffers.GpuBufferSlice;
import net.vulkanmod.integration.blaze3d.buffers.GpuFence;
import net.vulkanmod.integration.blaze3d.opengl.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.vulkanmod.integration.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.NativeImage;
import net.vulkanmod.integration.blaze3d.systems.CommandEncoder;
import net.vulkanmod.integration.blaze3d.systems.RenderPass;
import net.vulkanmod.integration.blaze3d.textures.GpuTexture;
import net.vulkanmod.integration.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.vulkanmod.integration.minecraft.util.ARGB;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.interfaces.shader.ExtendedRenderPipeline;
import net.vulkanmod.mixin.texture.image.NativeImageAccessor;
import net.vulkanmod.render.chunk.buffer.UploadManager;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Synchronization;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.memory.buffer.StagingBuffer;
import net.vulkanmod.vulkan.queue.GraphicsQueue;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.UBO;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.texture.VulkanImage;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.util.VUtil;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.*;

@SuppressWarnings("all")
public class VkCommandEncoder implements CommandEncoder {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final VkGpuDevice device;

    @Nullable
    private RenderPipeline lastPipeline;
    private boolean inRenderPass;

    private int framebufferId = VkGlFramebuffer.genInternalFramebufferId();

    protected VkCommandEncoder(VkGpuDevice glDevice) {
        this.device = glDevice;
    }

    @Override
    public RenderPass createRenderPass(Supplier<String> supplier, GpuTextureView gpuTexture, OptionalInt optionalInt) {
        return this.createRenderPass(supplier, gpuTexture, optionalInt, null, OptionalDouble.empty());
    }

    @Override
    public RenderPass createRenderPass(Supplier<String> supplier, GpuTextureView colorTexture, OptionalInt optionalInt, @Nullable GpuTextureView depthTexture, OptionalDouble optionalDouble) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before creating a new one!");
        } else {
            if (optionalDouble.isPresent() && depthTexture == null) {
                LOGGER.warn("Depth clear value was provided but no depth texture is being used");
            }

            if (((VkGpuTexture) colorTexture.texture()).id == Minecraft.getInstance().getMainRenderTarget().getColorTextureId()) {
                Renderer.getInstance().getMainPass().rebindMainTarget();
                // Returning to the swapchain after offscreen title/panorama passes must
                // restore the full main-target viewport/scissor. Otherwise the next GUI
                // pass can render into a stale clipped rectangle and appear black.
                Renderer.resetViewport();
                Renderer.resetScissor();
                GlStateManager._viewport(0, 0, colorTexture.getWidth(0), colorTexture.getHeight(0));

                int j = 0;
                if (optionalInt.isPresent()) {
                    int k = optionalInt.getAsInt();
                    GL11.glClearColor(ARGB.redFloat(k), ARGB.greenFloat(k), ARGB.blueFloat(k), ARGB.alphaFloat(k));
                    j |= 16384;
                }

                if (depthTexture != null && optionalDouble.isPresent()) {
                    GL11.glClearDepth(optionalDouble.getAsDouble());
                    j |= 256;
                }

                if (j != 0) {
                    GlStateManager._disableScissorTest();
                    GlStateManager._depthMask(true);
                    GlStateManager._colorMask(true, true, true, true);
                    GlStateManager._clear(j);
                }

                return new VkRenderPass(this, depthTexture != null);
            }

            if (colorTexture.isClosed()) {
                throw new IllegalStateException("Color texture is closed");
            } else if (depthTexture != null && depthTexture.isClosed()) {
                throw new IllegalStateException("Depth texture is closed");
            } else {
                this.inRenderPass = true;
                GpuTexture depthTexture1 = depthTexture != null ? depthTexture.texture() : null;
                VkFbo fbo = ((VkGpuTexture)colorTexture.texture()).getFbo(depthTexture1);
                fbo.bind();

                int j = 0;
                if (optionalInt.isPresent()) {
                    int k = optionalInt.getAsInt();
                    GL11.glClearColor(ARGB.redFloat(k), ARGB.greenFloat(k), ARGB.blueFloat(k), ARGB.alphaFloat(k));
                    j |= 16384;
                }

                if (depthTexture != null && optionalDouble.isPresent()) {
                    GL11.glClearDepth(optionalDouble.getAsDouble());
                    j |= 256;
                }

                if (j != 0) {
                    GlStateManager._disableScissorTest();
                    GlStateManager._depthMask(true);
                    GlStateManager._colorMask(true, true, true, true);
                    GlStateManager._clear(j);
                }

                GlStateManager._viewport(0, 0, colorTexture.getWidth(0), colorTexture.getHeight(0));
                this.lastPipeline = null;
                return new VkRenderPass(this, depthTexture != null);
            }
        }

    }

    @Override
    public void clearColorTexture(GpuTexture colorAttachment, int clearColor) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before creating a new one!");
        }
        else if (Renderer.isRecording()) {
            if (((VkGpuTexture) colorAttachment).id == Minecraft.getInstance().getMainRenderTarget().getColorTextureId()) {
                Renderer.getInstance().getMainPass().rebindMainTarget();

                VRenderSystem.setClearColor(ARGB.redFloat(clearColor), ARGB.greenFloat(clearColor), ARGB.blueFloat(clearColor), ARGB.alphaFloat(clearColor));
                Renderer.clearAttachments(0x4000);
            }
            else {
                VkGpuTexture vkGpuTexture = (VkGpuTexture) colorAttachment;
                VkGlFramebuffer.bindFramebuffer(GL30.GL_FRAMEBUFFER, framebufferId);
                VkGlFramebuffer.framebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, vkGpuTexture.glId(), 0);

                VkGlFramebuffer.beginRendering(VkGlFramebuffer.getFramebuffer(framebufferId));
                VRenderSystem.setClearColor(ARGB.redFloat(clearColor), ARGB.greenFloat(clearColor), ARGB.blueFloat(clearColor), ARGB.alphaFloat(clearColor));
                Renderer.clearAttachments(0x4000);
                Renderer.getInstance().endRenderPass();

                VkFbo fbo = ((VkGpuTexture)colorAttachment).getFbo(null);

                ((VkGpuTexture) colorAttachment).setClearColor(clearColor);

                Framebuffer boundFramebuffer = Renderer.getInstance().getBoundFramebuffer();
                if (boundFramebuffer != null && boundFramebuffer.getColorAttachment() == ((VkGpuTexture) colorAttachment).getVulkanImage()) {
                    fbo.clearAttachments();
                }
            }
        }
        else {
            GraphicsQueue graphicsQueue = DeviceManager.getGraphicsQueue();
            var commandBuffer = graphicsQueue.getCommandBuffer();
            VkGpuTexture vkGpuTexture = (VkGpuTexture) colorAttachment;

            VkGlFramebuffer glFramebuffer = VkGlFramebuffer.getFramebuffer(this.framebufferId);
            glFramebuffer.setAttachmentTexture(GL30.GL_COLOR_ATTACHMENT0, vkGpuTexture.glId());
            glFramebuffer.create();

            Framebuffer framebuffer = glFramebuffer.getFramebuffer();
            var renderPass = glFramebuffer.getRenderPass();
            try (MemoryStack stack = stackPush()) {
                framebuffer.beginRenderPass(commandBuffer.handle, renderPass, stack);
            }

            VRenderSystem.setClearColor(ARGB.redFloat(clearColor), ARGB.greenFloat(clearColor), ARGB.blueFloat(clearColor), ARGB.alphaFloat(clearColor));
            Renderer.clearAttachments(commandBuffer.handle, 0x4000, 0, 0, framebuffer.getWidth(), framebuffer.getHeight());
            renderPass.endRenderPass(commandBuffer.handle);

            long fence = graphicsQueue.submitCommands(commandBuffer);
            Synchronization.waitFence(fence);
        }
    }

    @Override
    public void clearColorAndDepthTextures(GpuTexture colorAttachment, int clearColor, GpuTexture depthAttachment, double clearDepth) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before creating a new one!");
        }
        else {
            if (((VkGpuTexture) colorAttachment).id == Minecraft.getInstance().getMainRenderTarget().getColorTextureId()) {
                Renderer.getInstance().getMainPass().rebindMainTarget();

                VRenderSystem.clearDepth(clearDepth);
                VRenderSystem.setClearColor(ARGB.redFloat(clearColor), ARGB.greenFloat(clearColor), ARGB.blueFloat(clearColor), ARGB.alphaFloat(clearColor));
                Renderer.clearAttachments(0x4100);
            }
            else {
                VkFbo fbo = ((VkGpuTexture)colorAttachment).getFbo(depthAttachment);

                ((VkGpuTexture) colorAttachment).setClearColor(clearColor);
                ((VkGpuTexture) depthAttachment).setDepthClearValue((float) clearDepth);

                Framebuffer boundFramebuffer = Renderer.getInstance().getBoundFramebuffer();
                if (boundFramebuffer != null && boundFramebuffer.getColorAttachment() == ((VkGpuTexture) colorAttachment).getVulkanImage()
                    && boundFramebuffer.getDepthAttachment() == ((VkGpuTexture) depthAttachment).getVulkanImage())
                {
                    fbo.clearAttachments();
                }
            }
        }
    }

    @Override
    public void clearColorAndDepthTextures(GpuTexture colorAttachment, int clearColor, GpuTexture depthAttachment, double clearDepth, int x0, int y0, int width, int height) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before creating a new one!");
        } else {
            VRenderSystem.clearDepth(clearDepth);
            VRenderSystem.setClearColor(ARGB.redFloat(clearColor), ARGB.greenFloat(clearColor), ARGB.blueFloat(clearColor), ARGB.alphaFloat(clearColor));

            int framebufferHeight = colorAttachment.getHeight(0);
            y0 = framebufferHeight - height - y0;

            Framebuffer boundFramebuffer = Renderer.getInstance().getBoundFramebuffer();
            if (boundFramebuffer != null && boundFramebuffer.getColorAttachment() == ((VkGpuTexture) colorAttachment).getVulkanImage()
                && boundFramebuffer.getDepthAttachment() == ((VkGpuTexture) depthAttachment).getVulkanImage())
            {
                Renderer.clearAttachments(0x4100, x0, y0, width, height);
            }
            else {
                VkGpuTexture colorTexture = (VkGpuTexture) colorAttachment;
                VkGpuTexture depthTexture = (VkGpuTexture) depthAttachment;
                VulkanImage colorImage = colorTexture.getVulkanImage();
                VulkanImage depthImage = depthTexture.getVulkanImage();

                int colorLayout = colorImage.getCurrentLayout();
                int depthLayout = depthImage.getCurrentLayout();

                GraphicsQueue graphicsQueue = DeviceManager.getGraphicsQueue();
                CommandPool.CommandBuffer commandBuffer = graphicsQueue.beginCommands();

                Framebuffer framebuffer = Framebuffer.builder(colorImage, depthImage).build();
                net.vulkanmod.vulkan.framebuffer.RenderPass.Builder builder = net.vulkanmod.vulkan.framebuffer.RenderPass.builder(framebuffer);
                builder.getColorAttachmentInfo()
                       .setLoadOp(VK_ATTACHMENT_LOAD_OP_LOAD)
                       .setFinalLayout(colorLayout);
                builder.getDepthAttachmentInfo()
                       .setOps(VK_ATTACHMENT_LOAD_OP_LOAD, VK_ATTACHMENT_STORE_OP_STORE)
                       .setFinalLayout(depthLayout);

                net.vulkanmod.vulkan.framebuffer.RenderPass renderPass = builder.build();

                try (MemoryStack stack = stackPush()) {
                    framebuffer.beginRenderPass(commandBuffer.handle, renderPass, stack);
                    VRenderSystem.clearDepth(clearDepth);
                    VRenderSystem.setClearColor(ARGB.redFloat(clearColor), ARGB.greenFloat(clearColor), ARGB.blueFloat(clearColor), ARGB.alphaFloat(clearColor));
                    Renderer.clearAttachments(commandBuffer.handle, 0x4100, x0, y0, width, height);
                    renderPass.endRenderPass(commandBuffer.handle);
                } finally {
                    long fence = graphicsQueue.endIfNeeded(commandBuffer);
                    if (fence != VK_NULL_HANDLE) {
                        Synchronization.waitFence(fence);
                        commandBuffer.reset();
                    }

                    framebuffer.cleanUp(false);
                    renderPass.cleanUp();
                }
            }
        }
    }

    @Override
    public void clearDepthTexture(GpuTexture depthAttachment, double clearDepth) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before creating a new one!");
        }
        else {
            Framebuffer boundFramebuffer = Renderer.getInstance().getBoundFramebuffer();
            if (boundFramebuffer != null && boundFramebuffer.getDepthAttachment() == ((VkGpuTexture) depthAttachment).getVulkanImage()) {
                VRenderSystem.clearDepth(clearDepth);
                Renderer.clearAttachments(0x100);
            }
            else {
                ((VkGpuTexture) depthAttachment).setDepthClearValue((float) clearDepth);
            }
        }
    }

    @Override
    public void writeToBuffer(GpuBufferSlice gpuBufferSlice, ByteBuffer byteBuffer) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else {
            VkGpuBuffer vkGpuBuffer = (VkGpuBuffer) gpuBufferSlice.buffer();
            if (vkGpuBuffer.closed) {
                throw new IllegalStateException("Buffer already closed");
            }
            else {
                int size = byteBuffer.remaining();
                if (size + gpuBufferSlice.offset() > vkGpuBuffer.size()) {
                    throw new IllegalArgumentException(
                            "Cannot write more data than this buffer can hold (attempting to write " + size + " bytes at offset " + gpuBufferSlice.offset() + " to " + gpuBufferSlice.length() + " slice size)"
                    );
                } else {
                    int dstOffset = gpuBufferSlice.offset();

                    StagingBuffer stagingBuffer = Vulkan.getStagingBuffer();
                    stagingBuffer.copyBuffer(size, byteBuffer);

                    // A staging rollover can submit and replace the previous transfer buffer.
                    var commandBuffer = Renderer.getInstance().getTransferCb();
                    long srcOffset = stagingBuffer.getOffset();

                    try (MemoryStack stack = MemoryStack.stackPush()) {
                        if (!commandBuffer.isRecording()) {
                            commandBuffer.begin(stack);
                        }

                        VkBufferCopy.Buffer copyRegion = VkBufferCopy.calloc(1, stack);
                        copyRegion.size(size);
                        copyRegion.srcOffset(srcOffset);
                        copyRegion.dstOffset(dstOffset);

                        vkCmdCopyBuffer(commandBuffer.handle, stagingBuffer.getId(), vkGpuBuffer.buffer.getId(), copyRegion);
                    }
                }
            }
        }
    }

    @Override
    public GpuBuffer.MappedView mapBuffer(GpuBuffer gpuBuffer, boolean readable, boolean writable) {
        return this.mapBuffer(gpuBuffer.slice(), readable, writable);
    }

    @Override
    public GpuBuffer.MappedView mapBuffer(GpuBufferSlice gpuBufferSlice, boolean readable, boolean writable) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else {
            VkGpuBuffer gpuBuffer = (VkGpuBuffer)(gpuBufferSlice.buffer());
            if (gpuBuffer.closed) {
                throw new IllegalStateException("Buffer already closed");
            } else if (!readable && !writable) {
                throw new IllegalArgumentException("At least read or write must be true");
            } else if (readable && (gpuBuffer.usage() & 1) == 0) {
                throw new IllegalStateException("Buffer is not readable");
            } else if (writable && (gpuBuffer.usage() & 2) == 0) {
                throw new IllegalStateException("Buffer is not writable");
            } else if (gpuBufferSlice.offset() + gpuBufferSlice.length() > gpuBuffer.size()) {
                throw new IllegalArgumentException(
                        "Cannot map more data than this buffer can hold (attempting to map "
                        + gpuBufferSlice.length()
                        + " bytes at offset "
                        + gpuBufferSlice.offset()
                        + " from "
                        + gpuBuffer.size()
                        + " size buffer)"
                );
            } else {
                int i = 0;
                if (readable) {
                    i |= 1;
                }

                if (writable) {
                    i |= 34;
                }

                ByteBuffer byteBuffer = MemoryUtil.memByteBuffer(gpuBuffer.getBuffer().getDataPtr() + gpuBufferSlice.offset(), gpuBufferSlice.length());
                return new VkGpuBuffer.MappedView(0, byteBuffer);
            }
        }
    }

    public void copyToBuffer(GpuBufferSlice gpuBufferSlice, GpuBufferSlice gpuBufferSlice2) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else {
            VkGpuBuffer vkGpuBuffer = (VkGpuBuffer) gpuBufferSlice.buffer();
            if (vkGpuBuffer.closed) {
                throw new IllegalStateException("Source buffer already closed");
            } else if ((vkGpuBuffer.usage() & GpuBuffer.USAGE_COPY_SRC) == 0) {
                throw new IllegalStateException("Source buffer needs USAGE_COPY_SRC to be a source for a copy");
            } else {
                VkGpuBuffer vkGpuBuffer2 = (VkGpuBuffer) gpuBufferSlice2.buffer();
                if (vkGpuBuffer2.closed) {
                    throw new IllegalStateException("Target buffer already closed");
                } else if ((vkGpuBuffer2.usage() & GpuBuffer.USAGE_COPY_DST) == 0) {
                    throw new IllegalStateException("Target buffer needs USAGE_COPY_DST to be a destination for a copy");
                } else if (gpuBufferSlice.length() != gpuBufferSlice2.length()) {
                    int var6 = gpuBufferSlice.length();
                    throw new IllegalArgumentException("Cannot copy from slice of size " + var6 + " to slice of size " + gpuBufferSlice2.length() + ", they must be equal");
                } else if (gpuBufferSlice.offset() + gpuBufferSlice.length() > vkGpuBuffer.size()) {
                    int var5 = gpuBufferSlice.length();
                    throw new IllegalArgumentException("Cannot copy more data than the source buffer holds (attempting to copy " + var5 + " bytes at offset " + gpuBufferSlice.offset() + " from " + vkGpuBuffer.size() + " size buffer)");
                } else if (gpuBufferSlice2.offset() + gpuBufferSlice2.length() > vkGpuBuffer2.size()) {
                    int var10002 = gpuBufferSlice2.length();
                    throw new IllegalArgumentException("Cannot copy more data than the target buffer can hold (attempting to copy " + var10002 + " bytes at offset " + gpuBufferSlice2.offset() + " to " + vkGpuBuffer2.size() + " size buffer)");
                } else {
                    UploadManager.INSTANCE.copyBuffer(vkGpuBuffer.buffer, gpuBufferSlice.offset(), vkGpuBuffer2.buffer, gpuBufferSlice2.offset(), gpuBufferSlice.length());
                }
            }
        }
    }

    @Override
    public void writeToTexture(GpuTexture gpuTexture, NativeImage nativeImage) {
        int i = gpuTexture.getWidth(0);
        int j = gpuTexture.getHeight(0);
        if (nativeImage.getWidth() != i || nativeImage.getHeight() != j) {
            throw new IllegalArgumentException(
                    "Cannot replace texture of size " + i + "x" + j + " with image of size " + nativeImage.getWidth() + "x" + nativeImage.getHeight()
            );
        } else if (gpuTexture.isClosed()) {
            throw new IllegalStateException("Destination texture is closed");
        } else {
            this.writeToTexture(gpuTexture, nativeImage, 0, 0, 0, 0, i, j, 0, 0);
        }
    }

    @Override
    public void writeToTexture(GpuTexture gpuTexture, NativeImage nativeImage, int level, int arrayLayer, int xOffset, int yOffset, int width, int height, int unpackSkipPixels, int unpackSkipRows) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else if (level >= 0 && level < gpuTexture.getMipLevels()) {
            if (unpackSkipPixels + width > nativeImage.getWidth() || unpackSkipRows + height > nativeImage.getHeight()) {
                throw new IllegalArgumentException(
                        "Copy source ("
                        + nativeImage.getWidth()
                        + "x"
                        + nativeImage.getHeight()
                        + ") is not large enough to read a rectangle of "
                        + width
                        + "x"
                        + height
                        + " from "
                        + unpackSkipPixels
                        + "x"
                        + unpackSkipRows
                );
            } else if (xOffset + width > gpuTexture.getWidth(level) || yOffset + height > gpuTexture.getHeight(level)) {
                throw new IllegalArgumentException(
                        "Dest texture (" + width + "x" + height + ") is not large enough to write a rectangle of " + width + "x" + height + " at " + xOffset + "x" + yOffset + " (at mip level " + level + ")"
                );
            } else if (gpuTexture.isClosed()) {
                throw new IllegalStateException("Destination texture is closed");
            } else {
                VTextureSelector.setActiveTexture(0);
                var glTexture = VkGlTexture.getTexture(((GlTexture) gpuTexture).glId());
//                VTextureSelector.bindTexture(((VkGpuTexture) gpuTexture).getVulkanImage());
                VTextureSelector.bindTexture(glTexture.getVulkanImage());
                VTextureSelector.uploadSubTexture(level, arrayLayer, width, height, xOffset, yOffset, unpackSkipRows, unpackSkipPixels, nativeImage.getWidth(), ((NativeImageAccessor)(Object) nativeImage).getPixels());
            }
        } else {
            throw new IllegalArgumentException("Invalid mipLevel " + level + ", must be >= 0 and < " + gpuTexture.getMipLevels());
        }
    }

    @Override
    public void writeToTexture(GpuTexture gpuTexture, ByteBuffer byteBuffer, NativeImage.Format format, int level, int j, int xOffset, int yOffset, int width, int height) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else if (level >= 0 && level < gpuTexture.getMipLevels()) {
            if (width * height * format.components() > byteBuffer.remaining()) {
                throw new IllegalArgumentException(
                        "Copy would overrun the source buffer (remaining length of " + byteBuffer.remaining() + ", but copy is " + width + "x" + height + " of format " + format + ")"
                );
            } else if (xOffset + width > gpuTexture.getWidth(level) || yOffset + height > gpuTexture.getHeight(level)) {
                throw new IllegalArgumentException(
                        "Dest texture ("
                        + gpuTexture.getWidth(level)
                        + "x"
                        + gpuTexture.getHeight(level)
                        + ") is not large enough to write a rectangle of "
                        + width
                        + "x"
                        + height
                        + " at "
                        + xOffset
                        + "x"
                        + yOffset
                );
            } else if (gpuTexture.isClosed()) {
                throw new IllegalStateException("Destination texture is closed");
            } else if ((gpuTexture.usage() & 1) == 0) {
                throw new IllegalStateException("Color texture must have USAGE_COPY_DST to be a destination for a write");
            } else if (j >= gpuTexture.getDepthOrLayers()) {
                throw new UnsupportedOperationException("Depth or layer is out of range, must be >= 0 and < " + gpuTexture.getDepthOrLayers());
            }
            else {
                GlStateManager._bindTexture(((VkGpuTexture)gpuTexture).id);

                GlStateManager._pixelStore(3314, width);
                GlStateManager._pixelStore(3316, 0);
                GlStateManager._pixelStore(3315, 0);
                GlStateManager._pixelStore(3317, format.components());
                GlStateManager._texSubImage2D(3553, level, xOffset, yOffset, width, height, GlConst.toGl(format), 5121, byteBuffer);
            }
        } else {
            throw new IllegalArgumentException("Invalid mipLevel, must be >= 0 and < " + gpuTexture.getMipLevels());
        }
    }

    @Override
    public void copyTextureToBuffer(GpuTexture gpuTexture, GpuBuffer gpuBuffer, int i, Runnable runnable, int j) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else {
            this.copyTextureToBuffer(gpuTexture, gpuBuffer, i, runnable, j, 0, 0, gpuTexture.getWidth(j), gpuTexture.getHeight(j));
        }
    }

    @Override
    public void copyTextureToBuffer(GpuTexture gpuTexture, GpuBuffer gpuBuffer, int dstOffset, Runnable runnable, int mipLevel, int xOffset, int yOffset, int width, int height) {
        VkGpuBuffer vkGpuBuffer = (VkGpuBuffer) gpuBuffer;
        VkGpuTexture vkGpuTexture = (VkGpuTexture) gpuTexture;

        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else if (mipLevel >= 0 && mipLevel < gpuTexture.getMipLevels()) {
            if (gpuTexture.getWidth(mipLevel) * gpuTexture.getHeight(mipLevel) * vkGpuTexture.getVulkanImage().formatSize + dstOffset > gpuBuffer.size()) {
                throw new IllegalArgumentException(
                        "Buffer of size "
                        + gpuBuffer.size()
                        + " is not large enough to hold "
                        + width
                        + "x"
                        + height
                        + " pixels ("
                        + vkGpuTexture.getVulkanImage().formatSize
                        + " bytes each) starting from offset "
                        + dstOffset
                );
            }
            else if (xOffset + width > gpuTexture.getWidth(mipLevel) || yOffset + height > gpuTexture.getHeight(mipLevel)) {
                throw new IllegalArgumentException(
                        "Copy source texture ("
                        + gpuTexture.getWidth(mipLevel)
                        + "x"
                        + gpuTexture.getHeight(mipLevel)
                        + ") is not large enough to read a rectangle of "
                        + width
                        + "x"
                        + height
                        + " from "
                        + xOffset
                        + ","
                        + yOffset
                );
            } else if (gpuTexture.isClosed()) {
                throw new IllegalStateException("Source texture is closed");
            } else if (gpuBuffer.isClosed()) {
                throw new IllegalStateException("Destination buffer is closed");
            } else {
                ImageUtil.copyImageToBuffer(vkGpuTexture.getVulkanImage(), vkGpuBuffer.getBuffer(), mipLevel, width, height, xOffset, yOffset, dstOffset, width, height);

                runnable.run();
            }
        } else {
            throw new IllegalArgumentException("Invalid mipLevel " + mipLevel + ", must be >= 0 and < " + gpuTexture.getMipLevels());
        }
    }

    @Override
    public void copyTextureToTexture(GpuTexture gpuTexture, GpuTexture gpuTexture2, int mipLevel, int j, int k, int l, int m, int n, int o) {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else if (mipLevel >= 0 && mipLevel < gpuTexture.getMipLevels() && mipLevel < gpuTexture2.getMipLevels()) {
            if (j + n > gpuTexture2.getWidth(mipLevel) || k + o > gpuTexture2.getHeight(mipLevel)) {
                throw new IllegalArgumentException(
                        "Dest texture ("
                        + gpuTexture2.getWidth(mipLevel)
                        + "x"
                        + gpuTexture2.getHeight(mipLevel)
                        + ") is not large enough to write a rectangle of "
                        + n
                        + "x"
                        + o
                        + " at "
                        + j
                        + "x"
                        + k
                );
            } else if (l + n > gpuTexture.getWidth(mipLevel) || m + o > gpuTexture.getHeight(mipLevel)) {
                throw new IllegalArgumentException(
                        "Source texture ("
                        + gpuTexture.getWidth(mipLevel)
                        + "x"
                        + gpuTexture.getHeight(mipLevel)
                        + ") is not large enough to read a rectangle of "
                        + n
                        + "x"
                        + o
                        + " at "
                        + l
                        + "x"
                        + m
                );
            } else if (gpuTexture.isClosed()) {
                throw new IllegalStateException("Source texture is closed");
            } else if (gpuTexture2.isClosed()) {
                throw new IllegalStateException("Destination texture is closed");
            } else {
                VkGpuTexture srcTexture = (VkGpuTexture) gpuTexture;
                VkGpuTexture dstTexture = (VkGpuTexture) gpuTexture2;
                ImageUtil.copyImage(srcTexture.getVulkanImage(), dstTexture.getVulkanImage(), mipLevel, j, k, l, m, n, o);
            }
        } else {
            throw new IllegalArgumentException("Invalid mipLevel " + mipLevel + ", must be >= 0 and < " + gpuTexture.getMipLevels() + " and < " + gpuTexture2.getMipLevels());
        }
    }

    @Override
    public GpuFence createFence() {
        if (this.inRenderPass) {
            throw new IllegalStateException("Close the existing render pass before performing additional commands");
        } else {
            if (Renderer.isRecording()) {
                Renderer.getInstance().flushCmds();
            }

            GraphicsQueue graphicsQueue = DeviceManager.getGraphicsQueue();
            CommandPool.CommandBuffer commandBuffer = graphicsQueue.beginCommands();
            long fence = graphicsQueue.submitCommands(commandBuffer);

            return new GpuFence() {
                private boolean reset;

                private void releaseIfComplete() {
                    if (!this.reset && Synchronization.checkFenceStatus(fence)) {
                        commandBuffer.reset();
                        this.reset = true;
                    }
                }

                @Override
                public void close() {
                    this.awaitCompletion(VUtil.UINT64_MAX);
                }

                @Override
                public void awaitCompletion(long l) {
                    if (this.reset) {
                        return;
                    }

                    long timeout = l < 0L ? VUtil.UINT64_MAX : l;
                    vkWaitForFences(Vulkan.getVkDevice(), fence, true, timeout);
                    this.releaseIfComplete();
                }

                @Override
                public boolean isCompleted() {
                    this.releaseIfComplete();
                    return this.reset;
                }
            };
        }
    }

    @Override
    public void presentTexture(GpuTextureView gpuTexture) {
        throw new UnsupportedOperationException();
    }

    protected <T> void executeDrawMultiple(
            VkRenderPass renderPass,
            Collection<RenderPass.Draw<T>> collection,
            @Nullable GpuBuffer gpuBuffer,
            @Nullable VertexFormat.IndexType indexType,
            Collection<String> collection2,
            T object
    ) {
        if (this.trySetup(renderPass)) {
            if (indexType == null) {
                indexType = VertexFormat.IndexType.SHORT;
            }

            Pipeline pipeline = ExtendedRenderPipeline.of(renderPass.getPipeline()).getPipeline();

            for (RenderPass.Draw<T> draw : collection) {
                VertexFormat.IndexType indexType2 = indexType == null ? VertexFormat.IndexType.SHORT : indexType;
                renderPass.setIndexBuffer(gpuBuffer, indexType2);

                if (VkRenderPass.VALIDATION) {
                    if (renderPass.indexBuffer == null) {
                        throw new IllegalStateException("Missing index buffer");
                    }

                    if (renderPass.indexBuffer.isClosed()) {
                        throw new IllegalStateException("Index buffer has been closed!");
                    }

                    if (renderPass.vertexBuffers[0] == null) {
                        throw new IllegalStateException("Missing vertex buffer at slot 0");
                    }

                    if (renderPass.vertexBuffers[0].isClosed()) {
                        throw new IllegalStateException("Vertex buffer at slot 0 has been closed!");
                    }
                }

                BiConsumer<T, RenderPass.UniformUploader> biConsumer = draw.uniformUploaderConsumer();
                if (biConsumer != null) {
                    biConsumer.accept(object, (string, gpuBufferSlice) -> {
                        EGlProgram glProgram = ExtendedRenderPipeline.of(renderPass.pipeline).getProgram();
                        if (glProgram.getUniform(string) instanceof Uniform.Ubo ubo) {
                            // NOTE: this upload path still needs completion
//                            GL32.glBindBufferRange(35345, blockBinding, ((GlBuffer)gpuBufferSlice.buffer()).handle, (long)gpuBufferSlice.offset(), (long)gpuBufferSlice.length());
                        }
                    });

                    Renderer.getInstance().uploadAndBindUBOs(pipeline);
                }

                this.drawFromBuffers(renderPass, 0, draw.firstIndex(), draw.indexCount(), indexType2, renderPass.pipeline, 1);
            }
        }
    }

    protected void executeDraw(VkRenderPass renderPass, int i, int j, int k, @Nullable VertexFormat.IndexType indexType, int l) {
        if (this.trySetup(renderPass)) {
            if (VkRenderPass.VALIDATION) {
                if (indexType != null) {
                    if (renderPass.indexBuffer == null) {
                        throw new IllegalStateException("Missing index buffer");
                    }

                    if (renderPass.indexBuffer.isClosed()) {
                        throw new IllegalStateException("Index buffer has been closed!");
                    }
                }

                if (renderPass.vertexBuffers[0] == null) {
                    throw new IllegalStateException("Missing vertex buffer at slot 0");
                }

                if (renderPass.vertexBuffers[0].isClosed()) {
                    throw new IllegalStateException("Vertex buffer at slot 0 has been closed!");
                }
            }

            this.drawFromBuffers(renderPass, i, j, k, indexType, renderPass.pipeline, l);
        }
    }

    public void drawFromBuffers(VkRenderPass renderPass, int vertexOffset, int firstIndex, int vertexCount,
                                @Nullable VertexFormat.IndexType indexType, RenderPipeline renderPipeline, int instanceCount)
    {
        if (instanceCount < 1) {
            instanceCount = 1;
        }
        if (vertexOffset < 0) {
            vertexOffset = 0;
        }

        VkCommandBuffer vkCommandBuffer = Renderer.getCommandBuffer();
        VkGpuBuffer vertexBuffer = (VkGpuBuffer)renderPass.vertexBuffers[0];
        try (MemoryStack stack = stackPush()) {
            if (vertexBuffer != null) {
                VK11.vkCmdBindVertexBuffers(vkCommandBuffer, 0, stack.longs(vertexBuffer.buffer.getId()), stack.longs(0));
            }

            if (renderPass.indexBuffer != null) {
                VkGpuBuffer indexBuffer = (VkGpuBuffer)renderPass.indexBuffer;

                int vkIndexType = switch (indexType) {
                    case SHORT -> VK_INDEX_TYPE_UINT16;
                    case INT -> VK_INDEX_TYPE_UINT32;
                };

                VK11.vkCmdBindIndexBuffer(vkCommandBuffer, indexBuffer.buffer.getId(), 0, vkIndexType);
                net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
                { net.vulkanmod.dev.PerformanceProbe.Cpu phase4DrawScope = net.vulkanmod.dev.PerformanceProbe.drawScope(); long commandStart = net.vulkanmod.dev.PerformanceProbe.start(phase4DrawScope);
                try { if (Renderer.isDrawReady()) VK11.vkCmdDrawIndexed(vkCommandBuffer, vertexCount, instanceCount, firstIndex, vertexOffset, 0); }
                finally { net.vulkanmod.dev.PerformanceProbe.stop(phase4DrawScope, commandStart); } }
            }
            else {
                var autoIndexBuffer = Renderer.getDrawer().getAutoIndexBuffer(RenderPipelineCompat.vertexFormatMode(renderPipeline), vertexCount);
                if (autoIndexBuffer != null) {
                    int indexCount = autoIndexBuffer.getIndexCount(vertexCount);
                    VK11.vkCmdBindIndexBuffer(vkCommandBuffer, autoIndexBuffer.getIndexBuffer().getId(), 0, autoIndexBuffer.getIndexBuffer().indexType.value);
                    net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
                    { net.vulkanmod.dev.PerformanceProbe.Cpu phase4DrawScope = net.vulkanmod.dev.PerformanceProbe.drawScope(); long commandStart = net.vulkanmod.dev.PerformanceProbe.start(phase4DrawScope);
                    try { if (Renderer.isDrawReady()) VK11.vkCmdDrawIndexed(vkCommandBuffer, indexCount, instanceCount, firstIndex, vertexOffset, 0); }
                    finally { net.vulkanmod.dev.PerformanceProbe.stop(phase4DrawScope, commandStart); } }
                }
                else {
                    net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DRAWS);
                    { net.vulkanmod.dev.PerformanceProbe.Cpu phase4DrawScope = net.vulkanmod.dev.PerformanceProbe.drawScope(); long commandStart = net.vulkanmod.dev.PerformanceProbe.start(phase4DrawScope);
                    try { if (Renderer.isDrawReady()) VK11.vkCmdDraw(vkCommandBuffer, vertexCount, instanceCount, vertexOffset, 0); }
                    finally { net.vulkanmod.dev.PerformanceProbe.stop(phase4DrawScope, commandStart); } }
                }
            }
        }
    }

    public boolean trySetup(VkRenderPass renderPass) {
        if (VkRenderPass.VALIDATION) {
            if (renderPass.pipeline == null) {
                throw new IllegalStateException("Can't draw without a render pipeline");
            }

            for (Object uniformDescription : RenderPipelineCompat.uniforms(renderPass.pipeline)) {
                String uniformName = describeUniform(uniformDescription, "name");
                if (uniformName == null) {
                    continue;
                }

                Object object = renderPass.uniforms.get(uniformName);
                if (object == null && !GlProgram.BUILT_IN_UNIFORMS.contains(uniformName)) {
                    throw new IllegalStateException("Missing uniform " + uniformName);
                }
            }

        }

        applyPipelineState(renderPass.pipeline);
        setupUniforms(renderPass);

        if (renderPass.isScissorEnabled()) {
            GlStateManager._enableScissorTest();
            GlStateManager._scissorBox(
                    renderPass.getScissorX(), renderPass.getScissorY(), renderPass.getScissorWidth(), renderPass.getScissorHeight()
            );
        } else {
            GlStateManager._disableScissorTest();
        }

        return bindPipeline(renderPass.pipeline);
    }

    public void setupUniforms(VkRenderPass renderPass) {
        RenderPipeline renderPipeline = renderPass.pipeline;
        EGlProgram glProgram = ExtendedRenderPipeline.of(renderPass.pipeline).getProgram();
        Pipeline pipeline = ExtendedRenderPipeline.of(renderPass.pipeline).getPipeline();

        for (UBO ubo : pipeline.getBuffers()) {
            String uniformName = ubo.name;
            Uniform uniform = glProgram.getUniform(uniformName);

            GpuBufferSlice gpuBufferSlice = renderPass.uniforms.get(uniformName);

            // In case uniform buffer is not set, fallback to global buffer
            if (gpuBufferSlice == null) {
                ubo.setUseGlobalBuffer(true);
                ubo.setUpdate(true);
                continue;
            }

            VkGpuBuffer gpuBuffer = (VkGpuBuffer) gpuBufferSlice.buffer();

            assert ubo != null;
            ubo.setUseGlobalBuffer(false);
            ubo.getBufferSlice().set(gpuBuffer.buffer, gpuBufferSlice.offset(), gpuBufferSlice.length());
        }

        for (ImageDescriptor imageDescriptor : pipeline.getImageDescriptors()) {
            String uniformName = imageDescriptor.name;
            int samplerIndex = imageDescriptor.imageIdx;

            VkTextureView textureView = (VkTextureView) renderPass.samplers.get(uniformName);
            if (textureView == null) {
                continue;
            }

            VkGpuTexture gpuTexture = textureView.texture();
            if (gpuTexture.isClosed()) {
                continue;
            }

            // Keep the Vulkan descriptor source in sync with compat render-pass sampler bindings.
            // GL-style texture binds alone are not enough because descriptor sets resolve images
            // from VTextureSelector when uploadAndBindUBOs() updates descriptors.
            VTextureSelector.bindTexture(samplerIndex, gpuTexture.getVulkanImage());

            GlStateManager._activeTexture(33984 + samplerIndex);
            GlStateManager._bindTexture(gpuTexture.id);

            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, 33084, textureView.baseMipLevel());
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, 33085, textureView.baseMipLevel() + textureView.mipLevels() - 1);
            gpuTexture.flushModeChanges();
        }

    }

    public boolean bindPipeline(RenderPipeline renderPipeline) {
        Pipeline pipeline = ExtendedRenderPipeline.of(renderPipeline).getPipeline();

        if (pipeline == null) {
            return false;
        }

        Renderer renderer = Renderer.getInstance();
        renderer.bindGraphicsPipeline((GraphicsPipeline) pipeline);
//        VTextureSelector.bindShaderTextures(pipeline);

        renderer.uploadAndBindUBOs(pipeline);

        return true;
    }

    public void applyPipelineState(RenderPipeline renderPipeline) {
        if (this.lastPipeline != renderPipeline) {
            this.lastPipeline = renderPipeline;
            DepthTestFunction depthTestFunction = RenderPipelineCompat.depthTestFunction(renderPipeline);
            if (depthTestFunction != DepthTestFunction.NO_DEPTH_TEST) {
                GlStateManager._enableDepthTest();
                GlStateManager._depthFunc(GlConst.toGl(depthTestFunction));
            } else {
                GlStateManager._disableDepthTest();
            }

            if (RenderPipelineCompat.cull(renderPipeline)) {
                GlStateManager._enableCull();
            } else {
                GlStateManager._disableCull();
            }

            var blendFunction = RenderPipelineCompat.blendFunction(renderPipeline);
            if (blendFunction.isPresent()) {
                GlStateManager._enableBlend();
                var blend = blendFunction.get();
                GlStateManager._blendFuncSeparate(
                        GlConst.toGl(blend.sourceColor()),
                        GlConst.toGl(blend.destColor()),
                        GlConst.toGl(blend.sourceAlpha()),
                        GlConst.toGl(blend.destAlpha())
                );
            } else {
                GlStateManager._disableBlend();
            }

            Object polygonMode = RenderPipelineCompat.polygonMode(renderPipeline);
            GlStateManager._polygonMode(1032, polygonMode != null ? GlConst.toGl(polygonMode) : GL11.GL_FILL);
            GlStateManager._depthMask(RenderPipelineCompat.writeDepth(renderPipeline));
            GlStateManager._colorMask(RenderPipelineCompat.writeColor(renderPipeline), RenderPipelineCompat.writeColor(renderPipeline), RenderPipelineCompat.writeColor(renderPipeline), RenderPipelineCompat.writeAlpha(renderPipeline));
            if (RenderPipelineCompat.depthBiasConstant(renderPipeline) == 0.0F && RenderPipelineCompat.depthBiasScaleFactor(renderPipeline) == 0.0F) {
                GlStateManager._disablePolygonOffset();
            } else {
                GlStateManager._polygonOffset(RenderPipelineCompat.depthBiasScaleFactor(renderPipeline), RenderPipelineCompat.depthBiasConstant(renderPipeline));
                GlStateManager._enablePolygonOffset();
            }

            switch (RenderPipelineCompat.colorLogic(renderPipeline)) {
                case "OR_REVERSE" -> {
                    GlStateManager._enableColorLogicOp();
                    GlStateManager._logicOp(5387);
                }
                default -> GlStateManager._disableColorLogicOp();
            }

            VRenderSystem.setPrimitiveTopologyGL(GlConst.toGl(RenderPipelineCompat.vertexFormatMode(renderPipeline)));
        }
    }

    private static String describeUniform(Object description, String methodName) {
        try {
            return String.valueOf(description.getClass().getMethod(methodName).invoke(description));
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    public void finishRenderPass() {
        this.inRenderPass = false;
    }

    protected VkGpuDevice getDevice() {
        return this.device;
    }
}

