package net.vulkanmod.interfaces;

import com.mojang.blaze3d.vertex.VertexConsumer;

public interface ExtendedVertexBuilder {

    static ExtendedVertexBuilder of(VertexConsumer vertexConsumer) {
        if (vertexConsumer instanceof ExtendedVertexBuilder) {
            return (ExtendedVertexBuilder) vertexConsumer;
        }

        return null;
    }

    default boolean canUseFastVertex() {
        return true;
    }

    void vertex(float x, float y, float z, int packedColor, float u, float v, int overlay, int light, int packedNormal);

    default boolean canWriteEntityVertex() {
        return false;
    }

    // The generic fast path does not guarantee support for the 28-byte particle layout.
    default boolean canWriteParticleVertex() {
        return false;
    }

    default void vertex(float x, float y, float z, float u, float v, int packedColor, int light) {}
}
