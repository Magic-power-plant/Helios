package net.vulkanmod.integration.modernui;

import net.vulkanmod.integration.opengl.GlCompatRuntime;
import net.vulkanmod.integration.runtime.AbstractRenderIntegration;
import net.vulkanmod.integration.runtime.NativeContextPreparation;
import org.lwjgl.opengl.GLCapabilities;

import java.util.Set;

public final class ModernUiIntegration extends AbstractRenderIntegration implements NativeContextPreparation {
    private static final Set<String> ARC_FUNCTIONS = Set.of("glBindVertexArray", "glBindSampler",
            "glVertexAttribDivisor", "glDrawElementsInstancedBaseVertex", "glDrawArraysInstanced",
            "glBindBufferRange", "glFenceSync", "glBlitFramebuffer", "glFramebufferTexture2D", "glMapBufferRange");

    @Override
    protected void onPrepare() {
        onClose(ModernUiBridge::close);
        if (ModernUiCompatibility.isEnabled()) prepareNativeContext();
    }

    @Override
    public void prepareNativeContext() {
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
}
