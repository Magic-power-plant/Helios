package net.vulkanmod.vulkan.memory;

import net.vulkanmod.vulkan.memory.buffer.IndirectBuffer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** Exercise slot reset and mapped writes without a Vulkan device. */
public final class MappedIndirectBuffer extends IndirectBuffer {
    private ByteBuffer storage;

    public MappedIndirectBuffer(int bytes) {
        super(bytes, new MemoryTypes.HostCoherentMemory(null, null));
    }

    @Override
    public void createBuffer(long size) {
        storage = ByteBuffer.allocateDirect(Math.toIntExact(size));
        bufferSize = size;
        dataPtr = MemoryUtil.memAddress(storage);
    }
}
