package net.vulkanmod.mixin.compatibility.modernui;

import net.vulkanmod.integration.modernui.ModernUiIntegration;
import org.lwjgl.opengl.GLCapabilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Arc3D's non-DSA path uses these entry points even on a lower advertised core version. */
@Pseudo
@Mixin(targets = "icyllis.arc3d.opengl.GLCaps_GL", remap = false)
abstract class Arc3dCapsMixin {
    @Redirect(method = "<init>", at = @At(value = "FIELD", target = "Lorg/lwjgl/opengl/GLCapabilities;OpenGL33:Z"))
    private boolean vulkanmod$canUseArc3d(GLCapabilities caps) {
        return ModernUiIntegration.requireArcFunctions(caps);
    }
}
