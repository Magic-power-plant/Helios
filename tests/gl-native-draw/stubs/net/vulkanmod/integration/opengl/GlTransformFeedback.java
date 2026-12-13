package net.vulkanmod.integration.opengl;

import net.vulkanmod.integration.opengl.shader.GlShaderProgramStore;

final class GlTransformFeedback {
    static boolean active() { return false; }
    static void reset() {}
    static void draw(GlShaderProgramStore.Executable executable, GlVertexDraw.Packet packet, Runnable draw) {
        draw.run();
    }
}
