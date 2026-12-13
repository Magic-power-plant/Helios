package net.vulkanmod.integration.opengl;

import com.google.gson.GsonBuilder;
import com.lowdragmc.lowdraglib.client.scene.FBOWorldSceneRenderer;
import com.lowdragmc.lowdraglib.gui.modular.IUIHolder;
import com.lowdragmc.lowdraglib.gui.modular.ModularUIGuiContainer;
import com.lowdragmc.lowdraglib.gui.widget.SceneWidget;
import com.lowdragmc.lowdraglib.test.ui.TestSceneObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.glfw.GLFW;
import net.vulkanmod.vulkan.util.ScreenshotUtil;
import org.lwjgl.opengl.GL11;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Mod.EventBusSubscriber(modid = "vulkanmod", value = Dist.CLIENT)
public final class RenderBaseline {
    private enum Phase { TITLE, LOAD, SETTLE, WORLD, PREVIEW, ROTATE, RESIZE, RESTORE, RELOAD,
        OFFSCREEN, RETURN, REJOIN, REOPEN, FINAL, DONE }

    private static final String WORLD = "Baseline";
    private static final String STAGE = System.getProperty("vulkanmod.baseline.stage");
    private static final Path ROOT = Path.of(System.getProperty("vulkanmod.baseline.directory"));
    private static final boolean VULKAN = STAGE.equals("vulkan");
    private static final boolean LIFECYCLE = Boolean.getBoolean("vulkanmod.baseline.lifecycle");
    private static final long DEADLINE = System.nanoTime() + Duration.ofMinutes(4).toNanos();
    private static final Map<String, Object> evidence = new LinkedHashMap<>();
    private static Phase phase = Phase.TITLE;
    private static long settleUntil;
    private static int frames;
    private static ModularUIGuiContainer preview;
    private static SceneWidget scene;
    private static CompletableFuture<Void> reload;
    private static long worldFrame;
    private static long beforePreview;
    private static long generation;
    private static int composites;
    private static int overlays;
    private static boolean rejoining;

