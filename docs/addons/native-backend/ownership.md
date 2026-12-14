# Ownership and safety

The ownership rule is simple:

    Helios owns Vulkan.
    The backend addon owns its private implementation state.
    Java owns objects and direct buffers passed to future specialized services.

Phase 2.5 exposes no buffer-processing method and no persistent memory object.
It therefore cannot transfer Java buffer ownership or native memory ownership.
When a future service accepts a direct buffer, the service must define whether
it borrows the buffer for the call or copies it; retention cannot be assumed.

The API exposes no VkInstance, VkPhysicalDevice, VkDevice, VkQueue,
VkCommandBuffer, VkImage, VkBuffer, VkDeviceMemory, native pointer,
MemorySegment, JNI reference, fence, semaphore, swapchain, or allocator.

Backend shutdown must release backend-private state. It must not destroy or
reconfigure Helios resources.
