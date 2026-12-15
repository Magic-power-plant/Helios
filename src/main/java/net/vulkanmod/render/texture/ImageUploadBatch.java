package net.vulkanmod.render.texture;

import org.lwjgl.vulkan.VkBufferImageCopy;

import static org.lwjgl.vulkan.VK10.VK_IMAGE_ASPECT_COLOR_BIT;

/** Reusable tightly packed 2D regions for a single buffer/image pair. */
final class ImageUploadBatch {
    static final int CAPACITY = 64;
    private final VkBufferImageCopy.Buffer copies = VkBufferImageCopy.create(CAPACITY);
    private final int[] mipLevels = new int[CAPACITY];
    private final int[] layers = new int[CAPACITY];
    private final int[] left = new int[CAPACITY];
    private final int[] top = new int[CAPACITY];
    private final int[] right = new int[CAPACITY];
    private final int[] bottom = new int[CAPACITY];
    private int size;

    boolean canAppend(int mip, int layer, int x, int y, int width, int height) {
        if (size == CAPACITY) return false;
        for (int i = 0; i < size; i++) {
            if (mipLevels[i] == mip && layers[i] == layer && x < right[i] && left[i] < x + width
                    && y < bottom[i] && top[i] < y + height) return false;
        }
        return true;
    }

    void append(long offset, int mip, int layer, int x, int y, int width, int height) {
        VkBufferImageCopy copy = copies.get(size);
        copy.bufferOffset(offset).bufferRowLength(0).bufferImageHeight(0);
        copy.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(mip).baseArrayLayer(layer).layerCount(1);
        copy.imageOffset().set(x, y, 0);
        copy.imageExtent().set(width, height, 1);
        mipLevels[size] = mip;
        layers[size] = layer;
        left[size] = x;
        top[size] = y;
        right[size] = x + width;
        bottom[size] = y + height;
        size++;
    }

    VkBufferImageCopy.Buffer regions() {
        return copies.limit(size);
    }

    void clear() {
        copies.clear();
        size = 0;
    }
}