    @SubscribeEvent
    public static void overlay(RenderLevelStageEvent event) {
        if (!LIFECYCLE || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (VULKAN) worldFrame = Renderer.getInstance().getFrameSerial();
        if (phase != Phase.RETURN && phase != Phase.FINAL) return;
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        Vec3 center = Minecraft.getInstance().player.getLookAngle().scale(2);
        LevelRenderer.renderLineBox(event.getPoseStack(), buffers.getBuffer(RenderType.lines()),
                AABB.ofSize(center, 0.5, 0.5, 0.5), 1, 0, 1, 1);
        buffers.endBatch(RenderType.lines());
        overlays++;
    }

    @SubscribeEvent
    public static void before(ScreenEvent.Render.Pre event) {
        if (event.getScreen() != preview || !(phase == Phase.OFFSCREEN || phase == Phase.REOPEN)) return;
        if (VULKAN) beforePreview = Renderer.getInstance().getFrameSerial();
        event.getGuiGraphics().fill(0, 0, 480, 270, 0xff183456);
        event.getGuiGraphics().flush();
    }

    @SubscribeEvent
    public static void after(ScreenEvent.Render.Post event) {
        if (event.getScreen() != preview || !(phase == Phase.OFFSCREEN || phase == Phase.REOPEN)) return;
        Minecraft mc = Minecraft.getInstance();
        var graphics = event.getGuiGraphics();
        graphics.drawString(mc.font, "Inventory", 10, 10, 0xffffff);
        graphics.renderItem(new ItemStack(Items.DIAMOND), 12, 26);
        InventoryScreen.renderEntityInInventoryFollowsMouse(graphics, 440, 96, 38, 0, 0, mc.player);
        graphics.flush();
        if (VULKAN && (worldFrame != beforePreview || beforePreview != Renderer.getInstance().getFrameSerial()
                || !Renderer.isRecording() || VRenderSystem.getCompatState().drawFramebuffer() != 0)) {
            throw new IllegalStateException("World, preview and inventory lost their shared frame or main target");
        }
        composites++;
    }

    @SubscribeEvent
    public static void tick(TickEvent.RenderTickEvent event) throws Exception {
        if (event.phase != TickEvent.Phase.END || phase == Phase.DONE) return;
        Minecraft mc = Minecraft.getInstance();
        if (System.nanoTime() > DEADLINE) throw new IllegalStateException("Baseline timed out in " + phase);
        if (mc.getOverlay() != null) return;
        switch (phase) {
            case TITLE -> {
                if (!(mc.screen instanceof TitleScreen)) return;
                if (!Files.isSameFile(ROOT, mc.gameDirectory.toPath()) || BackendSelection.isVulkan() != VULKAN
                        || BackendSelection.fellBackToOpenGl()) throw new IllegalStateException("Unexpected baseline launch");
                phase = Phase.LOAD;
                if (STAGE.equals("prepare")) {
                    mc.createWorldOpenFlows().createFreshLevel(WORLD, MinecraftServer.DEMO_SETTINGS,
                            WorldOptions.DEMO_OPTIONS, WorldPresets::createNormalWorldDimensions);
                } else {
                    mc.createWorldOpenFlows().loadLevel(mc.screen, WORLD);
                }
            }
            case LOAD -> {
                if (mc.player == null || mc.level == null || mc.screen != null) return;
                prepareScene(mc);
                settleUntil = System.nanoTime() + Duration.ofSeconds(8).toNanos();
                phase = Phase.SETTLE;
            }
            case SETTLE -> {
                pinCamera(mc);
                if (System.nanoTime() < settleUntil) return;
                if (STAGE.equals("prepare")) {
                    finish(mc);
                    return;
                }
                recordEnvironment(mc);
                if (rejoining) {
                    openOffscreen(mc);
                    phase = Phase.REOPEN;
                } else phase = Phase.WORLD;
            }
            case WORLD -> {
                pinCamera(mc);
                if (mc.screen != null) throw new IllegalStateException("Interrupted world capture");
                if (capture(mc, "world")) {
                    openPreview(mc);
                    phase = Phase.PREVIEW;
                }
            }
            case PREVIEW -> {
                if (mc.screen != preview) throw new IllegalStateException("Lost LDLib preview");
                if (capture(mc, "ldlib")) {
                    if (VULKAN) evidence.put("glScissor", GlCallsiteDispatch.diagnostics("glScissor"));
                    if (!LIFECYCLE) {
                        finish(mc);
                        return;
                    }
                    scene.setCameraYawAndPitch(20, 65);
                    phase = Phase.ROTATE;
                }
            }
            case ROTATE -> {
                if (!checkpoint(mc, "rotated", 960, 540)) return;
                if (VULKAN) generation = Renderer.getInstance().getSwapChain().getGeneration();
                GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), 1040, 600);
                phase = Phase.RESIZE;
            }
            case RESIZE -> {
                if (!checkpoint(mc, "resized", 1040, 600)) return;
                checkResize();
                GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), 960, 540);
                phase = Phase.RESTORE;
            }
            case RESTORE -> {
                if (!checkpoint(mc, "restored", 960, 540)) return;
                checkResize();
                closePreview(mc);
                phase = Phase.RELOAD;
                reload = mc.reloadResourcePacks();
            }
            case RELOAD -> {
                if (!reload.isDone()) return;
                reload.join();
                openOffscreen(mc);
                phase = Phase.OFFSCREEN;
            }
            case OFFSCREEN, REOPEN -> {
                if (!checkpoint(mc, phase == Phase.REOPEN ? "reopened" : "offscreen", 960, 540)) return;
                if (composites < 10) throw new IllegalStateException("Missing inventory draws");
                closePreview(mc);
                overlays = 0;
                phase = phase == Phase.REOPEN ? Phase.FINAL : Phase.RETURN;
            }
            case RETURN, FINAL -> {
                if (!checkpoint(mc, phase == Phase.FINAL ? "final" : "returned", 960, 540)) return;
                if (overlays < 10) throw new IllegalStateException("Missing world overlays");
                if (phase == Phase.FINAL) {
                    finish(mc);
                    return;
                }
                phase = Phase.REJOIN;
                mc.level.disconnect();
                mc.clearLevel();
                mc.setScreen(new TitleScreen());
            }
            case REJOIN -> {
                if (!(mc.screen instanceof TitleScreen)) return;
                rejoining = true;
                phase = Phase.LOAD;
                mc.createWorldOpenFlows().loadLevel(mc.screen, WORLD);
            }
        }
    }

    private static void prepareScene(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.submit(() -> {
            var world = server.overworld();
            for (var key : List.of(GameRules.RULE_DAYLIGHT, GameRules.RULE_WEATHER_CYCLE, GameRules.RULE_DOMOBSPAWNING)) {
                world.getGameRules().getRule(key).set(false, server);
            }
            world.setDayTime(6000);
            world.setWeatherParameters(1000000, 0, false, false);
            for (var entity : com.google.common.collect.ImmutableList.copyOf(world.getAllEntities())) {
                if (!(entity instanceof net.minecraft.server.level.ServerPlayer)) entity.discard();
            }
            world.setBlockAndUpdate(new BlockPos(-400, 109, 155), Blocks.STONE.defaultBlockState());
            var player = server.getPlayerList().getPlayer(id);
            player.setDeltaMovement(Vec3.ZERO);
            player.teleportTo(world, -399.5, 110, 155.5, 0, 30);
        }).join();
        mc.options.hideGui = true;
        mc.options.enableVsync().set(false);
        mc.options.framerateLimit().set(260);
    }

    private static void pinCamera(Minecraft mc) {
        mc.player.setYRot(0);
        mc.player.setXRot(30);
        mc.player.setDeltaMovement(Vec3.ZERO);
    }

    private static void recordEnvironment(Minecraft mc) {
        evidence.put("backend", STAGE);
        evidence.put("gpu", VULKAN ? DeviceManager.deviceProperties.deviceNameString() : GL11.glGetString(GL11.GL_RENDERER));
        evidence.put("driver", VULKAN ? Integer.toUnsignedString(DeviceManager.deviceProperties.driverVersion())
                : GL11.glGetString(GL11.GL_VERSION));
        evidence.put("java", System.getProperty("java.version"));
        evidence.put("lwjgl", org.lwjgl.Version.getVersion());
        evidence.put("packs", mc.getResourcePackRepository().getSelectedIds());
        evidence.put("resolution", List.of(mc.getWindow().getWidth(), mc.getWindow().getHeight()));
        evidence.put("seed", mc.getSingleplayerServer().overworld().getSeed());
        evidence.put("distance", mc.options.renderDistance().get());
        evidence.put("simulationDistance", mc.options.simulationDistance().get());
        evidence.put("guiScale", mc.getWindow().getGuiScale());
        evidence.put("fov", mc.options.fov().get());
        for (String mod : List.of("minecraft", "forge", "ldlib", "vulkanmod")) {
            evidence.put(mod + "Version", ModList.get().getModContainerById(mod).orElseThrow().getModInfo().getVersion().toString());
        }
        evidence.put("ldlibFile", ModList.get().getModFileById("ldlib").getFile().getFilePath().toString());
    }

    private static void openPreview(Minecraft mc) {
        var ui = new TestSceneObject().createUI(IUIHolder.EMPTY, mc.player);
        int scenes = 0;
        for (var widget : ui.getFlatWidgetCollection()) {
            if (widget instanceof SceneWidget scene) {
                RenderBaseline.scene = scene;
                scene.setClearColor(0xFF202020);
                scenes++;
            }
        }
        if (scenes == 0) throw new IllegalStateException("Missing LDLib scene");
        evidence.put("sceneWidgets", scenes);
        ui.initWidgets();
        preview = new ModularUIGuiContainer(ui, mc.player.containerMenu.containerId);
        mc.setScreen(preview);
        mc.player.containerMenu = preview.getMenu();
    }

    private static void openOffscreen(Minecraft mc) {
        composites = 0;
        if (VULKAN) evidence.put(rejoining ? "beforeReopen" : "beforeOffscreen", MemoryManager.getInstance().liveImageCount());
        openPreview(mc);
        scene.createScene(mc.level, true);
        scene.setRenderedCore(List.of(mc.player.getOnPos()));
        scene.setClearColor(0);
        scene.setSelfPosition(80, 25);
        scene.setSize(320, 220);
    }

    private static void closePreview(Minecraft mc) {
        mc.player.closeContainer();
        if (scene.getRenderer() instanceof FBOWorldSceneRenderer renderer) renderer.releaseFBO();
        preview = null;
        scene = null;
    }

    private static void checkResize() {
        if (!VULKAN) return;
        long current = Renderer.getInstance().getSwapChain().getGeneration();
        if (current <= generation) throw new IllegalStateException("Swapchain was not recreated");
        generation = current;
    }

    private static boolean checkpoint(Minecraft mc, String name, int width, int height) throws Exception {
        pinCamera(mc);
        if (mc.getWindow().getWidth() != width || mc.getWindow().getHeight() != height || ++frames < 80) return false;
        if (mc.screen != preview) throw new IllegalStateException("Unexpected screen at " + name);
        if (VULKAN) {
            var renderer = Renderer.getInstance();
            var memory = MemoryManager.getInstance();
            evidence.put(name, Map.of("frame", renderer.getFrameSerial(), "submission", renderer.getSubmissionSerial(),
                    "composites", composites, "overlays", overlays,
                    "generation", renderer.getSwapChain().getGeneration(), "buffers", memory.liveBufferCount(),
                    "images", memory.liveImageCount(), "retiring", memory.pendingRetirementCount()));
        }
        saveImage(mc, name, width, height);
        frames = 0;
        return true;
    }

    private static boolean capture(Minecraft mc, String name) throws Exception {
        frames++;
        if (frames < 120) return false;
        if (VULKAN) {
            if (!PerformanceProbe.ENABLED) throw new IllegalStateException("Performance probe disabled");
            if (frames == 120) PerformanceProbe.arm(name);
            if (!PerformanceProbe.complete()) return false;
        }
        var camera = mc.gameRenderer.getMainCamera();
        evidence.put(name + "Camera", List.of(camera.getPosition().toString(), camera.getYRot(), camera.getXRot()));
        evidence.put(name + "Time", mc.level.getDayTime());
        saveImage(mc, name, 960, 540);
        frames = 0;
        return true;
    }

    private static void saveImage(Minecraft mc, String name, int width, int height) throws Exception {
        try (var image = VULKAN ? ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())
                : Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            if (image.getWidth() != width || image.getHeight() != height) throw new IllegalStateException("Unexpected capture size");
            image.writeToFile(ROOT.resolve(name + ".png"));
        }
    }

    private static void finish(Minecraft mc) throws Exception {
        phase = Phase.DONE;
        if (LIFECYCLE && VULKAN) {
            evidence.put("validation", net.vulkanmod.vulkan.Vulkan.ENABLE_VALIDATION_LAYERS);
            evidence.put("glScissor", GlCallsiteDispatch.diagnostics("glScissor"));
            evidence.put("glGetInteger", GlCallsiteDispatch.diagnostics("glGetInteger"));
        }
        Files.writeString(ROOT.resolve("capture.json"), new GsonBuilder().setPrettyPrinting().create().toJson(evidence));
        mc.stop();
    }
}
