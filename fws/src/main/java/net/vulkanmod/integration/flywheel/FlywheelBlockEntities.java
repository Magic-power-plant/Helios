package net.vulkanmod.integration.flywheel;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.vulkanmod.integration.runtime.BlockEntityRegistration;
import net.vulkanmod.Initializer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Mirrors Flywheel's RebuildTaskMixin on Vulkan's section builder, including after a renderer reload. */
public final class FlywheelBlockEntities implements BlockEntityRegistration {
    private static final MethodHandle TRY_ADD = resolve();

    private static MethodHandle resolve() {
        try {
            var helper = Class.forName("dev.engine_room.flywheel.lib.visualization.VisualizationHelper",
                    false, FlywheelBlockEntities.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(helper, "tryAddBlockEntity",
                    MethodType.methodType(boolean.class, BlockEntity.class));
        } catch (ReflectiveOperationException failure) {
            Initializer.LOGGER.warn("Flywheel section rebuild hook unavailable", failure);
            return null;
        }
    }

    @Override
    public boolean tryAdd(BlockEntity entity) {
        if (TRY_ADD == null) return false;
        try {
            return (boolean) TRY_ADD.invokeExact(entity);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("Flywheel block entity registration failed", failure);
        }
    }
}
