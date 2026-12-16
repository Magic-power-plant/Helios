package net.vulkanmod.render.model;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.vulkanmod.interfaces.ExtendedVertexBuilder;
import net.minecraft.client.resources.model.Material;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** An opted-in renderer declares one immutable part and its model revision. */
public interface StaticMeshSource {
    interface SpriteWriter {
        TextureAtlasSprite vulkanmod$sprite();
        ExtendedVertexBuilder vulkanmod$entityWriter();
    }

    record Geometry(ModelPart part, BlockState state, Material material) {}

    Geometry vulkanmod$geometry(BlockEntity entity);

    long vulkanmod$revision();
}
