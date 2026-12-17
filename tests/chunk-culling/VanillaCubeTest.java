package net.vulkanmod.render.chunk.cull;

import net.minecraft.core.Direction;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VanillaCubeTest {
    @Test
    void allSixFacesRequireBothTrianglesToWindOutwardOnTheBoundary() {
        for (Direction face : Direction.values()) {
            int[] data = new int[32];
            int axis = face.getAxis().ordinal();
            int sign = face.getAxisDirection().getStep();
            for (int vertex = 0; vertex < 4; vertex++) {
                int corner = (vertex * sign + 1) & 3;
                int offset = vertex * 8;
                data[offset + axis] = Float.floatToRawIntBits(sign > 0 ? 1 : 0);
                data[offset + (axis + 1) % 3] = Float.floatToRawIntBits(corner == 1 || corner == 2 ? 1 : 0);
                data[offset + (axis + 2) % 3] = Float.floatToRawIntBits(corner >= 2 ? 1 : 0);
            }
            assertTrue(VanillaCube.outwardFace(data, face));
            assertFalse(VanillaCube.outwardFace(data, face.getOpposite()));
            int[] invalid = data.clone();
            invalid[axis] = Float.floatToRawIntBits(0.5f);
            assertFalse(VanillaCube.outwardFace(invalid, face));
            System.arraycopy(data, 0, invalid, 0, 8);
            System.arraycopy(data, 8, invalid, 24, 8);
            assertFalse(VanillaCube.outwardFace(invalid, face));
            System.arraycopy(data, 24, invalid, 8, 8);
            assertFalse(VanillaCube.outwardFace(invalid, face));
        }
    }

    @Test
    void translatedCubeMustStayInSection() {
        assertTrue(VanillaCube.insideSection(new Vector3f(15, 0, 15)));
        assertFalse(VanillaCube.insideSection(new Vector3f(-0.01f, 0, 0)));
        assertFalse(VanillaCube.insideSection(new Vector3f(15, 15.01f, 0)));
        assertFalse(VanillaCube.insideSection(new Vector3f(15, 0, Float.NaN)));
    }
}
