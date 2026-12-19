package net.vulkanmod.integration.minecraft.client.renderer.chunk;

import net.minecraft.client.renderer.RenderType;

import java.util.List;
import java.util.Objects;

public enum ChunkSectionLayer {
    SOLID(RenderType.solid()),
    CUTOUT_MIPPED(RenderType.cutoutMipped()),
    CUTOUT(RenderType.cutout()),
    TRANSLUCENT(RenderType.translucent()),
    TRIPWIRE(RenderType.tripwire());

    private static final ChunkSectionLayer[] LAYERS = values();
    private static final List<RenderType> CHUNK_BUFFER_LAYERS = RenderType.chunkBufferLayers();
    private final RenderType renderType;

    ChunkSectionLayer(RenderType renderType) {
        this.renderType = renderType;
    }

    public RenderType renderType() {
        return this.renderType;
    }

    public static ChunkSectionLayer fromRenderType(RenderType renderType) {
        if (renderType == null) {
            return SOLID;
        }

        for (ChunkSectionLayer layer : LAYERS) {
            if (layer.renderType == renderType || layer.renderType.equals(renderType)) {
                return layer;
            }
        }

        for (RenderType layer : CHUNK_BUFFER_LAYERS) {
            if (layer == renderType || layer.equals(renderType)) {
                return mapKnownLayer(layer);
            }
        }

        String name = Objects.toString(renderType, "").toLowerCase();
        if (name.contains("tripwire")) return TRIPWIRE;
        if (name.contains("translucent")) return TRANSLUCENT;
        if (name.contains("cutout_mipped") || name.contains("cutoutmipped")) return CUTOUT_MIPPED;
        if (name.contains("cutout")) return CUTOUT;
        return SOLID;
    }

    private static ChunkSectionLayer mapKnownLayer(RenderType renderType) {
        if (renderType == RenderType.tripwire()) return TRIPWIRE;
        if (renderType == RenderType.translucent()) return TRANSLUCENT;
        if (renderType == RenderType.cutoutMipped()) return CUTOUT_MIPPED;
        if (renderType == RenderType.cutout()) return CUTOUT;
        return SOLID;
    }
}
