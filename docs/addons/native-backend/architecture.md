# Architecture

The public boundary is:

    Helios ExtensionContext
            |
            v
    NativeBackendAccess
            |
            +-- NativeBackendMetadata
            +-- NativeBackendCapabilities
            +-- NativeBackendLifecycle
            +-- NativeBackendStatus

The backend addon owns its implementation behind that boundary. Its private
implementation may contain BackendManager, JNI, Panama, C++, a loader, worker
threads, or specialized services. None of those classes are required by the
Helios API.

NativeBackendAccess stores descriptors and lifecycle state. It does not
discover DLLs, call System.load, call JNI, or add work to the renderer.

Helios core remains the Vulkan owner. The Native Backend API is not merged
with RenderAccess, VulkanAccess, or AdvancedVulkanAccess.
