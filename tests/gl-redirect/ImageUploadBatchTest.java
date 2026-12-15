package net.vulkanmod.render.texture;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryStack;
import static org.lwjgl.system.MemoryUtil.memAddress;
import static org.junit.jupiter.api.Assertions.*;

class ImageUploadBatchTest {
    @Test
    void interpolationMatchesVanillaWithPaddedRowsAndIndependentAlpha() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var sheet = stack.mallocInt(36);
            var output = stack.mallocInt(16);
            var random = new java.util.Random(123);
            for (int i = 0; i < sheet.capacity(); i++) sheet.put(i, random.nextInt());
            sheet.put(0, 0xffffffff).put(8, 0x00ffffff);
            for (int duration : new int[]{2, 3, 4, 5, 7, 10, 16, 255, 256, 257, 512}) {
                for (int tick = 1; tick < duration; tick++) {
                    double weight = 1.0 - (double) tick / duration;
                    SpritePixels.interpolate(memAddress(sheet), memAddress(sheet) + 32, 72, memAddress(output), 8, 2, weight);
                    for (int pixel = 0; pixel < 16; pixel++) {
                        int index = (pixel / 8) * 18 + pixel % 8;
                        int first = sheet.get(index), second = sheet.get(index + 8);
                        int expected = first & 0xff000000;
                        for (int shift = 0; shift < 24; shift += 8) {
                            int a = (first >>> shift) & 255, b = (second >>> shift) & 255;
                            expected |= (int) (weight * a + (1.0 - weight) * b) << shift;
                        }
                        assertEquals(expected, output.get(pixel));
                    }
                }
            }
        }
    }

    @Test
    void preservesSubresourcesAndSplitsOverlappingWrites() {
        ImageUploadBatch batch = new ImageUploadBatch();
        batch.append(1024, 1, 0, 8, 16, 8, 4);
        assertFalse(batch.canAppend(1, 0, 15, 19, 8, 4));
        assertFalse(batch.canAppend(1, 0, 0, 0, 32, 32));
        assertTrue(batch.canAppend(1, 0, 16, 16, 8, 4));
        assertTrue(batch.canAppend(1, 1, 8, 16, 8, 4));
        assertTrue(batch.canAppend(0, 0, 8, 16, 8, 4));
        var region = batch.regions().get(0);
        assertEquals(1024, region.bufferOffset());
        assertEquals(0, region.bufferRowLength());
        assertEquals(1, region.imageSubresource().mipLevel());
        assertEquals(16, region.imageOffset().y());
        assertEquals(4, region.imageExtent().height());
        batch.clear();
        for (int i = 0; i < ImageUploadBatch.CAPACITY; i++) {
            assertTrue(batch.canAppend(0, 0, i, 0, 1, 1));
            batch.append(i * 4L, 0, 0, i, 0, 1, 1);
        }
        assertFalse(batch.canAppend(0, 0, 1000, 0, 1, 1));
        assertEquals(ImageUploadBatch.CAPACITY, batch.regions().remaining());
    }
}
