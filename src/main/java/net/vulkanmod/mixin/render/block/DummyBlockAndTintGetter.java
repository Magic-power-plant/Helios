package net.vulkanmod.mixin.render.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.lighting.LevelLightEngine;

final class DummyBlockAndTintGetter implements BlockAndTintGetter {
    static final DummyBlockAndTintGetter INSTANCE = new DummyBlockAndTintGetter();

    private DummyBlockAndTintGetter() {
    }

    @Override
    public float getShade(Direction direction, boolean shaded) {
        return 1.0F;
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return null;
    }

    @Override
    public int getBlockTint(BlockPos pos, net.minecraft.world.level.ColorResolver colorResolver) {
        return 0xFFFFFFFF;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos pos) {
        return EmptyBlockGetter.INSTANCE.getBlockEntity(pos);
    }

    @Override
    public net.minecraft.world.level.block.state.BlockState getBlockState(BlockPos pos) {
        return EmptyBlockGetter.INSTANCE.getBlockState(pos);
    }

    @Override
    public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) {
        return EmptyBlockGetter.INSTANCE.getFluidState(pos);
    }

    @Override
    public int getHeight() {
        return EmptyBlockGetter.INSTANCE.getHeight();
    }

    @Override
    public int getMinBuildHeight() {
        return EmptyBlockGetter.INSTANCE.getMinBuildHeight();
    }
}
