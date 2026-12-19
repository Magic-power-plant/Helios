package net.vulkanmod.render.chunk.cull;

import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

/** Final draw volume. The traversal frustum is deliberately wider and can span multiple views. */
public final class TerrainView {
    private static final float PADDING = 0.125f;
    private final Matrix4f projectionView = new Matrix4f();
    private final Matrix4f previous = new Matrix4f();
    private final FrustumIntersection planes = new FrustumIntersection();
    private Vec3 camera;
    private float fogRadius;
    private long revision;

    public void update(Matrix4f modelView, Matrix4f projection, Vec3 camera, float fogRadius) {
        projection.mul(modelView, projectionView);
        if (camera.equals(this.camera) && previous.equals(projectionView) && fogRadius == this.fogRadius) return;
        this.camera = camera;
        this.fogRadius = fogRadius;
        previous.set(projectionView);
        planes.set(projectionView, false);
        revision++;
    }

    public long revision() {
        return revision;
    }

    public boolean visible(TerrainBounds bounds, int x, int y, int z) {
        if (bounds == null) return true;
        float dx = (float) (x - camera.x);
        float dy = (float) (y - camera.y);
        float dz = (float) (z - camera.z);
        float minX = dx + bounds.minX() - PADDING, maxX = dx + bounds.maxX() + PADDING;
        float minY = dy + bounds.minY() - PADDING, maxY = dy + bounds.maxY() + PADDING;
        float minZ = dz + bounds.minZ() - PADDING, maxZ = dz + bounds.maxZ() + PADDING;
        if (!planes.testAab(minX, minY, minZ, maxX, maxY, maxZ)) return false;
        // Both built-in fog distances are at least the horizontal distance. Keep the
        // entire mesh whenever even its nearest point may be in front of opaque fog.
        float nearX = Math.max(0, Math.max(minX, -maxX));
        float nearZ = Math.max(0, Math.max(minZ, -maxZ));
        return nearX * nearX + nearZ * nearZ <= fogRadius * fogRadius;
    }
}
