package net.vulkanmod.render.shadow;

import net.minecraft.client.Camera;
import net.vulkanmod.render.chunk.WorldRenderer;
import org.joml.Matrix4f;

/**
 * Renderer-owned binding for one Iris shadow pass.
 *
 * <p>The pipeline runtime owns target creation, viewport restoration, and any terrain-specific state.
 * Implementations must make {@code end} safe to call after a partially completed pass.</p>
 */
public interface ShadowContext {
    void begin(Matrix4f modelView, Matrix4f projection, int width, int height);

    void end();

    /** Whether this context can render terrain shadows at all. */
    boolean supportsTerrain();

    /**
     * Renders terrain into the target most recently opened by {@link #begin}.
     *
     * @return {@code true} if terrain was rendered; {@code false} if the callback is unavailable
     * or terrain was deliberately skipped
     */
    default boolean renderTerrain(WorldRenderer worldRenderer, Camera camera, float partialTick,
                                  Matrix4f modelView, Matrix4f projection,
                                  double cameraX, double cameraY, double cameraZ) {
        return false;
    }
}
