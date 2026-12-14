package net.vulkanmod.integration.opengl;

import com.google.gson.GsonBuilder;
import com.lowdragmc.lowdraglib.gui.modular.IUIHolder;
import com.lowdragmc.lowdraglib.gui.modular.ModularUIGuiContainer;
import com.lowdragmc.lowdraglib.gui.widget.SceneWidget;
import com.lowdragmc.lowdraglib.test.ui.TestSceneObject;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.sixik.v2.color.RGB;
import net.sixik.v2.enums.MouseClick;
import net.sixik.v2.widgets.button.ButtonUIComponent;
import net.sixik.v2.widgets.screen.UIScreen;
import net.sixik.v2.widgets.screen.UIScreenWrapper;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.util.ScreenshotUtil;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.glfw.GLFW;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Development-only driver for actual, installed SDM/LDLib screens. No synthetic GL calls or world reuse. */
@Mod.EventBusSubscriber(modid = "vulkanmod", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class UiLibrariesRuntime {
    private static final Logger LOGGER = LogManager.getLogger("HeliosUiLibrariesRuntime");
    private static final Map<String, Object> EVIDENCE = new LinkedHashMap<>();
    private static final int REQUIRED_FRAMES = 300;
    private static String stage = "NEW";
    private static Path gameDir;
    private static TitleScreen title;
    private static SdmScreen sdm;
    private static ModularUIGuiContainer ldScreen;
    private static GlCallsiteDispatch.Snapshot scissorBefore;
    private static long sceneDepthBefore;
    private static int sdmFrames;
    private static int ldFrames;
    private static int waitFrames;
    private static long started;
    private static boolean sdmScreenshot;
    private static boolean ldScreenshot;
    private static String worldName;

    private UiLibrariesRuntime() { }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !Boolean.getBoolean("vulkanmod.uiLibsRuntime")
                || stage.equals("FAILED") || stage.equals("DONE")) return;
        Minecraft mc = Minecraft.getInstance();
        if (!RenderSystem.isOnRenderThread() || mc.getOverlay() != null || Renderer.getInstance() == null) return;
        try {
            if (started == 0) started = System.nanoTime();
            require(System.nanoTime() - started < 300_000_000_000L, "timed out while waiting for real UI/world: " + stage);
            switch (stage) {
                case "NEW" -> {
                    if (!(mc.screen instanceof TitleScreen current)) return;
                    prepare(mc);
                    title = current;
                    validateGpuDepth();
                    sdm = new SdmScreen();
                    stage = "SDM";
                    sdm.openGui();
                    LOGGER.info("UI_LIBS_RUNTIME_STAGE SDM opened original UIScreenWrapper with real ButtonUIComponent");
                }
                case "SDM" -> {
                    require(mc.screen instanceof UIScreenWrapper wrapper && wrapper.getScreen() == sdm,
                            "SDM screen was closed or replaced before verification");
                    if (sdmFrames < REQUIRED_FRAMES) return;
                    capture("sdm-ui.png");
                    sdmScreenshot = true;
                    EVIDENCE.put("sdmFrames", sdmFrames);
                    EVIDENCE.put("sdmScreenshot", "sdm-ui.png");
                    EVIDENCE.put("sdmActualWrapper", mc.screen.getClass().getName());
                    mc.setScreen(title);
                    stage = "RETURN_TITLE";
                    waitFrames = 0;
                    publish(false, null);
                }
                case "RETURN_TITLE" -> {
                    require(mc.screen instanceof TitleScreen && mc.level == null, "expected title before isolated world creation");
                    if (++waitFrames < 10) return;
                    createNewWorld(mc);
                }
                case "WORLD_REQUESTED" -> {
                    if (mc.level == null || mc.player == null) return;
                    if (mc.screen != null) return;
                    openLd(mc, true);
                    stage = "LDLIB";
                }
                case "LDLIB" -> {
                    require(mc.screen == ldScreen, "LDLib screen was closed or replaced before verification");
                    if (ldFrames < REQUIRED_FRAMES) return;
                    var after = GlCallsiteDispatch.diagnostics("glScissor");
                    var delta = delta(scissorBefore, after);
                    EVIDENCE.put("ldScissorBefore", snapshot(scissorBefore));
                    EVIDENCE.put("ldScissorAfter", snapshot(after));
                    EVIDENCE.put("ldScissorDelta", delta);
                    var programs = GlProgramRuntime.statistics();
                    var depthReads = GlDepthReadback.diagnostics();
                    EVIDENCE.put("programStatistics", programs);
                    EVIDENCE.put("depthStatistics", depthReads);
                    EVIDENCE.put("lastDepthRead", GlDepthReadback.lastRead());
                    require(programs.getOrDefault("shaderCompileSuccess", 0L) >= 11
                            && programs.getOrDefault("programLinkSuccess", 0L) > 0
                            && programs.getOrDefault("vkDraws", 0L) > 0, "real shader/link/Vulkan draw evidence missing: " + programs);
                    EVIDENCE.put("sceneDepthReadDelta", depthReads.getOrDefault("readsCompleted", 0L) - sceneDepthBefore);
                    require(depthReads.getOrDefault("readsCompleted", 0L) > sceneDepthBefore
                            && depthReads.getOrDefault("failed", 0L) == 0, "real scene depth readback missing or failed: " + depthReads);
                    require(delta.get("entered") > 0 && delta.get("delegatedReturned").equals(delta.get("entered"))
                            && delta.get("wrongThread") == 0 && delta.get("rendererNotReady") == 0 && delta.get("faults") == 0,
                            "actual LDLib screen produced no clean coremod glScissor execution: " + delta);
                    capture("ldlib-ui.png");
                    ldScreenshot = true;
                    EVIDENCE.put("ldFrames", ldFrames);
                    EVIDENCE.put("ldScreenshot", "ldlib-ui.png");
                    EVIDENCE.put("ldActualScreen", ldScreen.getClass().getName());
                    require(sdmScreenshot && ldScreenshot && sdmFrames >= REQUIRED_FRAMES && ldFrames >= REQUIRED_FRAMES,
                            "both actual library screens must have rendered and been captured");
                    stage = "DONE";
                    publish(true, null);
                    LOGGER.info("UI_LIBS_RUNTIME_PASS framesSdm={} framesLd={} scissor={} gameDir={} (F6 switches actual library screens)",
                            sdmFrames, ldFrames, delta, gameDir);
                    // Leave the actual LDLib UI and the new temporary world running. No automatic exit.
                }
                default -> throw new IllegalStateException("unknown stage " + stage);
            }
        } catch (Throwable failure) {
            fail(mc, failure);
        }
    }

    @SubscribeEvent
    public static void onActualScreenRendered(ScreenEvent.Render.Post event) {
        if (!Boolean.getBoolean("vulkanmod.uiLibsRuntime")) return;
        if (stage.equals("LDLIB") && event.getScreen() == ldScreen) {
            // Exclude constructor/init and the first frame: count only subsequent original UI rendering.
            if (ldFrames == 0) {
                scissorBefore = GlCallsiteDispatch.diagnostics("glScissor");
                sceneDepthBefore = GlDepthReadback.diagnostics().getOrDefault("readsCompleted", 0L);
            }
            ldFrames++;
        }
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        if (!stage.equals("DONE") || event.getKey() != GLFW.GLFW_KEY_F6 || event.getAction() != GLFW.GLFW_PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (mc.screen == ldScreen) {
                if (mc.player != null) mc.player.containerMenu = mc.player.inventoryMenu;
                sdm = new SdmScreen();
                sdm.openGui();
            } else if (mc.screen instanceof UIScreenWrapper wrapper && wrapper.getScreen() == sdm) {
                openLd(mc, false);
            }
            // Navigation is not a synthetic click and is not counted as interaction validation.
        } catch (Throwable failure) {
            fail(mc, failure);
        }
    }

    private static void prepare(Minecraft mc) throws Exception {
        gameDir = mc.gameDirectory.toPath().toRealPath();
        EVIDENCE.put("started", Instant.now().toString());
        EVIDENCE.put("gameDir", gameDir.toString());
        EVIDENCE.put("scope", "actual_SDM_and_LDLib_UI_with_real_coremod_scissor_not_full_compatibility");
        EVIDENCE.put("inputTested", false);
        EVIDENCE.put("visualCorrectnessCertified", false);
        require(BackendSelection.isVulkan(), "Vulkan backend required");
        require(!Boolean.getBoolean("vulkanmod.devMode"), "global devMode must remain disabled");
        require(mc.level == null && mc.player == null, "must start at title, without an existing world");
        String isolated = System.getProperty("vulkanmod.uiLibsRuntime.gameDir", "");
        require(!isolated.isBlank() && Path.of(isolated).toRealPath().equals(gameDir), "missing or mismatched dedicated gameDir contract");
        Path saves = gameDir.resolve("saves");
        require(!Files.isSymbolicLink(saves), "saves must not link to another location");
        if (Files.exists(saves)) {
            try (var entries = Files.list(saves)) {
                require(entries.findAny().isEmpty(), "dedicated saves is not empty; never reuse existing worlds");
            }
        }
        Map<String, Object> libraries = new LinkedHashMap<>();
        for (String id : new String[]{"sdm_ui_lib", "ldlib", "architectury"}) {
            require(ModList.get().isLoaded(id), "required real library mod is absent: " + id);
            var info = ModList.get().getModContainerById(id).orElseThrow().getModInfo();
            var file = ModList.get().getModFileById(id);
            require(file != null, "required mod has no actual file: " + id);
            libraries.put(id, Map.of("version", info.getVersion().toString(), "modFile", file.getFile().getFilePath().toString()));
        }
        EVIDENCE.put("libraries", libraries);
        EVIDENCE.put("sdmClassOrigin", origin(UIScreen.class));
        EVIDENCE.put("ldClassOrigin", origin(TestSceneObject.class));
        EVIDENCE.put("architecturyClassOrigin", origin(Class.forName("dev.architectury.platform.forge.EventBuses")));
        publish(false, null);
    }

    private static String origin(Class<?> type) {
        var source = type.getProtectionDomain().getCodeSource();
        require(source != null && source.getLocation() != null, "class has no real code source: " + type.getName());
        return source.getLocation().toString();
    }

    private static void validateGpuDepth() {
        var state = net.vulkanmod.vulkan.VRenderSystem.getCompatState();
        var saved = net.vulkanmod.integration.render.RenderStateSnapshot.capture();
        var textures = net.vulkanmod.gl.VkGlTexture.captureTextureState();
        var renderer = Renderer.getInstance();
        var oldPipeline = renderer.getBoundPipeline();
        int oldRead = state.readFramebuffer(), oldDraw = state.drawFramebuffer();
        double oldDepth = state.clearDepth();
        com.mojang.blaze3d.pipeline.TextureTarget target = null;
        java.util.List<Float> actual = new java.util.ArrayList<>();
        try {
            target = new com.mojang.blaze3d.pipeline.TextureTarget(4, 4, true, Minecraft.ON_OSX);
            for (float expected : new float[]{0.25f, 0.75f}) {
                target.bindWrite(true);
                net.vulkanmod.vulkan.VRenderSystem.disableScissor();
                net.vulkanmod.vulkan.VRenderSystem.depthMask(true);
                net.vulkanmod.vulkan.VRenderSystem.clearDepth(expected);
                net.vulkanmod.vulkan.VRenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT);
                net.vulkanmod.gl.VkGlFramebuffer.bindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, target.frameBufferId);
                java.nio.FloatBuffer destination = java.nio.FloatBuffer.allocate(4);
                destination.position(1).limit(2);
                GlDepthReadback.readPixels(1, 1, 1, 1, org.lwjgl.opengl.GL11.GL_DEPTH_COMPONENT,
                        org.lwjgl.opengl.GL11.GL_FLOAT, destination);
                float value = destination.get(1);
                require(destination.position() == 1 && destination.limit() == 2, "GPU readback changed destination range");
                require(Float.isFinite(value) && Math.abs(value - expected) < 0.0001f,
                        "actual GPU depth mismatch expected=" + expected + " got=" + value);
                actual.add(value);
            }
        } finally {
            net.vulkanmod.gl.VkGlFramebuffer.bindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, oldDraw);
            net.vulkanmod.gl.VkGlFramebuffer.bindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, oldRead);
            if (target != null) target.destroyBuffers();
            net.vulkanmod.vulkan.VRenderSystem.clearDepth(oldDepth);
            saved.restore();
            textures.restore();
            renderer.restoreGraphicsPipeline(oldPipeline);
        }
        EVIDENCE.put("knownGpuDepthValues", actual);
        LOGGER.info("UI_LIBS_GPU_DEPTH_PASS actual={}", actual);
    }

    private static void createNewWorld(Minecraft mc) throws Exception {
        worldName = "ui-libs-runtime-" + UUID.randomUUID();
        Path saves = gameDir.resolve("saves");
        Path target = saves.resolve(worldName).normalize();
        require(target.getParent().equals(saves) && !Files.exists(target)
                && !mc.getLevelSource().levelExists(worldName), "new temporary world name must not already exist");
        EVIDENCE.put("temporaryWorld", worldName);
        EVIDENCE.put("temporaryWorldPath", target.toString());
        EVIDENCE.put("reusedExistingWorld", false);
        stage = "WORLD_REQUESTED";
        publish(false, null);
        LOGGER.info("UI_LIBS_RUNTIME_STAGE creating NEW isolated world {}", target);
        mc.createWorldOpenFlows().createFreshLevel(worldName, MinecraftServer.DEMO_SETTINGS,
                WorldOptions.DEMO_OPTIONS, WorldPresets::createNormalWorldDimensions);
    }

    private static void openLd(Minecraft mc, boolean measure) {
        require(mc.level != null && mc.player != null, "real LDLib scene requires a real client level/player");
        if (mc.screen == ldScreen) mc.player.containerMenu = mc.player.inventoryMenu;
        var ui = new TestSceneObject().createUI(IUIHolder.EMPTY, mc.player);
        int scenes = 0;
        for (var widget : ui.getFlatWidgetCollection()) {
            if (widget instanceof SceneWidget scene) {
                scene.setClearColor(0xFF202020);
                scenes++;
            }
        }
        require(scenes > 0, "original TestSceneObject did not create a real SceneWidget");
        ui.initWidgets();
        ldScreen = new ModularUIGuiContainer(ui, mc.player.containerMenu.containerId);
        if (measure) {
            EVIDENCE.put("ldSceneWidgets", scenes);
            EVIDENCE.put("ldEntry", "com.lowdragmc.lowdraglib.test.ui.TestSceneObject.createUI");
            scissorBefore = GlCallsiteDispatch.diagnostics("glScissor");
        }
        mc.setScreen(ldScreen);
        mc.player.containerMenu = ldScreen.getMenu();
        LOGGER.info("UI_LIBS_RUNTIME_STAGE original LDLib TestSceneObject UI opened scenes={}", scenes);
    }

    private static void capture(String name) throws Exception {
        Path output = gameDir.resolve(name);
        try (var image = ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())) {
            image.writeToFile(output);
        }
        require(Files.isRegularFile(output) && Files.size(output) > 0, "screenshot was not written: " + name);
    }

    private static void fail(Minecraft mc, Throwable failure) {
        stage = "FAILED";
        if (mc.player != null && mc.screen == ldScreen) mc.player.containerMenu = mc.player.inventoryMenu;
        LOGGER.error("UI_LIBS_RUNTIME_FAIL", failure);
        try {
            if (gameDir == null) gameDir = mc.gameDirectory.toPath().toAbsolutePath().normalize();
            publish(false, failure);
        } catch (Exception writeFailure) {
            LOGGER.error("UI_LIBS_RUNTIME_FAIL evidence-write", writeFailure);
        }
    }

    private static void publish(boolean pass, Throwable failure) throws Exception {
        EVIDENCE.put("stage", stage);
        EVIDENCE.put("pass", pass);
        EVIDENCE.put("sdmFrames", sdmFrames);
        EVIDENCE.put("ldFrames", ldFrames);
        if (failure != null) {
            EVIDENCE.put("error", failure.toString());
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            EVIDENCE.put("stackTrace", trace.toString());
        }
        Files.createDirectories(gameDir);
        String filename = pass || failure != null ? "ui-libs-runtime.json" : "ui-libs-runtime-progress.json";
        Path temporary = gameDir.resolve(filename + ".tmp");
        Path output = gameDir.resolve(filename);
        Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(EVIDENCE));
        try {
            Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Map<String, Long> snapshot(GlCallsiteDispatch.Snapshot value) {
        return Map.of("entered", value.entered(), "delegatedReturned", value.delegatedReturned(),
                "wrongThread", value.wrongThread(), "rendererNotReady", value.rendererNotReady(), "faults", value.faults());
    }

    private static Map<String, Long> delta(GlCallsiteDispatch.Snapshot before, GlCallsiteDispatch.Snapshot after) {
        return Map.of("entered", after.entered() - before.entered(),
                "delegatedReturned", after.delegatedReturned() - before.delegatedReturned(),
                "wrongThread", after.wrongThread() - before.wrongThread(),
                "rendererNotReady", after.rendererNotReady() - before.rendererNotReady(), "faults", after.faults() - before.faults());
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static final class SdmScreen extends UIScreen {
        @Override
        public boolean onInit() {
            super.onInit();
            setGui(this);
            setSize(300, 140);
            return true;
        }

        @Override
        public void addWidgets() {
            clearWidgets();
            ButtonUIComponent button = new ButtonUIComponent(Component.literal("SDM UI Lib 1.8.3 - real widget"), RGB.create(80, 190, 120)) {
                @Override
                public void onButtonClicked(double x, double y, MouseClick click) {
                    title = Component.literal("SDM click received");
                    EVIDENCE.put("inputTested", true);
                    EVIDENCE.put("sdmClickObserved", true);
                }
            };
            button.setPos(20, 24);
            button.setSize(260, 36);
            addWidget(button);
        }

        @Override
        public void drawWidget(GuiGraphics graphics, int x, int y, int width, int height) {
            super.drawWidget(graphics, x, y, width, height);
            if (stage.equals("SDM")) sdmFrames++;
        }
    }
}
