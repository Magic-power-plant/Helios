# Vulkan access

`VulkanAccess` is read-only:

```java
if (context.vulkan().isInitialized()) {
    context.vulkan().device().flatMap(device -> device.name())
            .ifPresent(name -> context.logger().info("Vulkan device: {}", name));
}
```

The current API exposes only initialization state, compatibility-instance
mode, and an optional selected device name. It does not expose `VkDevice`,
allocators, queues, command buffers, buffers, textures, synchronization,
native pointers, or renderer managers. This prevents an addon from coupling to
the current backend and preserves Helios's ownership of all GPU lifetime
and synchronization.
