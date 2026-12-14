package net.vulkanmod.mixin.render;

import net.vulkanmod.interfaces.ArrayUniform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** CodeChickenLib and its forks free the vanilla buffers and throw from both getters. */
@Pseudo
@Mixin(targets = {
        "codechicken.lib.render.shader.CCUniform$UniformEntry",
        "z1gned.goetyrevelation.client.uniform.ATAUniform$UniformEntry",
        "com.ssakura49.sakuratinker.render.shader.core.STUniform$UniformEntry"
}, remap = false)
abstract class ArrayUniformMixin implements ArrayUniform {
    @Shadow(remap = false) protected Object cache;
    @Shadow(remap = false) protected boolean transpose;

    @Override
    public Object vulkanmod$values() {
        return cache;
    }

    @Override
    public boolean vulkanmod$transpose() {
        return transpose;
    }
}
