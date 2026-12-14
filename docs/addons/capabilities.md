# Capabilities

Capabilities describe what the current implementation can safely promise:

```java
if (context.capabilities().vulkan().isSupported()) {
    context.logger().info("Vulkan is available");
}
```

API 1.0 exposes only the Vulkan capability and whether Helios is using its
compatibility instance mode. Ray tracing, acceleration structures, mesh
shaders, shader execution reordering, NVIDIA NGX, DLSS, and FSR are not
implemented or advertised by this API. Addons must treat unknown future
capabilities as unavailable rather than probing private Vulkan objects.
