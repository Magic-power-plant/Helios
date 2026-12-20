package net.vulkanmod.render.shaderpack;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.shadow.IrisShadowRenderer;
import net.vulkanmod.render.shadow.ShadowContext;
import org.joml.Matrix4f;

/** Default shadow driver for vanilla terrain, entities, and block entities. */
public final class IrisShadowRendererBridge implements ShadowRenderer {
    private final IrisShadowRenderer renderer = new IrisShadowRenderer(
            128.0F, 0.05F, 256.0F, 8.0F, 0.0F, 1.0F, 1.0F, 2048);

    @Override
    public ShadowFrame renderShadow(PoseStack poseStack, Camera camera, float partialTick) {
        WorldRenderer worldRenderer = WorldRenderer.getInstance();
        if (worldRenderer == null) {
            return new ShadowFrame(new Matrix4f(), new Matrix4f());
        }
        renderer.render(worldRenderer, camera, partialTick, new ShadowContext() {
            @Override
            public void begin(Matrix4f modelView, Matrix4f projection, int width, int height) {
                // Each shadow draw opens its own pass through IrisPipelineRuntime.
            }

            @Override
            public void end() {
                // IrisPipelineRuntime restores the active world target after the shadow stage.
            }

            @Override
            public boolean supportsTerrain() {
                return true;
            }

            @Override
            public boolean renderTerrain(WorldRenderer worldRenderer, Camera camera, float partialTick,
                                         Matrix4f modelView, Matrix4f projection,
                                         double cameraX, double cameraY, double cameraZ) {
                return worldRenderer.renderShadowTerrain(modelView, projection, cameraX, cameraY, cameraZ);
            }
        });
        return new ShadowFrame(renderer.getLastModelView(), renderer.getLastProjection());
    }
}
