# Native Backend API

The Native Backend API defines the public contract for optional native backend
addons. It provides identity, API compatibility, capabilities, lifecycle,
status, and safe failure reporting.

The contract is intentionally above JNI, C++, library loading, and any
particular native ABI. VulkanMod core remains usable with zero native backends,
and registering a backend never loads a native library.

The Native Backend API version is currently **1.0.0**. It is independent of the
VulkanMod Extension API version, which is currently **1.9.0**.

VulkanMod owns Vulkan. The Native Backend API does not expose Vulkan handles,
command submission, GPU resources, synchronization objects, persistent native
memory, or custom render passes.

## Pages

- [getting-started.md](getting-started.md) — registering and explicitly initializing a backend.
- [architecture.md](architecture.md) — public versus addon implementation boundaries.
- [lifecycle.md](lifecycle.md) — states, transitions, and shutdown behavior.
- [capabilities.md](capabilities.md) — extensible capability identifiers.
- [versioning.md](versioning.md) — Extension API, Native Backend API, and native ABI layers.
- [threading.md](threading.md) — synchronous lifecycle calls and thread ownership.
- [ownership.md](ownership.md) — Vulkan, Java buffer, and backend-private ownership rules.
- [compatibility.md](compatibility.md) — mapping the existing VulkanMod-Native implementation.
- [error-handling.md](error-handling.md) — stable failure categories.
- [native-bridge.md](native-bridge.md) — JNI and C++ placement inside an addon.
- [future-api.md](future-api.md) — deliberately deferred specialized services.
