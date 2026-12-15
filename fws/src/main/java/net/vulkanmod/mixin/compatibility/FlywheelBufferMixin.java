package net.vulkanmod.mixin.compatibility;

import net.vulkanmod.gl.VkGlBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Flywheel attaches light buffers to texture buffers before its first upload/bind. */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.gl.buffer.Buffer$Core", remap = false)
abstract class FlywheelBufferMixin {
    @Inject(method = "create()I", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$createBuffer(CallbackInfoReturnable<Integer> result) {
        result.setReturnValue(VkGlBuffer.glCreateBuffers());
    }
}
