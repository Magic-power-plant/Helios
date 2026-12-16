package net.vulkanmod.vulkan.sync;

/**
 * Tracks the acquired swapchain image independently of the frame-in-flight slot.
 * This is deliberately free of Vulkan handles so the lifecycle can be tested
 * without creating a device.
 */
public final class SwapchainSyncState {
    public static final int INVALID_IMAGE_INDEX = -1;

    private int imageIndex = INVALID_IMAGE_INDEX;
    private long generation = -1L;
    private boolean acquired;
    private boolean acquireWaitPending;

    public void acquire(int imageIndex, long generation, int imageCount) {
        bind(imageIndex, generation, imageCount, true);
    }

    public void bindOffscreen(int slot, long generation, int imageCount) {
        bind(slot, generation, imageCount, false);
    }

    private void bind(int imageIndex, long generation, int imageCount, boolean waitForAcquire) {
        if (generation <= 0L) {
            throw new IllegalStateException("swapchain generation must be positive");
        }
        if (imageIndex < 0 || imageIndex >= imageCount) {
            throw new IllegalStateException("acquired image index is outside the swapchain: " + imageIndex);
        }
        if (acquired) {
            throw new IllegalStateException("cannot acquire a second swapchain image before presenting the first");
        }

        this.imageIndex = imageIndex;
        this.generation = generation;
        this.acquired = true;
        this.acquireWaitPending = waitForAcquire;
    }

    /**
     * Consumes the acquire semaphore wait exactly once. A flush submission may
     * consume it before the final present submission for the same frame.
     */
    public int consumeAcquireWait(long expectedGeneration) {
        requireGeneration(expectedGeneration);
        if (!acquireWaitPending) {
            return INVALID_IMAGE_INDEX;
        }
        acquireWaitPending = false;
        return imageIndex;
    }

    public void markPresented(long expectedGeneration) {
        requireGeneration(expectedGeneration);
        invalidate();
    }

    public void invalidate() {
        imageIndex = INVALID_IMAGE_INDEX;
        generation = -1L;
        acquired = false;
        acquireWaitPending = false;
    }

    public boolean isUsable(long expectedGeneration, int imageCount) {
        return acquired && generation == expectedGeneration
                && imageIndex >= 0 && imageIndex < imageCount;
    }

    public boolean isAcquired() {
        return acquired;
    }

    public boolean acquireWaitPending() {
        return acquireWaitPending;
    }

    public int imageIndex() {
        return imageIndex;
    }

    public long generation() {
        return generation;
    }

    private void requireGeneration(long expectedGeneration) {
        if (!acquired || generation != expectedGeneration) {
            throw new IllegalStateException("swapchain image is not acquired for generation " + expectedGeneration);
        }
    }
}
