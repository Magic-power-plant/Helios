package net.vulkanmod.mixin.render.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.util.Mth;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.SectionGrid;
import net.vulkanmod.render.chunk.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererM {
    @Shadow private int renderedEntities;
    @Shadow private int culledEntities;

    @Shadow
    private void renderEntity(Entity entity, double camX, double camY, double camZ, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource) {
    }

    @Redirect(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"
            )
    )
    private void vulkanmod$renderVisibleEntity(LevelRenderer instance, Entity entity, double camX, double camY, double camZ,
                                               float partialTick, PoseStack poseStack, MultiBufferSource bufferSource) {
        if (!net.vulkanmod.config.SharedRenderSettings.entityCulling() || this.vulkanmod$isEntityVisible(entity)) {
            this.renderEntity(entity, camX, camY, camZ, partialTick, poseStack, bufferSource);
            return;
        }

        --this.renderedEntities;
        ++this.culledEntities;
    }

    private boolean vulkanmod$isEntityVisible(Entity entity) {
        if (entity.noCulling || entity.isMultipartEntity()) {
            return true;
        }

        WorldRenderer worldRenderer = WorldRenderer.getInstance();
        if (worldRenderer == null) {
            return true;
        }

        SectionGrid sectionGrid = worldRenderer.getSectionGrid();
        if (sectionGrid == null) {
            return true;
        }

        AABB cullingBox = entity.getBoundingBoxForCulling();
        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        if (!cullingBox.hasNaN() && cullingBox.getSize() != 0.0D) {
            int minX = Mth.floor(cullingBox.minX);
            int minY = Mth.floor(cullingBox.minY);
            int minZ = Mth.floor(cullingBox.minZ);
            int maxX = Mth.floor(Math.nextDown(cullingBox.maxX));
            int maxY = Mth.floor(Math.nextDown(cullingBox.maxY));
            int maxZ = Mth.floor(Math.nextDown(cullingBox.maxZ));
            if ((minX >> 4) != (maxX >> 4) || (minY >> 4) != (maxY >> 4) || (minZ >> 4) != (maxZ >> 4)) {
                return true;
            }
            x = Mth.lerp(0.5D, cullingBox.minX, cullingBox.maxX);
            y = Mth.lerp(0.5D, cullingBox.minY, cullingBox.maxY);
            z = Mth.lerp(0.5D, cullingBox.minZ, cullingBox.maxZ);
        }
        RenderSection section = sectionGrid.getSectionAtBlockPos(Mth.floor(x), Mth.floor(y), Mth.floor(z));

        return section == null || worldRenderer.getLastFrame() == section.getLastFrame();
    }
}
