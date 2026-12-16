package net.vulkanmod.baseline.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;
import net.vulkanmod.baseline.RendererTrial;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class WeatherExperiment {
    @Unique private final RandomSource trial$columnRandom = new SingleThreadedRandomSource(0);

    @Redirect(method = "renderSnowAndRain", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/LevelRenderer;ticks:I"))
    private int fixedTick(LevelRenderer renderer) { return 100; }

    @Inject(method = "renderSnowAndRain", at = @At("HEAD"))
    private void beginWeather(CallbackInfo ci) { RendererTrial.WEATHER.begin(); }

    @Inject(method = "renderSnowAndRain", at = @At("RETURN"))
    private void endWeather(CallbackInfo ci) { RendererTrial.WEATHER.end(); }

    @Redirect(method = "renderSnowAndRain", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/RandomSource;create(J)Lnet/minecraft/util/RandomSource;"))
    private RandomSource column(long seed) {
        if (!RendererTrial.WEATHER.running()) return RandomSource.create(seed);
        if (RendererTrial.WEATHER.measuring()) RendererTrial.WEATHER.work++;
        if (!RendererTrial.CANDIDATE) return RandomSource.create(seed);
        trial$columnRandom.setSeed(seed);
        return trial$columnRandom;
    }
}
