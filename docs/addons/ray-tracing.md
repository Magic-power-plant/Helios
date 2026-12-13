# Typed ray-tracing API (API 1.5)

API `1.5.0` adds a deliberately narrow, owner-bound ray-tracing service. It
lets an addon describe static triangle geometry, a bottom-level acceleration
structure (BLAS), a top-level acceleration structure (TLAS), one fixed
ray-tracing program, and a trace pass. VulkanMod owns every Vulkan object and
records the work at the world GPU boundary.

## Capability and ownership

An addon must declare the logical device requirement in its Forge metadata:

```toml
[modproperties.my_addon]
vulkanmod_device_requirements="ray_tracing_pipeline"
```

The `ExtensionContext.rayTracing()` service is bound to the context's addon
identity. The caller cannot supply an owner ID. Access is operational only
when that owner's requirement is enabled and the selected logical device has
enabled buffer device address, acceleration structures, and the ray-tracing
pipeline feature. `UNKNOWN`, `UNSUPPORTED`, and supported-but-not-enabled
states reject creation and dispatch. Compatibility-instance mode therefore
remains unavailable.

The service is optional. Addons that do not declare the requirement keep the
normal VulkanMod path and receive an unavailable service; no RT manager, SBT,
pipeline, scratch allocation, or per-frame trace is created for them.

## Geometry ABI

`RayTracingTriangleGeometry` supports exactly one indexed triangle geometry:

- vertex positions are tightly packed float32 XYZ values;
- `vertexStride` is exactly 12 bytes;
- indices are logical uint32 values;
- `vertexOffset` and `indexOffset` are byte offsets;
- `indexCount` is a multiple of three and bounds are checked before building.

Both buffers must be active, owned by the same addon, upload-complete, and
created with `ACCELERATION_STRUCTURE_BUILD_INPUT` usage. Ordinary
`STORAGE`-only buffers are rejected. Device addresses, Vulkan formats, index
types, scratch buffers, and build sizes never cross the public boundary.

## Acceleration structures and lifetime

`createBottomLevel` creates a logical `ManagedAccelerationStructure` with type
`BOTTOM_LEVEL`; `createTopLevel` snapshots `RayTracingInstance` descriptors
and creates a `TOP_LEVEL` structure. Builds are asynchronous internally and
transition through `PENDING` to `READY`, or to `FAILED`. A failed or closed
resource cannot receive new work. `close()` is idempotent and closing while
work is pending is retired safely.

All TLAS BLAS references must belong to the same addon. A live TLAS keeps its
BLAS dependencies alive; closing a referenced BLAS disables the dependent
typed pass and defers destruction until no core work can use the structure.
There is no update/refit operation in this version. Rebuild a replacement
structure for changed geometry.

## Shader and pipeline ABI

`RayTracingShaderCode` accepts SPIR-V bytes only. The initial program contains
exactly one ray-generation shader, one miss shader, and one triangle closest-hit
shader. Any-hit, intersection, callable, multiple-hit-group, and multi-bounce
programs are not part of this contract. The core validates basic SPIR-V shape
(magic, word alignment, non-empty module) and turns driver/pipeline failures
into stable typed diagnostics.

The descriptor set layout is fixed and core-owned:

| Set | Binding | Type | Meaning |
|---:|---:|---|---|
| 0 | 0 | `ACCELERATION_STRUCTURE_KHR` | the pass TLAS |
| 0 | 1 | `STORAGE_IMAGE` | the pass output image in `GENERAL` layout |

The addon cannot create descriptor pools, descriptor sets, layouts, shader
modules, or pipelines. The initial recursion depth is one, subject to the
selected device's legal limit. No raw handle, pointer, device address, or
Vulkan struct is exposed.

## Output and SBT

The output is an existing owner-bound `ManagedGpuImage` with
`RGBA8_UNORM` format and `STORAGE` usage. Add `COMPOSITOR_SOURCE` when the
result should replace the world through the existing compositor. The image
may be GPU-produced; core readiness is set only after the ordered trace write.

VulkanMod creates and retires the shader binding table internally. It queries
the selected device's shader-group handle size, handle alignment, base
alignment, stride limit, and acceleration-structure scratch alignment. The
addon never calculates or receives SBT handles, offsets, strides, addresses,
or backing buffers.

## Trace scheduling and synchronization

`RayTracingAccess.registerPass` binds one ready pipeline, TLAS, and output.
The core executes a registered pass at most once per valid renderer frame,
immediately before `WorldCompositorManager.composeWorld()`:

```text
geometry upload completion
  -> BLAS build and AS-build visibility
  -> TLAS build and AS-build visibility
  -> output GENERAL transition
  -> vkCmdTraceRaysKHR (core-owned command buffer)
  -> RT shader write to output
  -> fragment-read image dependency and shader-read layout
  -> world compositor
  -> hand/HUD/screens
  -> frame fence and deferred retirement
```

The addon supplies no command buffer, queue, submission, barrier, fence, or
semaphore. World rendering remains active underneath as the fallback. The
core skips work for a missing world, skipped/invalid frame, renderer
re-entry, unavailable resources, or shutdown. A pass failure disables only
that typed pass and leaves normal raster rendering available.

Creation, registration, and close operations must originate on the Minecraft
render thread. Close is safe and idempotent; it does not expose or wait on a
Vulkan fence. Swapchain resize does not require recreation of fixed-size RT
resources; the compositor scales the managed output image.

## Explicit non-goals

Phase 3D.5 does not provide Minecraft terrain integration, scene extraction
integration, camera data, materials, textures, bindless descriptors, dynamic
BLAS/TLAS updates or refits, AABBs, denoising, upscaling, temporal
accumulation, multiple bounces, arbitrary descriptor declarations, raster
world skipping, or raw Vulkan access. Those policies belong in the future
VulkanRT addon or later additive API phases.
