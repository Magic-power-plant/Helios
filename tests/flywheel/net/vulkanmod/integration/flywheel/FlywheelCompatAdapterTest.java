package net.vulkanmod.integration.flywheel;

import net.vulkanmod.Initializer;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.integration.CompatEnvironment;

/** Flywheel selects its own backend; the adapter only observes it and never touches Flywheel before the provider. */
public final class FlywheelCompatAdapterTest {
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        CompatEnvironment unknown = new CompatEnvironment(true, "99.0", true, "99.0", false);
        BackendSelection.vulkan = false;
        FlywheelCompatAdapter.observeEnvironment(unknown);
        FlywheelCompatAdapter.prepareBeforeProvider(unknown);
        FlywheelCompatAdapter.verifyProviderIsolation();
        check("[opengl-unmodified]".equals(FlywheelCompatAdapter.currentBackendId()), "OpenGL must not inspect");
        check(Initializer.optionalLoads == 0, "OpenGL must not initialize optional classes");

        BackendSelection.vulkan = true;
        FlywheelCompatAdapter.prepareBeforeProvider(unknown);
        check(Initializer.optionalLoads == 0, "before the provider no Flywheel class (GlCompat above all) may initialize");
        FlywheelCompatAdapter.verifyProviderIsolation();
        check(Initializer.optionalLoads == 0, "provider-ready must not read the backend: Flywheel has not chosen yet");
        FlywheelCompatAdapter.logSelectedBackendIfPending();
        check("fixture:gl".equals(FlywheelCompatAdapter.lastBackendId()), "pending selection logged at the first world frame");
        check("fixture:gl".equals(FlywheelCompatAdapter.currentBackendId()), "Flywheel's own backend choice is read, never forced off");
        check("fixture:gl".equals(FlywheelCompatAdapter.lastBackendId()), "last observed backend recorded");
        check(Initializer.LOGGER.warnings == 0, "observing a valid backend raises no warning");
        System.out.println("FlywheelCompatAdapterTest PASS (no pre-provider Flywheel init, backend observed not forced, OpenGL untouched)");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
