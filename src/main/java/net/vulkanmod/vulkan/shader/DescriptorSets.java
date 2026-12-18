package net.vulkanmod.vulkan.shader;

import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.Initializer;
import net.vulkanmod.integration.opengl.GlDrawStateVersion;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.memory.buffer.BufferSlice;
import net.vulkanmod.vulkan.memory.buffer.UniformBuffer;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.StorageBufferDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.TexelBufferDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.UBO;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK10.vkDestroyDescriptorPool;

public class DescriptorSets {
    private static final boolean DEBUG_DESCRIPTOR_IMAGES = Boolean.getBoolean("vulkanmod.devDescriptorImages");
    private static final VkDevice DEVICE = Vulkan.getVkDevice();
    private static final boolean TERRAIN_UPLOAD_REUSE = Boolean.parseBoolean(System.getProperty("vulkanmod.performance.terrainUploadReuse", "true"));
    private static final boolean VERIFY_TERRAIN_UPLOAD = Boolean.getBoolean("vulkanmod.devMode")
            && Boolean.getBoolean("vulkanmod.performance.verifyUniformScope");

    private final Pipeline pipeline;
    private int poolSize = 10;
    private long descriptorPool = VK_NULL_HANDLE;
    private long[] sets;
    private long currentSet;
    private long writeVersion;
    private int currentIdx = -1;
    private boolean retiredTerrainSet;
    private boolean primaryViews;
    private long imageStorageVersion;

    private final long[] boundUBs;
    private final long[] boundStorageBuffers;
    private final long[] boundStorageOffsets;
    private final long[] boundStorageRanges;
    private final long[] boundTexelViews;
    private final ImageDescriptor.State[] boundTextures;
    private final IntBuffer dynamicOffsets;

    DescriptorSets(Pipeline pipeline) {
        this.pipeline = pipeline;
        this.boundTextures = new ImageDescriptor.State[pipeline.imageDescriptors.size()];
        this.dynamicOffsets = MemoryUtil.memAllocInt(pipeline.buffers.size());
        this.boundUBs = new long[pipeline.buffers.size()];
        this.boundStorageBuffers = new long[pipeline.getStorageBuffers().size()];
        this.boundStorageOffsets = new long[pipeline.getStorageBuffers().size()];
        this.boundStorageRanges = new long[pipeline.getStorageBuffers().size()];
        this.boundTexelViews = new long[pipeline.getTexelBuffers().size()];

        Arrays.setAll(boundTextures, i -> new ImageDescriptor.State(0, 0));
        ImageDescriptor.normalizeAliasedStorageLayouts(pipeline.imageDescriptors);

        try (MemoryStack stack = stackPush()) {
            this.createDescriptorPool(stack);
            this.createDescriptorSets(stack);
        } catch (RuntimeException | Error failure) {
            cleanUp();
            throw failure;
        }
    }

    public void bindSets(VkCommandBuffer commandBuffer, UniformBuffer uniformBuffer, int bindPoint) {
        bindSets(commandBuffer, uniformBuffer, bindPoint, null);
    }

