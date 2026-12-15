package net.vulkanmod.mixin.compatibility;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Flywheel 1.0.5/1.0.6 allocates 112 bytes, but flw_dimension starts at 112 in the std140 block. */
@Pseudo
@Mixin(targets = "dev.engine_room.flywheel.backend.engine.uniform.LevelUniforms", remap = false)
abstract class FlywheelLevelUniformsMixin {
    @ModifyArg(method = "<clinit>", index = 1, at = @At(value = "INVOKE",
            target = "Ldev/engine_room/flywheel/backend/engine/uniform/UniformBuffer;<init>(II)V"))
    private static int vulkanmod$includeDimension(int size) {
        if (size != 112) throw new IllegalStateException("Flywheel layout changed after discovery: " + size);
        return 128;
    }
}
