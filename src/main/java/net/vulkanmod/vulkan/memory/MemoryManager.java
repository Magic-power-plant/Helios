package net.vulkanmod.vulkan.memory;

import it.unimi.dsi.fastutil.longs.Long2ReferenceOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.chunk.buffer.AreaBuffer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.queue.Queue;
import net.vulkanmod.vulkan.sync.GpuRetirementQueue;
import net.vulkanmod.vulkan.texture.VulkanImage;
import net.vulkanmod.vulkan.util.Pair;
import net.vulkanmod.vulkan.util.VkResult;
import org.apache.commons.lang3.Validate;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.util.vma.VmaBudget;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.lwjgl.vulkan.VkImageCreateInfo;
import org.lwjgl.vulkan.VkImageFormatProperties;

import java.nio.LongBuffer;
import java.util.List;
import java.util.function.Consumer;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.VK10.*;

public class MemoryManager {
    private static final boolean DEBUG = false;
    public static final long BYTES_IN_MB = 1024 * 1024;

    private static MemoryManager INSTANCE;
    private static final long ALLOCATOR = Vulkan.getAllocator();

    private record PendingReadback(long buffer, long allocation) {}
    private final List<PendingReadback> pendingReadbacks = new ObjectArrayList<>();
    private static final Long2ReferenceOpenHashMap<Buffer> buffers = new Long2ReferenceOpenHashMap<>();
    private static final Long2ReferenceOpenHashMap<VulkanImage> images = new Long2ReferenceOpenHashMap<>();

    static int Frames;

    private static long deviceMemory = 0;
    private static long nativeMemory = 0;

    private int currentFrame = 0;

    private final ObjectArrayList<Buffer.BufferInfo>[] freeableBuffers = createFrameListArray();
    private final ObjectArrayList<VulkanImage>[] freeableImages = createFrameListArray();

    private final ObjectArrayList<Pair<AreaBuffer, Integer>>[] segmentsToFree = createFrameListArray();
    private final GpuRetirementQueue retirementQueue = new GpuRetirementQueue(Frames);

    //debug
    private ObjectArrayList<StackTraceElement[]>[] stackTraces;

    @SuppressWarnings("unchecked")
    private static <T> ObjectArrayList<T>[] createFrameListArray() {
        return (ObjectArrayList<T>[]) new ObjectArrayList<?>[Frames];
    }

    public static MemoryManager getInstance() {
        return INSTANCE;
    }

    public static void createInstance(int frames) {
        Frames = frames;

        INSTANCE = new MemoryManager();
    }

    MemoryManager() {
        for (int i = 0; i < Frames; ++i) {
            this.freeableBuffers[i] = new ObjectArrayList<>();
            this.freeableImages[i] = new ObjectArrayList<>();

            this.segmentsToFree[i] = new ObjectArrayList<>();
        }

        if (DEBUG) {
            this.stackTraces = createFrameListArray();
            for (int i = 0; i < Frames; ++i) {
                this.stackTraces[i] = new ObjectArrayList<>();
            }
        }
    }

    public synchronized void initFrame(int frame) {
        this.setCurrentFrame(frame);
        this.freeBuffers(frame);
        this.freeImages(frame);
        this.retirementQueue.beginFrameAfterFence(frame);
        this.freeSegments(frame);
    }

    public void setCurrentFrame(int frame) {
        Validate.isTrue(frame < Frames, "Out of bounds frame index");
        this.currentFrame = frame;
    }

    public synchronized void freeAllBuffers() {
        // Shutdown and frame-count changes both wait for device idle before draining this manager.
        for (PendingReadback readback : pendingReadbacks) {
            freeBuffer(readback.buffer(), readback.allocation());
        }
        pendingReadbacks.clear();
        for (int frame = 0; frame < Frames; ++frame) {
            this.freeBuffers(frame);
            this.freeImages(frame);
        }

        // Called only after Vulkan.waitIdle()/vkDeviceWaitIdle. This final
        // drain is intentionally separate from normal frame-slot retirement
        // so a callback scheduled during shutdown cannot survive allocator
        // destruction.
        this.retirementQueue.drainAfterDeviceIdle();

        // A retirement callback can enqueue one final free. Process those
        // lists after the callback drain as well.
        for (int frame = 0; frame < Frames; ++frame) {
            this.freeBuffers(frame);
            this.freeImages(frame);
        }

//        buffers.values().forEach(buffer -> freeBuffer(buffer.getId(), buffer.getAllocation()));
//        images.values().forEach(image -> image.doFree(this));
    }

