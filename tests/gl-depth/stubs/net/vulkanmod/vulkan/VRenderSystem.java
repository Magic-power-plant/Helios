package net.vulkanmod.vulkan;

import net.vulkanmod.integration.opengl.GlCompatState;

public final class VRenderSystem {
    public static GlCompatState getCompatState() { return new GlCompatState(); }
    public static void setViewport(int x, int y, int width, int height) { }
    public static void setScissorBox(int x, int y, int width, int height) { }
    public static void enableScissor() { }
    public static void disableScissor() { }
    public static void enableCull() { }
    public static void disableCull() { }
}
