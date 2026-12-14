# Accepted terrain surface access (API 1.8)

`ExtensionContext.terrainSurface()` is a read-only semantic service for addons
that need the accepted top candidate of loaded terrain. It is not a map
renderer, map-color service, chunk storage service, or Minecraft world access
API.

## Publication boundary

Helios captures candidates inside the existing `BuildTask` 16x16x16 block
traversal. The capture travels with `CompileResult` and is published only after
`TaskDispatcher` accepts the current section identity and uploads its terrain
result. A cancelled, stale, reused-section, dismissed-area, or old-world result
does not publish.

An accepted empty section is still published and invalidates columns previously
owned by that section. If the owner disappears, Helios probes only the
affected x/z column downward through the current client level; it does not
retain or rescan every vertical section.

## Data contract

`TerrainSurfaceChunkSnapshot` contains 256 columns indexed by
`(localZ << 4) | localX`:

- runtime block-state registry ID, or `-1` when empty;
- absolute candidate block Y, or `Integer.MIN_VALUE` when empty;
- runtime biome registry ID, or `-1` when empty;
- packed light (`bits 0..3` block light, `bits 4..7` sky light);
- cheap semantic flags for block, fluid, waterlogged, and emissive hints.

State and biome IDs are valid for the active Minecraft runtime/registry set.
They are not stable persistence identifiers across resource packs, modpacks, or
separate game sessions.

The buffers are read-only immutable snapshots and may be retained by an addon.
The core never exposes `BlockState`, `Biome`, `ClientLevel`, `RenderSection`,
or renderer/GPU objects.

## Threading and lifecycle

Capture runs on a Helios builder worker. Acceptance and listener publication
run on the Minecraft renderer/acceptance thread. Listeners must do only cheap
validation and enqueue work for an addon worker; they must not wait for that
worker or mutate Minecraft/render state. Listener failures are logged and
isolated from other listeners.

`currentChunks()` is the explicit late-subscriber replay path and returns only
the final compact snapshot for each currently loaded chunk. Closing the last
subscription stops future capture and clears the replay cache. World changes
emit `WORLD_RESET`; chunk unload emits `CHUNK_REMOVED`.

## Minimal usage

```java
public final class TerrainSurfaceAddon implements VulkanExtension {
    private EventSubscription terrainSubscription;

    @Override
    public void onInitialize(ExtensionContext context) {
        TerrainSurfaceAccess terrain = context.terrainSurface();
        terrainSubscription = terrain.subscribe(update -> {
            if (update.type() == TerrainSurfaceUpdateType.CHUNK_PUBLISHED) {
                TerrainSurfaceChunkSnapshot snapshot = update.snapshot().orElseThrow();
                enqueueForAddonWorker(snapshot, update.dirtyColumns());
            }
        });
    }

    @Override
    public void onShutdown() {
        if (terrainSubscription != null) {
            terrainSubscription.close();
        }
    }
}
```

`TerrainSurfaceAccess.unavailable()` is returned by older/excluded contexts;
the no-op subscription and empty replay list are safe defaults.
