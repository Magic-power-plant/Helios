package net.vulkanmod.render.shaderpack;

import org.joml.Matrix4f;

/** Matrices used by the most recent shadow geometry pass. */
public record ShadowFrame(Matrix4f modelView, Matrix4f projection) {
    public ShadowFrame {
        modelView = new Matrix4f(modelView);
        projection = new Matrix4f(projection);
    }

    public Matrix4f modelView() {
        return new Matrix4f(modelView);
    }

    public Matrix4f projection() {
        return new Matrix4f(projection);
    }
}
