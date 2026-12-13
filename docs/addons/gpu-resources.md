# Managed GPU resources

The managed GPU service provides a controlled bridge from an addon to
VulkanMod-owned GPU memory. `ExtensionContext.gpuResources()` returns an
owner-bound `GpuResourceAccess`; the owner is taken from `ExtensionMetadata.id()`
and cannot be supplied by the addon during allocation.

## Availability and threading

The service is unavailable during early extension initialization. In this
checkout the `client-ready` event is emitted before renderer/VMA/upload setup,
so it is not a GPU-resource-ready signal. Addons should check
`gpuResources().isAvailable()` from a render-thread callback such as a world
render stage, and retry later if it is false.

Creation and upload must originate on the Minecraft render thread. Calls from
another thread reject with `GpuResourceFailure.WRONG_THREAD`. `close()` is
safe to call from an addon shutdown callback: it only changes logical state
and queues core-owned retirement; it never waits for a fence or exposes a
native object.

## Creating and uploading

```java
GpuResourceAccess gpu = context.gpuResources();
if (gpu.isAvailable()) {
    ManagedGpuBuffer buffer = gpu.createBuffer(new GpuBufferDescriptor(
            4096,
            EnumSet.of(GpuBufferUsage.STORAGE),
            "example-addon-data"));

    ByteBuffer data = ByteBuffer.allocate(4096);
    GpuCompletion completion = gpu.upload(buffer, data, 0);
    // The source may be reused after upload returns. Inspect completion.status()
    // later; do not wait on a Vulkan fence from addon code.
}
```

The upload copies the source bytes before the call returns, accepts heap or
direct `ByteBuffer` instances, and never changes the caller's position. The
destination range is checked with overflow-safe fixed-size arithmetic. An
oversized upload is rejected; the buffer is never resized.

`GpuCompletion.Status` is `PENDING`, `COMPLETE`, or `FAILED`. The token is
opaque and remains safe to inspect after VulkanMod recycles its internal command
buffer and fence. Phase 3B intentionally provides status inspection only; it
does not provide a general blocking wait.

## Semantic usage and Phase 3A gating

The public usage set contains only:

- `STORAGE` — generic storage/data buffer, available without RT capabilities;
- `DEVICE_ADDRESS` — creates the internal shader-device-address usage flag;
- `ACCELERATION_STRUCTURE_BUILD_INPUT` — creates the internal AS build-input
  and device-address usage flags required by the typed ray-tracing API.

`DEVICE_ADDRESS` requires `BUFFER_DEVICE_ADDRESS` to be `ENABLED` in the
Phase 3A logical-device snapshot and requires the owning addon to have declared
an enabled `BUFFER_DEVICE_ADDRESS`, `ACCELERATION_STRUCTURE`, `RAY_QUERY`, or
`RAY_TRACING_PIPELINE` requirement. `ACCELERATION_STRUCTURE_BUILD_INPUT`
requires logically enabled `BUFFER_DEVICE_ADDRESS` and
`ACCELERATION_STRUCTURE`, plus an enabled owner declaration of
`ACCELERATION_STRUCTURE`, `RAY_QUERY`, or `RAY_TRACING_PIPELINE`. A capability
that is merely `SUPPORTED`, `UNKNOWN`, or `UNSUPPORTED` is not enough.

An addon cannot borrow another addon's declaration: the access object and every
managed buffer carry the core-bound owner identity. `GpuResourceException`
provides stable categories such as `CAPABILITY_NOT_ENABLED`,
`OWNER_REQUIREMENT_MISSING`, `OWNER_MISMATCH`, `ALLOCATION_FAILED`,
`OUT_OF_BOUNDS`, and `RESOURCE_CLOSED`.

## Lifetime and shutdown

The logical state transitions are:

```text
ACTIVE --close() with no pending upload--> CLOSED
ACTIVE --close() with upload pending--> CLOSING
CLOSING --all completion callbacks delivered--> CLOSED
ACTIVE --upload failure--> FAILED
FAILED --no unsafe operations allowed--> FAILED
any live state --Vulkan shutdown--> CLOSED
```

Closing is idempotent. A close with an upload in flight does not schedule
native destruction until the existing `UploadManager` completion callback runs.
After that callback, the internal `Buffer` enters `MemoryManager`'s existing
frame-deferred free list. `Renderer.beginFrame()` waits the corresponding
in-flight fence before `MemoryManager.initFrame()` retires that list. Vulkan
shutdown first waits the device and synchronization callbacks, then closes and
retires all remaining addon resources before VMA destruction. Forgotten buffers
are logged with owner, size, semantic usage, and label; raw handles are never
logged.

If the renderer changes its frame-count-owned memory manager, managed buffers
are invalidated before the existing `freeAllBuffers()` path and can no longer
be used against stale native storage.

## Managed 2D images (API 1.4)

`GpuResourceAccess.createImage(GpuImageDescriptor)` adds one deliberately
small image primitive. The initial supported format is `RGBA8_UNORM`. Images
are fixed-size, single-mip, single-layer, device-local 2D resources; resizing
means creating a new image and closing the old one. `GpuImageUsage` is semantic
and currently contains `SAMPLED`, `STORAGE`, and `COMPOSITOR_SOURCE`.

```java
GpuImageDescriptor descriptor = GpuImageDescriptor.rgba8(
        640, 360, GpuImageUsage.COMPOSITOR_SOURCE);
ManagedGpuImage image = context.gpuResources().createImage(descriptor);
ByteBuffer pixels = ByteBuffer.allocate((int) descriptor.byteSize());
GpuCompletion upload = context.gpuResources().upload(image, pixels);
```

The upload requires exactly `width * height * 4` bytes, copies the caller's
remaining bytes before returning, and reports an opaque `PENDING`, `COMPLETE`,
or `FAILED` token. The caller does not provide or observe an image layout,
queue, descriptor, native handle, or command buffer. VulkanMod transitions the
image from its internal upload state to shader-read state only after the
graphics-queue upload completion is visible to the compositor.

### Rectangular atlas updates (API 1.6)

Managed images also support an owner-checked subregion operation:

```java
GpuCompletion completion = context.gpuResources().uploadRegion(
        image, 0, chunkPixelX, chunkPixelY, 16, 16, chunkPixels);
```

The current implementation supports mip level `0`, single-layer RGBA8 images,
and requires exactly `width * height * 4` tightly packed bytes. Coordinates and
dimensions are checked against the fixed image bounds before staging. A valid
region records one `vkCmdCopyBufferToImage` region through the existing
`VulkanImage.uploadSubTextureAsync` and `ImageUploadHelper` path; it does not
recreate the image or fall back to a whole-image upload. Direct buffers can be
passed without an intermediate CPU copy. Completion is fence-backed and the
existing shader-read layout transition is batched with the upload command.

Image allocation, upload, and creation of a compositor registration are
render-thread operations. `close()` is idempotent and logically invalidates
the image immediately; native retirement is deferred until pending upload and
frame-fence use have ended. A registered image closing causes the compositor to
fall back to the normal world. Registration lifetime and image lifetime remain
separate.

## Explicitly not provided

Phase 3B buffers do not provide raw Vulkan handles, device addresses,
allocations, mapped pointers, command buffers, queues, semaphores, fences,
pipeline barriers, descriptor sets, shaders, acceleration structures,
ray-tracing pipelines, scene geometry, readback, or compositor integration.
`ACCELERATION_STRUCTURE_STORAGE` and `SHADER_BINDING_TABLE` remain deferred.
API 1.4 managed images and the world compositor still do not provide raw
execution or ray-tracing operations.
