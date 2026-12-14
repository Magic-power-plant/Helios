package net.vulkanmod.mixin.render.entity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EntityRenderer.class)
public class EntityRendererM<T extends Entity> {

//    /**
//     * @author
//     * @reason
//     */
//    @Overwrite
//    public boolean shouldRender(T entity, Frustum frustum, double d, double e, double f) {
//        if (!entity.shouldRender(d, e, f)) {
//            return false;
//        } else if (entity.noCulling) {
//            return true;
//        } else {
//            AABB aABB = entity.getBoundingBoxForCulling().inflate(0.5);
//            if (aABB.hasNaN() || aABB.getSize() == 0.0) {
//                aABB = new AABB(entity.getX() - 2.0, entity.getY() - 2.0, entity.getZ() - 2.0, entity.getX() + 2.0, entity.getY() + 2.0, entity.getZ() + 2.0);
//            }
//
////            WorldRenderer.getInstance().getSectionGrid().getSectionAtBlockPos((int) entity.getX(), (int) entity.getY(), (int) entity.getZ());
//            WorldRenderer worldRenderer = WorldRenderer.getInstance();
////            return (worldRenderer.getLastFrame() == worldRenderer.getSectionGrid().getSectionAtBlockPos(entity.getBlockX(), entity.getBlockY(), entity.getBlockZ()).getLastFrame());
//
//            return frustum.isVisible(aABB);
//        }
//    }

    @Redirect(method = "shouldRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/culling/Frustum;isVisible(Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean isVisible(Frustum frustum, AABB aABB) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof InventoryScreen || minecraft.screen != null) {
            return frustum.isVisible(aABB);
        }

        if(net.vulkanmod.config.SharedRenderSettings.entityCulling()) {
            WorldRenderer worldRenderer = WorldRenderer.getInstance();

            int minX = net.minecraft.util.Mth.floor(aABB.minX) >> 4;
            int minY = net.minecraft.util.Mth.floor(aABB.minY) >> 4;
            int minZ = net.minecraft.util.Mth.floor(aABB.minZ) >> 4;
            int maxX = net.minecraft.util.Mth.floor(Math.nextDown(aABB.maxX)) >> 4;
            int maxY = net.minecraft.util.Mth.floor(Math.nextDown(aABB.maxY)) >> 4;
            int maxZ = net.minecraft.util.Mth.floor(Math.nextDown(aABB.maxZ)) >> 4;

            for (int sectionX = minX; sectionX <= maxX; sectionX++) {
                for (int sectionY = minY; sectionY <= maxY; sectionY++) {
                    for (int sectionZ = minZ; sectionZ <= maxZ; sectionZ++) {
                        RenderSection section = worldRenderer.getSectionGrid().getSectionAtBlockPos(
                                sectionX << 4, sectionY << 4, sectionZ << 4);
                        if (section != null && worldRenderer.getLastFrame() == section.getLastFrame()) {
                            return true;
                        }
                    }
                }
            }
            return false;
        } else {
            return frustum.isVisible(aABB);
        }

    }
}
