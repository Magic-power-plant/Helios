package net.vulkanmod.integration.sdmcore;

import net.vulkanmod.integration.runtime.AbstractRenderIntegration;

public final class SdmIntegration extends AbstractRenderIntegration {
    @Override
    protected void onPrepare() {
        onClose(SdmCoreBridge::shutdown);
    }
}
