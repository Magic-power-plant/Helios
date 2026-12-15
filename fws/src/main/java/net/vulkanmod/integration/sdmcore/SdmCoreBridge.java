package net.vulkanmod.integration.sdmcore;

import imgui.ImGui;
import imgui.ImDrawData;
import imgui.flag.ImGuiBackendFlags;
import imgui.flag.ImGuiConfigFlags;
import java.util.Map;

/** SDM's native ImGui context and widgets remain original; only its GL renderer is replaced. */
public final class SdmCoreBridge {
    private static boolean initialized;
    private SdmCoreBridge() { }

    public static boolean initialize(String sourceVersion) {
        ImGui.getIO().removeConfigFlags(ImGuiConfigFlags.ViewportsEnable);
        // GLFW input is retained, but this backend does not advertise platform-window GL rendering.
        ImGui.getIO().removeBackendFlags(ImGuiBackendFlags.RendererHasViewports);
        initialized = SdmImGuiRenderer.init(sourceVersion);
        if (!initialized) throw new IllegalStateException("SDM ImGui Vulkan backend initialization failed");
        return true;
    }
    public static void newFrame() {
        if (!initialized) initialize("SDM lazy Vulkan init");
        SdmImGuiRenderer.newFrame();
    }
    public static void render(ImDrawData data) {
        if (!initialized) throw new IllegalStateException("SDM ImGui context/backend was not initialized");
        SdmImGuiRenderer.renderDrawData(data);
    }
    public static Map<String, Long> diagnostics() { return SdmImGuiRenderer.diagnostics(); }
    public static void shutdown() {
        if (!initialized) return;
        SdmImGuiRenderer.shutdown();
        initialized = false;
    }
}
