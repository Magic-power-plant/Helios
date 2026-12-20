package net.vulkanmod.render.shadow;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisShadowMatricesTest {
    @Test
    void buildsIrisCompatibleOrthographicAndPerspectiveMatrices() {
        Matrix4f ortho = IrisShadowMatrices.createOrthoMatrix(32.0F, 0.05F, 256.0F);
        assertEquals(1.0F / 32.0F, ortho.m00(), 1.0e-6F);
        assertEquals(-1.0003906F, ortho.m32(), 1.0e-5F);

        Matrix4f perspective = IrisShadowMatrices.createPerspectiveMatrix(90.0F);
        assertEquals(1.0F, perspective.m00(), 1.0e-6F);
        assertEquals(-1.0F, perspective.m23(), 1.0e-6F);

        assertThrows(IllegalArgumentException.class,
                () -> IrisShadowMatrices.createOrthoMatrix(0.0F, 0.05F, 256.0F));
        assertThrows(IllegalArgumentException.class,
                () -> IrisShadowMatrices.createPerspectiveMatrix(180.0F));
    }

    @Test
    void snapsShadowModelViewToGridWithoutChangingZeroIntervalSemantics() {
        PoseStack zeroInterval = new PoseStack();
        IrisShadowMatrices.createModelViewMatrix(zeroInterval, 0.25F, 0.0F, 0.0F, 3.0, 4.0, 5.0);
        Matrix4f unsnapped = new Matrix4f(zeroInterval.last().pose());

        PoseStack snapped = new PoseStack();
        IrisShadowMatrices.createModelViewMatrix(snapped, 0.25F, 2.0F, 0.0F, 3.0, 4.0, 5.0);

        assertTrue(!unsnapped.equals(snapped.last().pose(), 1.0e-6F));
        assertThrows(IllegalArgumentException.class,
                () -> IrisShadowMatrices.snapModelViewToGrid(new PoseStack(), -1.0F, 0.0, 0.0, 0.0));
    }
}
