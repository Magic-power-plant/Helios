package net.vulkanmod.baseline;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.vulkanmod.interfaces.ExtendedVertexBuilder;
import org.joml.Vector3f;

/** Stationary white, unrolled billboards. The fallback also supplies the control. */
final class TrialParticle extends TextureSheetParticle {
    TrialParticle(ClientLevel level, TextureAtlasSprite sprite, int i) {
        super(level, -404.25 + (i % 40) * 0.24, 109.5 + (i / 40 % 20) * 0.2, 162 + i / 800);
        setSprite(sprite);
        quadSize = 0.055f;
    }

    @Override public void tick() {}
    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.TERRAIN_SHEET; }

    @Override
    public void render(VertexConsumer out, Camera camera, float partialTick) {
        if (RendererTrial.PARTICLES.measuring()) RendererTrial.PARTICLES.work++;
        if (!RendererTrial.CANDIDATE || !(out instanceof BufferBuilder) || !(out instanceof ExtendedVertexBuilder packed)) {
            super.render(out, camera, partialTick);
            return;
        }
        if (RendererTrial.PARTICLES.measuring()) RendererTrial.PARTICLES.hits++;
        var eye = camera.getPosition();
        float dx = (float) (x - eye.x);
        float dy = (float) (y - eye.y);
        float dz = (float) (z - eye.z);
        int light = getLightColor(partialTick);
        Vector3f corner = new Vector3f();
        for (int i = 0; i < 4; i++) {
            boolean left = i < 2;
            boolean bottom = i == 0 || i == 3;
            corner.set(left ? -1 : 1, bottom ? -1 : 1, 0).rotate(camera.rotation()).mul(quadSize).add(dx, dy, dz);
            packed.vertex(corner.x, corner.y, corner.z, left ? getU1() : getU0(), bottom ? getV1() : getV0(), -1, light);
        }
    }
}
