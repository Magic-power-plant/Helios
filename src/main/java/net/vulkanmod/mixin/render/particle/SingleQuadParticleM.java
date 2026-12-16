package net.vulkanmod.mixin.render.particle;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.dev.PerformanceProbe.Count;
import net.vulkanmod.interfaces.ExtendedVertexBuilder;
import net.vulkanmod.vulkan.util.ColorUtil;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.nio.ByteOrder;

@Mixin(SingleQuadParticle.class)
public abstract class SingleQuadParticleM extends Particle {

    @Unique private static final boolean vulkanmod$reuseCorner = Boolean.getBoolean("vulkanmod.particleReuse");
    @Unique private static final boolean vulkanmod$packVertices = Boolean.getBoolean("vulkanmod.particlePacked");

    @Shadow public abstract float getQuadSize(float partialTick);
    @Shadow protected abstract float getU0();
    @Shadow protected abstract float getU1();
    @Shadow protected abstract float getV0();
    @Shadow protected abstract float getV1();

    protected SingleQuadParticleM(net.minecraft.client.multiplayer.ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    /**
     * @author
     * @reason Use the packed fast-vertex path for billboard particles on 1.20.1 when available.
     */
    @Overwrite
    public void render(VertexConsumer vertexConsumer, Camera camera, float partialTick) {
        Vec3 cameraPos = camera.getPosition();
        float x = (float) (Mth.lerp((double) partialTick, this.xo, this.x) - cameraPos.x());
        float y = (float) (Mth.lerp((double) partialTick, this.yo, this.y) - cameraPos.y());
        float z = (float) (Mth.lerp((double) partialTick, this.zo, this.z) - cameraPos.z());

        Quaternionf rotation;
        if (this.roll == 0.0F) {
            rotation = camera.rotation();
        } else {
            rotation = new Quaternionf(camera.rotation());
            rotation.rotateZ(Mth.lerp(partialTick, this.oRoll, this.roll));
        }

        float size = this.getQuadSize(partialTick);
        float u0 = this.getU0();
        float u1 = this.getU1();
        float v0 = this.getV0();
        float v1 = this.getV1();
        int light = this.getLightColor(partialTick);

        ExtendedVertexBuilder packed = vulkanmod$particleWriter(vertexConsumer);
        int color = packed == null ? 0 : ColorUtil.RGBA.pack(this.rCol, this.gCol, this.bCol, this.alpha);
        Vector3f scratch = vulkanmod$reuseCorner ? new Vector3f() : null;
        for (int i = 0; i < 4; i++) {
            boolean left = i < 2;
            boolean bottom = i == 0 || i == 3;
            Vector3f corner = vulkanmod$reuseCorner ? scratch : new Vector3f();
            corner.set(left ? -1 : 1, bottom ? -1 : 1, 0).rotate(rotation).mul(size).add(x, y, z);
            float u = left ? u1 : u0;
            float v = bottom ? v1 : v0;
            if (packed != null) {
                packed.vertex(corner.x, corner.y, corner.z, u, v, color, light);
            } else {
                vertexConsumer.vertex(corner.x, corner.y, corner.z).uv(u, v)
                        .color(this.rCol, this.gCol, this.bCol, this.alpha).uv2(light).endVertex();
            }
        }
    }

    @Unique
    private static ExtendedVertexBuilder vulkanmod$particleWriter(VertexConsumer consumer) {
        if (!vulkanmod$packVertices) {
            PerformanceProbe.count(Count.PARTICLE_CHAINED);
        } else if (consumer.getClass() != BufferBuilder.class) {
            PerformanceProbe.count(Count.PARTICLE_CUSTOM_CONSUMER);
        } else if (!(consumer instanceof ExtendedVertexBuilder builder) || !builder.canUseFastVertex()
                || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) {
            PerformanceProbe.count(Count.PARTICLE_UNSUPPORTED_WRITER);
        } else if (!builder.canWriteParticleVertex()) {
            PerformanceProbe.count(Count.PARTICLE_FORMAT_OR_STATE);
        } else {
            PerformanceProbe.count(Count.PARTICLE_PACKED);
            return builder;
        }
        return null;
    }
}
