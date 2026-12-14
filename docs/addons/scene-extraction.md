# Scene extraction

Phase 3C defines a read-only, core-owned terrain-section scene snapshot
contract. Addons discover it through `ExtensionContext.scene()`.

`SceneAccess.isAvailable()` is an explicit capability check. When available,
`currentWorld()` returns the current `SceneWorldInfo` and `currentSections()`
returns immutable `SceneSectionSnapshot` values. `subscribe` observes
`SceneUpdate` notifications and returns the existing `EventSubscription`
handle. `SceneAccess.unavailable()` is safe for optional integrations and
returns no world, no sections, and a no-op subscription.

Each `SceneSectionSnapshot` is identified by a `SceneSectionKey` containing a
world epoch, dimension id, and section coordinates. A snapshot has a build
`generation` and immutable `SceneGeometryLayer` values. Positions are
section-local float XYZ triples; add `key.originX/Y/Z()` to obtain world
coordinates. Indices are stored in an `IntBuffer`, but every value is a
logical unsigned 32-bit index; convert a read value with
`Integer.toUnsignedLong(value)` when a `long` is required. Buffer accessors
return read-only views and copy their source data defensively.

Terrain quads are converted to a triangle list using Helios observed
quad winding: `(0,1,2)` and `(2,3,0)`. The stable semantic layers are
`SOLID`, `CUTOUT_MIPPED`, `CUTOUT`, `TRANSLUCENT`, `WATER`, and `TRIPWIRE`.
They are labels, not Forge `RenderType` instances or material promises. The
active renderer configuration may compact or remap Minecraft render layers,
so a semantic category is not a promise that every listed category remains a
separate runtime pass.

The canonical index list represents stable geometry triangles. It is not a
promise to preserve the renderer's current draw order, especially for
translucent terrain whose raster index order may be camera/sort dependent.

Publication occurs only after the accepted `CompileResult` has completed its
terrain transfer. Callbacks run on the Minecraft/render thread, never on
chunk-build workers. A rebuild keeps the previous published snapshot until
the replacement completes. An empty accepted rebuild publishes an empty
snapshot, and reassignment/unload emits `SECTION_REMOVED` for the published
generation. World changes emit one `WORLD_RESET`; all keys from its old epoch
are invalid.

`currentSections()` is the explicit current-scene replay path. Canonical
payloads are retained only while at least one subscriber exists. The
zero-subscriber path performs no canonical extraction, retains zero scene
bytes, and emits no callbacks. A subscriber joining an active world requests
one render-thread capture, while a subscriber present during world loading
observes the normal build stream; in both cases accepted rebuilds populate
`currentSections()`.

Phase 3C deliberately excludes Minecraft objects, block states, entities,
block entities, particles, weather, textures, full materials, lighting
records, renderer handles, Vulkan buffers/device addresses, GPU command
recording, render targets, compositor integration, synchronization tokens,
BLAS/TLAS, and ray tracing. Scene updates are notifications only; they do not
authorize renderer work. A future addon may copy the canonical data into its
own Phase 3B `gpuResources()` buffers.
