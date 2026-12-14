package net.vulkanmod.internal.gpu;

import net.vulkanmod.render.chunk.buffer.UploadManager;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** Production adapter from the managed resource contract to VulkanMod's existing buffer/upload path. */
final class VulkanManagedGpuBackend implements ManagedGpuBackend {
    @Override
    public Object allocate(long size, int usageFlags) {
        if (MemoryTypes.GPU_MEM == null) {
            throw new IllegalStateException("Helios device-local memory type is unavailable");
        }
        Buffer buffer = new Buffer(usageFlags, MemoryTypes.GPU_MEM);
        buffer.createBuffer(size);
        return buffer;
    }

    @Override
    public void upload(Object rawBuffer, long destinationOffset, ByteBuffer source, Runnable completion) {
        Buffer buffer = (Buffer) rawBuffer;
        ByteBuffer directCopy = MemoryUtil.memAlloc(source.remaining());
        try {
            directCopy.put(source.duplicate()).flip();
            UploadManager.INSTANCE.recordUpload(buffer, destinationOffset, directCopy.remaining(), directCopy);
            // Register only after recordUpload: a staging-buffer rollover may submit an older batch.
            UploadManager.INSTANCE.addCompletionCallback(completion);
        } finally {
            MemoryUtil.memFree(directCopy);
        }
    }

    @Override
    public void retire(Object rawBuffer) {
        ((Buffer) rawBuffer).scheduleFree();
    }
}
