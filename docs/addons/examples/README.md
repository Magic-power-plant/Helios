# Example addons

All examples use only `net.vulkanmod.api.*` and ordinary Forge APIs. They are
compile-checked by the repository's `compileAddonExamples` task.

## Entry points and lifecycle

- [`ExampleAddon.java`](ExampleAddon.java) — minimal registration, logging,
  client-ready event, render-stage observation, capability query, and resource
  access without drawing.
- [`FrameCounterAddon.java`](FrameCounterAddon.java) — frame callback counting.
- [`CameraLoggerAddon.java`](CameraLoggerAddon.java) — camera snapshot logging.
- [`DeviceRequirementsAddon.java`](DeviceRequirementsAddon.java) — declarative
  optional device requirements and runtime status observation.

## Rendering and GPU services

- [`OverlayAddon.java`](OverlayAddon.java) — stage observation without drawing.
- [`OverlayBatchAddon.java`](OverlayBatchAddon.java) — standard 2D overlay batch
  lifecycle and instance layout.
- [`GpuResourcesAddon.java`](GpuResourcesAddon.java) — managed buffer lifecycle,
  upload completion, and capability-gated descriptor usage.
- [`Phase3DCompositorAddon.java`](Phase3DCompositorAddon.java) — managed image
  upload and exclusive world-source registration.
- [`TerrainSurfaceAddon.java`](TerrainSurfaceAddon.java) — accepted chunk surface
  subscription and replay.
- [`SceneExtractionAddon.java`](SceneExtractionAddon.java) — immutable
  terrain-section scene subscription.
- [`RayTracingAddon.java`](RayTracingAddon.java) — typed ray-tracing resource
  lifecycle and capability requirements.
- [`ExternalShaderLoaderImageExample.java`](ExternalShaderLoaderImageExample.java)
  — exclusive shader-loader ownership with an asymmetric managed world image.
  It intentionally uses a CPU-produced image because the public API does not
  expose programmable shader compilation or pass submission.

## Native backend

- [`NativeBackendAddon.java`](NativeBackendAddon.java) — native backend contract
  mock without loading JNI or C++ code.
