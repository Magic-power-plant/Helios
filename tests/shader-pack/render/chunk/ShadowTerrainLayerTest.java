package net.vulkanmod.render.chunk;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ShadowTerrainLayerTest {
    @Test
    void shadowTerrainUsesOnlyVanillaOpaqueLayersInVanillaOrder() {
        List<String> layers = ShadowTerrainLayerPlan.names();

        assertEquals(List.of("solid", "cutout_mipped", "cutout"), layers);
        assertFalse(layers.contains("translucent"));
        assertFalse(layers.contains("tripwire"));
        assertThrows(UnsupportedOperationException.class, () -> layers.add("translucent"));
    }
}
