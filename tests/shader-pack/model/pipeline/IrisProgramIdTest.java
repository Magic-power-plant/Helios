package net.vulkanmod.shaderpack.pipeline;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class IrisProgramIdTest {
    @Test
    void exposesIrisSourceNamesAndFallbackChains() {
        assertEquals(31, IrisProgramId.values().length);
        assertEquals("shadow", IrisProgramId.Shadow.sourceName());
        assertEquals("shadow_solid", IrisProgramId.ShadowSolid.sourceName());
        assertSame(IrisProgramId.Shadow, IrisProgramId.ShadowSolid.fallback());
        assertSame(IrisProgramId.Shadow, IrisProgramId.ShadowEntities.fallback());

        assertEquals("gbuffers_basic", IrisProgramId.Basic.sourceName());
        assertSame(IrisProgramId.Basic, IrisProgramId.Line.fallback());
        assertSame(IrisProgramId.Textured, IrisProgramId.TexturedLit.fallback());
        assertSame(IrisProgramId.TexturedLit, IrisProgramId.Terrain.fallback());
        assertSame(IrisProgramId.Terrain, IrisProgramId.TerrainSolid.fallback());
        assertSame(IrisProgramId.Entities, IrisProgramId.EntitiesTrans.fallback());
        assertSame(IrisProgramId.Hand, IrisProgramId.HandWater.fallback());

        assertEquals("gbuffers_block_translucent", IrisProgramId.BlockTrans.sourceName());
        assertEquals("gbuffers_armor_glint", IrisProgramId.ArmorGlint.sourceName());
        assertEquals("final", IrisProgramId.Final.sourceName());
        assertNull(IrisProgramId.Basic.fallback());
        assertNull(IrisProgramId.Final.fallback());
    }
}
