# Advanced Vulkan access

ExtensionContext.advancedVulkan exposes high-level read-only information only:

- selected device name, vendor, driver, and API version;
- whether graphics, present, transfer, and compute queues are available;
- support queries for the currently recognized format names:
  r8_unorm, r8g8b8a8_unorm, r16g16b16a16_sfloat,
  b10g11r11_ufloat_pack32, d24_unorm_s8_uint, and d32_sfloat;
- support queries for the currently recognized feature names:
  samplerAnisotropy, logicOp, geometryShader, multiDrawIndirect,
  wideLines, and shaderDrawParameters;
- physical-memory heap totals and Helios's tracked allocation totals.

Unknown format or feature names return false. Optional device, queue, and
memory descriptions may be empty when Vulkan has not reached a usable state.
The allocation values are Helios's tracking values, not a complete
accounting of every native allocation. Memory heap totals count each heap once
per property category.

This API does not expose VkInstance, VkPhysicalDevice, VkDevice, VkQueue,
VkCommandBuffer, VkBuffer, VkImage, VkDeviceMemory, allocator objects,
native pointers, memory addresses, or submission/synchronization objects.
It does not permit command submission, resource creation, render-pass
injection, or resource mutation.

This boundary is preparatory information for future addons. It is not a raw
Vulkan API, native backend API, or ray-tracing API, and it does not alter
device creation, queue selection, synchronization, memory allocation, or
command submission.
