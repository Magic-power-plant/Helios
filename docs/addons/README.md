# VulkanMod addon development

> **Start here to create a VulkanMod addon.**

This guide describes the supported public extension API for VulkanMod Forge
1.20.1. The public namespace is `net.vulkanmod.api.*`. Addons should depend on
that namespace only; renderer, Vulkan implementation, mixin, and Minecraft
internals are not addon APIs.

The current Extension API version is **1.9.0**. It is separate from the
VulkanMod mod version and from the Native Backend API version.

## What this API provides

- `VulkanExtension` with a deliberately small initialize/shutdown lifecycle.
- `ExtensionContext` as the single entry point for logging, status queries,
  capabilities, resources, configuration paths, and events.
- Read-only Vulkan/device status through `VulkanAccess` and
  `AdvancedVulkanAccess`.
- Declarative optional device requirements through Forge `modproperties`, with
  runtime-only capability/status observation after device creation.
- Optional Native Backend API access with explicit lifecycle and no native
  dependency in VulkanMod core.
- Owner-bound, fixed-size managed GPU buffers and RGBA8 images with core-managed
  upload completion and deferred destruction.
- Owner-bound standard Vulkan-native 2D HUD/screen overlays with instanced
  batches, rectangular scissoring, and asynchronous image-region uploads.
- Owner-bound world-image composition that preserves hand and GUI overlays.
- Immutable accepted terrain-surface and terrain-section scene snapshots.
- Optional owner-bound typed ray tracing for static triangle geometry.
- An exclusive ownership handoff for an addon-provided shader loader.
- Client-ready, resource-reload, and opt-in render-stage notifications.
- Addon resource lookup and an addon-owned configuration directory.

The API still does not expose native Vulkan handles, command buffers,
synchronization objects, memory managers, shader compilation/dispatch,
programmable pass insertion, G-buffer or depth targets, shader replacement, or
arbitrary command recording. The shader-loader handoff is limited to
owner-scoped managed-image composition and render observation; those boundaries
are intentional.

## Minimal workflow

1. Create a normal Forge 1.20.1 mod project.
2. Add the matching VulkanMod JAR as a compile-time dependency and declare a
   mandatory `vulkanmod` dependency in your `mods.toml`.
3. Implement `VulkanExtension`.
4. If the addon needs optional Vulkan device capabilities, declare them in
   `META-INF/mods.toml` using the documented `modproperties` table before
   registering the Java extension.
5. Register the extension from your addon `@Mod` constructor with
   `VulkanModAPI.register(...)`.
6. Use the supplied `ExtensionContext` to subscribe to events and query
   capabilities.
7. Build the addon and test it with VulkanMod installed in a normal Forge
   client.

See [getting-started.md](getting-started.md) for the complete copy-pasteable
example and [project-setup.md](project-setup.md) for dependency setup.

## Public versus internal code

Use imports beginning with `net.vulkanmod.api`. Do not import
`net.vulkanmod.vulkan`, `net.vulkanmod.render`, `net.vulkanmod.mixin`, or
`net.vulkanmod.internal`. Those packages can change without API compatibility
guarantees.

## Documentation map

### Start and lifecycle

- [getting-started.md](getting-started.md) — first addon and registration.
- [project-setup.md](project-setup.md) — Forge project and dependency setup.
- [extension-lifecycle.md](extension-lifecycle.md) — initialization and shutdown.
- [testing.md](testing.md) — build and runtime verification.
- [troubleshooting.md](troubleshooting.md) — common setup failures.

### Context and core services

- [extension-context.md](extension-context.md) — services available from context.
- [events.md](events.md) — client-ready, reload, and render events.
- [capabilities.md](capabilities.md) — supported capability queries.
- [vulkan-access.md](vulkan-access.md) — safe Vulkan status access.
- [resources.md](resources.md) — resource lookup.
- [coordinates.md](coordinates.md) — orientation and upload contract.
- [compatibility.md](compatibility.md) — compatibility expectations.
- [api-versioning.md](api-versioning.md) — API version rules and history.

### Rendering observation

- [rendering.md](rendering.md) — current rendering boundary.
- [rendering/README.md](rendering/README.md) — render API index.
- [rendering/stages.md](rendering/stages.md) — stable stages and Forge mappings.
- [rendering/frame-context.md](rendering/frame-context.md) — frame and world snapshots.
- [rendering/reloads.md](rendering/reloads.md) — resource reload notifications.
- [rendering/advanced-vulkan.md](rendering/advanced-vulkan.md) — safe device queries.
- [rendering/world-extraction.md](rendering/world-extraction.md) — metadata and scene boundaries.
- [rendering/roadmap.md](rendering/roadmap.md) — implemented surface and deferred work.

### GPU resources and composition

- [device-negotiation.md](device-negotiation.md) — optional Vulkan device requirements.
- [gpu-resources.md](gpu-resources.md) — managed buffers and images.
- [overlay-rendering.md](overlay-rendering.md) — standard 2D HUD/screen overlays.
- [compositor.md](compositor.md) — managed world-image composition.
- [terrain-surface.md](terrain-surface.md) — accepted 16x16 chunk surfaces.
- [scene-extraction.md](scene-extraction.md) — immutable terrain-section scenes.
- [ray-tracing.md](ray-tracing.md) — typed owner-bound ray tracing.
- [shader-loader.md](shader-loader.md) — independent shader-loader ownership.

### Native backend

- [native-backend/README.md](native-backend/README.md) — Native Backend API index.
- [native-backend/versioning.md](native-backend/versioning.md) — API and ABI versioning.
- [native-backend/lifecycle.md](native-backend/lifecycle.md) — lifecycle and shutdown.
- [native-backend/ownership.md](native-backend/ownership.md) — ownership and safety.
- [native-backend/threading.md](native-backend/threading.md) — thread ownership.

### Examples

- [examples/README.md](examples/README.md) — example overview.
- [examples/ExampleAddon.java](examples/ExampleAddon.java) — complete minimal addon.
- [examples/OverlayAddon.java](examples/OverlayAddon.java) — stage observation without drawing.
- [examples/FrameCounterAddon.java](examples/FrameCounterAddon.java) — frame callback counting.
- [examples/CameraLoggerAddon.java](examples/CameraLoggerAddon.java) — camera snapshot logging.
- [examples/GpuResourcesAddon.java](examples/GpuResourcesAddon.java) — managed buffer lifecycle.
- [examples/NativeBackendAddon.java](examples/NativeBackendAddon.java) — native backend contract mock.
