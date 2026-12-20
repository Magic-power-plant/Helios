package net.vulkanmod.mixin.access;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LevelRenderer.class)
public interface LevelRendererAccessor {
    @Invoker("renderChunkLayer")
    void vulkanmod$invokeRenderChunkLayer(RenderType renderType, PoseStack poseStack, double camX, double camY,
                                          double camZ, Matrix4f projection);
}
