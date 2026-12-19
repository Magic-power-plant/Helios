package net.vulkanmod.baseline;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.shader.SPIRVUtils;
import net.vulkanmod.vulkan.util.ScreenshotUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.LongAdder;

/** One isolated launch. GUI and reload start only after the terrain sample drains. */
public final class SceneProfile {
    public static final boolean OPTIMIZE = Boolean.getBoolean("helios.baseline.shaderOptimization");
    public static final LongAdder shaderNs = new LongAdder();
    public static final LongAdder pipelineNs = new LongAdder();
    public static long passBeginNs;
    public static long passEndNs;
    private static final int WARMUP = 120;
    private static final int SAMPLES = 360;
    private static SceneProfile recording;
    private final Map<String, Object> results = new LinkedHashMap<>();
    private final List<GuiFrame> hud = new ArrayList<>();
    private final List<GuiFrame> inventory = new ArrayList<>();
    private boolean screen;
    private int frames;
    private long start;
    private RenderType lastType;
    private BufferBuilder lastBuilder;
    private int batches;
    private int adjacent;
    private CompletableFuture<Void> reload;

    private record GuiFrame(long cpuNs, int batches, int adjacent) {}

    SceneProfile() {
        results.put("shaderOptimization", OPTIMIZE);
        checkpoint("title");
    }

    private void checkpoint(String name) {
        results.put(name, Map.of("compiled", SPIRVUtils.uniqueShaderModulesCompiled(),
                "hits", SPIRVUtils.shaderModuleCacheHits(), "shaderNs", shaderNs.sum(), "pipelineNs", pipelineNs.sum()));
    }

    void begin(Minecraft mc) {
        checkpoint("world");
        results.put("passBeginNs", passBeginNs);
        results.put("passEndNs", passEndNs);
        mc.options.hideGui = false;
        for (int slot = 0; slot < 36; slot++) {
            mc.player.getInventory().setItem(slot, new ItemStack(Items.STONE, slot + 1));
        }
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent public void preHud(RenderGuiEvent.Pre event) { if (!screen) beginFrame(); }
    @SubscribeEvent public void postHud(RenderGuiEvent.Post event) { if (!screen) endFrame(hud); }
    @SubscribeEvent public void preScreen(ScreenEvent.Render.Pre event) {
        if (screen && event.getScreen() instanceof InventoryScreen) beginFrame();
    }
    @SubscribeEvent public void postScreen(ScreenEvent.Render.Post event) {
        if (screen && event.getScreen() instanceof InventoryScreen) endFrame(inventory);
    }

    private void beginFrame() {
        if (++frames <= WARMUP) return;
        lastType = null;
        lastBuilder = null;
        batches = adjacent = 0;
        recording = this;
        start = System.nanoTime();
    }

    public static void batch(RenderType type, BufferBuilder builder) {
        SceneProfile sample = recording;
        if (sample == null) return;
        sample.batches++;
        if (sample.lastType == type && sample.lastBuilder == builder) sample.adjacent++;
        sample.lastType = type;
        sample.lastBuilder = builder;
    }

    private void endFrame(List<GuiFrame> samples) {
        if (recording == null) return;
        recording = null;
        samples.add(new GuiFrame(System.nanoTime() - start, batches, adjacent));
    }

    boolean tick(Minecraft mc, Path root) throws Exception {
        if (reload != null) {
            if (!reload.isDone()) return false;
            reload.join();
            checkpoint("afterReload");
            results.put("hud", hud);
            results.put("inventory", inventory);
            Files.writeString(root.resolve("scenes.json"), new GsonBuilder().create().toJson(results));
            return true;
        }
        if ((screen ? inventory : hud).size() < SAMPLES) return false;
        try (var image = ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())) {
            image.writeToFile(root.resolve(screen ? "inventory.png" : "hud.png"));
        }
        if (!screen) {
            screen = true;
            frames = 0;
            mc.setScreen(new InventoryScreen(mc.player));
        } else {
            MinecraftForge.EVENT_BUS.unregister(this);
            mc.setScreen(null);
            checkpoint("beforeReload");
            reload = mc.reloadResourcePacks();
        }
        return false;
    }
}
