package net.vulkanmod.vulkan.framebuffer;

import static org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT;
import static org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT;

/** Full attachment values known since the last possible write in one swapchain pass. */
public final class MainPassClearState {
    private int known;
    private float red, green, blue, alpha, depth;

    public void invalidate() {
        known = 0;
    }

    public void onDraw(boolean writesDepth) {
        // A color draw with read-only depth cannot change the previous depth clear.
        known &= writesDepth ? 0 : GL_DEPTH_BUFFER_BIT;
    }

    public int requiredMask(int mask, float r, float g, float b, float a, float d) {
        if ((known & GL_COLOR_BUFFER_BIT) != 0 && red == r && green == g && blue == b && alpha == a) {
            mask &= ~GL_COLOR_BUFFER_BIT;
        }
        if ((known & GL_DEPTH_BUFFER_BIT) != 0 && depth == d) {
            mask &= ~GL_DEPTH_BUFFER_BIT;
        }
        return mask;
    }

    public void record(int mask, float r, float g, float b, float a, float d) {
        if ((mask & GL_COLOR_BUFFER_BIT) != 0) {
            red = r;
            green = g;
            blue = b;
            alpha = a;
        }
        if ((mask & GL_DEPTH_BUFFER_BIT) != 0) depth = d;
        known |= mask;
    }
}
