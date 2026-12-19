package net.vulkanmod.render.chunk.buffer;

import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.chunk.buffer.DrawBuffers.DrawParameters;
import net.vulkanmod.render.chunk.util.StaticQueue;
import net.vulkanmod.vulkan.memory.MappedIndirectBuffer;
import net.vulkanmod.vulkan.memory.buffer.VertexBuffer;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;
import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class TerrainCommandsTest {
    private final TerrainCommands commands = new TerrainCommands(8);

    @Test
    void nativeStreamsStayTogetherAcrossGrowthAlignmentAndSlotReuse() {
        var memory = new MappedIndirectBuffer(16);
        var buffer = new VertexBuffer(16, memory.type) {
            ByteBuffer storage;

            @Override
            public void createBuffer(long size) {
                storage = ByteBuffer.allocateDirect(Math.toIntExact(size));
                bufferSize = size;
                dataPtr = MemoryUtil.memAddress(storage);
            }

            @Override
            public void resizeBuffer(long size) {
                createBuffer(size);
            }
        };
        var vertices = ByteBuffer.allocateDirect(4).put(new byte[]{0, 1, 2, 3}).flip().position(1);
        var instances = ByteBuffer.wrap(new byte[]{0, 4, 5, 0}).position(1).limit(3);
        assertEquals(0, buffer.appendStreams(vertices, null));
        assertEquals(0, buffer.appendStreams(vertices, instances));
        assertEquals(32, buffer.getBufferSize());
        for (int i = 0; i < 5; i++) assertEquals(i + 1, buffer.storage.get(i));
        assertEquals(16, buffer.appendStreams(null, instances));
        assertEquals(18, buffer.getUsedBytes());
        assertEquals(4, buffer.storage.get(16));
        assertEquals(1, vertices.position());
        assertEquals(1, instances.position());
        buffer.reset();
        assertEquals(0, buffer.appendStreams(vertices, instances));
    }

    @Test
    void queueRewriteRetainsRevisionOnlyForTheSameOrderedIdentities() {
        var queue = new StaticQueue<Object>(2);
        var first = new Object();
        var second = new Object();
        queue.add(first);
        queue.add(second);
        long initial = queue.revision();
        queue.beginRewrite();
        queue.add(first);
        queue.add(second);
        queue.finishRewrite();
        assertEquals(initial, queue.revision());
        queue.beginRewrite();
        queue.add(second);
        queue.add(first);
        queue.finishRewrite();
        assertNotEquals(initial, queue.revision());
        long swapped = queue.revision();
        queue.beginRewrite();
        queue.add(second);
        queue.finishRewrite();
        assertNotEquals(swapped, queue.revision());
        long shorter = queue.revision();
        queue.beginRewrite();
        queue.add(second);
        queue.add(first);
        queue.finishRewrite();
        assertNotEquals(shorter, queue.revision());
    }

    @Test
    void directionalSelectionRespectsNegativeSectionsAndBothMarginEdges() {
        var sides = new TerrainSelection.Sides();
        assertTrue(sides.sameSelection(new Vec3(-15, 1, 1), new Vec3(-14, 2, 2)));
        // Crossing the neighbouring section's Y margin changes the three-axis selection.
        assertEquals(!DrawBuffers.BANDED_CULLING,
                sides.sameSelection(new Vec3(-15, 0, 1), new Vec3(-14, 1, 2)));
        assertFalse(sides.sameSelection(new Vec3(-16, 0, 1), new Vec3(Math.nextDown(-16.0), 0, 1)));
        double next = Math.nextUp(-15.875);
        boolean equalMasks = DrawBuffers.BANDED_CULLING
                && OrderedSideCulling.bandMask(-15.875, 0, 1, -32, 0, 0)
                == OrderedSideCulling.bandMask(next, 0, 1, -32, 0, 0);
        assertEquals(equalMasks, sides.sameSelection(new Vec3(-15.875, 0, 1), new Vec3(next, 0, 1)));
        assertFalse(sides.sameSelection(new Vec3(-15.875, 0, 1), new Vec3(-15.874, 0, 1)));
        assertFalse(sides.sameSelection(new Vec3(-1, 0, 15.875), new Vec3(-1, 0, Math.nextDown(15.875))));
        assertFalse(sides.sameSelection(new Vec3(1, 16, 1), new Vec3(1, Math.nextDown(16.0), 1)));
        var range = new TerrainSelection.Range();
        range.record(new MappedIndirectBuffer(TerrainCommands.STRIDE), 12, true, false, 1, 1, 12);
        assertTrue(range.sameSelection(new Vec3(-16, 0, 0), new Vec3(-1, 15, 15)));
        assertFalse(range.sameSelection(new Vec3(-16, 0, 0), Vec3.ZERO));
    }

    @Test
    void mappedWritesMergeAtTheAppendOffsetAndSurviveOnlyConsecutiveSlotUses() {
        int stride = TerrainCommands.STRIDE;
        var buffer = new MappedIndirectBuffer(3 * stride);
        var mapped = buffer.mappedStorage(stride);
        mapped.putInt(0, 4321);
        buffer.appendMapped(stride);
        assertNull(buffer.mappedStorage(2 * stride + 1));
        commands.begin(18, buffer.mappedStorage(2 * stride), stride);
        commands.append(draw(12, -1, 24, 7));
        commands.append(draw(12, -1, 32, 7));
        buffer.appendMapped(commands.count() * stride);
        assertEquals(4321, mapped.getInt(0));
        assertEquals(18, mapped.getInt(stride));
        assertEquals(6, mapped.getInt(2 * stride));
        assertEquals(36, mapped.getInt(2 * stride + 12));
        assertThrows(IllegalArgumentException.class, () -> buffer.appendMapped(stride));

        var range = new TerrainSelection.Range();
        range.record(buffer, 18, true, false, 2, 2, 24);
        buffer.reset();
        assertFalse(range.reuse(buffer, 18, true, false));
        buffer.appendMapped(stride);
        assertFalse(range.reuse(buffer, 24, true, false));
        assertFalse(range.reuse(buffer, 18, false, false));
        assertFalse(range.reuse(buffer, 18, true, true));
        assertTrue(range.reuse(buffer, 18, true, false));
        assertEquals(3 * stride, buffer.getUsedBytes());
        assertFalse(range.reuse(buffer, 18, true, false));
        buffer.reset();
        buffer.reset();
        buffer.appendMapped(stride);
        assertFalse(range.reuse(buffer, 18, true, false));
    }

    @Test
    void visibilityIncludesQueueIdentityOrderPublicationAndExactCamera() {
        var queue = new StaticQueue<Integer>(2);
        queue.add(1);
        queue.add(2);
        var selection = new TerrainSelection.Sides();
        var camera = new Vec3(-16, 0, 32);
        selection.capture(queue, 5, camera);
        assertTrue(selection.matches(queue, 5, new Vec3(-16, 0, 32)));
        assertFalse(selection.matches(queue, 6, camera));
        assertFalse(selection.matches(queue, 5, new Vec3(Math.nextDown(-16.0), 0, 32)));
        assertFalse(selection.matches(new StaticQueue<>(2), 5, camera));
        queue.clear();
        queue.add(2);
        queue.add(1);
        assertFalse(selection.matches(queue, 5, camera));
    }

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
