package net.vulkanmod.gpu.vulkan;

import net.vulkanmod.gpu.CommandEncoder.ClearColor;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.framebuffer.RenderPass;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.lwjgl.vulkan.VK10.*;

/** Shared framebuffer for one or more colour attachments, optionally with depth. */
public final class VkTarget {
    final List<VkTexture> colors;
    @Nullable final VkTexture depth;
    final Framebuffer framebuffer;
    final int mipLevel;
    private final List<Optional<ClearColor>> clearColors;
    private final boolean clearDepth;
    private final Map<PassKey, RenderPass> passes = new HashMap<>();

    VkTarget(@Nullable VkTexture color, @Nullable VkTexture depth, int mipLevel) {
        this(color == null ? List.of() : List.of(color), depth, mipLevel, emptyClears(color == null ? 0 : 1), false);
    }

    VkTarget(List<VkTexture> colors, @Nullable VkTexture depth, int mipLevel,
             List<Optional<ClearColor>> clearColors, boolean clearDepth) {
        this.colors = List.copyOf(colors);
        this.depth = depth;
        this.mipLevel = mipLevel;
        this.clearColors = List.copyOf(clearColors);
        this.clearDepth = clearDepth;
        if (this.clearColors.size() != this.colors.size()) {
            throw new IllegalArgumentException("Expected one clear value per colour attachment");
        }
        VulkanImage[] images = this.colors.stream().map(texture -> texture.image).toArray(VulkanImage[]::new);
        float[][] clearValues = null;
        for (int index = 0; index < this.clearColors.size(); index++) {
            if (this.clearColors.get(index).isPresent()) {
                if (clearValues == null) clearValues = new float[this.colors.size()][];
                if (VulkanImage.isIntegerFormat(this.colors.get(index).image.format)) {
                    throw new IllegalArgumentException("Floating-point clear colours require a non-integer format: "
                            + this.colors.get(index).label());
                }
                clearValues[index] = this.clearColors.get(index).get().rgba();
            }
        }
        this.framebuffer = Framebuffer.builder(images, depth == null ? null : depth.image)
                .setAttachmentMipLevel(mipLevel)
                .setColorClearValues(clearValues)
                .build();
    }

    private static List<Optional<ClearColor>> emptyClears(int count) {
        List<Optional<ClearColor>> clears = new ArrayList<>(count);
        for (int index = 0; index < count; index++) clears.add(Optional.empty());
        return clears;
    }

    public Framebuffer framebuffer() {
        return this.framebuffer;
    }

    /** Preserves attachment contents across compatibility binds. */
    public RenderPass loadPass() {
        return this.pass(loadKey());
    }

    RenderPass pass() {
        return this.pass(clearKey());
    }

    private PassKey loadKey() {
        List<Boolean> clears = new ArrayList<>(this.colors.size());
        for (int index = 0; index < this.colors.size(); index++) clears.add(false);
        return new PassKey(clears, false);
    }

    private PassKey clearKey() {
        List<Boolean> clears = new ArrayList<>(this.colors.size());
        for (int index = 0; index < this.colors.size(); index++) {
            clears.add(this.clearColors.get(index).isPresent() || !this.colors.get(index).initialized(this.mipLevel));
        }
        return new PassKey(clears, this.clearDepth || (this.depth != null && !this.depth.initialized(this.mipLevel)));
    }

    private RenderPass pass(PassKey key) {
        return this.passes.computeIfAbsent(key, this::createPass);
    }

    private RenderPass createPass(PassKey key) {
        RenderPass.Builder builder = RenderPass.builder(this.framebuffer);
        if (builder.getColorAttachmentInfo() != null) {
            int[] loadOps = new int[this.colors.size()];
            for (int index = 0; index < loadOps.length; index++) {
                loadOps[index] = key.colors().get(index) ? VK_ATTACHMENT_LOAD_OP_CLEAR : VK_ATTACHMENT_LOAD_OP_LOAD;
            }
            builder.getColorAttachmentInfo().setLoadOps(loadOps).setFinalLayout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        }
        if (builder.getDepthAttachmentInfo() != null) {
            builder.getDepthAttachmentInfo().setOps(key.depth() ? VK_ATTACHMENT_LOAD_OP_CLEAR : VK_ATTACHMENT_LOAD_OP_LOAD,
                    VK_ATTACHMENT_STORE_OP_STORE);
        }
        return builder.build();
    }

    boolean matches(List<VkTexture> colors, @Nullable VkTexture depth, int mipLevel,
                    List<Optional<ClearColor>> clearColors, boolean clearDepth) {
        return this.colors.equals(colors) && this.depth == depth && this.mipLevel == mipLevel
                && this.clearColors.equals(clearColors) && this.clearDepth == clearDepth;
    }

    boolean uses(VkTexture texture) {
        return this.colors.contains(texture) || this.depth == texture;
    }

    void close() {
        this.framebuffer.cleanUp(false);
        this.passes.values().forEach(RenderPass::cleanUp);
        this.passes.clear();
    }

    private record PassKey(List<Boolean> colors, boolean depth) {}
}
