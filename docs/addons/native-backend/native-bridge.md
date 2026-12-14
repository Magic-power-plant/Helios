# Native bridge boundary

JNI, Panama, JNA, C++ headers, DLL names, extraction paths, and compiler
details belong inside the backend addon. They must not be added to Helios
core or to net.vulkanmod.api.nativebackend.

The existing VulkanMod-Native NativeLibraryLoader and NativeBridge remain
implementation details. A future adapter can implement NativeBackendLifecycle
by loading its library, checking its native ABI, running its self-test, and
returning ACTIVE, DEGRADED, UNAVAILABLE, or FAILED status.

The public API never receives a JNIEnv, JNI reference, native address,
MemorySegment, or raw Vulkan handle.
