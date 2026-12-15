package net.vulkanmod.render.texture;

import net.vulkanmod.vulkan.Synchronization;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.queue.Queue;
import net.vulkanmod.vulkan.texture.VulkanImage;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkMemoryBarrier;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import static org.lwjgl.vulkan.VK10.*;

public class ImageUploadHelper {

    public static final ImageUploadHelper INSTANCE = new ImageUploadHelper();

    final Queue queue;
    private CommandPool.CommandBuffer currentCmdBuffer;
    private final ObjectArrayList<Runnable> completionCallbacks = new ObjectArrayList<>();
    private final Set<VulkanImage> pendingSampledUploads =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private long submissionSerial;
    private final ImageUploadBatch batch = new ImageUploadBatch();
    private VulkanImage batchImage;
    private long batchBuffer;

    public ImageUploadHelper() {
        queue = DeviceManager.getGraphicsQueue();
    }

    public void submitCommands() {
        if (this.currentCmdBuffer == null) {
            return;
        }

        flushCopies();
        SpriteUpdateUtil.transitionLayouts();
        transitionUploadedSampledImages();

        queue.submitCommands(this.currentCmdBuffer, true);
        long submittedSerial = ++this.submissionSerial;
        int commandBufferIdentity = System.identityHashCode(this.currentCmdBuffer.getHandle());
        for (VulkanImage image : this.pendingSampledUploads) {
            image.markUploadSubmitted(submittedSerial, commandBufferIdentity);
        }
        this.pendingSampledUploads.clear();
        Synchronization.INSTANCE.addCommandBuffer(this.currentCmdBuffer, true);
        Runnable completion = null;
        if (!completionCallbacks.isEmpty()) {
            Runnable[] callbacks = completionCallbacks.toArray(new Runnable[0]);
            completionCallbacks.clear();
            completion = () -> {
                for (Runnable callback : callbacks) callback.run();
            };
        }
        Synchronization.INSTANCE.addFenceCompletion(this.currentCmdBuffer, completion);

        this.currentCmdBuffer = null;
    }

    /**
     * Records an image upload against the command buffer that owns it.  Only
     * sampled-only images are finalized here; storage-capable images keep the
     * caller's GENERAL/storage lifecycle.
     */
    public void recordUpload(VulkanImage image) {
        if (image == null || this.currentCmdBuffer == null) {
            throw new IllegalStateException("Image upload must be recorded on an active upload command buffer");
        }
        int commandBufferIdentity = System.identityHashCode(this.currentCmdBuffer.getHandle());
        image.markUploadRecorded(commandBufferIdentity);
        if (image.isSampledOnly()) {
            this.pendingSampledUploads.add(image);
        }
    }

    private void transitionUploadedSampledImages() {
        if (this.pendingSampledUploads.isEmpty()) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var commandBuffer = this.currentCmdBuffer.getHandle();
            for (VulkanImage image : this.pendingSampledUploads) {
                image.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            }
        }
    }

    /** Staging bytes already belong to this upload submission. Only disjoint destinations can share a copy. */
    public void copyToImage(VulkanImage image, long buffer, long offset, int mip, int layer,
                            int x, int y, int width, int height) {
        if (batchImage != image || batchBuffer != buffer || !batch.canAppend(mip, layer, x, y, width, height)) {
            var commands = getOrStartCommandBuffer().getHandle();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                if (image.getCurrentLayout(mip) == VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL) {
                    // A previous batch may have written the same texels without a layout change.
                    VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
                    barrier.sType$Default().srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT).dstAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
                    vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                            0, barrier, null, null);
                }
                image.transitionImageLayout(stack, commands, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
            }
            batchImage = image;
            batchBuffer = buffer;
        }
        batch.append(offset, mip, layer, x, y, width, height);
        recordUpload(image);
    }

    public void flushCopies() {
        if (batchImage == null) return;
        VkBufferImageCopy.Buffer copies = batch.regions();
        vkCmdCopyBufferToImage(currentCmdBuffer.getHandle(), batchBuffer, batchImage.getId(),
                VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, copies);
        batch.clear();
        batchImage = null;
    }

    public CommandPool.CommandBuffer getOrStartCommandBuffer() {
        flushCopies();
        if (this.currentCmdBuffer == null) {
            this.currentCmdBuffer = this.queue.beginCommands();
        }

        return this.currentCmdBuffer;
    }

    public CommandPool.CommandBuffer getCommandBuffer() {
        flushCopies();
        return this.currentCmdBuffer;
    }

    public void addCompletionCallback(Runnable callback) {
        if (callback == null) {
            throw new IllegalArgumentException("Image upload completion callback cannot be null");
        }
        completionCallbacks.add(callback);
    }

    /** Low-cost debug visibility into work queued for the next upload submit. */
    public int pendingWorkCount() {
        return currentCmdBuffer == null ? 0 : 1 + completionCallbacks.size();
    }

    public long queueHandle() {
        return this.queue.vkQueue().address();
    }
}
