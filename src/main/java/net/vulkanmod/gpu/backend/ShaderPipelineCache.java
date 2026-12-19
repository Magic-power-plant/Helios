package net.vulkanmod.gpu.backend;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.vulkanmod.Initializer;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.ShaderSources;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * The render thread owns the cache and its compiled objects. A shader that fails to compile is reported and its
 * draws are skipped; every resource reload retries failed compilations. A failing replacement keeps the previous
 * working version.
 */
public final class ShaderPipelineCache<T> {
    private final Map<ResourceLocation, Entry<T>> entries = new HashMap<>();
    private final BiFunction<RenderPipeline, ShaderSources, T> compile;
    private final Consumer<T> retire;
    private final Consumer<T> close;

    public ShaderPipelineCache(BiFunction<RenderPipeline, ShaderSources, T> compile,
                               Consumer<T> retire, Consumer<T> close) {
        this.compile = compile;
        this.retire = retire;
        this.close = close;
    }

    /** The compiled shader, or {@code null} if it failed to compile: skip the draw. */
    @Nullable
    public T get(RenderPipeline pipeline) {
        Entry<T> entry = this.entries.get(pipeline.location());
        if (entry == null) {
            ShaderSources sources = null;
            T compiled = null;
            try {
                sources = ShaderSources.load(pipeline);
                compiled = this.compile.apply(pipeline, sources);
            } catch (RuntimeException failure) {
                reportFailure(pipeline.location(), failure);
            }
            entry = new Entry<>(pipeline, sources, compiled);
            this.entries.put(pipeline.location(), entry);
        }
        return entry.compiled();
    }

    private static void reportFailure(ResourceLocation location, RuntimeException failure) {
        Initializer.LOGGER.error("Custom shader for pipeline {} failed to compile; its draws are skipped until a resource reload",
                location, failure);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui != null) {
            String reason = failure.getMessage() != null ? failure.getMessage() : failure.getClass().getSimpleName();
            if (reason.length() > 200) {
                reason = reason.substring(0, 200) + "...";
            }
            minecraft.gui.getChat().addMessage(Component.translatable("vulkanmod.gpu.shader.failed", location.toString(), reason)
                    .withStyle(ChatFormatting.RED));
        }
    }

    public void reload(ResourceProvider resources) {
        for (var cached : this.entries.entrySet()) {
            Entry<T> previous = cached.getValue();
            ShaderSources sources;
            T replacement;
            try {
                sources = ShaderSources.load(previous.pipeline(), resources);
                if (previous.compiled() != null && sources.equals(previous.sources())) {
                    continue;
                }
                replacement = this.compile.apply(previous.pipeline(), sources);
            } catch (RuntimeException failure) {
                reportFailure(cached.getKey(), failure);
                continue;
            }
            cached.setValue(new Entry<>(previous.pipeline(), sources, replacement));
            if (previous.compiled() != null) {
                this.retire.accept(previous.compiled());
            }
            Initializer.LOGGER.info("Reloaded custom shader for pipeline {}", cached.getKey());
        }
    }

    public void discard(RenderPipeline pipeline) {
        Entry<T> entry = this.entries.get(pipeline.location());
        if (entry != null && entry.pipeline() == pipeline) {
            this.entries.remove(pipeline.location());
            if (entry.compiled() != null) {
                this.retire.accept(entry.compiled());
            }
        }
    }

    public void close() {
        this.entries.values().forEach(entry -> {
            if (entry.compiled() != null) {
                this.close.accept(entry.compiled());
            }
        });
        this.entries.clear();
    }

    private record Entry<T>(RenderPipeline pipeline, @Nullable ShaderSources sources, @Nullable T compiled) {}
}
