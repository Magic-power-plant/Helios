package net.vulkanmod.mixin.texture.update;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents$FrameInfo")
public interface FrameInfoAccessor {
    @Accessor("index") int vulkanmod$index();
    @Accessor("time") int vulkanmod$time();
}