    // Raw staging allocations have no Buffer owner. A failed fence wait leaves GPU access unresolved.
    public synchronized void retainUntilDeviceIdle(long buffer, long allocation) {
        pendingReadbacks.add(new PendingReadback(buffer, allocation));
    }

    /** Final post-idle census drain before VMA/device destruction. */
    public synchronized void finalDrainAfterDeviceIdle() {
        freeAllBuffers();

        for (Buffer buffer : new ObjectArrayList<>(buffers.values())) {
            freeBuffer(buffer.getBufferInfo());
        }
        for (VulkanImage image : new ObjectArrayList<>(images.values())) {
            image.doFree();
        }

        this.retirementQueue.drainAfterDeviceIdle();
        for (int frame = 0; frame < Frames; ++frame) {
            this.freeBuffers(frame);
            this.freeImages(frame);
        }
    }

    public synchronized int liveBufferCount() {
        return buffers.size();
    }

    public synchronized int liveImageCount() {
        return images.size();
    }

    public void createBuffer(long size, int usage, int properties, LongBuffer pBuffer, PointerBuffer pBufferMemory) {
        try (MemoryStack stack = stackPush()) {

            VkBufferCreateInfo bufferInfo = VkBufferCreateInfo.calloc(stack);
            bufferInfo.sType(VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO);
            bufferInfo.size(size);
            bufferInfo.usage(usage);

            VmaAllocationCreateInfo allocationInfo = VmaAllocationCreateInfo.calloc(stack);
            allocationInfo.requiredFlags(properties);

            int result = vmaCreateBuffer(ALLOCATOR, bufferInfo, allocationInfo, pBuffer, pBufferMemory, null);
            if (result != VK_SUCCESS) {
                Initializer.LOGGER.info(String.format("Failed to create buffer with size: %.3f MB", ((float) size / BYTES_IN_MB)));
                Initializer.LOGGER.info(String.format("Tracked Device Memory used: %d/%d MB", getAllocatedDeviceMemoryMB(), getDeviceMemoryMB()));
                Initializer.LOGGER.info(getHeapStats());

                throw new RuntimeException("Failed to create buffer: %s".formatted(VkResult.decode(result)));
            }

        }
    }

    public synchronized void createBuffer(Buffer buffer, long size, int usage, int properties) {
        try (MemoryStack stack = stackPush()) {
            LongBuffer pBuffer = stack.mallocLong(1);
            PointerBuffer pAllocation = stack.pointers(VK_NULL_HANDLE);

            this.createBuffer(size, usage, properties, pBuffer, pAllocation);

            buffer.setId(pBuffer.get(0));
            buffer.setAllocation(pAllocation.get(0));
            buffer.setBufferSize(size);

            if ((properties & VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) != 0) {
                deviceMemory += size;
            }
            else {
                nativeMemory += size;
            }

            buffers.putIfAbsent(buffer.getId(), buffer);
        }
    }

    public void createImage(int width, int height, int arrayLayers, int mipLevels,
                            int format, int tiling, int usage, int flags,
                            int memProperties,
                            LongBuffer pTextureImage, PointerBuffer pTextureImageMemory) {
        createImage(width, height, 1, VK_IMAGE_TYPE_2D, arrayLayers, mipLevels, format, tiling, usage, flags,
                memProperties, pTextureImage, pTextureImageMemory);
    }

    public void createImage(int width, int height, int depth, int imageType, int arrayLayers, int mipLevels,
                            int format, int tiling, int usage, int flags,
                            int memProperties,
                            LongBuffer pTextureImage, PointerBuffer pTextureImageMemory) {
        createImage(width,height,depth,imageType,arrayLayers,mipLevels,format,tiling,usage,flags,VK_SAMPLE_COUNT_1_BIT,
                memProperties,pTextureImage,pTextureImageMemory);
    }

