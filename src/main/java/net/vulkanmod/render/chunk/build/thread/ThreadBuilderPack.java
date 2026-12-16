package net.vulkanmod.render.chunk.build.thread;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.vertex.TerrainBuilder;
import net.vulkanmod.render.vertex.TerrainRenderType;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;

public class ThreadBuilderPack {
    private static volatile Function<TerrainRenderType, TerrainBuilder> terrainBuilderConstructor;

    public static void defaultTerrainBuilderConstructor() {
        terrainBuilderConstructor = null;
    }

    public static boolean hasCustomConstructor() {
        return terrainBuilderConstructor != null;
    }

    public static void setTerrainBuilderConstructor(Function<TerrainRenderType, TerrainBuilder> constructor) {
        synchronized (PipelineManager.class) {
            PipelineManager.requireFullTerrainLayout();
            terrainBuilderConstructor = constructor;
        }
    }

    private final Map<TerrainRenderType, TerrainBuilder> builders;

    public ThreadBuilderPack() {
        TerrainGeometryEncoding encoding = PipelineManager.terrainEncoding();
        var custom = terrainBuilderConstructor;
        builders = new EnumMap<>(TerrainRenderType.class);
        try {
            for (TerrainRenderType layer : TerrainRenderType.VALUES) {
                TerrainBuilder builder;
                if (custom == null) {
                    int size = TerrainRenderType.getLayer(layer).renderType().bufferSize()
                            / DefaultVertexFormat.BLOCK.getVertexSize();
                    builder = new TerrainBuilder(size, encoding.newWriter(), layer);
                } else {
                    builder = custom.apply(layer);
                }
                builders.put(layer, builder);
                if (builder.geometryEncoding() != encoding) {
                    throw new IllegalArgumentException("Terrain builder layout mismatch for " + layer);
                }
            }
        } catch (RuntimeException | Error failure) {
            freeAll();
            throw failure;
        }
    }

    public TerrainBuilder builder(TerrainRenderType renderType) {
        return this.builders.get(renderType);
    }

    public void freeAll() {
        this.builders.values().forEach(TerrainBuilder::free);
    }

}
