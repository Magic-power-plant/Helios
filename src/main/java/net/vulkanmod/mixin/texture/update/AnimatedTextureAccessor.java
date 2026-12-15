package net.vulkanmod.mixin.texture.update;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents$AnimatedTexture")
public interface AnimatedTextureAccessor {
    @Accessor("frames") List<FrameInfoAccessor> vulkanmod$frames();
    @Accessor("frameRowSize") int vulkanmod$columns();
}
