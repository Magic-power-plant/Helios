# Versioning

Three compatibility layers remain separate:

1. Helios Extension API - currently 1.9.0. This governs addon lifecycle and
   the ExtensionContext surface.
2. Native Backend API - currently 1.0.0. This governs metadata, capabilities,
   lifecycle, status, and access semantics.
3. Native implementation ABI - declared by the backend metadata, such as the
   existing VulkanMod-Native ABI value 1. Helios core does not interpret or
   load this ABI.

NativeBackendApiVersion follows the existing semantic compatibility philosophy:
the major version must match, and the backend-targeted minor/patch version must
not be newer than the installed Native Backend API.

The implementation version and native ABI version are descriptive metadata.
They are not substitutes for the public API version.

API 1.8.0 adds the optional `ExtensionContext.terrainSurface()` service. It is
backward-compatible for existing extensions and reports an unavailable
implementation when the service is not provided by a context.

API 1.9.0 adds the optional `ExtensionContext.shaderLoader()` ownership
handoff. Helios does not implement shader-pack loading; an independent
addon may claim the single slot and use the existing public context services
for managed world-image composition. The public API does not expose
programmable shader compilation, dispatch, pass insertion, G-buffer/depth
targets, or category replacement, so it is not a full shader-pack loader SPI.
