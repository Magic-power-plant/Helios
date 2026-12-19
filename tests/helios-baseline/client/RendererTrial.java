package net.vulkanmod.baseline;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.vulkanmod.Initializer;
import net.vulkanmod.baseline.mixin.ItemPose;
import net.vulkanmod.config.Config;
import net.vulkanmod.config.option.Options;
import net.vulkanmod.config.option.SwitchOption;
import net.vulkanmod.dev.PerformanceProbe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public enum RendererTrial {
    PARTICLES, ITEMS, CHESTS, WEATHER, CLOUDS;

    public static final boolean CANDIDATE = "candidate".equals(System.getProperty("helios.baseline.experiment"));
    static final boolean DYNAMIC_PARTICLES = Boolean.getBoolean("helios.baseline.dynamicParticles");
    private static final boolean PACKED = CANDIDATE || "packed".equals(System.getProperty("helios.baseline.experiment"));
    private static RendererTrial active;
    private final List<Particle> particles = new ArrayList<>();
    private MultiBufferSource.BufferSource buffers;
    private ItemEntity item;
    private ChestTrial chests;
    private long[] cpuNs;
    private int samples;
    private int query;
    private boolean inStage;
    private long start;
    public long work;
    public long hits;

    void prepare(Minecraft mc, int frames) {
        active = this;
        cpuNs = new long[frames];
        mc.options.cloudStatus().set(this == CLOUDS ? CloudStatus.FANCY : CloudStatus.OFF);
        if (this == PARTICLES) {
            verifyParticleOption(mc);
            var sprite = mc.getBlockRenderer().getBlockModel(Blocks.GOLD_BLOCK.defaultBlockState()).getParticleIcon();
            new TrialParticle(mc.level, sprite, 0).verifyVertices(mc.gameRenderer.getMainCamera());
            for (int i = 0; i < 3200; i++) {
                var particle = new TrialParticle(mc.level, sprite, i);
                if (DYNAMIC_PARTICLES) particle.animate(i);
                particles.add(particle);
                mc.particleEngine.add(particle);
            }
        }
        if (this == ITEMS || this == CHESTS) buffers = MultiBufferSource.immediate(new BufferBuilder(512 * 1024));
        if (this == ITEMS) {
            item = new ItemEntity(mc.level, 0, 0, 0, new ItemStack(Items.STONE, 64));
            ((ItemPose) item).trial$setOffset(0.65f);
        }
        if (this == CHESTS) chests = new ChestTrial();
    }

    private static void verifyParticleOption(Minecraft mc) {
        var option = Arrays.stream(Options.getOptimizationOpts())
                .flatMap(block -> Arrays.stream(block.options()))
                .filter(entry -> entry.getName().equals(Component.translatable("vulkanmod.options.particlePacked")))
                .map(SwitchOption.class::cast).findFirst().orElseThrow();
        if (!DYNAMIC_PARTICLES) {
            if (option.isAvailable() || option.currentValue() != PACKED) {
                throw new AssertionError("Particle launch override missing");
            }
            return;
        }
        if (!option.isAvailable() || option.currentValue()) throw new AssertionError("Expected opt-in packing");
        var file = mc.gameDirectory.toPath().resolve("config/vulkanmod_settings.json");
        for (boolean enabled : new boolean[]{true, false, PACKED}) {
            option.setNewValue(enabled);
            option.apply();
            Initializer.CONFIG.write();
            if (option.currentValue() != enabled || Config.load(file).usePackedParticles() != enabled) {
                throw new AssertionError("Particle option failed to persist " + enabled);
            }
        }
    }

    void pin(Minecraft mc) {
        mc.player.setXRot(this == CLOUDS ? -58 : 0);
        mc.level.setRainLevel(this == WEATHER ? 1 : 0);
    }

    void dispose() {
        active = null;
        particles.forEach(Particle::remove);
        particles.clear();
        if (chests != null) chests.invalidate();
        chests = null;
        buffers = null;
        item = null;
    }

    void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || buffers == null) return;
        var stack = event.getPoseStack();
        begin();
        try {
            if (this == CHESTS) {
                chests.render(stack, buffers);
            } else {
                var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(item);
                for (int i = 0; i < 160; i++) {
                    stack.pushPose();
                    try {
                        stack.translate(i % 20 - 9.5, -4 + i / 20, 12);
                        renderer.render(item, 0, 0, stack, buffers, LightTexture.FULL_BRIGHT);
                    } finally {
                        stack.popPose();
                    }
                }
            }
            buffers.endBatch();
        } finally {
            end();
        }
    }

    public boolean running() { return inStage; }

    public boolean measuring() { return start != 0; }

    float particleTime() {
        // Repeat the same interpolation sequence across launches and freeze the capture pose.
        return measuring() ? (samples % 61) / 60.0f : 0.375f;
    }

    public void begin() {
        if (active != this) return;
        // Keep the selected implementation through warmup, fence drain and the screenshot.
        inStage = true;
        if (!PerformanceProbe.settledSample()) return;
        query = PerformanceProbe.gpuStart(name());
        start = System.nanoTime();
    }

    public void end() {
        inStage = false;
        if (!measuring()) return;
        cpuNs[samples++] = System.nanoTime() - start;
        if (this == PARTICLES) hits += PerformanceProbe.frameCount(PerformanceProbe.Count.PARTICLE_PACKED);
        start = 0;
        PerformanceProbe.gpuStop(query);
    }

    Map<String, Object> result() {
        if (samples != cpuNs.length || (work == 0 && this != CLOUDS)) {
            throw new IllegalStateException(name() + " incomplete: samples=" + samples + " work=" + work);
        }
        String variant = System.getProperty("helios.baseline.experiment");
        if (this == PARTICLES) {
            if (work != 3200L * samples || hits != (PACKED ? work : 0)) {
                throw new IllegalStateException("Particle path mismatch " + variant + " work=" + work + " hits=" + hits);
            }
        }
        return Map.of("scene", name(), "candidate", CANDIDATE, "variant", variant,
                "stageCpuNs", cpuNs, "work", work, "hits", hits, "dynamicParticles", DYNAMIC_PARTICLES);
    }
}
