package net.vulkanmod.integration.runtime;

import net.minecraft.world.level.block.entity.BlockEntity;

@FunctionalInterface
public interface BlockEntityRegistration {
    BlockEntityRegistration NONE = entity -> false;
    boolean tryAdd(BlockEntity entity);
}
