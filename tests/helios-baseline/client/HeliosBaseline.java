package net.vulkanmod.baseline;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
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
    private enum Phase { TITLE, LOAD, SETTLE, MEASURE, DRAIN, LIFECYCLE, DONE }
    private static OverlayLifecycle lifecycle;

    private static final Logger LOGGER = LogManager.getLogger("HeliosBaseline");
    private static final String WORLD = "Baseline";
    private static final Path ROOT = Path.of(System.getProperty("helios.baseline.directory"));
    private static final String BACKEND = System.getProperty("helios.baseline.backend", "vulkan");
    private static final int WARMUP = Integer.getInteger("helios.baseline.warmup", 240);
    private static final int SAMPLES = Integer.getInteger("helios.baseline.frames", 720);
    private static final int FRAME_LIMIT = Integer.getInteger("helios.baseline.frameLimit", 240);
    private static final boolean SWEEP = Boolean.getBoolean("helios.baseline.sweep");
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
                pinCamera(mc);
                if (frame == WARMUP) JfrRecorder.mark("SAMPLE_START");
                long interval = now - previousFrame;
                long threadCpu = cpu - previousCpu;
                long allocated = allocation - previousAllocation;
                previousFrame = now;
                previousCpu = cpu;
                previousAllocation = allocation;
                if (frame >= WARMUP) samples.add(new Sample(frame - WARMUP, interval, threadCpu, allocated));
                frame++;
                if (frame >= WARMUP + SAMPLES) {
                    evidence.put("jfr", JfrRecorder.stop());
                    if (PerformanceProbe.ENABLED) phase = Phase.DRAIN;
                    else finish(mc);
                }
            }
            case DRAIN -> {
                pinCamera(mc);
                if (PerformanceProbe.complete()) finish(mc);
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
            var player = server.getPlayerList().getPlayer(id);
            player.setDeltaMovement(Vec3.ZERO);
            player.teleportTo(world, -399.5, 110, 155.5, 0, 30);
        }).join();
        for (var entity : com.google.common.collect.ImmutableList.copyOf(mc.level.entitiesForRendering())) {
            if (entity != mc.player) entity.discard();
        }
        mc.options.hideGui = true;
        mc.options.enableVsync().set(false);
        mc.options.framerateLimit().set(FRAME_LIMIT);
        mc.options.renderDistance().set(Integer.getInteger("helios.baseline.distance", 6));
        mc.options.simulationDistance().set(5);
        mc.options.fov().set(70);
    }

    private static void pinCamera(Minecraft mc) {
        mc.player.setYRot(SWEEP ? frame * 0.5f : 0);
        mc.player.setXRot(30);
        if (trial != null) trial.pin(mc);
        mc.player.setDeltaMovement(Vec3.ZERO);
    }

    private static void finish(Minecraft mc) throws Exception {
        phase = Phase.DONE;
        if (trial != null) evidence.put("experiment", trial.result());
        evidence.put("gpuChunkCulling", Boolean.getBoolean("vulkanmod.gpuChunkCulling"));
        evidence.put("syncValidation", Boolean.getBoolean("vulkanmod.syncValidation"));
        evidence.put("sweepCamera", SWEEP);
        var camera = mc.gameRenderer.getMainCamera();
        boolean vulkan = BackendSelection.isVulkan();
        evidence.put("backend", vulkan ? "vulkan" : "opengl");
        if (vulkan) {
            evidence.put("frameQueueSize", Renderer.getFramesNum());
            evidence.put("presentMode", Renderer.getInstance().getSwapChain().getPresentModeName());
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
            if (next < RendererTrial.values().length) {
                prepareTrial(mc, RendererTrial.values()[next]);
                settleUntil = System.nanoTime() + Duration.ofSeconds(2).toNanos();
                return;
            }
        }
        if (Boolean.getBoolean("helios.baseline.overlayLifecycle")) {
            mc.options.hideGui = false;
            lifecycle = new OverlayLifecycle();
            phase = Phase.LIFECYCLE;
        } else {
            mc.stop();
        }
    }

    private static Map<String, Double> summarize(List<Sample> values) {
        double[] intervals = values.stream().mapToDouble(sample -> sample.intervalNs / 1e6).toArray();
        Arrays.sort(intervals);
        return Map.of(
                "medianFrameMs", median(intervals),
                "p95FrameMs", percentile95(intervals),
                "meanFrameMs", Arrays.stream(intervals).average().orElseThrow(),
                "medianFps", 1000.0 / median(intervals),
                "meanAllocatedBytes", values.stream().mapToLong(Sample::allocatedBytes).average().orElseThrow()
        );
    }

    private static double median(double[] sorted) {
        int middle = sorted.length / 2;
        return sorted.length % 2 == 0 ? (sorted[middle - 1] + sorted[middle]) / 2.0 : sorted[middle];
    }

    private static double percentile95(double[] sorted) {
        return sorted[(int) Math.ceil(0.95 * sorted.length) - 1];
    }
}
