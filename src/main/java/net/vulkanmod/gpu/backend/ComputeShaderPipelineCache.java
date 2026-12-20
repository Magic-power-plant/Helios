package net.vulkanmod.gpu.backend;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.vulkanmod.Initializer;
import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.ShaderSources;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/** Render-thread cache for custom compute programs, with the same reload semantics as graphics programs. */
public final class ComputeShaderPipelineCache<T> {
    private final Map<ResourceLocation, Entry<T>> entries = new HashMap<>();
    private final BiFunction<ComputePipeline, String, T> compile;
    private final Consumer<T> retire;
    private final Consumer<T> close;

    public ComputeShaderPipelineCache(BiFunction<ComputePipeline, String, T> compile,
                                      Consumer<T> retire, Consumer<T> close) {
        this.compile = compile;
        this.retire = retire;
        this.close = close;
    }

    public @Nullable T get(ComputePipeline pipeline) {
        Entry<T> entry = this.entries.get(pipeline.location());
        if (entry == null) {
            String source = null;
            T compiled = null;
            try {
                source = ShaderSources.loadCompute(pipeline);
                compiled = this.compile.apply(pipeline, source);
            } catch (RuntimeException failure) {
                reportFailure(pipeline.location(), failure);
            }
            entry = new Entry<>(pipeline, source, compiled);
            this.entries.put(pipeline.location(), entry);
        }
        return entry.compiled();
    }

    private static void reportFailure(ResourceLocation location, RuntimeException failure) {
        Initializer.LOGGER.error("Compute shader for pipeline {} failed to compile; its dispatches are skipped until a resource reload",
                location, failure);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gui != null) {
            String reason = failure.getMessage() != null ? failure.getMessage() : failure.getClass().getSimpleName();
            if (reason.length() > 200) reason = reason.substring(0, 200) + "...";
            minecraft.gui.getChat().addMessage(Component.translatable("vulkanmod.gpu.shader.failed", location.toString(), reason)
                    .withStyle(ChatFormatting.RED));
        }
    }

    public void reload(ResourceProvider resources) {
        for (var cached : this.entries.entrySet()) {
            Entry<T> previous = cached.getValue();
            try {
                String source = ShaderSources.loadCompute(previous.pipeline(), resources);
                if (previous.compiled() != null && source.equals(previous.source())) continue;
                T replacement = this.compile.apply(previous.pipeline(), source);
                cached.setValue(new Entry<>(previous.pipeline(), source, replacement));
                if (previous.compiled() != null) this.retire.accept(previous.compiled());
                Initializer.LOGGER.info("Reloaded compute shader for pipeline {}", cached.getKey());
            } catch (RuntimeException failure) {
                reportFailure(cached.getKey(), failure);
            }
        }
    }

    public void discard(ComputePipeline pipeline) {
        Entry<T> entry = this.entries.get(pipeline.location());
        if (entry != null && entry.pipeline() == pipeline) {
            this.entries.remove(pipeline.location());
            if (entry.compiled() != null) this.retire.accept(entry.compiled());
        }
    }

    public void close() {
        this.entries.values().forEach(entry -> {
            if (entry.compiled() != null) this.close.accept(entry.compiled());
        });
        this.entries.clear();
    }

    private record Entry<T>(ComputePipeline pipeline, @Nullable String source, @Nullable T compiled) {}
}
