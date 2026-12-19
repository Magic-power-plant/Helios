package net.vulkanmod.backend;

/** CPU-only facade tests do not initialise Forge's paths or select a real rendering backend. */
public final class BackendSelection {
    private BackendSelection() {
    }

    public static boolean isVulkan() {
        return true;
    }

    public static boolean isOpenGl() {
        return false;
    }
}
