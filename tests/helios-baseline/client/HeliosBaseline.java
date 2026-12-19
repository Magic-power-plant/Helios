package net.vulkanmod.baseline;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.forgespi.language.IModInfo;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.chunk.buffer.UploadManager;
import net.vulkanmod.render.chunk.build.task.RecycledSectionTrial;
import net.vulkanmod.render.chunk.build.task.TaskDispatcher;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.util.ScreenshotUtil;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.Version;
import org.lwjgl.opengl.GL11;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Mod.EventBusSubscriber(modid = "vulkanmod", value = Dist.CLIENT)
public final class HeliosBaseline {
    private enum Phase { TITLE, LOAD, SETTLE, MEASURE, DRAIN, WAIT_TITLE, LOAD_SECOND, WAIT_TERRAIN, LIFECYCLE, SCENES, DONE }
    private static SceneProfile scenes;
    private static OverlayLifecycle lifecycle;

    private static final Logger LOGGER = LogManager.getLogger("HeliosBaseline");
    private static final String WORLD = "Baseline";
    private static final String SECOND_WORLD = "BaselineSecond";
    private static final Path ROOT = Path.of(System.getProperty("helios.baseline.directory"));
    private static final String BACKEND = System.getProperty("helios.baseline.backend", "vulkan");
    private static final int WARMUP = Integer.getInteger("helios.baseline.warmup", 240);
    private static final int SAMPLES = Integer.getInteger("helios.baseline.frames", 720);
    private static final int FRAME_LIMIT = Integer.getInteger("helios.baseline.frameLimit", 240);
    private static final boolean SWEEP = Boolean.getBoolean("helios.baseline.sweep");
    private static final boolean MOVE = Boolean.getBoolean("helios.baseline.move");
    private static RemotePlayer movingCamera;
    private static final boolean QUEUE_STRESS = Boolean.getBoolean("helios.baseline.queueStress");
    private static final boolean FRAME_SYNC_STRESS = Boolean.getBoolean("helios.baseline.frameSyncStress");
    private static final boolean WORLD_SWITCH_STRESS = Boolean.getBoolean("helios.baseline.worldSwitchStress");
    private static final boolean CHEST_GRID = Boolean.getBoolean("helios.baseline.chestGrid");
    private static final boolean GRAPH_STRESS = Boolean.getBoolean("helios.baseline.graphStress");
    private static final boolean EXPERIMENT = System.getProperty("helios.baseline.experiment") != null;
    private static RendererTrial trial;
    private static Path output = ROOT;
    private static final long DEADLINE = System.nanoTime() + Duration.ofMinutes(6).toNanos();
    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final List<Sample> samples = new ArrayList<>();
    private static final Map<String, Object> evidence = new LinkedHashMap<>();

    static {
        if (THREADS.isThreadCpuTimeSupported()) THREADS.setThreadCpuTimeEnabled(true);
    }

    private static Phase phase = Phase.TITLE;
    private static long settleUntil;
    private static long previousFrame;
    private static long previousCpu;
    private static long previousAllocation;
    private static long readbackGeneration;
    private static boolean visitedNether;
    private static Thread firstServerThread;
    private static int frame;
    private static int ticks;

