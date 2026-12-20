package net.vulkanmod.render.chunk;

import java.util.List;

/** Backend-neutral ordering for the opaque vanilla layers replayed during an Iris shadow pass. */
public final class ShadowTerrainLayerPlan {
    private ShadowTerrainLayerPlan() {
    }

    public static List<String> names() {
        return List.of("solid", "cutout_mipped", "cutout");
    }
}
