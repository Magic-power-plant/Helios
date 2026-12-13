package net.vulkanmod.integration.flywheel;

import net.vulkanmod.integration.CompatModDetection;
import net.vulkanmod.integration.runtime.AbstractRenderIntegration;
import net.vulkanmod.integration.runtime.BlockEntityRegistration;
import net.vulkanmod.integration.runtime.WorldRenderObserver;

public final class FlywheelIntegration extends AbstractRenderIntegration implements WorldRenderObserver {
    private BlockEntityRegistration registration;

    @Override
    protected void onPrepare() {
        FlywheelCompatAdapter.prepareBeforeProvider(CompatModDetection.snapshot());
    }

    @Override
    protected void onActivate() {
        registration = new FlywheelBlockEntities();
        if (net.vulkanmod.integration.opengl.GlCompatRuntime.isInstalled()) FlywheelCompatAdapter.verifyProviderIsolation();
    }

    public BlockEntityRegistration registration() { return registration; }
    public void onLevelChanged() { FlywheelCompatAdapter.onLevelChanged(); }
    public void onFirstFrame() { FlywheelCompatAdapter.logSelectedBackendIfPending(); }
}
