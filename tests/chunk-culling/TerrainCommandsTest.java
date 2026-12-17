package net.vulkanmod.render.chunk.buffer;

import net.vulkanmod.render.chunk.buffer.DrawBuffers.DrawParameters;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import static org.junit.jupiter.api.Assertions.*;

class TerrainCommandsTest {
    private final TerrainCommands commands = new TerrainCommands(8);

    @Test
    void mergesAndSplitsOnQuadBoundariesWithoutLosingOrder() {
        commands.begin(18);
        var first = draw(12, -1, 24, 7);
        var second = draw(12, -1, 32, 7);
        var third = draw(6, -1, 40, 7);
        commands.append(first);
        commands.append(second);
        commands.append(third);
        assertEquals(2, commands.count());
        var bytes = commands.bytes();
        assertEquals(18, bytes.getInt(0));
        assertEquals(12, bytes.getInt(TerrainCommands.STRIDE));
        assertEquals(36, bytes.getInt(TerrainCommands.STRIDE + 12));
        var verifier = verifier();
        assertTrue(verifier.matches(first));
        assertFalse(verifier.atBoundary());
        assertTrue(verifier.matches(second));
        assertTrue(verifier.matches(third));
        assertTrue(verifier.complete());
        assertFalse(verifier.matches(third));
        assertFalse(verifier().matches(second));
        for (int offset = 0; offset <= 16; offset += 4) {
            int value = bytes.getInt(offset);
            bytes.putInt(offset, value + 1);
            assertFalse(verifier().matches(first));
            bytes.putInt(offset, value);
        }
    }

    @Test
    void gapsInstancesExplicitIndicesAndSectionsAreBarriers() {
        commands.begin(18);
        var draws = new DrawParameters[] {
                draw(6, -1, 0, 1), draw(6, -1, 8, 1), draw(6, -1, 12, 2),
                draw(6, 0, 16, 2), draw(6, -1, 20, 2), draw(6, -1, 24, 2)
        };
        for (int i = 0; i < draws.length; i++) {
            if (i == 5) commands.beginSection();
            commands.append(draws[i]);
        }
        assertEquals(draws.length, commands.count());
        var verifier = verifier();
        for (var draw : draws) assertTrue(verifier.matches(draw));
        assertTrue(verifier.complete());
        commands.begin(18);
        commands.append(draws[0]);
        assertEquals(1, commands.count());
        assertEquals(TerrainCommands.STRIDE, commands.bytes().remaining());
    }

    private TerrainCommands.Verifier verifier() {
        return new TerrainCommands.Verifier(MemoryUtil.memAddress(commands.bytes()), commands.count(), 18);
    }

    private static DrawParameters draw(int count, int first, int vertex, int instance) {
        var draw = new DrawParameters();
        draw.set(count, first, vertex, instance);
        return draw;
    }
}
