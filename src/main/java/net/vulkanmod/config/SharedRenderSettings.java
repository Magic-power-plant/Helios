package net.vulkanmod.config;

import net.vulkanmod.Initializer;

/**
 * Renderer settings VulkanMod shares with Embeddium. With Embeddium installed its settings file is the one source
 * of truth, edited on its settings screen under either backend; without it they live in VulkanMod's config. The
 * renderer reads these through here rather than from {@link Config} directly.
 */
public final class SharedRenderSettings {
    /** VulkanMod's render queue range; Embeddium's CPU render-ahead limit (0-9) is clamped into it. */
    public static final int MIN_FRAME_QUEUE = 2;
    public static final int MAX_FRAME_QUEUE = 5;

    public interface Provider {
        boolean active();

        int builderThreads(int fallback);

        boolean backFaceCulling(boolean fallback);

        boolean entityCulling(boolean fallback);

        int frameQueue(int fallback);
    }

    private static volatile Provider provider;
    private static int automaticFrameQueue = MIN_FRAME_QUEUE;

    private SharedRenderSettings() {
    }

    public static void registerProvider(Provider value) {
        if (value == null) throw new IllegalArgumentException("Null shared-settings provider");
        provider = value;
    }

    public static boolean hasProvider() {
        return provider != null;
    }

    private static Provider provider() {
        return provider;
    }

    private static Config config() {
        return Initializer.CONFIG != null ? Initializer.CONFIG : new Config();
    }

    /**
     * Embeddium's file holds the values only once VulkanMod's have been imported into it (at client setup, after
     * the renderer started). Until then VulkanMod's own values apply: they are what the import writes, so nothing
     * changes mid-session, such as the number of frames in flight.
     */
    private static boolean fromProvider() {
        Provider value = provider();
        return value != null && value.active() && config().embeddiumSettingsImported;
    }

    /** Chunk builder threads; 0 picks a count automatically. */
    public static int builderThreads() {
        Provider value = provider();
        return fromProvider() ? value.builderThreads(config().builderThreads) : config().builderThreads;
    }

    public static boolean backFaceCulling() {
        Provider value = provider();
        return fromProvider() ? value.backFaceCulling(config().backFaceCulling) : config().backFaceCulling;
    }

    public static boolean entityCulling() {
        Provider value = provider();
        return fromProvider() ? value.entityCulling(config().entityCulling) : config().entityCulling;
    }

    public static void configureFrameQueue(boolean discreteGpu) {
        // With three presentable images, a third slot lets acquisition pace the CPU
        // instead of stalling on the fence for a slot still in use by the GPU.
        automaticFrameQueue = discreteGpu ? 3 : MIN_FRAME_QUEUE;
    }

    /** Resolve Helios auto before consulting Embeddium, where zero is an explicit limit. */
    public static int frameQueueSize() {
        Provider value = provider();
        Config settings = config();
        int configured = settings.frameQueueSize;
        if (configured == 0) {
            configured = settings.swapchainImages == 0 ? automaticFrameQueue : MIN_FRAME_QUEUE;
        }
        if (fromProvider()) configured = value.frameQueue(configured);
        return Math.max(MIN_FRAME_QUEUE, Math.min(MAX_FRAME_QUEUE, configured));
    }
}
