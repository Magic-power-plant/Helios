package integrationprobe;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.integration.flywheel.FlywheelCompatAdapter;
import net.vulkanmod.integration.modernui.ModernUiBridge;
import net.vulkanmod.integration.opengl.GlCompatRuntime;
import net.vulkanmod.integration.opengl.GlProgramRuntime;
import net.vulkanmod.integration.sdmcore.SdmCoreBridge;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.util.ScreenshotUtil;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Mod("integrationprobe")
public final class IntegrationProbe {
    private final String scenario = System.getProperty("vulkanmod.integrationCase");
    private final Map<String, Object> evidence = new LinkedHashMap<>();
    private static final BlockPos WHEEL = new BlockPos(-400, 131, 159);
    private int frames;
    private boolean running;
    private boolean finished;
    private CompletableFuture<Void> reload;
    private boolean vulkan;

    public IntegrationProbe() {
        if (scenario != null) MinecraftForge.EVENT_BUS.addListener(this::tick);
    }

    private void tick(TickEvent.RenderTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || finished || mc.getOverlay() != null) return;
        try {
            if (!running) {
                if (mc.screen == null) return;
                System.out.println("INTEGRATION_START " + mc.screen.getClass().getName());
                vulkan = BackendSelection.isVulkan();
                if (!(mc.screen instanceof TitleScreen)) {
                    capture(mc, "startup");
                    throw new IllegalStateException("Unexpected startup screen " + mc.screen);
                }
                if (BackendSelection.embeddiumNeedsRestart()) {
                    Files.writeString(Path.of("restart"), "embeddium");
                    finished = true;
                    mc.stop();
                    return;
                }
                if (vulkan != "vulkan".equals(System.getProperty("vulkanmod.backend"))) throw new IllegalStateException("Fallback");
                if (vulkan && !GlCompatRuntime.isInstalled()) throw new IllegalStateException("Missing GL provider");
                if (vulkan) checkScissorRestore();
                var mods = new LinkedHashMap<String, String>();
                ModList.get().getMods().forEach(mod -> mods.put(mod.getModId(), mod.getVersion().toString()));
                if (!mods.containsKey(scenario)) throw new IllegalStateException("Missing " + scenario);
                evidence.put("mods", mods);
                evidence.put("vulkan", vulkan);
                if (vulkan) {
                    evidence.put("device", DeviceManager.deviceProperties.deviceNameString());
                    evidence.put("driver", Integer.toUnsignedString(DeviceManager.deviceProperties.driverVersion()));
                }
                running = true;
                switch (scenario) {
                    case "modernui" -> Modern.open();
                    case "sdmcore" -> Sdm.open(mc);
                    default -> mc.createWorldOpenFlows().loadLevel(mc.screen, "Baseline");
                }
                return;
            }
            boolean ui = scenario.equals("modernui") || scenario.equals("sdmcore");
            if (!ui && (mc.player == null || mc.screen != null)) return;
            if (reload != null) {
                if (!reload.isDone()) return;
                reload.join();
                reload = null;
            }
            frames++;
            if (!ui) {
                if (frames == 1) setup(mc);
                mc.player.setYRot(0);
                mc.player.setXRot(0);
            }
            long window = mc.getWindow().getWindow();
            switch (frames) {
                case 120 -> capture(mc, "initial");
                case 160 -> GLFW.glfwSetWindowSize(window, 1040, 600);
                case 220 -> {
                    capture(mc, "resized");
                    GLFW.glfwSetWindowSize(window, 960, 540);
                }
                case 260 -> reload = mc.reloadResourcePacks();
                case 360 -> {
                    capture(mc, "reloaded");
                    if (ui) mc.setScreen(new TitleScreen());
                    else if (scenario.equals("create")) wheel(mc, false);
                }
                case 430 -> {
                    capture(mc, "after");
                    if (vulkan && scenario.equals("modernui")) {
                        evidence.put("composites", ModernUiBridge.composites());
                        evidence.put("readbacks", ModernUiBridge.readbacks());
                    }
                    if (vulkan && scenario.equals("sdmcore")) evidence.put("imgui", SdmCoreBridge.diagnostics());
                    if (vulkan && scenario.equals("create")) {
                        var server = mc.getSingleplayerServer();
                        var uuid = mc.player.getUUID();
                        server.submit(() -> {
                            var nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
                            nether.setBlockAndUpdate(new BlockPos(-400, 129, 155), Blocks.STONE.defaultBlockState());
                            server.getPlayerList().getPlayer(uuid).teleportTo(nether, -399.5, 130, 155.5, 0, 0);
                        }).join();
                    } else finish(mc);
                }
                case 460 -> wheel(mc, true);
                case 600 -> {
                    capture(mc, "nether");
                    finish(mc);
                }
            }
        } catch (Throwable failure) {
            finished = true;
            failure.printStackTrace();
            mc.stop();
        }
    }

    private static void checkScissorRestore() {
        var previous = Renderer.getScissor();
        var state = VRenderSystem.getCompatState();
        boolean enabled = state.scissorEnabled();
        int x = state.scissorX(), y = state.scissorY();
        int width = state.scissorWidth(), height = state.scissorHeight();
        try {
            // FancyMenu restores the enable flag before restoring the saved box.
            GlStateManager._disableScissorTest();
            var full = Renderer.getScissor();
            GlStateManager._scissorBox(2, 3, 7, 9);
            if (full == null || !full.equals(Renderer.getScissor())) {
                throw new AssertionError("Disabled scissor clipped the first widget");
            }
            GlStateManager._enableScissorTest();
            var clipped = Renderer.getScissor();
            if (clipped.x() != 2 || clipped.width() != 7 || clipped.height() != 9) {
                throw new AssertionError("Enabling scissor lost the saved box");
            }
        } finally {
            GlStateManager._scissorBox(x, y, width, height);
            if (!enabled) GlStateManager._disableScissorTest();
            Renderer.restoreScissor(previous);
        }
    }

    private void finish(Minecraft mc) throws Exception {
        Files.writeString(Path.of("capture.json"), new GsonBuilder().setPrettyPrinting().create().toJson(evidence));
        finished = true;
        mc.stop();
    }

    private static void inspectWheel(Minecraft mc, Map<String, Object> state) throws Exception {
        String backend = FlywheelCompatAdapter.currentBackendId();
        state.put("backend", backend);
        state.put("dimension", mc.level.dimension().location().toString());
        var grid = net.vulkanmod.render.chunk.WorldRenderer.getInstance().getSectionGrid();
        var section = grid.getSectionAtBlockPos(WHEEL);
        var entity = mc.level.getBlockEntity(WHEEL);
        state.put("wheelPresent", entity != null);
        state.put("ordinaryEntries", section.getCompiledSection().getBlockEntities().stream()
                .filter(candidate -> candidate.getBlockPos().equals(WHEEL)).count());
        if (entity == null || !backend.equals("flywheel:instancing")) return;
        var level = Class.forName("dev.engine_room.flywheel.backend.engine.uniform.LevelUniforms");
        var field = level.getDeclaredField("BUFFER");
        field.setAccessible(true);
        Object uniform = field.get(null);
        var buffer = uniform.getClass().getDeclaredField("buffer");
        buffer.setAccessible(true);
        Object uploaded = buffer.get(uniform);
        int id = (int) uploaded.getClass().getMethod("handle").invoke(uploaded);
        var store = net.vulkanmod.gl.VkGlBuffer.getBuffer(id);
        state.put("levelBytes", store.byteSize());
        if (store.byteSize() == 128) state.put("dimensionWord", store.vertexView(112, 4).getInt());
    }

    private void capture(Minecraft mc, String name) throws Exception {
        var state = new LinkedHashMap<String, Object>();
        state.put("screen", mc.screen == null ? "world" : mc.screen.getClass().getName());
        state.put("context", GLFW.glfwGetCurrentContext());
        if (vulkan) {
            state.put("frame", Renderer.getInstance().getFrameSerial());
            state.put("programs", GlProgramRuntime.statistics());
            if (scenario.equals("oculus")) {
                var iris = Class.forName("net.irisshaders.iris.Iris");
                Object config = iris.getMethod("getIrisConfig").invoke(null);
                var enabled = config.getClass().getMethod("areShadersEnabled");
                if ((boolean) enabled.invoke(config)) throw new IllegalStateException("Oculus shaders active");
                config.getClass().getMethod("setShadersEnabled", boolean.class).invoke(config, true);
                if ((boolean) enabled.invoke(config)) throw new IllegalStateException("Oculus shaders reactivated");
                state.put("irisShaders", false);
            }
            if (scenario.equals("create")) inspectWheel(mc, state);
        }
        try (var image = vulkan ? ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())
                : Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(Path.of(name + ".png"));
        }
        evidence.put(name, state);
        System.out.println("INTEGRATION_CAPTURE " + name + " " + state);
    }

    private void setup(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        server.submit(() -> {
            var level = server.overworld();
            level.setDayTime(6000);
            level.setBlockAndUpdate(new BlockPos(-400, 129, 155), Blocks.STONE.defaultBlockState());
            server.getPlayerList().getPlayer(uuid).teleportTo(level, -399.5, 130, 155.5, 0, 0);
        }).join();
        if (scenario.equals("create")) wheel(mc, true);
        if (vulkan && scenario.equals("embeddium")) {
            int originalOption = mc.options.framerateLimit().get();
            int originalWindow = mc.getWindow().getFramerateLimit();
            try {
                mc.getWindow().setFramerateLimit(originalOption == 90 ? 120 : 90);
                mc.options.framerateLimit().set(90);
                if (mc.getWindow().getFramerateLimit() != 90) {
                    throw new IllegalStateException("Embeddium framerate limit was not synchronized");
                }
                evidence.put("framerateLimit", 90);
            } finally {
                mc.options.framerateLimit().set(originalOption);
                mc.getWindow().setFramerateLimit(originalWindow);
            }
        }
    }

    private void wheel(Minecraft mc, boolean present) {
        var server = mc.getSingleplayerServer();
        server.submit(() -> {
            var level = server.getLevel(mc.level.dimension());
            var block = ForgeRegistries.BLOCKS.getValue(ResourceLocation.tryBuild("create", "water_wheel"));
            var state = block.defaultBlockState();
            if (state.hasProperty(BlockStateProperties.AXIS)) state = state.setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
            level.setBlockAndUpdate(WHEEL, present ? state : Blocks.AIR.defaultBlockState());
        }).join();
    }

    private static final class Modern {
        static void open() {
            icyllis.modernui.mc.MuiModApi.openScreen(new icyllis.modernui.mc.ui.PreferencesFragment());
        }
    }

    private static final class Sdm {
        static void open(Minecraft mc) {
            net.sixik.sdm_core.modules.imgui.init.ImGuiHandler.INSTANCE.onGlfwInit(mc.getWindow().getWindow());
            mc.setScreen(new net.sixik.sdm_core.modules.imgui.ImGuiScreenWrapper(new Page()));
        }

        private static final class Page extends net.sixik.sdm_core.modules.imgui.screen.ImGuiNodeEditorScreen {
            Page() {
                super("SDM Core NodeEditor");
                setScreenSize(560, 320);
            }

            @Override
            public void render(int id, net.minecraft.client.gui.GuiGraphics graphics, int x, int y, float delta) {
                super.render(id, graphics, x, y, delta);
                // Give translucent borders the same backdrop on both clients, independent of the title panorama.
                imgui.ImGui.getBackgroundDrawList().addRectFilled(0, 0, 1040, 600, 0xFF35291F);
                imgui.ImGui.text("SDM Core 2001.3.0");
                imgui.ImGui.button("Renderer test");
                var overlay = imgui.ImGui.getForegroundDrawList();
                overlay.pushClipRect(600, 40, 660, 70, true);
                overlay.addRectFilled(580, 20, 700, 90, 0xFF00FF00);
                overlay.popClipRect();
            }
        }
    }
}
