package net.vulkanmod.gpu;

import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Cached {@link RenderPipeline.Legacy} pipelines for code that adapts legacy draws, keyed by shader instance
 * identity, vertex format and mode. Emptied on resource reload, which replaces the shader instances. Render thread only.
 */
public final class LegacyPipelines {
    private static final Map<ShaderInstance, Map<Key, RenderPipeline>> SHADER = new IdentityHashMap<>();
    private static final Map<Key, RenderPipeline> BOUND = new HashMap<>();

    private LegacyPipelines() {
    }

    public static RenderPipeline of(ShaderInstance shader, VertexFormat format, VertexFormat.Mode mode) {
        return SHADER.computeIfAbsent(shader, ignored -> new HashMap<>()).computeIfAbsent(new Key(format, mode),
                key -> RenderPipeline.legacyShader(location("legacy/" + shader.getName()), shader, format, mode));
    }

    public static RenderPipeline bound(VertexFormat format, VertexFormat.Mode mode) {
        return BOUND.computeIfAbsent(new Key(format, mode),
                key -> RenderPipeline.legacyBound(location("legacy/bound"), format, mode));
    }

    /** Drops pipelines of shader instances a resource reload replaced. */
    static void clear() {
        SHADER.clear();
    }

    /** Drops every cached pipeline when the GPU device is shut down. */
    static void clearAll() {
        SHADER.clear();
        BOUND.clear();
    }

    private static ResourceLocation location(String path) {
        return ResourceLocation.fromNamespaceAndPath("vulkanmod", path.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_"));
    }

    private record Key(VertexFormat format, VertexFormat.Mode mode) {}
}
