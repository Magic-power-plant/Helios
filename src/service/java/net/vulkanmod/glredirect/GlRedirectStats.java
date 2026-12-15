package net.vulkanmod.glredirect;

import java.util.Map;
import java.util.TreeMap;

/**
 * Running totals of what the redirect service did, published as system properties so the game layer (which cannot
 * see SERVICE-layer classes) can log one summary later. Same channel as the backend flags in GlRedirectLaunchState.
 */
final class GlRedirectStats {
    static final String PREFIX = "vulkanmod.glRedirect.stats.";

    private static int processedClasses;
    private static int rewrittenSites;
    private static int rewrittenCapabilities;
    private static int incompleteClasses;
    private static int unmappedSites;
    private static final Map<String, Integer> skipped = new TreeMap<>();

    private GlRedirectStats() {
    }

    static synchronized void scanned(int candidates) {
        set("candidates", candidates);
    }

    static synchronized void processed(int sites, int capabilities) {
        set("processedClasses", ++processedClasses);
        set("rewrittenSites", rewrittenSites += sites);
        set("rewrittenCapabilities", rewrittenCapabilities += capabilities);
    }

    static synchronized void incomplete(int unmapped) {
        set("incompleteClasses", ++incompleteClasses);
        set("unmappedSites", unmappedSites += unmapped);
    }

    static synchronized void skipped(String reason) {
        skipped.merge(reason, 1, Integer::sum);
        System.setProperty(PREFIX + "skipped", skipped.toString());
    }

    private static void set(String name, int value) {
        System.setProperty(PREFIX + name, Integer.toString(value));
    }
}
