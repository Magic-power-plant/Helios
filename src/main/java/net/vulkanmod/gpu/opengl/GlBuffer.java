package net.vulkanmod.gpu.opengl;

import com.mojang.blaze3d.platform.GlStateManager;
import net.vulkanmod.gpu.GpuBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

final class GlBuffer extends GpuBuffer {
    final int id;
    private final long context;
    private boolean closed;

    GlBuffer(int usage, long size, int id) {
        super(usage, size);
        this.id = id;
        this.context = GlDeviceBackend.requireContext();
    }

    @Override
    protected void readBytes(long offset, ByteBuffer out) {
        this.checkOpen();
        int previous = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        ByteBuffer target = out.isDirect() ? out : MemoryUtil.memAlloc(out.remaining());
        try {
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, this.id);
            GL15.glGetBufferSubData(GL21.GL_PIXEL_PACK_BUFFER, offset, target);
            if (target != out) {
                out.put(target.flip());
            }
        } finally {
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, previous);
            if (target != out) {
                MemoryUtil.memFree(target);
            }
        }
    }

    @Override
    public boolean isClosed() {
        return this.closed;
    }

    @Override
    public void close() {
        if (!this.closed) {
            this.closed = true;
            if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() == this.context) {
                GlStateManager._glDeleteBuffers(this.id);
            }
        }
    }

    private void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException("Buffer is closed");
        }
        if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() != this.context) {
            throw new IllegalStateException("OpenGL buffer requires its creating context to be current");
        }
    }
}
