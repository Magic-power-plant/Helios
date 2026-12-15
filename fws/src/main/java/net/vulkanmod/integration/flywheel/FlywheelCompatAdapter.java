package net.vulkanmod.integration.flywheel;

import net.vulkanmod.Initializer;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.integration.CompatEnvironment;

import java.lang.reflect.Method;

/**
 * Read-only boundary for optional Flywheel versions. Flywheel chooses its own backend from the capabilities the GL
 * compat layer reports. Nothing here
 * forces a backend or initializes Flywheel classes. Its GlCompat must initialize only after the semantic provider is
 * installed, so it is never touched before then.
 */
public final class FlywheelCompatAdapter {
    public static final String BACKEND_MANAGER_IMPL_CLASS = "dev.engine_room.flywheel.impl.BackendManagerImpl";

    private static CompatEnvironment environment;
    private static String lastBackendId = "[not-observed]";
    private static boolean selectionPending;

    private FlywheelCompatAdapter() {
    }

    /** Metadata only: do not initialize optional classes in the early Mixin plugin. */
    public static synchronized void observeEnvironment(CompatEnvironment detected) {
        if (BackendSelection.isVulkan()) environment = detected;
    }

    public static synchronized void prepareBeforeProvider(CompatEnvironment detected) {
        if (!BackendSelection.isVulkan()) return;
        environment = detected;
        if (!detected.flywheelLoaded()) return;
        Initializer.LOGGER.info("VULKANMOD_FLYWHEEL_DETECTED createLoaded={} createVersion={} flywheelVersion={} policy=FLYWHEEL_SELECTS",
                detected.createLoaded(), detected.createVersion(), detected.flywheelVersion());
    }

    /**
     * After provider installation: diagnostics only. Flywheel has not chosen a backend yet at this point (it chooses
     * on resource reload / level load), so the choice is logged later by {@link #logSelectedBackendIfPending()}.
     */
    public static synchronized void verifyProviderIsolation() {
        if (!BackendSelection.isVulkan() || environment == null || !environment.flywheelLoaded()) return;
        Initializer.LOGGER.info("VULKANMOD_FLYWHEEL_PROVIDER_READY selection=pending");
        selectionPending = true;
    }

    /** A level was set; log Flywheel's choice at the next rendered world frame, after its own level-load selection. */
    public static synchronized void onLevelChanged() {
        if (BackendSelection.isVulkan() && environment != null && environment.flywheelLoaded()) selectionPending = true;
    }

    public static synchronized void logSelectedBackendIfPending() {
        if (!selectionPending) return;
        selectionPending = false;
        String previous = lastBackendId;
        String backend = currentBackendId();
        if (!backend.equals(previous)) Initializer.LOGGER.info("VULKANMOD_FLYWHEEL_BACKEND backend={}", backend);
    }

    /** Flywheel's selected backend id, read without changing it. */
    public static synchronized String currentBackendId() {
        if (!BackendSelection.isVulkan()) return "[opengl-unmodified]";
        if (environment == null || !environment.flywheelLoaded()) return "[flywheel-absent]";
        try {
            Class<?> manager = Class.forName(BACKEND_MANAGER_IMPL_CLASS, true, FlywheelCompatAdapter.class.getClassLoader());
            Method method = manager.getDeclaredMethod("getBackendString");
            method.setAccessible(true);
            return lastBackendId = String.valueOf(method.invoke(null));
        } catch (Throwable failure) {
            Initializer.LOGGER.warn("Unable to inspect Flywheel selected backend", failure);
            return lastBackendId = "[unknown]";
        }
    }

    public static synchronized String lastBackendId() { return lastBackendId; }
}
