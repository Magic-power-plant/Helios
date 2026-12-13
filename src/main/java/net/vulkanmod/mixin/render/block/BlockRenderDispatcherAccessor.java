package net.vulkanmod.mixin.render.block;

import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockRenderDispatcher.class)
public interface BlockRenderDispatcherAccessor {
    @Accessor("blockColors")
    BlockColors getBlockColors();

    @Accessor("blockEntityRenderer")
    BlockEntityWithoutLevelRenderer getBlockEntityModelsGetter();
}
