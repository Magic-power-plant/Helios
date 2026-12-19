package com.mojang.blaze3d.systems;

import com.mojang.blaze3d.shaders.FogShape;
import org.joml.Matrix4f;

/** Render-thread checks are outside the scope of these CPU-only facade tests. */
public final class RenderSystem {
    private RenderSystem() {
    }

    public static void assertOnRenderThread() {
    }

    public static Matrix4f getProjectionMatrix() {
        return new Matrix4f();
    }

    public static float getShaderGameTime() {
        return 0.0F;
    }

    public static float getShaderFogStart() {
        return 0.0F;
    }

    public static float getShaderFogEnd() {
        return 0.0F;
    }

    public static float getShaderGlintAlpha() {
        return 1.0F;
    }

    public static float[] getShaderFogColor() {
        return new float[]{1.0F, 1.0F, 1.0F, 1.0F};
    }

    public static FogShape getShaderFogShape() {
        return FogShape.SPHERE;
    }
}
