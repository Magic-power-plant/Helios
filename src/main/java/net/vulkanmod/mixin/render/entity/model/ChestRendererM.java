package net.vulkanmod.mixin.render.entity.model;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.client.model.data.ModelData;
import net.vulkanmod.render.model.StaticMeshSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ChestRenderer.class)
public abstract class ChestRendererM implements StaticMeshSource {
    @Shadow @Final private ModelPart bottom;
    @Shadow @Final private ModelPart doubleLeftBottom;
    @Shadow @Final private ModelPart doubleRightBottom;
    @Shadow private boolean xmasTextures;

    @Override
    public Geometry vulkanmod$geometry(BlockEntity entity) {
        if (getClass() != (Class<?>) ChestRenderer.class || entity.getClass() != ChestBlockEntity.class
                || !entity.getBlockState().is(Blocks.CHEST) || entity.getModelData() != ModelData.EMPTY) return null;
        var state = entity.getBlockState();
        var type = state.getValue(ChestBlock.TYPE);
        ModelPart base = switch (type) {
            case SINGLE -> bottom;
            case LEFT -> doubleLeftBottom;
            case RIGHT -> doubleRightBottom;
        };
        return new Geometry(base, state, Sheets.chooseMaterial(entity, type, xmasTextures));
    }

    @Override
    public long vulkanmod$revision() {
        // Resource reload constructs a new renderer and new baked parts.
        return xmasTextures ? 1L : 0L;
    }
}
