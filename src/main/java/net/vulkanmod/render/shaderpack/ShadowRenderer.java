package net.vulkanmod.render.shaderpack;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;

/**
 * Optional bridge for a backend that can reliably replay vanilla shadow geometry. The default runtime clears the
 * shadow attachments and runs shadow compute/shadowcomp, but never reports unrendered shadow geometry as success.
 */
@FunctionalInterface
public interface ShadowRenderer {
    ShadowFrame renderShadow(PoseStack poseStack, Camera camera, float partialTick);
}
