package net.vulkanmod.integration.flywheel;

import net.vulkanmod.integration.CompatModDetection;
import net.vulkanmod.integration.runtime.AbstractRenderIntegration;
import net.vulkanmod.integration.runtime.BlockEntityRegistration;
import net.vulkanmod.integration.runtime.BlockEntityRegistrationProvider;
import net.vulkanmod.integration.runtime.OptionalIntegrations;
import net.vulkanmod.integration.runtime.WorldRenderObserver;

public final class FlywheelIntegration extends AbstractRenderIntegration
        implements WorldRenderObserver, BlockEntityRegistrationProvider {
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

    @Override
    public BlockEntityRegistration registration() { return registration; }
    public void onLevelChanged() { FlywheelCompatAdapter.onLevelChanged(); }
    public void onFirstFrame() { FlywheelCompatAdapter.logSelectedBackendIfPending(); }

    public static final class Factory implements OptionalIntegrations.Factory {
        @Override
        public String id() {
            return "flywheel";
        }

        @Override
        public boolean isAvailable() {
            return CompatModDetection.isModLoaded("flywheel");
        }

        @Override
        public AbstractRenderIntegration create() {
            return new FlywheelIntegration();
        }

        @Override
        public String diagnostics() {
            return "flywheelBackend=" + FlywheelCompatAdapter.lastBackendId();
        }
    }
}
