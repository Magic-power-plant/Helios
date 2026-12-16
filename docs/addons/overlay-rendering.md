# Standard 2D overlay rendering (API 1.7)

`ExtensionContext.overlays()` is the small, safe drawing surface for addons
that need efficient HUD or fullscreen screen graphics. It is deliberately
separate from `RenderHooks`: the latter remains a read-only observation API,
while this service submits only core-owned standard 2D commands.

## Stages and order

There are two explicit stages:

- `OverlayStage.HUD` runs at the return of the real `Gui.render` root, after
  vanilla HUD `GuiGraphics` work has flushed.
- `OverlayStage.SCREEN` runs at the return of the common
  `Screen.renderWithTooltip` root, after the active Minecraft screen has
  flushed.

The HUD stage therefore precedes a screen stage in the same frame. Within one
stage, callbacks run in registration order from a stable core-owned list. If
a callback throws, Helios logs the failure, discards commands recorded by
that callback and continues with subsequent layers. Updates to batch payloads
and other addon state have their own lifetimes.

`OverlayRenderContext.frameIndex()` is the renderer-owned monotonic frame serial
for the physical command-recording frame. HUD and SCREEN callbacks dispatched
while that frame is active observe the same value; it advances once when the
next renderer frame begins. A screen-only frame also advances the serial, so
addons must not use the stage callback count as a frame counter.

## Batch shape

The standard pipeline is textured alpha-blended 2D. One `OverlayBatch` binds
one `ManagedGpuImage` atlas and supplies many instances to a core-owned
per-frame storage ring. The public instance layout is 64 bytes:

```text
offset 0   vec4 rectangle: x, y, width, height
offset 16  vec4 UV rectangle: u0, v0, u1, v1
offset 32  vec4 RGBA color multiplier
offset 48  vec4 transform: rotation radians, pivot X, pivot Y, reserved flags
```

The vertex shader rotates the rectangle around the supplied pivot after
constructing its normal screen-space position. A zero rotation is compatible
with the unrotated visual result. Repeating one rotation and pivot in a group
of instances rotates the group together without rebuilding CPU-side quad
geometry; the reserved flags component is not interpreted in API 1.7.

Use a 1x1 white managed image for colored rectangles. Map tiles, icons, labels,
or glyphs should share an atlas and a batch when their sampler is the same.
Each submitted batch is one indexed instanced quad draw; the API does not
model one Java object as one draw call.

```java
OverlayRenderAccess overlays = context.overlays();
EventSubscription layer = overlays.registerLayer(OverlayStage.HUD, (frame, draws) -> {
    draws.draw(batch, visibleInstanceCount,
            new OverlayScissor(0, 0, frame.framebufferWidth(), frame.framebufferHeight()));
});
```

`OverlayBatch.updateInstances` may be called by a tile/radar worker. It copies
the caller's remaining bytes into core-managed reusable native payload slots;
GPU upload and command recording happen only on the render thread. A slot is
never overwritten while it is active or leased by a render dispatch. The old
payload is retired only after the render copy releases it, so close/replace
cannot free data under a command recording operation. A slot grows only when
the requested capacity exceeds established storage.

When multiple worker threads call `updateInstances` concurrently, publication
is memory-safe but ordering is completion-based: the update that most recently
finishes copying and publishes becomes the pending payload. The API does not
promise that the invocation which started last wins. Addons that require a
specific sequence should serialize their own publication before calling
`updateInstances`; renderer leases remain valid while a later update replaces
the pending payload.

## Threading and ownership

- `registerLayer`, layer callbacks, and draw-list use are render/lifecycle
  operations owned by the Minecraft client thread. Registration from a worker
  fails with `WRONG_THREAD`. A draw list expires as soon as its callback returns.
  Using it after return or on a worker throws `IllegalStateException`. Submitting
  a closed batch or a different owner's batch throws `IllegalArgumentException`.
- `updateInstances`, `clearInstances`, and `close` are safe from addon worker
  shutdown/update code; native payload retirement is guarded by the batch
  lifetime rules.
- GPU image creation, whole-image uploads, and region uploads retain the
  existing managed-resource render-thread requirement.
- A batch texture must be an image created by the same addon owner. The public
  API never exposes a `VkImage`, `VkImageView`, descriptor set, command buffer,
  device, queue, fence, or pipeline handle.
- Close layer subscriptions and batches during addon shutdown. Helios also
  removes the owner's layer/batch registry during extension shutdown or failed
  initialization. A retired access reports unavailable and rejects registration
  and batch creation with `SHUTDOWN`, including after a new initialization with
  the same addon ID.

## Clipping and shaders

`OverlayScissor` provides rectangular framebuffer-space clipping. Circular
minimap masks remain a later shader/stencil design question; this phase does
not generate CPU circle geometry. The pipeline and shader are Helios-owned
standard resources, with textured alpha blending, vertex color multiplication,
and instanced rectangle/UV data. Custom shader replacement is intentionally not
part of this phase.

## Availability and lifecycle

Layer registration can be retained while renderer resources are unavailable.
`createBatch` returns `SERVICE_UNAVAILABLE` until renderer initialization has
created the standard pipeline. Managed images and overlay GPU storage are
invalidated before the existing frame-count-owned memory manager is replaced;
the renderer recreates its per-frame overlay storage and quad buffers afterward.
The logical image remains the source of truth, so a closed or not-yet-complete
image is skipped rather than dereferenced through a stale native handle.

Resource reload and world changes do not force hidden disk I/O or readback. An
addon should recreate/reupload addon-owned images when its own resource-reload
callback says its pixels are invalid. Renderer/device shutdown clears pending
payloads and defers core-owned native retirement through the existing cleanup
path.

## Metrics

Set `-Dvulkanmod.debug.overlayMetrics=true` to enable the low-cost counters
returned by `OverlayRenderAccess.metrics()`: overlay draws, batches, instances,
dynamic bytes, partial image-upload count/bytes, upload queue depth, and CPU
submission time. With the property disabled, the collector uses a branch-only
fast path and returns a disabled snapshot.

The development client probe exercises the HUD through the public addon API.
Run `./tests/helios-baseline/run.ps1 -Run overlay-check -Repeats 1 -Frames 90 -OverlayLifecycle`
with Vulkan validation layers available. Two intentional exceptions exercise
initialization and callback failure isolation. The probe checks the draw count
and marker pixels before resize, at 1040×600 and after a resource reload.
See the [client probe setup](../../tests/helios-baseline/README.md) for the save
and launcher requirements.
