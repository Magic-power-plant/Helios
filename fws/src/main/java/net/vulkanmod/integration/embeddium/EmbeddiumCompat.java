package net.vulkanmod.integration.embeddium;

import net.vulkanmod.integration.CompatModDetection;

/**
 * Embeddium is optional. When it is installed, its video settings screen is the one players get with either backend,
 * and VulkanMod's settings become pages of it. Nothing here touches Embeddium classes; {@link EmbeddiumOptionPages}
 * does, and is only loaded when this says Embeddium is present.
 */
public final class EmbeddiumCompat {
    public static final String MOD_ID = "embeddium";

    private EmbeddiumCompat() {
    }

    /** Usable from mixin plugins: reads Forge's loading mod list, not the later ModList. */
    public static boolean isLoaded() {
        return CompatModDetection.isModLoaded(MOD_ID);
    }

    // Shared settings (see SharedRenderSettings): callers check isLoaded() first.
    public static int sharedBuilderThreads(int fallback) {
        return EmbeddiumSharedSettings.builderThreads(fallback);
    }

    public static boolean sharedBackFaceCulling(boolean fallback) {
        return EmbeddiumSharedSettings.backFaceCulling(fallback);
    }

    public static boolean sharedEntityCulling(boolean fallback) {
        return EmbeddiumSharedSettings.entityCulling(fallback);
    }

    public static int sharedFrameQueue(int fallback) {
        return EmbeddiumSharedSettings.frameQueue(fallback);
    }

    /** After mods are constructed (Embeddium has loaded its settings): one-time import of VulkanMod's values. */
    public static void onClientSetup() {
        if (isLoaded()) {
            EmbeddiumSharedSettings.importOnce();
        }
    }

    /** Called after a page has collected addon groups, including pages registered after ours. */
    public static void disableAddonOptions(me.jellysquid.mods.sodium.client.gui.options.OptionPage page) {
        EmbeddiumOptionPages.disableAddonOptions(page);
    }

    /** Registers VulkanMod's pages with Embeddium's settings screen. Client only, once. */
    public static void registerOptionPages() {
        if (isLoaded()) {
            EmbeddiumOptionPages.register();
        }
    }
}
