package net.vulkanmod.integration.modernui;

import net.vulkanmod.integration.opengl.GlRedirectLaunchState;

public final class ModernUiCompatibility {
    private ModernUiCompatibility() {}

    public static boolean isEnabled() {
        var launch = GlRedirectLaunchState.current();
        return launch != null && launch.nativeBridge();
    }
}
