# Rendering API status and deferred work

The Extension API is currently **1.9.0**. The phase names below are historical
labels used by earlier design notes; the API version and linked service pages
are authoritative.

## Implemented public surface

- **Managed GPU buffers and images** — owner-bound fixed-size resources,
  opaque upload completion, rectangular image updates, and deferred destruction.
  See [gpu-resources.md](../gpu-resources.md).
- **World compositor** — exclusive owner-scoped managed-image composition before
  hand and GUI overlays. See [compositor.md](../compositor.md).
- **Standard 2D overlays** — instanced HUD/screen batches with scissoring and a
  stable 64-byte instance layout. See [overlay-rendering.md](../overlay-rendering.md).
- **Terrain surfaces and scenes** — immutable accepted 16x16 chunk surfaces and
  terrain-section geometry snapshots. See [terrain-surface.md](../terrain-surface.md)
  and [scene-extraction.md](../scene-extraction.md).
- **Typed ray tracing** — owner-bound static triangle geometry, BLAS/TLAS,
  one fixed ray-tracing program, and trace passes. See [ray-tracing.md](../ray-tracing.md).
- **Shader-loader handoff** — exclusive ownership for an addon-provided loader
  that publishes a managed world image. See [shader-loader.md](../shader-loader.md).

## Explicitly deferred

- Arbitrary render-pass insertion, reordering, or command recording.
- Shader replacement, shader-pack compilation, G-buffer/depth targets, and
  renderer-pipeline overrides.
- Extraction of entities, block entities, particles, weather, textures, full
  materials, and lighting records.
- Bindless descriptors, dynamic ray-tracing dispatch, path tracing, denoising,
  and a turnkey VulkanRT world renderer.
- Public exposure of Vulkan handles, queues, fences, descriptors, or memory
  allocators.

Deferred capabilities must remain unavailable through the public API until an
additive contract defines ownership, threading, lifetime, failure behavior,
capability gating, and versioning.
