package net.vulkanmod.vulkan.shader.descriptor;

import net.vulkanmod.vulkan.memory.buffer.Buffer;

import static org.lwjgl.vulkan.VK10.*;

public class StorageBufferDescriptor implements Descriptor {
    private final int binding;
    private final int stages;
    private Buffer buffer;
    private long offset;
    private long range;

    public StorageBufferDescriptor(int binding, int stages, Buffer buffer) {
        this.binding = binding;
        this.stages = stages;
        this.buffer = buffer;
        this.range = buffer.getBufferSize();
    }

    @Override
    public int getBinding() {
        return this.binding;
    }

    @Override
    public int getType() {
        return VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    }

    @Override
    public int getStages() {
        return this.stages;
    }

    public Buffer getBuffer() {
        return this.buffer;
    }

    /** Points the binding at another buffer; descriptor sets pick up the change on the next bind. */
    public void setBuffer(Buffer buffer) {
        this.setBuffer(buffer, 0, buffer.getBufferSize());
    }

    public void setBuffer(Buffer buffer, long offset, long range) {
        this.buffer = java.util.Objects.requireNonNull(buffer, "buffer");
        if (offset < 0 || range <= 0 || offset > buffer.getBufferSize() - range) {
            throw new IllegalArgumentException("Storage descriptor range is outside its buffer");
        }
        this.offset = offset;
        this.range = range;
    }

    public long getOffset() {
        return this.offset;
    }

    public long getRange() {
        return this.range;
    }
}
