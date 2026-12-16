package net.vulkanmod.integration.opengl;

import java.util.concurrent.atomic.AtomicLong;

/** Conservative monotonic invalidation for resources shared by compatibility contexts.
 * Context-owned state has its own counter; resource mutation never restores an old generation.
 * Reading this value allocates nothing and never queries a Vulkan object.
 */
public final class GlDrawStateVersion {
    private static final AtomicLong RESOURCES = new AtomicLong();
    private static final AtomicLong ATTACHMENT_STORAGE = new AtomicLong();
    private GlDrawStateVersion() { }
    public static long resourcesVersion() { return RESOURCES.get(); }
    public static long resourceChanged() { return RESOURCES.incrementAndGet(); }

    /** Bindings and content writes leave framebuffer dimensions and views intact. */
    public static long attachmentStorageVersion() { return ATTACHMENT_STORAGE.get(); }
    public static void attachmentStorageChanged() {
        ATTACHMENT_STORAGE.incrementAndGet();
        resourceChanged();
    }
}
