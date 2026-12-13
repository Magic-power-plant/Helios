# World extraction boundary

VulkanMod exposes two related but distinct read-only data surfaces:

- `FrameContext` provides safe player/world metadata and the legacy `ChunkInfo`,
  `EntityInfo`, and `BlockMaterialInfo` vocabulary. It does not enumerate
  visible chunks or entities and does not build GPU structures.
- `ExtensionContext.scene()` provides immutable terrain-section geometry after
  an accepted terrain build. See [scene-extraction.md](../scene-extraction.md).
- `ExtensionContext.terrainSurface()` provides compact accepted 16x16 chunk
  surface columns. See [terrain-surface.md](../terrain-surface.md).

None of these services creates BLAS/TLAS, acceleration structures, storage
buffers, material GPU records, or renderer commands. Addons must not reach into
`net.vulkanmod.render`, `net.vulkanmod.vulkan`, or `net.vulkanmod.internal`.
An addon that needs GPU-owned copies must use the public
[managed GPU resource API](../gpu-resources.md).
