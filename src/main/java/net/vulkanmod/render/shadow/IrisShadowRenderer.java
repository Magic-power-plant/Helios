package net.vulkanmod.render.shadow;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.vulkan.VRenderSystem;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.slf4j.Logger;

import java.util.Objects;

/** Drives Iris-style entity and block-entity shadows through a renderer-owned {@link ShadowContext}. */
public final class IrisShadowRenderer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final float DEFAULT_SHADOW_ANGLE = 0.25F;

    private final float shadowDistance;
    private final float nearPlane;
    private final float farPlane;
    private final float intervalSize;
    private final float sunPathRotation;
    private final float renderDistanceMultiplier;
    private final float entityShadowDistanceMultiplier;
    private final int resolution;
    private final Float fov;
    private final boolean shouldRenderEntities;
    private final boolean shouldRenderBlockEntities;
    private final boolean shouldRenderPlayer;

    private volatile DebugInfo debugInfo;
    private TerrainStatus loggedTerrainSkip;
    private Matrix4f lastModelView = new Matrix4f();
    private Matrix4f lastProjection = new Matrix4f();

    public IrisShadowRenderer(float shadowDistance, float nearPlane, float farPlane, float intervalSize,
                              float sunPathRotation, float renderDistanceMultiplier,
                              float entityShadowDistanceMultiplier, int resolution) {
        this(shadowDistance, nearPlane, farPlane, intervalSize, sunPathRotation, renderDistanceMultiplier,
                entityShadowDistanceMultiplier, resolution, null, true, true, true);
    }

    public IrisShadowRenderer(float shadowDistance, float nearPlane, float farPlane, float intervalSize,
                              float sunPathRotation, float renderDistanceMultiplier,
                              float entityShadowDistanceMultiplier, int resolution, Float fov,
                              boolean shouldRenderEntities, boolean shouldRenderBlockEntities,
                              boolean shouldRenderPlayer) {
        if (!Float.isFinite(shadowDistance) || shadowDistance < 0.0F
                || !Float.isFinite(nearPlane) || nearPlane < 0.0F
                || !Float.isFinite(farPlane) || farPlane <= nearPlane
                || !Float.isFinite(intervalSize) || intervalSize < 0.0F
                || !Float.isFinite(sunPathRotation)
                || !Float.isFinite(renderDistanceMultiplier)
                || !Float.isFinite(entityShadowDistanceMultiplier)
                || resolution <= 0) {
            throw new IllegalArgumentException("Invalid Iris shadow renderer configuration");
        }
        if (fov != null && (!Float.isFinite(fov) || fov <= 0.0F || fov >= 180.0F)) {
            throw new IllegalArgumentException("Shadow FOV must be between 0 and 180 degrees");
        }

        this.shadowDistance = shadowDistance;
        this.nearPlane = nearPlane;
        this.farPlane = farPlane;
        this.intervalSize = intervalSize;
        this.sunPathRotation = sunPathRotation;
        this.renderDistanceMultiplier = renderDistanceMultiplier;
        this.entityShadowDistanceMultiplier = entityShadowDistanceMultiplier;
        this.resolution = resolution;
        this.fov = fov;
        this.shouldRenderEntities = shouldRenderEntities;
        this.shouldRenderBlockEntities = shouldRenderBlockEntities;
        this.shouldRenderPlayer = shouldRenderPlayer;
        this.debugInfo = createDebugInfo(Float.NaN, false, false, TerrainStatus.NOT_RUN, false, false, false);
    }

    public float getShadowDistance() {
        return shadowDistance;
    }

    public float getNearPlane() {
        return nearPlane;
    }

    public float getFarPlane() {
        return farPlane;
    }

    public float getIntervalSize() {
        return intervalSize;
    }

    public float getSunPathRotation() {
        return sunPathRotation;
    }

    public float getRenderDistanceMultiplier() {
        return renderDistanceMultiplier;
    }

    public float getEntityShadowDistanceMultiplier() {
        return entityShadowDistanceMultiplier;
    }

    public int getResolution() {
        return resolution;
    }

    public boolean shouldRenderEntities() {
        return shouldRenderEntities;
    }

    public boolean shouldRenderBlockEntities() {
        return shouldRenderBlockEntities;
    }

    public boolean shouldRenderPlayer() {
        return shouldRenderPlayer;
    }

    public DebugInfo getDebugInfo() {
        return debugInfo;
    }

    public Matrix4f getLastModelView() {
        return new Matrix4f(lastModelView);
    }

    public Matrix4f getLastProjection() {
        return new Matrix4f(lastProjection);
    }

    /**
     * Uses the same celestial phase mapping as Iris. With no level available, time zero in daytime is
     * assumed: this is deterministic and equals the normal sun-angle formula's result at day start.
     */
    public static float calculateShadowAngle(ClientLevel level, float partialTick) {
        if (level == null) {
            return DEFAULT_SHADOW_ANGLE;
        }
        float skyAngle = level.getTimeOfDay(partialTick);
        float shadowAngle = skyAngle < 0.75F ? skyAngle + 0.25F : skyAngle - 0.75F;
        if (!level.isDay()) {
            shadowAngle -= 0.5F;
        }
        return shadowAngle;
    }

    /**
     * Renders one shadow pass. The context owns target binding and viewport restoration; this method
     * owns the entity/block-entity categories and always restores RenderSystem' matrices.
     */
    public void render(WorldRenderer worldRenderer, Camera camera, float partialTick, ShadowContext context) {
        Objects.requireNonNull(worldRenderer, "worldRenderer");
        Objects.requireNonNull(camera, "camera");
        Objects.requireNonNull(context, "context");
        if (shadowDistance == 0.0F) {
            return;
        }

        ClientLevel level = Minecraft.getInstance().level;
        boolean defaultShadowAngle = level == null;
        float shadowAngle = calculateShadowAngle(level, partialTick);
        Vec3 cameraPosition = camera.getPosition();
        double cameraX = cameraPosition.x;
        double cameraY = cameraPosition.y;
        double cameraZ = cameraPosition.z;

        PoseStack modelViewStack = new PoseStack();
        IrisShadowMatrices.createModelViewMatrix(modelViewStack, shadowAngle, intervalSize, sunPathRotation,
                cameraX, cameraY, cameraZ);
        Matrix4f modelView = new Matrix4f(modelViewStack.last().pose());
        Matrix4f projection = fov == null
                ? IrisShadowMatrices.createOrthoMatrix(shadowDistance, nearPlane, farPlane)
                : IrisShadowMatrices.createPerspectiveMatrix(fov);
        this.lastModelView = new Matrix4f(modelView);
        this.lastProjection = new Matrix4f(projection);

        boolean playerOnly = !shouldRenderEntities && shouldRenderPlayer;
        boolean entitiesAttempted = false;
        boolean blockEntitiesAttempted = false;
        boolean buffersFlushed = false;
        boolean flushNeeded = false;
        boolean contextBeginAttempted = false;
        TerrainStatus terrainStatus = TerrainStatus.NOT_RUN;
        RenderSystemState renderSystemState = new RenderSystemState();

        try {
            renderSystemState.enter(modelView, projection);
            contextBeginAttempted = true;
            context.begin(new Matrix4f(modelView), new Matrix4f(projection), resolution, resolution);
            renderSystemState.applyShadow(modelView, projection);

            if (context.supportsTerrain()) {
                terrainStatus = context.renderTerrain(worldRenderer, camera, partialTick,
                        new Matrix4f(modelView), new Matrix4f(projection), cameraX, cameraY, cameraZ)
                        ? TerrainStatus.RENDERED : TerrainStatus.SKIPPED_CALLBACK;
            } else {
                terrainStatus = TerrainStatus.SKIPPED_UNSUPPORTED;
            }
            if (terrainStatus == TerrainStatus.RENDERED) {
                loggedTerrainSkip = null;
            } else {
                logTerrainSkip(terrainStatus);
            }

            renderSystemState.applyShadow(modelView, projection);
            if (shouldRenderEntities || playerOnly) {
                entitiesAttempted = true;
                flushNeeded = true;
                worldRenderer.renderShadowEntities(cameraX, cameraY, cameraZ, modelView, projection,
                        playerOnly, renderDistanceMultiplier, entityShadowDistanceMultiplier, shadowDistance);
            }
            if (shouldRenderBlockEntities) {
                blockEntitiesAttempted = true;
                flushNeeded = true;
                worldRenderer.renderShadowBlockEntities(cameraX, cameraY, cameraZ, true, modelView, projection,
                        renderDistanceMultiplier, entityShadowDistanceMultiplier, shadowDistance);
            }
        } finally {
            try {
                if (flushNeeded) {
                    worldRenderer.flushShadowBuffers();
                    buffersFlushed = true;
                }
            } finally {
                try {
                    if (contextBeginAttempted) {
                        context.end();
                    }
                } finally {
                    renderSystemState.restore();
                    debugInfo = createDebugInfo(shadowAngle, defaultShadowAngle, playerOnly, terrainStatus,
                            entitiesAttempted, blockEntitiesAttempted, buffersFlushed);
                }
            }
        }
    }

    private void logTerrainSkip(TerrainStatus status) {
        if (loggedTerrainSkip == status) {
            return;
        }
        if (status == TerrainStatus.SKIPPED_UNSUPPORTED) {
            LOGGER.warn("Iris shadow context does not support terrain; skipping terrain shadows.");
        } else {
            LOGGER.warn("Iris shadow terrain callback is unavailable or declined; skipping terrain shadows.");
        }
        loggedTerrainSkip = status;
    }

    private static final class RenderSystemState {
        private final PoseStack stack = RenderSystem.getModelViewStack();
        private final PoseStack.Pose savedTop = stack.last();
        private final Matrix4f savedModelView = new Matrix4f(RenderSystem.getModelViewMatrix());
        private final Matrix4f savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        private final VertexSorting savedSorting = RenderSystem.getVertexSorting();
        private final Matrix4f savedStackPose = new Matrix4f(savedTop.pose());
        private final Matrix3f savedStackNormal = new Matrix3f(savedTop.normal());
        private PoseStack.Pose shadowTop;
        private boolean pushed;

        private void enter(Matrix4f modelView, Matrix4f projection) {
            stack.pushPose();
            pushed = true;
            shadowTop = stack.last();
            applyShadow(modelView, projection);
        }

        private void applyShadow(Matrix4f modelView, Matrix4f projection) {
            stack.last().pose().set(modelView);
            stack.last().normal().identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f(projection), VertexSorting.ORTHOGRAPHIC_Z);
            VRenderSystem.applyMVP(modelView, projection);
        }

        private void restore() {
            if (pushed) {
                if (stack.last() != shadowTop) {
                    LOGGER.warn("Iris shadow pass left an unbalanced RenderSystem model-view stack; restoring defensively.");
                }
                stack.popPose();
            }
            if (stack.last() == savedTop) {
                savedTop.pose().set(savedStackPose);
                savedTop.normal().set(savedStackNormal);
            }
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProjection, savedSorting);
            VRenderSystem.applyMVP(savedModelView, savedProjection);
        }
    }

    public enum TerrainStatus {
        NOT_RUN,
        RENDERED,
        SKIPPED_UNSUPPORTED,
        SKIPPED_CALLBACK
    }

    public record DebugInfo(float shadowDistance, float nearPlane, float farPlane, float intervalSize,
                            float sunPathRotation, float renderDistanceMultiplier,
                            float entityShadowDistanceMultiplier, int resolution,
                            boolean shouldRenderEntities, boolean shouldRenderBlockEntities,
                            boolean shouldRenderPlayer, float shadowAngle, boolean defaultShadowAngle,
                            boolean playerOnly, TerrainStatus terrainStatus, boolean entitiesAttempted,
                            boolean blockEntitiesAttempted, boolean buffersFlushed) {
        public String toDebugString() {
            return "Iris shadows: distance=" + shadowDistance + ", near=" + nearPlane + ", far=" + farPlane
                    + ", interval=" + intervalSize + ", resolution=" + resolution + "x" + resolution
                    + ", entities=" + shouldRenderEntities + ", blockEntities=" + shouldRenderBlockEntities
                    + ", player=" + shouldRenderPlayer + ", playerOnly=" + playerOnly
                    + ", terrain=" + terrainStatus + ", angle=" + shadowAngle
                    + (defaultShadowAngle ? " (default)" : "");
        }
    }

    private DebugInfo createDebugInfo(float shadowAngle, boolean defaultShadowAngle, boolean playerOnly,
                                      TerrainStatus terrainStatus, boolean entitiesAttempted,
                                      boolean blockEntitiesAttempted, boolean buffersFlushed) {
        return new DebugInfo(shadowDistance, nearPlane, farPlane, intervalSize, sunPathRotation,
                renderDistanceMultiplier, entityShadowDistanceMultiplier, resolution,
                shouldRenderEntities, shouldRenderBlockEntities, shouldRenderPlayer,
                shadowAngle, defaultShadowAngle, playerOnly, terrainStatus,
                entitiesAttempted, blockEntitiesAttempted, buffersFlushed);
    }
}