    public void createImage(int width, int height, int depth, int imageType, int arrayLayers, int mipLevels,
                            int format, int tiling, int usage, int flags, int samples,
                            int memProperties, LongBuffer pTextureImage, PointerBuffer pTextureImageMemory) {
        if (imageType != VK_IMAGE_TYPE_1D && imageType != VK_IMAGE_TYPE_2D && imageType != VK_IMAGE_TYPE_3D)
            throw new IllegalArgumentException("Invalid image type");
        int viewType = imageType == VK_IMAGE_TYPE_3D ? VK_IMAGE_VIEW_TYPE_3D :
                imageType == VK_IMAGE_TYPE_1D ? (arrayLayers == 1 ? VK_IMAGE_VIEW_TYPE_1D : VK_IMAGE_VIEW_TYPE_1D_ARRAY) :
                (flags & VK_IMAGE_CREATE_CUBE_COMPATIBLE_BIT) != 0 ?
                (arrayLayers == 6 ? VK_IMAGE_VIEW_TYPE_CUBE : VK_IMAGE_VIEW_TYPE_CUBE_ARRAY) :
                (arrayLayers == 1 ? VK_IMAGE_VIEW_TYPE_2D : VK_IMAGE_VIEW_TYPE_2D_ARRAY);
        var description = new net.vulkanmod.vulkan.texture.ImageSubresourcePlan.Image(
                width,height,depth,arrayLayers,mipLevels,viewType,samples);
        if (samples != VK_SAMPLE_COUNT_1_BIT && net.vulkanmod.vulkan.texture.GlCompressedFormats.forVk(format) != null)
            throw new IllegalArgumentException("Compressed multisample allocation is invalid");
        try (MemoryStack stack = stackPush()) {
            VkImageFormatProperties formatProperties = VkImageFormatProperties.calloc(stack);
            int supportResult = vkGetPhysicalDeviceImageFormatProperties(DeviceManager.physicalDevice,
                    format, imageType, tiling, usage, flags, formatProperties);
            if (supportResult != VK_SUCCESS) {
                throw new RuntimeException(
                        "Vulkan image format support check failed (format=%d, imageType=%d, tiling=%d, usage=0x%X, flags=0x%X): %s"
                                .formatted(format, imageType, tiling, usage, flags, VkResult.decode(supportResult)));
            }

            if (width > formatProperties.maxExtent().width() || height > formatProperties.maxExtent().height()
                    || depth > formatProperties.maxExtent().depth() || arrayLayers > formatProperties.maxArrayLayers()
                    || mipLevels > formatProperties.maxMipLevels() || (formatProperties.sampleCounts() & samples) == 0)
                throw new IllegalArgumentException("Image dimensions exceed device format limits");
            VkImageCreateInfo imageInfo = description.describe(VkImageCreateInfo.calloc(stack),format,tiling,usage).flags(flags);
//            imageInfo.sharingMode(VK_SHARING_MODE_CONCURRENT);
            imageInfo.pQueueFamilyIndices(
                    stack.ints(Queue.getQueueFamilies().graphicsFamily, Queue.getQueueFamilies().computeFamily));

            VmaAllocationCreateInfo allocationInfo = VmaAllocationCreateInfo.calloc(stack);
            allocationInfo.requiredFlags(memProperties);

            int result = vmaCreateImage(ALLOCATOR, imageInfo, allocationInfo, pTextureImage, pTextureImageMemory, null);
            if (result != VK_SUCCESS) {
                Initializer.LOGGER.info(String.format("Failed to create image with size: %dx%d", width, height));

                throw new RuntimeException("Failed to create image: %s".formatted(VkResult.decode(result)));
            }

        }
    }

    public static void addImage(VulkanImage image) {
        images.putIfAbsent(image.getId(), image);

        deviceMemory += image.size;
    }

    public static void MapAndCopy(long allocation, Consumer<PointerBuffer> consumer) {
        try (MemoryStack stack = stackPush()) {
            PointerBuffer data = stack.mallocPointer(1);

            vmaMapMemory(ALLOCATOR, allocation, data);
            consumer.accept(data);
            vmaUnmapMemory(ALLOCATOR, allocation);
        }
    }

    public PointerBuffer Map(long allocation) {
        PointerBuffer data = MemoryUtil.memAllocPointer(1);

        vmaMapMemory(ALLOCATOR, allocation, data);

        return data;
    }

    public static void freeBuffer(long buffer, long allocation) {
        vmaDestroyBuffer(ALLOCATOR, buffer, allocation);

        buffers.remove(buffer);
    }

