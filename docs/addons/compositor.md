# World compositor

API 1.4 adds a narrow, core-owned world replacement boundary. An addon creates
an owner-bound `ManagedGpuImage`, uploads its pixels through
`context.gpuResources()`, and registers that image with
`context.compositor().setWorldSource(image)`.

The source image is sampled by VulkanMod's internal fullscreen compositor at
the real world-finalization boundary:

```text
world rendering
→ stock world rendering
→ core-owned world compositor
→ FINAL_COMPOSITE read-only notification
→ first-person hand/item
→ HUD and Forge GUI
→ screen overlays
→ MainPass.end and presentation
```

`FINAL_COMPOSITE` observes the post-composition world boundary. It is a
notification only; it does not expose a command buffer, image handle, layout,
queue, or drawing callback. The boundary is independent of `Gui.render()` and
hand rendering, so hidden HUD and no-hand paths do not control whether the
world compositor is scheduled. With no source, the normal frame path takes a
cheap inactive branch and performs no compositor pass or image transition.

## Source and ownership

There is one active world source. A second addon cannot silently replace the
first: registration fails with the stable `COMPOSITOR_ALREADY_OWNED` category.
The image must be owned by the calling extension's `ExtensionContext` and must
have `COMPOSITOR_SOURCE` usage. It must be fully uploaded before registration
for CPU-produced sources. A core-owned GPU producer, including the typed
ray-tracing service added in API 1.5, may mark the image ready after its
ordered GPU write; the addon never manages the image layout or synchronization.

`CompositorRegistration.close()` is idempotent and stops future composition;
it does not close the image. Closing the image invalidates its registration and
returns the renderer to the normal world. Native destruction remains deferred
until pending upload and frame-fence use have ended. Core shutdown invalidates
registrations and retires forgotten images safely.

Registration is created on the Minecraft render thread. Registration close is
a logical, idempotent operation safe from addon shutdown; it does not wait for
Vulkan. The image remains fixed-size. Its full source extent is sampled across
the current world/display viewport, so a 640×360 source can be used with a
larger or resized window without recreating the source image.

## Image contract

The initial format is `GpuImageFormat.RGBA8_UNORM`. The semantic usage set is
`SAMPLED`, `STORAGE`, and `COMPOSITOR_SOURCE`; Vulkan image usage flags and
layouts remain internal. CPU upload requires exactly `width * height * 4`
bytes, copies the input before returning, and reports an opaque completion
token. Upload and compositor sampling use VulkanMod's graphics-queue command
and fence path in this implementation, so no queue-family ownership transfer
is needed between those operations. Completion and the frame fence establish
visibility before sampling and safe retirement. Same-frame typed ray tracing
uses the core-owned RT-write to fragment-read dependency before this
compositor samples the image.

The API intentionally does not provide:

- `VkDevice`, `VkImage`, image views, layouts, queues, fences, semaphores, or
  command buffers;
- arbitrary command recording or callbacks that receive Vulkan objects;
- presentation ownership, render-pass ownership, or swapchain access;
- BLAS, TLAS, ray-tracing pipelines, trace commands, denoising, upscaling,
  depth replacement, or raster-world skipping.

When no Minecraft world is active, no world composition is performed; menu and
panorama rendering remains owned by the normal renderer. The source may remain
logically registered across world transitions, but it is only used on valid
world frames and is safely invalidated during client shutdown.
