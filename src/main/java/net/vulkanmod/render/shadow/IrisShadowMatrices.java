package net.vulkanmod.render.shadow;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import org.joml.Matrix4f;

/** Matrix construction compatible with Iris' shadow pass. */
public final class IrisShadowMatrices {
    private static final float PERSPECTIVE_NEAR = 0.05F;
    private static final float PERSPECTIVE_FAR = 256.0F;

    private IrisShadowMatrices() {
    }

    public static Matrix4f createOrthoMatrix(float halfPlaneLength, float nearPlane, float farPlane) {
        if (!Float.isFinite(halfPlaneLength) || halfPlaneLength <= 0.0F
                || !Float.isFinite(nearPlane) || !Float.isFinite(farPlane)
                || nearPlane < 0.0F || farPlane <= nearPlane) {
            throw new IllegalArgumentException("Invalid shadow orthographic bounds");
        }

        // JOML constructors consume these values in column-major order.
        return new Matrix4f(
                1.0F / halfPlaneLength, 0.0F, 0.0F, 0.0F,
                0.0F, 1.0F / halfPlaneLength, 0.0F, 0.0F,
                0.0F, 0.0F, 2.0F / (nearPlane - farPlane), 0.0F,
                0.0F, 0.0F, -(farPlane + nearPlane) / (farPlane - nearPlane), 1.0F
        );
    }

    public static Matrix4f createPerspectiveMatrix(float fov) {
        if (!Float.isFinite(fov) || fov <= 0.0F || fov >= 180.0F) {
            throw new IllegalArgumentException("Shadow FOV must be between 0 and 180 degrees");
        }

        float yScale = (float) (1.0 / Math.tan(Math.toRadians(fov) * 0.5));
        return new Matrix4f(
                yScale, 0.0F, 0.0F, 0.0F,
                0.0F, yScale, 0.0F, 0.0F,
                0.0F, 0.0F, (PERSPECTIVE_FAR + PERSPECTIVE_NEAR) / (PERSPECTIVE_NEAR - PERSPECTIVE_FAR), -1.0F,
                0.0F, 0.0F, 2.0F * PERSPECTIVE_FAR * PERSPECTIVE_NEAR / (PERSPECTIVE_NEAR - PERSPECTIVE_FAR), 0.0F
        );
    }

    public static void createBaselineModelViewMatrix(PoseStack target, float shadowAngle, float sunPathRotation) {
        float skyAngle = shadowAngle < 0.25F ? shadowAngle + 0.75F : shadowAngle - 0.25F;

        target.last().normal().identity();
        target.last().pose().identity();
        target.last().pose().translate(0.0F, 0.0F, -100.0F);
        target.mulPose(Axis.XP.rotationDegrees(90.0F));
        target.mulPose(Axis.ZP.rotationDegrees(skyAngle * -360.0F));
        target.mulPose(Axis.XP.rotationDegrees(sunPathRotation));
    }

    public static void snapModelViewToGrid(PoseStack target, float shadowIntervalSize,
                                           double cameraX, double cameraY, double cameraZ) {
        if (!Float.isFinite(shadowIntervalSize) || shadowIntervalSize < 0.0F) {
            throw new IllegalArgumentException("Shadow interval must be finite and non-negative");
        }
        if (shadowIntervalSize == 0.0F) {
            return;
        }

        // Keep Iris' remainder behavior, including negative remainders for negative coordinates.
        float offsetX = (float) cameraX % shadowIntervalSize;
        float offsetY = (float) cameraY % shadowIntervalSize;
        float offsetZ = (float) cameraZ % shadowIntervalSize;
        float halfIntervalSize = shadowIntervalSize / 2.0F;
        offsetX -= halfIntervalSize;
        offsetY -= halfIntervalSize;
        offsetZ -= halfIntervalSize;
        target.last().pose().translate(offsetX, offsetY, offsetZ);
    }

    public static void createModelViewMatrix(PoseStack target, float shadowAngle, float shadowIntervalSize,
                                             float sunPathRotation, double cameraX, double cameraY, double cameraZ) {
        createBaselineModelViewMatrix(target, shadowAngle, sunPathRotation);
        snapModelViewToGrid(target, shadowIntervalSize, cameraX, cameraY, cameraZ);
    }
}