    private static void freeBuffer(Buffer.BufferInfo bufferInfo) {
        vmaDestroyBuffer(ALLOCATOR, bufferInfo.id(), bufferInfo.allocation());

        if (bufferInfo.type() == MemoryType.Type.DEVICE_LOCAL) {
            deviceMemory -= bufferInfo.bufferSize();
        }
        else {
            nativeMemory -= bufferInfo.bufferSize();
        }

        buffers.remove(bufferInfo.id());
    }

    public static void freeImage(long imageId, long allocation) {
        vmaDestroyImage(ALLOCATOR, imageId, allocation);

        VulkanImage image = images.remove(imageId);
        deviceMemory -= image.size;
    }

    public synchronized void addToFreeable(Buffer buffer) {
        Buffer.BufferInfo bufferInfo = buffer.getBufferInfo();

        checkBuffer(bufferInfo);

        freeableBuffers[currentFrame].add(bufferInfo);

        if (DEBUG)
            stackTraces[currentFrame].add(new Throwable().getStackTrace());
    }

    public synchronized void addToFreeable(VulkanImage image) {
        freeableImages[currentFrame].add(image);
    }

    public synchronized void addFrameOp(Runnable runnable) {
        this.retirementQueue.retireAfterFrame(currentFrame, runnable);
    }

    public synchronized void addSubmissionOp(long submissionSerial, Runnable runnable) {
        this.retirementQueue.retireAfterSubmission(submissionSerial, runnable);
    }

    public synchronized void addGpuRetirementOp(Runnable runnable) {
        Renderer renderer = Renderer.getInstance();
        if (renderer != null && renderer.getSubmissionSerial() > 0L) {
            this.retirementQueue.retireAfterSubmission(renderer.getSubmissionSerial(), runnable);
        } else {
            this.retirementQueue.retireAfterFrame(currentFrame, runnable);
        }
    }

    public synchronized int drainCompletedSubmission(long completedSerial) {
        return this.retirementQueue.drainCompletedSubmission(completedSerial);
    }

    /** Development diagnostics only; does not alter retirement behavior. */
    public synchronized int pendingRetirementCount() {
        return this.retirementQueue.pendingCount();
    }

    private void freeBuffers(int frame) {
        List<Buffer.BufferInfo> bufferList = freeableBuffers[frame];
        for (Buffer.BufferInfo bufferInfo : bufferList) {

            freeBuffer(bufferInfo);
        }

        bufferList.clear();

        if (DEBUG)
            stackTraces[frame].clear();
    }

    private void freeImages(int frame) {
        List<VulkanImage> bufferList = freeableImages[frame];
        for (VulkanImage image : bufferList) {

            image.doFree();
        }

        bufferList.clear();
    }

    private void checkBuffer(Buffer.BufferInfo bufferInfo) {
        if (buffers.get(bufferInfo.id()) == null) {
            throw new RuntimeException("trying to free not present buffer");
        }
    }

    private void freeSegments(int frame) {
        var list = this.segmentsToFree[frame];
        for (var pair : list) {
            pair.first.setSegmentFree(pair.second);
        }

        list.clear();
    }

    public void addToFreeSegment(AreaBuffer areaBuffer, int offset) {
        this.segmentsToFree[this.currentFrame].add(new Pair<>(areaBuffer, offset));
    }

    public int getNativeMemoryMB() {
        return bytesInMb(nativeMemory);
    }

    public int getAllocatedDeviceMemoryMB() {
        return bytesInMb(deviceMemory);
    }

    public int getDeviceMemoryMB() {
        return bytesInMb(MemoryTypes.GPU_MEM.vkMemoryHeap.size());
    }

    int bytesInMb(long bytes) {
        return (int) (bytes / BYTES_IN_MB);
    }

    public String getHeapStats() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VmaBudget.Buffer vmaBudgets = VmaBudget.calloc(DeviceManager.memoryProperties.memoryHeapCount(), stack);

            vmaGetHeapBudgets(ALLOCATOR, vmaBudgets);

            VmaBudget vmaBudget = vmaBudgets.get(MemoryTypes.GPU_MEM.vkMemoryType.heapIndex());
            long usage = vmaBudget.usage();
            long budget = vmaBudget.budget();

            return String.format("Device Memory Heap Usage: %d/%dMB", bytesInMb(usage), bytesInMb(budget));
        }
    }
}
