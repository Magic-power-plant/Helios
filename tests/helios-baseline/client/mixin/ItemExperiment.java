package net.vulkanmod.baseline.mixin;

import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;
import net.vulkanmod.baseline.RendererTrial;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ItemRenderer.class)
abstract class ItemExperiment {
    @Unique private final RandomSource trial$modelRandom = new SingleThreadedRandomSource(42);

    @Redirect(method = "renderModelLists", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/RandomSource;create()Lnet/minecraft/util/RandomSource;"))
    private RandomSource modelRandom() {
        if (!RendererTrial.ITEMS.running()) return RandomSource.create();
        if (RendererTrial.ITEMS.measuring()) RendererTrial.ITEMS.work++;
        // Vanilla resets to seed 42 before every face of the fixed stone model.
        return RendererTrial.CANDIDATE ? trial$modelRandom : RandomSource.create();
    }
}
