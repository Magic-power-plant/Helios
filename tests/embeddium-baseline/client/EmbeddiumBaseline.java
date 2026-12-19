package net.vulkanmod.baseline;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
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
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.fml.common.Mod;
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

@Mod("embeddium_baseline")
@Mod.EventBusSubscriber(modid = "embeddium_baseline", value = Dist.CLIENT)
public final class EmbeddiumBaseline {
    private enum Phase { TITLE, LOAD, SETTLE, MEASURE, DONE }

    private static final Logger LOGGER = LogManager.getLogger("EmbeddiumBaseline");
    private static final String WORLD = "Baseline";
    private static final Path ROOT = Path.of(System.getProperty("embeddium.baseline.directory"));
    private static final int WARMUP = Integer.getInteger("embeddium.baseline.warmup", 240);
    private static final int SAMPLES = Integer.getInteger("embeddium.baseline.frames", 720);
    private static final int FRAME_LIMIT = Integer.getInteger("embeddium.baseline.frameLimit", 240);
    private static final boolean SWEEP = Boolean.getBoolean("embeddium.baseline.sweep");
    private static final boolean GPU_TIMING = Boolean.getBoolean("embeddium.baseline.gpuTiming");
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
    public static void tick(TickEvent.RenderTickEvent event) throws Exception {
        if (event.phase != TickEvent.Phase.END || phase == Phase.DONE) return;
        Minecraft mc = Minecraft.getInstance();
        if (++ticks % 120 == 0) LOGGER.info("Baseline phase={} frame={} screen={}", phase, frame,
                mc.screen == null ? "none" : mc.screen.getClass().getSimpleName());
        if (System.nanoTime() > DEADLINE) throw new IllegalStateException("Embeddium baseline timed out in " + phase);
        if (mc.getOverlay() != null) return;

        long now = System.nanoTime();
        long cpu = THREADS.getCurrentThreadCpuTime();
        long allocation = THREADS.getThreadAllocatedBytes(Thread.currentThread().getId());
        switch (phase) {
            case TITLE -> {
                if (!(mc.screen instanceof TitleScreen)) return;
                validateLaunch(mc);
                PresentMonMarkers.pid(ROOT);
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
                settleUntil = System.nanoTime() + Duration.ofSeconds(8).toNanos();
                phase = Phase.SETTLE;
            }
            case SETTLE -> {
                pinCamera(mc);
                if (System.nanoTime() < settleUntil) return;
                previousFrame = now;
                previousCpu = cpu;
                previousAllocation = allocation;
                frame = 0;
                if (GPU_TIMING) GlGpuTimerProbe.start(WARMUP, SAMPLES);
                JfrRecorder.start(ROOT, "embeddium.baseline.jfr", "opengl", WARMUP, SAMPLES);
                phase = Phase.MEASURE;
            }
            case MEASURE -> {
                pinCamera(mc);
                if (frame == WARMUP) {
                    JfrRecorder.mark("SAMPLE_START");
                    PresentMonMarkers.sampleStart(ROOT);
                }
                long interval = now - previousFrame;
                long threadCpu = cpu - previousCpu;
                long allocated = allocation - previousAllocation;
                previousFrame = now;
                previousCpu = cpu;
                previousAllocation = allocation;
                if (frame >= WARMUP) samples.add(new Sample(frame - WARMUP, interval, threadCpu, allocated));
                frame++;
                if (frame >= WARMUP + SAMPLES) finish(mc);
            }
        }
    }

    private static void validateLaunch(Minecraft mc) throws Exception {
        if (!Files.isSameFile(ROOT, mc.gameDirectory.toPath())) throw new IllegalStateException("Unexpected game directory");
        if (!ModList.get().isLoaded("embeddium")) throw new IllegalStateException("Embeddium is not loaded");
        for (String forbidden : List.of("vulkanmod", "ldlib")) {
            if (ModList.get().isLoaded(forbidden)) throw new IllegalStateException("Baseline must not load " + forbidden);
        }
        String mixins = Files.readString(ROOT.resolve("config/embeddium-mixins.properties"));
        if (mixins.lines().anyMatch(line -> line.strip().matches("(?i)^mixin\\.[^=]+=false$"))) {
            throw new IllegalStateException("Embeddium renderer mixins are disabled");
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
        mc.options.hideGui = !Boolean.getBoolean("embeddium.baseline.hud");
        mc.options.enableVsync().set(false);
        mc.options.framerateLimit().set(FRAME_LIMIT);
        mc.options.renderDistance().set(Integer.getInteger("embeddium.baseline.distance", 6));
        mc.options.simulationDistance().set(5);
        mc.options.fov().set(70);
    }

    private static void pinCamera(Minecraft mc) {
        mc.player.setYRot(SWEEP ? frame * 0.5f : 0);
        if (SWEEP) mc.player.yRotO = mc.player.getYRot();
        mc.player.setXRot(30);
        mc.player.setDeltaMovement(Vec3.ZERO);
    }

    private static void finish(Minecraft mc) throws Exception {
        phase = Phase.DONE;
        PresentMonMarkers.sampleStop(ROOT);
        evidence.put("jfr", JfrRecorder.stop());
        if (GPU_TIMING) evidence.put("gpuTiming", GlGpuTimerProbe.finish());
        var camera = mc.gameRenderer.getMainCamera();
        evidence.put("backend", "opengl");
        evidence.put("gpu", GL11.glGetString(GL11.GL_RENDERER));
        evidence.put("driver", GL11.glGetString(GL11.GL_VERSION));
        evidence.put("java", System.getProperty("java.version"));
        evidence.put("lwjgl", Version.getVersion());
        evidence.put("packs", mc.getResourcePackRepository().getSelectedIds());
        evidence.put("resolution", List.of(mc.getWindow().getWidth(), mc.getWindow().getHeight()));
        evidence.put("seed", mc.getSingleplayerServer().overworld().getSeed());
        evidence.put("distance", mc.options.renderDistance().get());
        evidence.put("sweepCamera", SWEEP);
        evidence.put("showHud", !mc.options.hideGui);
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
        evidence.put("embeddiumOptions", JsonParser.parseString(
                Files.readString(ROOT.resolve("config/embeddium-options.json"))));
        evidence.put("embeddiumMixins", Files.readString(ROOT.resolve("config/embeddium-mixins.properties")));

        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(ROOT.resolve("world.png"));
        }
        Files.writeString(ROOT.resolve("capture.json"), new GsonBuilder().setPrettyPrinting().create().toJson(evidence));
        mc.stop();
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
