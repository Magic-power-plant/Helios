# Extension context

`ExtensionContext` is the supported discovery point passed to
`onInitialize`:

| Service | Purpose |
| --- | --- |
| `metadata()` | The extension's immutable identity and versions. |
| `logger()` | Addon logging without depending on Log4j classes. |
| `events()` | Client-ready, resource-reload, and render listeners. |
| `capabilities()` | Capabilities safely queryable from the current implementation. |
| `vulkan()` | Read-only Vulkan/device status. |
| `render()` | Read-only renderer availability. |
| `resources()` | Read-only lookup through Minecraft's resource manager. |
| `config()` | Path helpers for addon-owned config files. |
| `advancedVulkan()` | Read-only device, queue, format, feature, and memory information. |
| `nativeBackend()` | Optional backend registration, compatibility, lifecycle, and status access. |
| `deviceRequirements()` | Optional typed Vulkan device requirements and physical-versus-enabled capability snapshots. |
| `gpuResources()` | Owner-bound, fixed-size managed GPU buffers/images and opaque upload completion tokens. |
| `overlays()` | Owner-bound standard textured 2D HUD/screen batches with instancing and scissor support. |
| `compositor()` | Owner-bound, exclusive world-image replacement registration. |
| `scene()` | Optional immutable terrain-section snapshots and lifecycle updates. |
| `rayTracing()` | Optional owner-bound typed ray-tracing resources and trace passes. |
| `terrainSurface()` | Optional immutable accepted 16x16 chunk surface snapshots. |
| `shaderLoader()` | Optional exclusive ownership claim for an addon-provided shader loader. |

The context does not expose singleton renderer objects. Keep the context or
individual service references only as long as the addon needs them, and never
cast them to implementation classes.

Native backend registration is descriptive until the addon explicitly calls
initialize. The context does not load JNI, C++, or native libraries.

Device requirements are declared from the optional
`modproperties.<modId>` metadata table before device creation. During
`onInitialize`, `context.deviceRequirements()` exposes the resulting status,
diagnostic, lookup, and immutable capability snapshot. The deprecated Java
declaration methods do not recreate the logical device. Unsupported optional
requirements are reported to the addon and do not reject VulkanMod's normal
renderer.

`gpuResources()` is additive and has an unavailable default for older external
`ExtensionContext` implementations. Its availability is tied to renderer
resource readiness, not merely extension initialization; see
[`gpu-resources.md`](gpu-resources.md).

`overlays()` is additive and has an unavailable default for older external
`ExtensionContext` implementations. Layer registration may happen during
addon setup, but batch creation requires renderer readiness. See
[`overlay-rendering.md`](overlay-rendering.md).

`scene()` is additive and has an unavailable default for older external
`ExtensionContext` implementations. It exposes only the Phase 3C terrain
scene contract; see [`scene-extraction.md`](scene-extraction.md).

`terrainSurface()` is additive and has an unavailable default for older
external `ExtensionContext` implementations. It exposes semantic surface
columns only after an accepted terrain build; see
[`terrain-surface.md`](terrain-surface.md).

`compositor()` is additive and has an unavailable default for older external
`ExtensionContext` implementations. It accepts only a core-managed image
owned by the same extension and composes it over the world before hand and GUI
overlays. It does not expose Vulkan handles or command recording.

`shaderLoader()` is the supported loader-independent handoff in Extension API
1.9.0. VulkanMod does not discover, parse, compile, or activate shader packs.
An addon may claim the single slot and use the existing public context
services for resource reloads, managed RGBA8 image allocation/uploads,
render-stage observation, and world-image composition. This is an external
world-image integration seam, not a public programmable shader/G-buffer/pass
API; a full Iris/OptiFine-style loader is not supported through
`net.vulkanmod.api.*` alone. See [`shader-loader.md`](shader-loader.md) for
the lifecycle and ownership rules.
