package net.vulkanmod.vulkan.memory.buffer;

import net.vulkanmod.vulkan.Synchronization;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.MemoryType;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.queue.TransferQueue;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.lwjgl.vulkan.VK10.VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT;

public class IndirectBuffer extends Buffer {
    CommandPool.CommandBuffer commandBuffer;
    private ByteBuffer mapped;
    private long slotEpoch;

    public IndirectBuffer(int size, MemoryType type) {
        super(VK_BUFFER_USAGE_INDIRECT_BUFFER_BIT, type);
        this.createBuffer(size);
    }

    @Override
    public void reset() {
        super.reset();
        slotEpoch++;
    }

    public long slotEpoch() {
        return slotEpoch;
    }

    @Override
    public void createBuffer(long size) {
        mapped = null;
        // Skip an epoch so no previous range can match the replacement allocation.
        slotEpoch += 2;
        super.createBuffer(size);
        usedBytes = 0;
    }

    /** Absolute writes only. Append after all commands have been encoded successfully. */
    public ByteBuffer mappedStorage(int maxBytes) {
        if (!type.mappable() || dataPtr == 0 || bufferSize > Integer.MAX_VALUE
                || maxBytes < 0 || maxBytes > bufferSize - usedBytes) return null;
        if (mapped == null) mapped = MemoryUtil.memByteBuffer(dataPtr, (int) bufferSize);
        return mapped;
    }

    public void appendMapped(int bytes) {
        if (mapped == null || bytes < 0 || bytes > bufferSize - usedBytes || (bytes & 3) != 0) {
            throw new IllegalArgumentException("Invalid mapped indirect range");
        }
        offset = usedBytes;
        usedBytes += bytes;
    }

    public void recordCopyCmd(ByteBuffer byteBuffer) {
        int size = byteBuffer.remaining();

        if (size > this.bufferSize - this.usedBytes) {
            resizeBuffer(Math.max(size, bufferSize + bufferSize / 2));
        }

        if (this.type.mappable()) {
            this.type.copyToBuffer(this, byteBuffer, size, 0, this.usedBytes);
        } else {
            if (commandBuffer == null)
                commandBuffer = DeviceManager.getTransferQueue().beginCommands();

            StagingBuffer stagingBuffer = Vulkan.getStagingBuffer();
            stagingBuffer.copyBuffer(size, byteBuffer);

            TransferQueue.uploadBufferCmd(commandBuffer.getHandle(), stagingBuffer.id, stagingBuffer.offset, this.getId(), this.getUsedBytes(), size);
        }

        offset = usedBytes;
        usedBytes += size;
    }

    public void submitUploads() {
        if (commandBuffer == null)
            return;

        DeviceManager.getTransferQueue().submitCommands(commandBuffer);
        Synchronization.INSTANCE.addCommandBuffer(commandBuffer);
        commandBuffer = null;
    }

}
