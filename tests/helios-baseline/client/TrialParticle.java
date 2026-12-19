package net.vulkanmod.baseline;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;
import net.vulkanmod.interfaces.ExtendedVertexBuilder;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.ByteBuffer;

final class TrialParticle extends TextureSheetParticle {
    private boolean animated;

    TrialParticle(ClientLevel level, TextureAtlasSprite sprite, int i) {
        super(level, -404.25 + (i % 40) * 0.24, 109.5 + (i / 40 % 20) * 0.2, 162 + i / 800);
        setSprite(sprite);
        quadSize = 0.055f;
        setColor(0.23f + (i % 4) * 0.22f, 0.62f, 0.91f);
        alpha = (i & 1) == 0 ? 0.47f : 1;
    }

    @Override public void tick() {}

    void animate(int index) {
        animated = true;
        xo = x - 0.08;
        yo = y + 0.04;
        zo = z + 0.12;
        oRoll = -0.45f;
        roll = 0.25f + (index % 8) * 0.1f;
    }

    @Override public ParticleRenderType getRenderType() { return ParticleRenderType.TERRAIN_SHEET; }

    @Override
    public float getQuadSize(float partialTick) {
        return quadSize * (1 + partialTick * roll);
    }

    @Override
    public void render(VertexConsumer out, Camera camera, float partialTick) {
        if (RendererTrial.PARTICLES.measuring()) RendererTrial.PARTICLES.work++;
        super.render(out, camera, animated ? RendererTrial.PARTICLES.particleTime() : partialTick);
    }

    // A mod can subclass BufferBuilder and rely on callbacks even for the stock particle format.
    private static final class TrackingBuilder extends BufferBuilder {
        int positions;

        TrackingBuilder() { super(256); }

        @Override public VertexConsumer vertex(double x, double y, double z) {
            positions++;
            return super.vertex(x, y, z);
        }
    }

    // Exercise the transformed production method before arming any counters.
    void verifyVertices(Camera camera) {
        BufferBuilder direct = new BufferBuilder(256);
        BufferBuilder first = new BufferBuilder(256);
        BufferBuilder second = new BufferBuilder(256);
        BufferBuilder reference = new BufferBuilder(256);
        TrackingBuilder custom = new TrackingBuilder();
        VertexFormat copy = new VertexFormat(DefaultVertexFormat.PARTICLE.getElementMapping());
        Quaternionf before = new Quaternionf(camera.rotation());
        for (float t : new float[]{0, 0.375f, 1}) {
            direct.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            first.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            second.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            reference.begin(VertexFormat.Mode.QUADS, copy);
            custom.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            custom.positions = 0;
            if (((ExtendedVertexBuilder) reference).canWriteParticleVertex()) {
                throw new AssertionError("Accepted a custom format");
            }
            render(direct, camera, t);
            render(VertexMultiConsumer.create(first, second), camera, t);
            render(reference, camera, t);
            render(custom, camera, t);
            if (custom.positions != 4) throw new AssertionError("Custom vertex callback bypassed at t=" + t);
            ByteBuffer expected = expectedVertices(camera, t);
            for (BufferBuilder builder : new BufferBuilder[]{direct, first, second, reference, custom}) {
                var result = builder.end();
                try {
                    int mismatch = expected.mismatch(result.vertexBuffer());
                    if (mismatch >= 0) throw new AssertionError("Particle mismatch at t=" + t + " byte=" + mismatch);
                } finally {
                    result.release();
                }
            }
            xo = x - 0.5;
            yo = y + 0.25;
            zo = z + 0.125;
            oRoll = -0.21f;
            roll = 0.64f;
        }
        if (!camera.rotation().equals(before)) throw new AssertionError("Particle mutated camera rotation");
    }

    private ByteBuffer expectedVertices(Camera camera, float t) {
        var eye = camera.getPosition();
        float dx = (float) (Mth.lerp((double) t, xo, x) - eye.x);
        float dy = (float) (Mth.lerp((double) t, yo, y) - eye.y);
        float dz = (float) (Mth.lerp((double) t, zo, z) - eye.z);
        Quaternionf rotation = new Quaternionf(camera.rotation());
        if (roll != 0) rotation.rotateZ(Mth.lerp(t, oRoll, roll));
        ByteBuffer bytes = ByteBuffer.allocate(112).order(java.nio.ByteOrder.nativeOrder());
        int light = getLightColor(t);
        for (int[] xy : new int[][]{{-1,-1}, {-1,1}, {1,1}, {1,-1}}) {
            Vector3f p = new Vector3f(xy[0], xy[1], 0).rotate(rotation).mul(getQuadSize(t)).add(dx, dy, dz);
            bytes.putFloat(p.x).putFloat(p.y).putFloat(p.z);
            bytes.putFloat(xy[0] < 0 ? getU1() : getU0()).putFloat(xy[1] < 0 ? getV1() : getV0());
            bytes.put((byte) (rCol * 255)).put((byte) (gCol * 255)).put((byte) (bCol * 255)).put((byte) (alpha * 255));
            bytes.putShort((short) light).putShort((short) (light >>> 16));
        }
        return bytes.flip();
    }
}
