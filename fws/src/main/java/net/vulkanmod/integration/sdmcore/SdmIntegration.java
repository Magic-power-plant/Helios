package net.vulkanmod.integration.sdmcore;

import net.vulkanmod.integration.CompatModDetection;
import net.vulkanmod.integration.runtime.AbstractRenderIntegration;
import net.vulkanmod.integration.runtime.OptionalIntegrations;

public final class SdmIntegration extends AbstractRenderIntegration {
    @Override
    protected void onPrepare() {
        onClose(SdmCoreBridge::shutdown);
    }

    public static final class Factory implements OptionalIntegrations.Factory {
        @Override
        public String id() {
            return "sdmcore";
        }

        @Override
        public boolean isAvailable() {
            return CompatModDetection.isModLoaded("sdmcore");
        }

        @Override
        public AbstractRenderIntegration create() {
            return new SdmIntegration();
        }
    }
}