    public void bindSets(VkCommandBuffer commandBuffer, UniformBuffer uniformBuffer, int bindPoint,
                         Framebuffer intendedFramebuffer) {
        String previousProgram = PerformanceProbe.enterBindingProgram(pipeline.name);
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.DESCRIPTORS);
        try (MemoryStack stack = stackPush()) {
            this.updateUniforms(uniformBuffer);
            this.updateDescriptorSet(stack, uniformBuffer, intendedFramebuffer, commandBuffer);

            PerformanceProbe.descriptorState(currentSet);
            PerformanceProbe.descriptorCensus(pipeline);
            Renderer renderer = Renderer.getInstance();
            DescriptorBindCache cache = renderer != null && bindPoint == VK_PIPELINE_BIND_POINT_GRAPHICS
                    ? renderer.graphicsDescriptors(commandBuffer) : null;
            long drawVersion = cache == null ? 0L : VRenderSystem.getCompatState().drawStateVersion();
            if (cache != null && cache.matches(this, pipeline.pipelineLayout, currentSet, writeVersion,
                    drawVersion, dynamicOffsets)) {
                PerformanceProbe.count(PerformanceProbe.Count.DESCRIPTOR_BINDS_SKIPPED);
                return;
            }
            PerformanceProbe.count(PerformanceProbe.Count.DESCRIPTOR_BINDS);
            long bindStart = PerformanceProbe.start(PerformanceProbe.Cpu.DESCRIPTOR_BIND);
            if (net.vulkanmod.dev.Phase4Commands.ENABLED) {
                net.vulkanmod.dev.Phase4Commands.vkCmdBindDescriptorSets(commandBuffer, bindPoint,
                        pipeline.pipelineLayout, 0, stack.longs(currentSet), dynamicOffsets);
            } else {
                vkCmdBindDescriptorSets(commandBuffer, bindPoint, pipeline.pipelineLayout,
                        0, stack.longs(currentSet), dynamicOffsets);
            }
            PerformanceProbe.stop(PerformanceProbe.Cpu.DESCRIPTOR_BIND, bindStart);
            if (cache != null) {
                cache.record(this, pipeline.pipelineLayout, currentSet, writeVersion, drawVersion, dynamicOffsets);
            }
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.DESCRIPTORS, perfStart);
            PerformanceProbe.leaveBindingProgram(previousProgram);
        }
    }

    private void updateUniforms(UniformBuffer globalUB) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.UNIFORMS);
        try {

        var buffers = pipeline.getBuffers();
        for (int i = 0; i < buffers.size(); i++) {
            UBO ubo = buffers.get(i);
            // Prevent NPE in case UBO has no bound buffer slice
            if (ubo.getBufferSlice().getBuffer() == null) {
                ubo.setUseGlobalBuffer(true);
                ubo.setUpdate(true);
            }

            boolean useOwnUB = !ubo.useGlobalBuffer();

            int offset;
            if (useOwnUB) {
                BufferSlice bufferSlice = ubo.getBufferSlice();
                offset = bufferSlice.getOffset();
            }
            else if (TERRAIN_UPLOAD_REUSE && ubo.shouldUpdate() && ubo.reuseTerrainUpload(globalUB)) {
                offset = ubo.uploadedOffset();
                if (VERIFY_TERRAIN_UPLOAD) {
                    try (MemoryStack verification = stackPush()) {
                        var actual = verification.malloc(ubo.getSize());
                        long previous = globalUB.getPointer() - globalUB.getUsedBytes() + offset;
                        MemoryUtil.memCopy(previous, MemoryUtil.memAddress(actual), ubo.getSize());
                        ubo.update(MemoryUtil.memAddress(actual));
                        if (actual.mismatch(MemoryUtil.memByteBuffer(previous, ubo.getSize())) != -1)
                            throw new IllegalStateException("Uniform cache parity: complete UBO " + pipeline.name + "/" + ubo.name);
                    }
                }
                ubo.getBufferSlice().set(globalUB, offset, UniformBuffer.getAlignedSize(ubo.getSize()));
                PerformanceProbe.count(PerformanceProbe.Count.UNIFORM_UPLOADS_SKIPPED);
                PerformanceProbe.count(PerformanceProbe.Count.UNIFORM_BYTES_SKIPPED, ubo.getSize());
            }
            else {
                offset = (int) globalUB.getUsedBytes();
                int alignedSize = UniformBuffer.getAlignedSize(ubo.getSize());
                globalUB.checkCapacity(alignedSize);

                if (ubo.shouldUpdate()) {
                    PerformanceProbe.count(PerformanceProbe.Count.UNIFORM_UPLOADS);
                    PerformanceProbe.count(PerformanceProbe.Count.UNIFORM_BYTES, ubo.getSize());
                    long evaluationStart = PerformanceProbe.start(PerformanceProbe.Cpu.UNIFORM_EVALUATION);
                    try { ubo.update(globalUB.getPointer()); net.vulkanmod.dev.Phase4Uniforms.observe(pipeline.name, ubo, globalUB.getPointer()); }
                    finally { PerformanceProbe.stop(PerformanceProbe.Cpu.UNIFORM_EVALUATION, evaluationStart); }
                }
                globalUB.updateOffset(alignedSize);

                BufferSlice bufferSlice = ubo.getBufferSlice();
                bufferSlice.set(globalUB, offset, alignedSize);
                if (TERRAIN_UPLOAD_REUSE && ubo.shouldUpdate()) ubo.recordTerrainUpload(globalUB, offset);
            }

            this.dynamicOffsets.put(i, offset);
        }
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.UNIFORMS, perfStart);
        }
    }

    private boolean needsUpdate(UniformBuffer uniformBuffer, Framebuffer intendedFramebuffer) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.DESCRIPTOR_CHECK);
        try {

        // A retired, image-only terrain set can survive a swapchain image change.
        // Resolve both textures again against the new attachments (including feedback).
        if (retiredTerrainSet) {
            if (imageStorageVersion != GlDrawStateVersion.attachmentStorageVersion()) return true;
        } else if (currentIdx == -1 || !boundFramebufferContext.matches(intendedFramebuffer)) {
            return true;
        }

        for (int j = 0; j < pipeline.imageDescriptors.size(); ++j) {
            ImageDescriptor imageDescriptor = pipeline.imageDescriptors.get(j);
            if (retiredTerrainSet && imageDescriptor.getSampledView() != null) return true;
            DescriptorImageBinding binding = resolveImageBinding(imageDescriptor, intendedFramebuffer);

            if (!this.boundTextures[j].isCurrentState(binding.view(), binding.sampler(),
                    binding.layout(), binding.writeDescriptor())) {
                return true;
            }
        }

        for (int j = 0; j < pipeline.buffers.size(); ++j) {
            UBO ubo = pipeline.buffers.get(j);
            Buffer uniformBufferI = ubo.getBufferSlice().getBuffer();


            if (uniformBufferI == null)
                uniformBufferI = uniformBuffer;

            if (this.boundUBs[j] != uniformBufferI.getId()) {
                return true;
            }
        }

        for (int j = 0; j < pipeline.getStorageBuffers().size(); ++j) {
            StorageBufferDescriptor storageBuffer = pipeline.getStorageBuffers().get(j);
            long currentBufferId = storageBuffer.getBuffer().getId();
            if (this.boundStorageBuffers[j] != currentBufferId
                    || this.boundStorageOffsets[j] != storageBuffer.getOffset()
                    || this.boundStorageRanges[j] != storageBuffer.getRange()) {
                Initializer.LOGGER.debug("VULKANMOD_STORAGE_DESCRIPTOR_REFRESH pipeline={} binding={} oldBuffer={} newBuffer={} range={}",
                        pipeline.name, storageBuffer.getBinding(), this.boundStorageBuffers[j], currentBufferId,
                        storageBuffer.getBuffer().getBufferSize());
                return true;
            }
        }

        for (int j = 0; j < pipeline.getTexelBuffers().size(); ++j) {
            if (this.boundTexelViews[j] != pipeline.getTexelBuffers().get(j).getView()) {
                return true;
            }
        }

        return false;
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.DESCRIPTOR_CHECK, perfStart);
        }
    }

    private void checkPoolSize(MemoryStack stack) {
        if (this.currentIdx >= this.poolSize) {
            this.poolSize *= 2;

            this.createDescriptorPool(stack);
            this.createDescriptorSets(stack);
            this.currentIdx = 0;
        }
    }

    private final FramebufferContext boundFramebufferContext = new FramebufferContext();

    /** Private snapshot of the last successful write. The framebuffer's own image list can change. */
    private static final class FramebufferContext {
        private Framebuffer framebuffer;
        private int level;
        private int count;
        private VulkanImage[] attachments = new VulkanImage[3];
        private long[] imageIds = new long[3];
        private boolean valid;

        private void capture(Framebuffer framebuffer) {
            int colors = framebuffer == null ? 0 : framebuffer.getColorAttachmentCount();
            int required = framebuffer == null ? 0 : colors + 2;
            if (required > attachments.length) {
                attachments = new VulkanImage[required];
                imageIds = new long[required];
            } else if (required < count) {
                Arrays.fill(attachments, required, count, null);
            }
            this.framebuffer = framebuffer;
            this.level = framebuffer != null ? framebuffer.getLevel() : 0;
            count = required;
            if (framebuffer != null) {
                for (int i = 0; i < colors; i++) attachments[i] = framebuffer.getColorAttachment(i);
                attachments[colors] = framebuffer.getDepthAttachment();
                attachments[colors + 1] = framebuffer.getStencilAttachment();
            }
            for (int i = 0; i < count; i++) {
                imageIds[i] = attachments[i] != null ? attachments[i].getId() : VK_NULL_HANDLE;
            }
            valid = true;
        }

        private boolean matches(Framebuffer framebuffer) {
            if (!valid || this.framebuffer != framebuffer) {
                return false;
            }
            if (framebuffer == null) {
                return true;
            }
            int colorCount = framebuffer.getColorAttachmentCount();
            if (level != framebuffer.getLevel() || count != colorCount + 2) {
                return false;
            }
            for (int i = 0; i < colorCount; i++) {
                if (!matchesAttachment(i, framebuffer.getColorAttachment(i))) {
                    return false;
                }
            }
            return matchesAttachment(colorCount, framebuffer.getDepthAttachment())
                    && matchesAttachment(colorCount + 1, framebuffer.getStencilAttachment());
        }

        private boolean matchesAttachment(int index, VulkanImage image) {
            return attachments[index] == image
                    && imageIds[index] == (image != null ? image.getId() : VK_NULL_HANDLE);
        }
    }

    private void updateDescriptorSet(MemoryStack stack, UniformBuffer uniformBuffer, Framebuffer intendedFramebuffer,
                                     VkCommandBuffer commandBuffer) {

        // Check if update is needed
        if (!needsUpdate(uniformBuffer, intendedFramebuffer)) {
            if (retiredTerrainSet) {
                currentIdx = 0;
                retiredTerrainSet = false;
                boundFramebufferContext.capture(intendedFramebuffer);
            }
            return;
        }

        long prepareStart = PerformanceProbe.start(PerformanceProbe.Cpu.DESCRIPTOR_PREPARE);
        retiredTerrainSet = false;
        primaryViews = true;
        boundFramebufferContext.valid = false;
        this.currentIdx++;

        // Check pool size
        checkPoolSize(stack);

        this.currentSet = this.sets[this.currentIdx];

        long phase4Writes = PerformanceProbe.start(PerformanceProbe.Cpu.DESCRIPTOR_WRITES_ALLOC);
        VkWriteDescriptorSet.Buffer descriptorWrites = VkWriteDescriptorSet.calloc(
                pipeline.buffers.size() + pipeline.imageDescriptors.size() + pipeline.getStorageBuffers().size()
                        + pipeline.getTexelBuffers().size(), stack);
        PerformanceProbe.stop(PerformanceProbe.Cpu.DESCRIPTOR_WRITES_ALLOC, phase4Writes);
        long phase4Buffers = PerformanceProbe.start(PerformanceProbe.Cpu.DESCRIPTOR_BUFFER_INFO);

        // NOTE: UBO updates here may be avoidable on every call
        int i = 0;
        var buffers = pipeline.getBuffers();
        for (; i < buffers.size(); i++) {
            UBO ubo = buffers.get(i);
            Buffer ub = ubo.getBufferSlice().getBuffer();
            boundUBs[i] = ub.getId();

            var bufferInfo = VkDescriptorBufferInfo.calloc(1, stack);
            bufferInfo.buffer(boundUBs[i]);
            bufferInfo.range(ubo.getSize());

            VkWriteDescriptorSet descriptorWrite = descriptorWrites.get(i);
            descriptorWrite.sType$Default();
            descriptorWrite.dstBinding(ubo.getBinding());
            descriptorWrite.dstArrayElement(0);
            descriptorWrite.descriptorType(ubo.getType());
            descriptorWrite.descriptorCount(1);
            descriptorWrite.pBufferInfo(bufferInfo);
            descriptorWrite.dstSet(currentSet);
        }

        for (int j = 0; j < pipeline.getStorageBuffers().size(); j++) {
            StorageBufferDescriptor storageBuffer = pipeline.getStorageBuffers().get(j);
            long previousBufferId = boundStorageBuffers[j];
            boundStorageBuffers[j] = storageBuffer.getBuffer().getId();
            boundStorageOffsets[j] = storageBuffer.getOffset();
            boundStorageRanges[j] = storageBuffer.getRange();

            if (previousBufferId != boundStorageBuffers[j]) {
                Initializer.LOGGER.debug("VULKANMOD_STORAGE_DESCRIPTOR_REFRESH pipeline={} binding={} oldBuffer={} newBuffer={} range={}",
                        pipeline.name, storageBuffer.getBinding(), previousBufferId, boundStorageBuffers[j],
                        storageBuffer.getBuffer().getBufferSize());
            }

            var bufferInfo = VkDescriptorBufferInfo.calloc(1, stack);
            bufferInfo.buffer(boundStorageBuffers[j]);
            bufferInfo.offset(storageBuffer.getOffset());
            bufferInfo.range(storageBuffer.getRange());

            VkWriteDescriptorSet descriptorWrite = descriptorWrites.get(i);
            descriptorWrite.sType$Default();
            descriptorWrite.dstBinding(storageBuffer.getBinding());
            descriptorWrite.dstArrayElement(0);
            descriptorWrite.descriptorType(storageBuffer.getType());
            descriptorWrite.descriptorCount(1);
            descriptorWrite.pBufferInfo(bufferInfo);
            descriptorWrite.dstSet(currentSet);

            ++i;
        }

        for (int j = 0; j < pipeline.getTexelBuffers().size(); j++) {
            TexelBufferDescriptor texelBuffer = pipeline.getTexelBuffers().get(j);
            long view = texelBuffer.getView();
            if (view == VK_NULL_HANDLE) {
                throw new IllegalStateException("Texel buffer descriptor has no view: pipeline=%s name=%s binding=%d"
                        .formatted(pipeline.name, texelBuffer.name, texelBuffer.getBinding()));
            }
            boundTexelViews[j] = view;

            VkWriteDescriptorSet descriptorWrite = descriptorWrites.get(i);
            descriptorWrite.sType$Default();
            descriptorWrite.dstBinding(texelBuffer.getBinding());
            descriptorWrite.dstArrayElement(0);
            descriptorWrite.descriptorType(texelBuffer.getType());
            descriptorWrite.descriptorCount(1);
            descriptorWrite.pTexelBufferView(stack.longs(view));
            descriptorWrite.dstSet(currentSet);

            ++i;
        }

        PerformanceProbe.stop(PerformanceProbe.Cpu.DESCRIPTOR_BUFFER_INFO, phase4Buffers);
        long phase4Images = PerformanceProbe.start(PerformanceProbe.Cpu.DESCRIPTOR_IMAGE_INFO);

        for (int j = 0; j < pipeline.imageDescriptors.size(); ++j) {
            ImageDescriptor imageDescriptor = pipeline.imageDescriptors.get(j);
            DescriptorImageBinding binding = resolveImageBinding(imageDescriptor, intendedFramebuffer);
            VulkanImage image = binding.image();
            if (binding.view() != image.getImageView()) primaryViews = false;

            if (!binding.writeDescriptor()) {
                this.boundTextures[j].set(binding.view(), binding.sampler(), binding.layout(), false);
                continue;
            }

            validateImageDescriptor(imageDescriptor, image, binding.view(), binding.sampler());

            if (DEBUG_DESCRIPTOR_IMAGES && (imageDescriptor.name.startsWith("shadowtex")
                    || imageDescriptor.name.equals("colortex6")
                    || (imageDescriptor.name.equals("colortex4")
                    && (pipeline.name.endsWith("/composite")
                    || pipeline.name.endsWith("/composite1")
                    || pipeline.name.endsWith("/deferred"))))) {
                Initializer.LOGGER.info(
                        "event=VULKAN_DESCRIPTOR_IMAGE pipeline={} name={} binding={} slot={} qualifier={} image={} view={} sampler={} layout={} format={} imageLayout={} attachmentLayout={} contextFramebuffer={}",
                        pipeline.name, imageDescriptor.name, imageDescriptor.getBinding(), imageDescriptor.imageIdx,
                        imageDescriptor.qualifier, image.getId(), binding.view(), binding.sampler(), binding.layout(), image.format,
                        image.getCurrentLayout(),
                        intendedFramebuffer != null
                                ? ImageDescriptor.intendedAttachmentLayout(intendedFramebuffer, image)
                                : Renderer.getInstance().getActiveAttachmentLayout(image),
                        intendedFramebuffer == null ? "<none>" : System.identityHashCode(intendedFramebuffer));
            }

            var imageInfo = VkDescriptorImageInfo.calloc(1, stack);
            imageInfo.imageLayout(binding.layout());
            imageInfo.imageView(binding.view());

            if (imageDescriptor.useSampler) {
                imageInfo.sampler(binding.sampler());
            }

            VkWriteDescriptorSet descriptorWrite = descriptorWrites.get(i);
            descriptorWrite.sType$Default();
            descriptorWrite.dstBinding(imageDescriptor.getBinding());
            descriptorWrite.dstArrayElement(0);
            descriptorWrite.descriptorType(imageDescriptor.getType());
            descriptorWrite.descriptorCount(1);
            descriptorWrite.pImageInfo(imageInfo);
            descriptorWrite.dstSet(currentSet);

            this.boundTextures[j].set(binding.view(), binding.sampler(), binding.layout(), true);
            ++i;
        }

        PerformanceProbe.stop(PerformanceProbe.Cpu.DESCRIPTOR_IMAGE_INFO, phase4Images);
        descriptorWrites.limit(i);
        PerformanceProbe.count(PerformanceProbe.Count.DESCRIPTOR_WRITES, descriptorWrites.remaining());
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.DESCRIPTOR_BATCHES);
        PerformanceProbe.stop(PerformanceProbe.Cpu.DESCRIPTOR_PREPARE, prepareStart);
        long updateStart = PerformanceProbe.start(PerformanceProbe.Cpu.DESCRIPTOR_UPDATE);
        vkUpdateDescriptorSets(DEVICE, descriptorWrites, null);
        imageStorageVersion = GlDrawStateVersion.attachmentStorageVersion();
        boundFramebufferContext.capture(intendedFramebuffer);
        // needsUpdate also checks attachment identities, roles and mip level on every selection.
        writeVersion++;
        PerformanceProbe.stop(PerformanceProbe.Cpu.DESCRIPTOR_UPDATE, updateStart);
    }

    private DescriptorImageBinding resolveImageBinding(ImageDescriptor imageDescriptor, Framebuffer intendedFramebuffer) {
        VulkanImage image = imageDescriptor.getImage();
        if (image == null) {
            throw missingImage(imageDescriptor);
        }

        long view = imageDescriptor.getImageView(image);
        long sampler = imageDescriptor.getSampler(image);
        int attachmentLayout = intendedFramebuffer != null
                ? ImageDescriptor.intendedAttachmentLayout(intendedFramebuffer, image)
                : Renderer.getInstance().getActiveAttachmentLayout(image);
        // Every descriptor declared by a stock pipeline is part of its fixed
        // layout. There is no pack runtime to conditionally suppress bindings.
        boolean descriptorUsed = true;
        ImageDescriptor.AttachmentBindingDecision decision = ImageDescriptor.attachmentBindingDecision(
                attachmentLayout, descriptorUsed);
        if (decision == ImageDescriptor.AttachmentBindingDecision.REJECT_FEEDBACK_LOOP) {
            // GL feedback loop: sample the pre-draw snapshot taken by Renderer.uploadAndBindUBOs instead.
            VulkanImage snapshot = AttachmentFeedbackSnapshots.substitute(image);
            if (snapshot != null) {
                return new DescriptorImageBinding(snapshot, imageDescriptor.getImageView(snapshot), sampler,
                        imageDescriptor.getLayout(snapshot), true);
            }
            throw new IllegalStateException(
                    ("Unsupported shader descriptor attachment feedback loop: pipeline=%s name=%s image=%d "
                            + "activeAttachmentLayout=%d descriptorLayout=%d; a sampled/storage copy or alias is required")
                            .formatted(pipeline.name, imageDescriptor.name, image.getId(), attachmentLayout,
                                    imageDescriptor.getLayout(image)));
        }

        boolean writeDescriptor = decision == ImageDescriptor.AttachmentBindingDecision.WRITE_DESCRIPTOR;
        int layout = writeDescriptor ? imageDescriptor.getLayout(image) : attachmentLayout;
        // Populate inactive descriptors with valid view/sampler/layout values too. Their images
        // need not match that sampled layout until the shader actually uses the binding.
        if (writeDescriptor && descriptorUsed && imageDescriptor.isReadOnlyLayout) {
            // Vanilla textures may still have pending uploads when first bound.
            var sampledView = imageDescriptor.getSampledView();
            if (sampledView == null) {
                image.readOnlyLayout(layout);
            } else {
                image.readOnlyMipLayout(layout, sampledView.baseMipLevel(), sampledView.mipLevelCount());
            }
        }
        return new DescriptorImageBinding(image, view, sampler, layout, writeDescriptor);
    }

    private record DescriptorImageBinding(VulkanImage image, long view, long sampler, int layout,
                                         boolean writeDescriptor) {
    }

    private void validateImageDescriptor(ImageDescriptor descriptor, VulkanImage image, long view, long sampler) {
        if (image.getId() == VK_NULL_HANDLE || view == VK_NULL_HANDLE
                || (descriptor.useSampler && sampler == VK_NULL_HANDLE)) {
            throw new IllegalStateException(
                    "Invalid Vulkan image descriptor before vkUpdateDescriptorSets: pipeline=%s name=%s binding=%d slot=%d qualifier=%s imageName=%s image=%d view=%d sampler=%d layout=%d imageLayout=%d"
                            .formatted(pipeline.name, descriptor.name, descriptor.getBinding(), descriptor.imageIdx,
                                    descriptor.qualifier, image.name, image.getId(), view, sampler,
                                    descriptor.getLayout(image), image.getCurrentLayout()));
        }
    }

    private static IllegalStateException missingImage(ImageDescriptor descriptor) {
        return new IllegalStateException("No Vulkan image bound for sampler/image descriptor '%s' at binding %d texture slot %d"
                .formatted(descriptor.name, descriptor.getBinding(), descriptor.imageIdx));
    }

    private void createDescriptorSets(MemoryStack stack) {
        LongBuffer layouts = MemoryUtil.memAllocLong(this.poolSize);
        try {
            for (int i = 0; i < this.poolSize; ++i) {
                layouts.put(i, pipeline.descriptorSetLayout);
            }
            VkDescriptorSetAllocateInfo allocInfo = VkDescriptorSetAllocateInfo.calloc(stack)
                    .sType$Default().descriptorPool(descriptorPool).pSetLayouts(layouts);
            this.sets = new long[this.poolSize];
            int result = vkAllocateDescriptorSets(DEVICE, allocInfo, this.sets);
            if (result != VK_SUCCESS) {
                throw new RuntimeException("Failed to allocate descriptor sets. Result:" + result);
            }
        } finally {
            MemoryUtil.memFree(layouts);
        }
    }

    private void createDescriptorPool(MemoryStack stack) {
        int size = pipeline.buffers.size() + pipeline.imageDescriptors.size() + pipeline.getStorageBuffers().size()
                + pipeline.getTexelBuffers().size();

        VkDescriptorPoolSize.Buffer poolSizes = VkDescriptorPoolSize.calloc(size, stack);

        int i = 0;
        for (var buffer : pipeline.getBuffers()) {
            VkDescriptorPoolSize uniformBufferPoolSize = poolSizes.get(i);
            uniformBufferPoolSize.type(buffer.getType());
            uniformBufferPoolSize.descriptorCount(this.poolSize);

            ++i;
        }

        for (var storageBuffer : pipeline.getStorageBuffers()) {
            VkDescriptorPoolSize storageBufferPoolSize = poolSizes.get(i);
            storageBufferPoolSize.type(storageBuffer.getType());
            storageBufferPoolSize.descriptorCount(this.poolSize);

            ++i;
        }

        for (var texelBuffer : pipeline.getTexelBuffers()) {
            VkDescriptorPoolSize texelBufferPoolSize = poolSizes.get(i);
            texelBufferPoolSize.type(texelBuffer.getType());
            texelBufferPoolSize.descriptorCount(this.poolSize);

            ++i;
        }

        for (var imageDescriptor : pipeline.getImageDescriptors()) {
            VkDescriptorPoolSize textureSamplerPoolSize = poolSizes.get(i);
            textureSamplerPoolSize.type(imageDescriptor.getType());
            textureSamplerPoolSize.descriptorCount(this.poolSize);

            ++i;
        }

        VkDescriptorPoolCreateInfo poolInfo = VkDescriptorPoolCreateInfo.calloc(stack);
        poolInfo.sType(VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO);
        poolInfo.pPoolSizes(poolSizes);
        poolInfo.maxSets(this.poolSize);

        LongBuffer pDescriptorPool = stack.mallocLong(1);

        if (vkCreateDescriptorPool(DEVICE, poolInfo, null, pDescriptorPool) != VK_SUCCESS) {
            throw new RuntimeException("Failed to create descriptor pool");
        }

        if (this.descriptorPool != VK_NULL_HANDLE) {
            final long oldDescriptorPool = this.descriptorPool;
            MemoryManager.getInstance().addGpuRetirementOp(() -> {
                vkDestroyDescriptorPool(DEVICE, oldDescriptorPool, null);
            });
        }

        this.descriptorPool = pDescriptorPool.get(0);
        Vulkan.setDebugLabel(stack, VK_OBJECT_TYPE_DESCRIPTOR_POOL, this.descriptorPool,
                "DescriptorPool:" + pipeline.name + ":" + System.identityHashCode(this));
    }

    public void resetIdx() {
        retiredTerrainSet = currentIdx == 0 && primaryViews && boundFramebufferContext.valid
                && pipeline.buffers.isEmpty() && pipeline.getStorageBuffers().isEmpty()
                && pipeline.getTexelBuffers().isEmpty() && pipeline instanceof GraphicsPipeline graphics
                && PipelineManager.isBuiltinTerrainShader(graphics);
        this.currentIdx = -1;
    }

    public void cleanUp() {
        vkDestroyDescriptorPool(DEVICE, descriptorPool, null);

        MemoryUtil.memFree(this.dynamicOffsets);
    }

}
