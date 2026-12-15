package net.vulkanmod.mixin.texture.update;

import net.minecraft.client.renderer.texture.SpriteContents;
import net.vulkanmod.render.texture.SpriteInterpolation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents$Ticker")
public abstract class SpriteTickerMixin {
    @Shadow private int frame;
    @Shadow private int subFrame;
    @Unique private SpriteContents vulkanmod$sprite;
    @Unique private AnimatedTextureAccessor vulkanmod$animation;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void vulkanmod$init(SpriteContents sprite, @Coerce Object animation, @Coerce Object interpolation, CallbackInfo ci) {
        this.vulkanmod$sprite = sprite;
        this.vulkanmod$animation = (AnimatedTextureAccessor) animation;
    }

    // Vanilla owns the ticker clock, frame changes and off-thread scheduling.
    @Inject(method = "tickAndUpload", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/SpriteContents$InterpolationData;uploadInterpolatedFrame(IILnet/minecraft/client/renderer/texture/SpriteContents$Ticker;)V"))
    private void vulkanmod$interpolate(int x, int y, CallbackInfo ci) {
        var frames = vulkanmod$animation.vulkanmod$frames();
        var current = frames.get(frame);
        var next = frames.get((frame + 1) % frames.size());
        if (SpriteInterpolation.upload(vulkanmod$sprite, x, y, vulkanmod$animation.vulkanmod$columns(),
                current.vulkanmod$index(), next.vulkanmod$index(), subFrame, current.vulkanmod$time())) {
            ci.cancel();
        }
    }
}
