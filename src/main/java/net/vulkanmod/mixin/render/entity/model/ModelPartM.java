package net.vulkanmod.mixin.render.entity.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import net.vulkanmod.interfaces.ExtendedVertexBuilder;
import net.vulkanmod.interfaces.ModelPartCubeMixed;
import net.vulkanmod.render.model.CubeModel;
import net.vulkanmod.render.model.StaticMeshCache;
import net.vulkanmod.render.vertex.format.I32_SNorm;
import net.vulkanmod.vulkan.util.ColorUtil;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ModelPart.class)
public abstract class ModelPartM {
    @Shadow @Final private List<ModelPart.Cube> cubes;

    @Unique Vector3f normal = new Vector3f();

    @Inject(method = "compile", at = @At("HEAD"), cancellable = true)
    private void injCompile(PoseStack.Pose pose, VertexConsumer vertexConsumer, int light, int overlay,
                            float red, float green, float blue, float alpha, CallbackInfo ci) {
        if (StaticMeshCache.ENABLED && red == 1 && green == 1 && blue == 1 && alpha == 1
                && StaticMeshCache.draw((ModelPart) (Object) this, cubes, pose, vertexConsumer, light, overlay)) {
            ci.cancel();
            return;
        }
        if (vertexConsumer instanceof ExtendedVertexBuilder builder && builder.canUseFastVertex()) {
            this.renderCubes(pose, vertexConsumer, light, overlay, red, green, blue, alpha);
            ci.cancel();
        }
    }

    @Unique
    public void renderCubes(PoseStack.Pose pose, VertexConsumer vertexConsumer, int light, int overlay,
                            float red, float green, float blue, float alpha) {
        Matrix4f matrix4f = pose.pose();
        Matrix3f matrix3f = pose.normal();
        ExtendedVertexBuilder vertexBuilder = ExtendedVertexBuilder.of(vertexConsumer);
        boolean useFastFormat = vertexBuilder != null && vertexBuilder.canUseFastVertex();
        int packedColor = ColorUtil.RGBA.pack(red, green, blue, alpha);

        for (ModelPart.Cube cube : this.cubes) {
            ModelPartCubeMixed cubeMixed = (ModelPartCubeMixed)(cube);
            CubeModel cubeModel = cubeMixed.getCubeModel();

            CubeModel.Polygon[] polygons = cubeModel.getPolygons();

            cubeModel.transformVertices(matrix4f);

            for (CubeModel.Polygon polygon : polygons) {
                matrix3f.transform(this.normal.set(polygon.normal()));
                int packedNormal = I32_SNorm.packNormal(normal.x(), normal.y(), normal.z());

                CubeModel.Vertex[] vertices = polygon.vertices();

                for (CubeModel.Vertex vertex : vertices) {
                    Vector3f pos = vertex.pos();
                    if (useFastFormat) {
                        vertexBuilder.vertex(pos.x(), pos.y(), pos.z(),
                                packedColor,
                                vertex.u(), vertex.v(),
                                overlay, light, packedNormal);
                    } else {
                        vertexConsumer.vertex(pos.x(), pos.y(), pos.z())
                                .color(red, green, blue, alpha)
                                .uv(vertex.u(), vertex.v())
                                .overlayCoords(overlay)
                                .uv2(light)
                                .normal(normal.x(), normal.y(), normal.z())
                                .endVertex();
                    }
                }
            }
        }

    }
}
