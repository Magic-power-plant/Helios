# Rendering extension API

The rendering API is split into observational hooks and explicitly scoped GPU
services. VulkanMod remains the owner of rendering order, resources,
synchronization, and submission. Addons use public contracts and never receive
renderer or Vulkan handles.

The current Extension API version is 1.9.0. Render-stage callbacks remain
read-only:

```java
context.render().registerStage(RenderStage.AFTER_WORLD, event -> {
    // Observe the current frame. Do not draw or mutate renderer state.
});
```

No render hook is installed until an addon registers a stage callback.
`FINAL_COMPOSITE` is delivered after the core world compositor and before
first-person/UI overlays; the callback remains observational and cannot record
GPU commands.

## Pages

### Observation and metadata

- [stages.md](stages.md) — stable stages and their current Forge mappings.
- [frame-context.md](frame-context.md) — frame, camera, world, target, and capability snapshots.
- [reloads.md](reloads.md) — resource reload completion notifications.
- [advanced-vulkan.md](advanced-vulkan.md) — safe device and capability queries.
- [world-extraction.md](world-extraction.md) — legacy metadata and current scene boundaries.

### Controlled GPU services

- [../gpu-resources.md](../gpu-resources.md) — managed buffers and RGBA8 images.
- [../overlay-rendering.md](../overlay-rendering.md) — standard 2D overlays.
- [../compositor.md](../compositor.md) — owner-bound world-image composition.
- [../terrain-surface.md](../terrain-surface.md) — accepted chunk surface snapshots.
- [../scene-extraction.md](../scene-extraction.md) — immutable terrain-section scenes.
- [../ray-tracing.md](../ray-tracing.md) — typed ray-tracing resources and dispatch.
- [../shader-loader.md](../shader-loader.md) — external shader-loader ownership.

### Status

- [roadmap.md](roadmap.md) — implemented API surface and explicitly deferred work.
