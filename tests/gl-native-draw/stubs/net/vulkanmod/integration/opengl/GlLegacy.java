package net.vulkanmod.integration.opengl;

final class GlLegacy {
    static final GlLegacy context = new GlLegacy();
    boolean allow(String function) { return true; }
    static void shutdown() {}
}
