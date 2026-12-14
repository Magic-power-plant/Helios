# Declarative device negotiation

Phase 3A uses Forge's parsed `modproperties` metadata to declare optional
Vulkan device capabilities before Helios creates the logical device. The
provider's Java classes do not need to be instantiated for discovery.

## Metadata declaration

The property is scoped to the Forge mod ID:

```toml
[[mods]]
modId="vulkanrt"
version="1.0.0"
displayName="VulkanRT"

[modproperties.vulkanrt]
vulkanmod_device_requirements="ray_tracing_pipeline"
```

Forge 47.4.10 exposes this table through `IModInfo.getModProperties()`.
Helios reads that parsed map before `DeviceManager.init()` seals the device
requirement registry. The metadata owner is the Forge `modId`; the Helios
extension ID should normally use the same value.

The value is a comma-separated string. Tokens are trimmed and compared
case-insensitively. Duplicate tokens are harmless. Supported tokens are:

| Token | Capability |
| --- | --- |
| `buffer_device_address` | `BUFFER_DEVICE_ADDRESS` |
| `acceleration_structure` | `ACCELERATION_STRUCTURE` |
| `ray_query` | `RAY_QUERY` |
| `ray_tracing_pipeline` | `RAY_TRACING_PIPELINE` |

Unknown or malformed tokens are logged and ignored for that mod. They are
never interpreted as Vulkan extension names or arbitrary feature structures.
An empty or absent declaration contributes no requirements.

## Runtime observation

After normal extension registration, an addon observes the metadata-discovered
result through `ExtensionContext`:

```java
@Override
public void onInitialize(ExtensionContext context) {
    context.deviceRequirements().find(DeviceCapability.RAY_TRACING_PIPELINE)
            .ifPresent(registration -> context.logger().info(
                    "RT pipeline status: {} ({})",
                    registration.status(), registration.diagnostic()));
}
```

`context.deviceRequirements().capabilities()` remains an immutable snapshot
that distinguishes physical support from logical-device enablement. A
requirement is `PENDING` while the physical result is being resolved. After
logical-device publication it becomes `ENABLED`, `UNAVAILABLE`, or `FAILED`.
`UNAVAILABLE` is used for both an unsupported optional capability and a
capability whose discovery was unavailable; the capability snapshot and
diagnostic distinguish those cases:

| Discovery result | Physical snapshot | Final requirement status |
| --- | --- | --- |
| unavailable | `UNKNOWN` | `UNAVAILABLE`, diagnostic says support was not established |
| completed, capability absent | `UNSUPPORTED` | `UNAVAILABLE`, diagnostic identifies missing support |
| completed, capability present and requested | `SUPPORTED`, then `ENABLED` | `ENABLED` |

During the `PHYSICAL_DEVICE_DISCOVERED` phase, registered requirements remain
`PENDING` even when the selected device is known not to support them. The
normal renderer remains optional-device compatible in every case.

## Lifecycle and ownership

The lifecycle is:

```text
Forge scans mod files
    ↓
FMLLoader.getLoadingModList().getMods() / IModInfo.getModProperties()
    ↓
Helios translates metadata into typed requirements
    ↓
DeviceRequirementRegistry remains OPEN
    ↓
DeviceManager seals and resolves requirements
    ↓
Forge constructs the provider addon when its normal lifecycle runs
    ↓
VulkanModAPI.register(...) and onInitialize(context)
```

Static metadata discovery is the canonical declaration mechanism. The legacy
`VulkanExtension.onRegisterDeviceRequirements(...)` callback and
`DeviceRequirementAccess.register(...)` method are retained only for
compatibility and are deprecated; they cannot guarantee pre-device timing and
must not be used by new Forge addons.

The later `ModList` view is used only as a fallback when the loading list is no
longer available at the discovery boundary.

All requirements are optional. Unsupported hardware or unavailable capability
discovery does not reject Helios's normal renderer or change physical-device
selection.

## Boundaries

Phase 3A itself does not provide acceleration structures, ray-tracing
pipelines, ray queries, command scheduling, scene extraction, shaders, or
compositor integration. Phase 3B consumes its frozen capability results for a
separate managed-buffer service; it still exposes no Vulkan handles, pointers,
LWJGL structs, JNI types, or native-backend dependency.

With no metadata providers, the core extension set, feature chain, device
selection, and renderer path remain unchanged.