    private record Sample(int index, long intervalNs, long renderThreadCpuNs, long allocatedBytes) {}

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (trial != null) trial.draw(event);
    }

    private static void prepareTrial(Minecraft mc, RendererTrial scene) throws Exception {
        trial = scene;
        output = Files.createDirectory(ROOT.resolve(scene.name()));
        scene.prepare(mc, SAMPLES);
        samples.clear();
        evidence.clear();
        frame = 0;
        phase = Phase.SETTLE;
    }

    @SubscribeEvent
    public static void tick(TickEvent.RenderTickEvent event) throws Exception {
        if (event.phase != TickEvent.Phase.END || phase == Phase.DONE) return;
        Minecraft mc = Minecraft.getInstance();
        if (++ticks % 120 == 0) LOGGER.info("Baseline phase={} frame={} screen={}", phase, frame,
                mc.screen == null ? "none" : mc.screen.getClass().getSimpleName());
        if (System.nanoTime() > DEADLINE) throw new IllegalStateException("Helios baseline timed out in " + phase);
        if (mc.getOverlay() != null) return;

        long now = System.nanoTime();
        long cpu = THREADS.getCurrentThreadCpuTime();
        long allocation = THREADS.getThreadAllocatedBytes(Thread.currentThread().getId());
        switch (phase) {
            case TITLE -> {
                if (!(mc.screen instanceof TitleScreen)) return;
                validateLaunch(mc);
                if (Boolean.getBoolean("helios.baseline.sceneProfile")) scenes = new SceneProfile();
                PresentMonMarkers.pid(ROOT);
                if (EXPERIMENT) {
                    Files.writeString(ROOT.resolve("startup.json"), new GsonBuilder().setPrettyPrinting().create().toJson(AtlasTrial.finish()));
                }
                phase = Phase.LOAD;
                if (Files.exists(ROOT.resolve("saves").resolve(WORLD).resolve("level.dat"))) {
                    mc.createWorldOpenFlows().loadLevel(mc.screen, WORLD);
                } else {
                    mc.createWorldOpenFlows().createFreshLevel(WORLD, MinecraftServer.DEMO_SETTINGS,
                            WorldOptions.DEMO_OPTIONS, WorldPresets::createNormalWorldDimensions);
                }
            }
            case LOAD -> {
                if (mc.player == null || mc.level == null || mc.screen != null) return;
                prepareScene(mc);
                if (EXPERIMENT) prepareTrial(mc, RendererTrial.PARTICLES);
                settleUntil = System.nanoTime() + Duration.ofSeconds(8).toNanos();
                phase = Phase.SETTLE;
            }
            case SETTLE -> {
                pinCamera(mc);
                if (System.nanoTime() < settleUntil) return;
                if (PerformanceProbe.ENABLED) PerformanceProbe.arm(trial == null ? "terrain" : trial.name());
                previousFrame = now;
                previousCpu = cpu;
                previousAllocation = allocation;
                frame = 0;
                JfrRecorder.start(output, "helios.baseline.jfr", BACKEND, WARMUP, SAMPLES);
                phase = Phase.MEASURE;
            }
            case MEASURE -> {
                if (FRAME_SYNC_STRESS && frame == WARMUP + 60) {
                    readbackGeneration = Renderer.getCurrentSwapchainGeneration();
                    try (var image = ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())) {
                        image.writeToFile(output.resolve("readback.png"));
                    }
                    Renderer.scheduleSwapChainUpdate();
                }
                if (QUEUE_STRESS) stressQueue(mc, frame - WARMUP);
                if (GRAPH_STRESS) stressGraph(mc, frame - WARMUP);
                pinCamera(mc);
                if (frame == WARMUP) {
                    JfrRecorder.mark("SAMPLE_START");
                    PresentMonMarkers.sampleStart(output);
                }
                long interval = now - previousFrame;
                long threadCpu = cpu - previousCpu;
                long allocated = allocation - previousAllocation;
                previousFrame = now;
                previousCpu = cpu;
                previousAllocation = allocation;
                if (frame >= WARMUP) samples.add(new Sample(frame - WARMUP, interval, threadCpu, allocated));
                frame++;
                if (frame >= WARMUP + SAMPLES) {
                    PresentMonMarkers.sampleStop(output);
                    evidence.put("jfr", JfrRecorder.stop());
                    if (PerformanceProbe.ENABLED) phase = Phase.DRAIN;
                    else finish(mc);
                }
            }
            case DRAIN -> {
                pinCamera(mc);
                if (PerformanceProbe.complete()) finish(mc);
            }
            case WAIT_TITLE -> {
                if (!(mc.screen instanceof TitleScreen) || mc.level != null || mc.player != null
                        || firstServerThread.isAlive()) return;
                if (WorldRenderer.getInstance() != null && WorldRenderer.getLevel() != null) return;
                firstServerThread = null;
                phase = Phase.LOAD_SECOND;
                mc.createWorldOpenFlows().loadLevel(mc.screen, SECOND_WORLD);
            }
            case LOAD_SECOND -> {
                if (mc.player == null || mc.level == null || mc.screen != null) return;
                var save = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT);
                if (!Files.isSameFile(save, ROOT.resolve("saves").resolve(SECOND_WORLD))) {
                    throw new IllegalStateException("Unexpected second save: " + save);
                }
                prepareScene(mc);
                phase = Phase.WAIT_TERRAIN;
            }
            case WAIT_TERRAIN -> {
                if (mc.player == null || mc.level == null || mc.screen != null) return;
                pinCamera(mc);
                var renderer = WorldRenderer.getInstance();
                if (renderer == null || WorldRenderer.getLevel() != mc.level || mc.level.dimension() != Level.OVERWORLD
                        || renderer.getVisibleSectionsCount() == 0 || !renderer.isSectionCompiled(new BlockPos(-400, 109, 155))) return;
                try (var image = ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())) {
                    image.writeToFile(ROOT.resolve("switched.png"));
                }
                LOGGER.info("World switch passed save={} visibleSections={}", SECOND_WORLD, renderer.getVisibleSectionsCount());
                startLifecycle(mc);
            }
            case SCENES -> {
                if (scenes.tick(mc, ROOT)) {
                    phase = Phase.DONE;
                    mc.stop();
                }
            }
            case LIFECYCLE -> {
                if (lifecycle.tick(mc, ROOT)) {
                    lifecycle.close();
                    phase = Phase.DONE;
                    mc.stop();
                }
            }
        }
    }

    private static void validateLaunch(Minecraft mc) throws Exception {
        if (!Files.isSameFile(ROOT, mc.gameDirectory.toPath())) throw new IllegalStateException("Unexpected game directory");
        if (!ModList.get().isLoaded("vulkanmod")) throw new IllegalStateException("Helios is not loaded");
        for (String forbidden : List.of("embeddium", "ldlib")) {
            if (ModList.get().isLoaded(forbidden)) throw new IllegalStateException("Baseline must not load " + forbidden);
        }
        if (BackendSelection.isVulkan() != BACKEND.equals("vulkan")) throw new IllegalStateException("Unexpected backend");
        if (BACKEND.equals("vulkan") && BackendSelection.fellBackToOpenGl()) {
            throw new IllegalStateException("Vulkan baseline fell back to OpenGL");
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
            if (CHEST_GRID) {
                for (int i = 0; i < 64; i++) {
                    BlockPos pos = new BlockPos(-408 + i % 16, 109 + i / 16, 163);
                    world.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
                }
            }
            var player = server.getPlayerList().getPlayer(id);
            if (scenes != null) player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            if (QUEUE_STRESS) player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            player.setDeltaMovement(Vec3.ZERO);
            player.teleportTo(world, -399.5, 110, 155.5, 0, 30);
        }).join();
        for (var entity : com.google.common.collect.ImmutableList.copyOf(mc.level.entitiesForRendering())) {
            if (entity != mc.player) entity.discard();
        }
        mc.options.hideGui = !Boolean.getBoolean("helios.baseline.hud");
        mc.options.enableVsync().set(false);
        mc.options.framerateLimit().set(FRAME_LIMIT);
        mc.options.renderDistance().set(Integer.getInteger("helios.baseline.distance", 6));
        mc.options.simulationDistance().set(5);
        mc.options.fov().set(70);
    }

    private static void pinCamera(Minecraft mc) {
        if (MOVE) {
            // Keep the server player fixed. One 720-frame cycle crosses both sides of x = -400.
            if (movingCamera == null) {
                movingCamera = new RemotePlayer(mc.level, mc.player.getGameProfile());
            }
            double x = -399.5 + 4 * Math.sin(frame * Math.PI / 360);
            movingCamera.moveTo(x, 110, 155.5, 0, 30);
            movingCamera.setOldPosAndRot();
            movingCamera.yHeadRotO = movingCamera.yHeadRot = 0;
            if (mc.getCameraEntity() != movingCamera) mc.setCameraEntity(movingCamera);
        }
        mc.player.setYRot(SWEEP ? frame * 0.5f : 0);
        if (SWEEP) mc.player.yRotO = mc.player.getYRot();
        if (GRAPH_STRESS) {
            int sample = frame - WARMUP;
            float yaw = sample >= 60 && sample < 120 ? 180 : 0;
            mc.player.setYRot(yaw);
            mc.player.yRotO = yaw;
        }
        mc.player.setXRot(30);
        if (trial != null) trial.pin(mc);
        mc.player.setDeltaMovement(Vec3.ZERO);
    }

    // All edits and teleports target the disposable copy in this run's working directory.
    private static void stressQueue(Minecraft mc, int sample) {
        if (WORLD_SWITCH_STRESS && mc.level.dimension() == Level.NETHER && WorldRenderer.getLevel() == mc.level) {
            visitedNether = true;
        }
        if (sample < 0 || sample > 1080 || sample % 12 != 0) return;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (sample < 240) {
            for (int i = 0; i < 32; i++) {
                BlockPos pos = new BlockPos(-406 + i % 16, 109 + i / 16, 160);
                mc.level.setBlock(pos, (sample % 24 == 0 ? Blocks.GLASS : Blocks.STONE).defaultBlockState(), 3);
            }
            WorldRenderer.getInstance().setSectionDirty(-25, 6, 10, true);
            return;
        }
        if (sample > 600 && sample != 720 && sample != 840 && sample != 1080) return;
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(id);
            var target = sample == 840 ? server.getLevel(net.minecraft.world.level.Level.NETHER) : server.overworld();
            int offset = sample <= 600 ? (sample - 240) / 3 : 0;
            player.teleportTo(target, -399.5 + offset, 110, 155.5, 0, 30);
        });
    }

    private static void stressGraph(Minecraft mc, int sample) {
        if (sample == 30) RecycledSectionTrial.enqueue();
        if (sample == 150) mc.options.fov().set(105);
        if (sample == 210) mc.options.fov().set(70);
        if (sample < 240 || sample > 1080 || sample % 60 != 0) return;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.submit(() -> {
            var world = server.overworld();
            var doorway = new BlockPos(-399, 109, 166);
            var boundary = new BlockPos(-400, 109, 161);
            switch (sample) {
                case 240 -> {
                    world.setBlockAndUpdate(new BlockPos(-398, 109, 155), Blocks.STONE.defaultBlockState());
                    world.setBlockAndUpdate(new BlockPos(-399, 110, 159), Blocks.BLUE_STAINED_GLASS.defaultBlockState());
                    world.setBlockAndUpdate(new BlockPos(-397, 110, 159), Blocks.RED_STAINED_GLASS.defaultBlockState());
                    // Split a section into disconnected north and south halves.
                    for (var pos : BlockPos.betweenClosed(-400, 96, 166, -385, 111, 166)) {
                        world.setBlockAndUpdate(pos.immutable(), Blocks.STONE.defaultBlockState());
                    }
                }
                case 300, 360 -> {
                    boolean open = sample == 300;
                    world.setBlockAndUpdate(doorway, (open ? Blocks.AIR : Blocks.STONE).defaultBlockState());
                    server.getPlayerList().getPlayer(id).teleportTo(world, open ? -397.5 : -399.5, 110, 155.5, 0, 30);
                }
                case 420 -> world.setBlockAndUpdate(boundary, Blocks.GLOWSTONE.defaultBlockState());
                case 480 -> world.setBlockAndUpdate(boundary, Blocks.CHEST.defaultBlockState());
                case 540 -> world.setBlockAndUpdate(boundary, Blocks.AIR.defaultBlockState());
                case 600, 720, 960, 1080 -> {
                    int offset = sample == 600 ? 384 : sample == 960 ? -384 : 0;
                    world.setBlockAndUpdate(new BlockPos(-400 + offset, 109, 155), Blocks.STONE.defaultBlockState());
                    server.getPlayerList().getPlayer(id).teleportTo(world, -399.5 + offset, 110, 155.5, 0, 30);
                }
            }
        }).join();
    }

    private static void finish(Minecraft mc) throws Exception {
        phase = Phase.DONE;
        if (trial != null) evidence.put("experiment", trial.result());
        evidence.put("queueStress", QUEUE_STRESS);
        if (WORLD_SWITCH_STRESS) {
            if (!net.vulkanmod.vulkan.Vulkan.SYNC_VALIDATION) throw new IllegalStateException("Sync validation disabled");
            if (!visitedNether || mc.level.dimension() != Level.OVERWORLD || WorldRenderer.getLevel() != mc.level) {
                throw new IllegalStateException("Missing client-side Nether round trip");
            }
            long generation = Renderer.getCurrentSwapchainGeneration();
            if (generation <= readbackGeneration) throw new IllegalStateException("Swapchain was not rebuilt after readback");
            evidence.put("netherRoundTrip", true);
            evidence.put("readbackGeneration", readbackGeneration);
            evidence.put("rebuiltGeneration", generation);
        }
        evidence.put("chestGrid", CHEST_GRID);
        evidence.put("staticMeshes", Boolean.getBoolean("vulkanmod.staticMeshes"));
        evidence.put("cpuIndirect", Boolean.getBoolean("vulkanmod.cpuIndirect"));
        evidence.put("cutoutVertexFog", Boolean.getBoolean("vulkanmod.cutoutVertexFog"));
        evidence.put("cutoutSharedFog", Boolean.getBoolean("vulkanmod.cutoutSharedFog"));
        evidence.put("graphProjection", Boolean.getBoolean("vulkanmod.graphProjection"));
        evidence.put("exactTerrainView", Boolean.getBoolean("vulkanmod.exactTerrainView"));
        evidence.put("movingTerrainCache", Boolean.getBoolean("vulkanmod.movingTerrainCache"));
        evidence.put("moveCamera", MOVE);
        evidence.put("sectionScheduling", Boolean.getBoolean("vulkanmod.sectionScheduling"));
        evidence.put("gpuChunkCulling", Boolean.getBoolean("vulkanmod.gpuChunkCulling"));
        evidence.put("syncValidation", Boolean.getBoolean("vulkanmod.syncValidation"));
        evidence.put("sweepCamera", SWEEP);
        evidence.put("showHud", !mc.options.hideGui);
        var camera = mc.gameRenderer.getMainCamera();
        boolean vulkan = BackendSelection.isVulkan();
        evidence.put("backend", vulkan ? "vulkan" : "opengl");
        if (vulkan) {
            evidence.put("sectionBudgetNs", TaskDispatcher.SECTION_BUDGET_NS);
            evidence.put("sectionBudgetBytes", TaskDispatcher.SECTION_BUDGET_BYTES);
            evidence.put("asyncSectionUploads", UploadManager.ASYNC_SECTIONS);
            evidence.put("frameQueueSize", Renderer.getFramesNum());
            var swapchain = Renderer.getInstance().getSwapChain();
            evidence.put("presentMode", swapchain.getPresentModeName());
            evidence.put("requestedSwapchainImages", swapchain.getRequestedImages());
            evidence.put("swapchainImages", PerformanceProbe.OFFSCREEN ? 0 : swapchain.getImagesNum());
            evidence.put("colorImages", swapchain.getImagesNum());
            evidence.put("colorFormat", swapchain.getFormat());
            evidence.put("depthFormat", swapchain.getDepthFormat());
        }
        evidence.put("gpu", vulkan ? DeviceManager.deviceProperties.deviceNameString() : GL11.glGetString(GL11.GL_RENDERER));
        evidence.put("driver", vulkan ? Integer.toUnsignedString(DeviceManager.deviceProperties.driverVersion())
                : GL11.glGetString(GL11.GL_VERSION));
        evidence.put("java", System.getProperty("java.version"));
        evidence.put("lwjgl", Version.getVersion());
        evidence.put("packs", mc.getResourcePackRepository().getSelectedIds());
        evidence.put("resolution", List.of(mc.getWindow().getWidth(), mc.getWindow().getHeight()));
        evidence.put("seed", mc.getSingleplayerServer().overworld().getSeed());
        evidence.put("distance", mc.options.renderDistance().get());
        evidence.put("simulationDistance", mc.options.simulationDistance().get());
        evidence.put("guiScale", mc.getWindow().getGuiScale());
        evidence.put("fov", mc.options.fov().get());
        evidence.put("frameLimit", mc.options.framerateLimit().get());
        evidence.put("vsync", mc.options.enableVsync().get());
        evidence.put("worldCamera", List.of(camera.getPosition().toString(), camera.getYRot(), camera.getXRot()));
        evidence.put("worldTime", mc.level.getDayTime());
        evidence.put("rain", mc.level.getRainLevel(1));
        evidence.put("entities", mc.level.getEntityCount());
        evidence.put("warmupFrames", WARMUP);
        evidence.put("sampleCount", samples.size());
        evidence.put("summary", summarize(samples));
        evidence.put("samples", samples);

        Map<String, String> mods = new TreeMap<>();
        for (IModInfo mod : ModList.get().getMods()) {
            mods.put(mod.getModId(), mod.getVersion().toString());
        }
        evidence.put("mods", mods);

        try (var image = vulkan ? ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())
                : Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(output.resolve("world.png"));
        }
        Files.writeString(output.resolve("capture.json"), new GsonBuilder().setPrettyPrinting().create().toJson(evidence));
        if (trial != null) {
            int next = trial.ordinal() + 1;
            trial.dispose();
            trial = null;
            if (!Boolean.getBoolean("helios.baseline.particlesOnly") && next < RendererTrial.values().length) {
                prepareTrial(mc, RendererTrial.values()[next]);
                settleUntil = System.nanoTime() + Duration.ofSeconds(2).toNanos();
                return;
            }
        }
        if (scenes != null) {
            scenes.begin(mc);
            phase = Phase.SCENES;
        } else if (WORLD_SWITCH_STRESS) {
            firstServerThread = mc.getSingleplayerServer().getRunningThread();
            mc.level.disconnect();
            mc.clearLevel(new TitleScreen());
            phase = Phase.WAIT_TITLE;
        } else if (Boolean.getBoolean("helios.baseline.overlayLifecycle")) {
            startLifecycle(mc);
        } else {
            mc.stop();
        }
    }

    private static void startLifecycle(Minecraft mc) {
        mc.options.hideGui = false;
        lifecycle = new OverlayLifecycle();
        phase = Phase.LIFECYCLE;
    }

    private static Map<String, Double> summarize(List<Sample> values) {
        double[] intervals = values.stream().mapToDouble(sample -> sample.intervalNs / 1e6).toArray();
        Arrays.sort(intervals);
        return Map.of(
                "medianFrameMs", median(intervals),
                "p95FrameMs", percentile(intervals, 0.95),
                "p99FrameMs", percentile(intervals, 0.99),
                "meanFrameMs", Arrays.stream(intervals).average().orElseThrow(),
                "medianFps", 1000.0 / median(intervals),
                "meanAllocatedBytes", values.stream().mapToLong(Sample::allocatedBytes).average().orElseThrow()
        );
    }

    private static double median(double[] sorted) {
        int middle = sorted.length / 2;
        return sorted.length % 2 == 0 ? (sorted[middle - 1] + sorted[middle]) / 2.0 : sorted[middle];
    }

    private static double percentile(double[] sorted, double fraction) {
        return sorted[(int) Math.ceil(fraction * sorted.length) - 1];
    }
}
