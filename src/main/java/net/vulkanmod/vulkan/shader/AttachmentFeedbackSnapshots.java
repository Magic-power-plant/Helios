package net.vulkanmod.vulkan.shader;

import net.vulkanmod.integration.opengl.GlFrameSync;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.texture.VulkanImage;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static org.lwjgl.vulkan.VK10.*;

/**
 * GL tolerates sampling a texture that is also attached to the draw framebuffer (a feedback loop); drivers return the
 * contents from before the draw. Vulkan forbids sampling an image in COLOR_ATTACHMENT_OPTIMAL inside its own pass.
 * Before such a draw, every recorded command is completed and the attachment is copied into a sampled snapshot,
 * which the descriptor binds instead: the draw reads the pre-draw contents, as on GL.
 * <p>Costs a GPU wait per feedback draw, so it is a fallback for mods that do this (e.g. in-place blur passes),
 * never a path vanilla rendering takes. Depth/stencil feedback and multi-mip/array/MSAA images stay rejected.
 */
public final class AttachmentFeedbackSnapshots {
    /** Source attachment -> snapshot for the draw being prepared; cleared before every preparation. */
    private static final Map<VulkanImage, VulkanImage> CURRENT = new IdentityHashMap<>();
    /** Reused snapshot storage per source image. */
    private static final Map<VulkanImage, VulkanImage> POOL = new WeakHashMap<>();

    private AttachmentFeedbackSnapshots() {}

    /** Returns true if it snapshotted, which completes recorded work and restarts the render pass. */
    public static boolean prepare(Pipeline pipeline, Framebuffer framebuffer) {
        if (!CURRENT.isEmpty()) CURRENT.clear();
        if (framebuffer == null || framebuffer.getColorAttachmentCount() == 0) return false;
        var descriptors = pipeline.getImageDescriptors();
        if (descriptors == null || descriptors.isEmpty()) return false;
        List<VulkanImage> loops = null;
        for (int i = 0; i < descriptors.size(); i++) {
            ImageDescriptor descriptor = descriptors.get(i);
            if (descriptor.isStorageImage()) continue;
            VulkanImage image = descriptor.getImage();
            if (image == null || !snapshottable(image)) continue;
            if (ImageDescriptor.intendedAttachmentLayout(framebuffer, image) != VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL) continue;
            if (loops == null) loops = new ArrayList<>(1);
            if (!loops.contains(image)) loops.add(image);
        }
        if (loops == null) return false;
        List<VulkanImage> sources = loops;
        GlFrameSync.submitAndWait(() -> {
            for (int i = 0; i < sources.size(); i++) {
                VulkanImage source = sources.get(i);
                VulkanImage snapshot = storageFor(source);
                ImageUtil.copyImage(source, snapshot, 0, 0, 0, 0, 0, source.width, source.height);
                snapshot.readOnlyLayout();
                CURRENT.put(source, snapshot);
            }
            return null;
        });
        return true;
    }

    /** The snapshot standing in for {@code image} in the draw being bound, or null. */
    public static VulkanImage substitute(VulkanImage image) {
        return CURRENT.isEmpty() ? null : CURRENT.get(image);
    }

    private static boolean snapshottable(VulkanImage image) {
        return image.samples == VK_SAMPLE_COUNT_1_BIT && image.mipLevels == 1 && image.arrayLayers == 1
                && image.depth == 1 && !VulkanImage.isDepthOrStencilFormat(image.format)
                && (image.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) != 0;
    }

    /** Runs after all recorded work completed, so a mismatching old snapshot can be freed immediately. */
    private static VulkanImage storageFor(VulkanImage source) {
        VulkanImage snapshot = POOL.get(source);
        if (snapshot != null && (snapshot.width != source.width || snapshot.height != source.height
                || snapshot.format != source.format)) {
            snapshot.free();
            snapshot = null;
        }
        if (snapshot == null) {
            snapshot = VulkanImage.builder(source.width, source.height)
                    .setName("attachment feedback snapshot")
                    .setFormat(source.format)
                    .setUsage(VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT)
                    .createVulkanImage();
            POOL.put(source, snapshot);
        }
        return snapshot;
    }
}
