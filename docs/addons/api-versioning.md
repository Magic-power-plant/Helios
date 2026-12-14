# API versioning

The installed API is currently `1.9.0`. Extension metadata contains the
minimum API version required by the addon:

```java
ExtensionMetadata.of("my_addon", "My Addon", "1.0.0", "1.0.0");
```

Compatibility follows the API's semantic version: the major version must
match, and the requested minor/patch version must not be newer than the
installed API. A newer major version is incompatible. Helios returns
`false` from registration for an incompatible requirement and logs the reason.

Major versions may remove or change contracts. Minor versions add compatible
surface. API `1.4.0` adds managed 2D images and the controlled world
compositor while preserving the `1.3.0` device, buffer, and scene contracts.
API `1.5.0` adds the optional owner-bound typed ray-tracing service. Ray
tracing is not mandatory for ordinary addons; existing 1.0 through 1.4 addons
remain compatible with the additive surface.
API `1.6.0` adds owner-checked rectangular managed-image uploads and the
standard owner-bound 2D overlay access. Existing 1.0 through 1.5 addons remain
compatible because the additions have unavailable defaults on older context
implementations and do not change existing method signatures.
API `1.7.0` stabilizes the overlay instance payload at 64 bytes and adds a
per-instance rotation and pivot transform. This is a deliberate minor API
contract update made before the overlay API has shipped to addon consumers;
addons that publish standard overlay payloads should require `1.7.0` and use
the constants in `OverlayInstanceLayout` rather than hard-coding a stride.
API `1.8.0` adds the optional accepted terrain-surface service. It publishes
immutable final 16x16 chunk snapshots with state, height, biome, packed light,
and semantic flags after the corresponding Vulkan terrain build is accepted.
Existing 1.0 through 1.7 addons remain compatible because the context method
has an unavailable default.
API `1.9.0` adds the optional `ExtensionContext.shaderLoader()` ownership
handoff. Helios does not discover, parse, compile, or activate shader packs;
an independent addon may claim the single slot and publish an uploaded managed
world image using the existing public context services. The public API does
not provide arbitrary shader compilation, dispatch, pass insertion, G-buffer,
or category replacement, so full Iris/OptiFine-style loader parity is not
supported by API 1.9.0 alone. Existing 1.0 through 1.8 addons remain
compatible because the context method has an unavailable default.
Patch versions correct implementation or documentation defects
without changing the contract. Addons should keep their own extension version
independent from the Helios API version.
