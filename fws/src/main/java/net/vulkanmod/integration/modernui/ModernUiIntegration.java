package net.vulkanmod.integration.modernui;

import net.vulkanmod.integration.CompatModDetection;
import net.vulkanmod.integration.opengl.GlCompatRuntime;
import net.vulkanmod.integration.runtime.AbstractRenderIntegration;
import net.vulkanmod.integration.runtime.OptionalIntegrations;
import org.lwjgl.opengl.GLCapabilities;

import java.util.Set;

public final class ModernUiIntegration extends AbstractRenderIntegration {
    private static final Set<String> ARC_FUNCTIONS = Set.of("glBindVertexArray", "glBindSampler",
            "glVertexAttribDivisor", "glDrawElementsInstancedBaseVertex", "glDrawArraysInstanced",
            "glBindBufferRange", "glFenceSync", "glBlitFramebuffer", "glFramebufferTexture2D", "glMapBufferRange");

    @Override
    protected void onPrepare() {
        onClose(ModernUiBridge::close);
        if (ModernUiCompatibility.isEnabled()) prepareNativeContext();
    }

    private void prepareNativeContext() {
        ModernUiBridge.prepareNativeContext();
    }

    @Override
    protected void onActivate() {
        if (!ModernUiCompatibility.isEnabled()) requireArcFunctions(GlCompatRuntime.capabilities());
    }

    public static boolean requireArcFunctions(GLCapabilities caps) {
        var missing = GlCompatRuntime.missingFunctions(ARC_FUNCTIONS, caps);
        if (!missing.isEmpty())
            throw new IllegalStateException("Modern UI semantic context missing " + missing
                    + ". Restart with -Dvulkanmod.modernUiBridge=true to use the native context.");
        return true;
    }

    public static final class Factory implements OptionalIntegrations.Factory {
        @Override
        public String id() {
            return "modernui";
        }

        @Override
        public boolean nativeBridgeFallback() {
            return true;
        }

        @Override
        public boolean isAvailable() {
            return CompatModDetection.isModLoaded("modernui");
        }

        @Override
        public AbstractRenderIntegration create() {
            return new ModernUiIntegration();
        }
    }
}
