package net.vulkanmod.integration.opengl;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import org.apache.logging.log4j.LogManager;

/**
 * Logs one summary of the GL redirect service's work when the title screen first appears. The totals come from
 * system properties written by the SERVICE-layer transformer (GlRedirectStats), since its classes are not visible here.
 * Classes loaded only later (e.g. on world join) are not counted; their per-class lines still appear in the log.
 */
public final class GlRedirectSummary {
    private static final String PREFIX = "vulkanmod.glRedirect.stats.";
    private static boolean logged;

    private GlRedirectSummary() {
    }

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(GlRedirectSummary::onScreenInit);
    }

    private static void onScreenInit(ScreenEvent.Init.Post event) {
        if (logged || !(event.getScreen() instanceof TitleScreen)) return;
        logged = true;
        var logger = LogManager.getLogger("HeliosGLRedirect");
        String candidates = System.getProperty(PREFIX + "candidates");
        if (candidates == null) {
            logger.info("VULKANMOD_GL_REDIRECT_SUMMARY service=absent (no scan ran: service jar not loaded or disabled)");
            return;
        }
        logger.info("VULKANMOD_GL_REDIRECT_SUMMARY candidates={} converted_classes={} converted_sites={} capability_reads={} "
                        + "incomplete_classes={} unmapped_sites={} skipped={}",
                candidates, stat("processedClasses"), stat("rewrittenSites"), stat("rewrittenCapabilities"),
                stat("incompleteClasses"), stat("unmappedSites"), System.getProperty(PREFIX + "skipped", "{}"));
    }

    private static String stat(String name) {
        return System.getProperty(PREFIX + name, "0");
    }
}
