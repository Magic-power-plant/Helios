# Extension lifecycle

The lifecycle has two independent tracks:

Static pre-device track:

1. Forge scans mod files and parses each mod's `modproperties.<modId>` table.
2. Helios reads the parsed metadata and inserts typed optional requirements.
3. The requirement registry seals before `DeviceManager` negotiates the logical
   device.

Java extension track:

1. Forge constructs the addon and it calls `VulkanModAPI.register`.
2. Helios validates the metadata API version and stores the registration.
3. Accepted extensions receive `VulkanExtension.onInitialize(context)` once.
4. The extension consumes the resolved device capability/status results.
5. Helios calls `onShutdown()` during its extension-runtime shutdown hook.

The pre-device guarantee applies to static metadata discovery before registry
sealing. It does not depend on the relative timing of addon Java construction
and Vulkan device initialization.

An incompatible API version is skipped and logged. A duplicate extension ID is
an error and registration throws `IllegalArgumentException`; IDs must be
globally unique. An extension initialization failure is logged and does not
make renderer internals part of the addon contract.

Initialization order is registration order. Shutdown is reverse registration
order. Event listeners should be removed when no longer needed by closing the
returned `EventSubscription`.

The device requirement registry is not reopened by normal extension
initialization. It opens for pre-device declarations, seals before device
creation, publishes physical/logical results, and rejects declarations made
after sealing.

The legacy Java declaration callback is retained only for compatibility and is
deprecated. It is not a reliable Forge pre-device declaration mechanism.

There is no per-frame lifecycle callback on the base extension interface. Use
the opt-in events only when the addon needs them.
