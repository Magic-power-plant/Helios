# Independent shader-loader integration

VulkanMod does not ship a bundled shader-pack loader. Shader-pack discovery,
parsing, source transformation, compilation, pipeline selection, and pack
configuration belong to an independent addon. The handoff below is part of the
current Extension API 1.9.0.

The public handoff is `ExtensionContext.shaderLoader()`. Claim it during
`onInitialize`, keep the returned registration for the lifetime of the loader,
and close it from `onShutdown`:

```java
public final class MyShaderAddon implements VulkanExtension {
    private ShaderLoaderRegistration loaderClaim;
    private EventSubscription reloads;

    @Override
    public void onInitialize(ExtensionContext context) {
        loaderClaim = context.shaderLoader().claim();
        reloads = context.events().resourceReload().register(event -> reloadPack(context));
        // Use context.resources(), context.gpuResources(), and
        // context.compositor() from the addon's own loader implementation.
    }

    private void reloadPack(ExtensionContext context) {
        // Discover/parse/compile the addon's own format here, then publish its
        // final managed image with context.compositor().setWorldSource(...).
    }

    @Override
    public void onShutdown() {
        if (reloads != null) reloads.close();
        if (loaderClaim != null) loaderClaim.close();
    }
}
```

Only one extension may hold the claim at a time. A second claimant receives an
`IllegalStateException`; this prevents two independent loaders from silently
overwriting the world-image ownership contract. The claim does not load code,
resources, native libraries, or shader packs on behalf of the addon.

The claim is intentionally an ownership boundary, not a renderer-internals
escape hatch. The addon must use the public `ResourceAccess`,
`GpuResourceAccess`, render hooks, and `CompositorAccess` contracts. VulkanMod
does not expose native handles, command buffers, synchronization objects,
shader replacement hooks, or arbitrary command recording. This keeps the
shader-off renderer and the rest of the public VulkanMod extension API stable
while allowing an independent addon to own its loader and presentation policy.

`ShaderLoaderAccess.capabilities()` reports the implemented handoff precisely:
managed RGBA8 image upload, one owner-scoped world-image composition source,
final-composite observation, and owner-scoped resource/compositor lifecycle.
`isAvailable()` describes the single global ownership slot, so it is false for
all access objects while one claim is active. The claim operation itself is
synchronized but is not render-thread enforced; GPU image, compositor, and
render-observation operations retain the thread rules documented by those
services.

The public API can therefore support an independent addon that produces and
publishes an uploaded world image. It does not expose shader compilation,
graphics or compute dispatch, descriptor binding, programmable pass insertion,
G-buffer or depth targets, shadow routing, terrain/entity pipeline
replacement, or renderer-pipeline override. Those capabilities are outside the
public API 1.9.0 seam. A full Iris/OptiFine-style shader-pack loader cannot be
built using only `net.vulkanmod.api.*` and must not be advertised as supported.

The source image must be created, uploaded, and registered on the supported
render-thread lifecycle. Registration is exclusive, resource ownership is
checked, and a failed or closed source falls back to the normal world path.
The addon should close its compositor registration before closing its image,
and release both on reload, resize, dimension changes, and shutdown. The
coordinate facts used by that handoff are available from
`context.render().coordinateContract()`; VulkanMod does not provide a generic
Y-flip helper.

The runnable public-only sample is
[`examples/ExternalShaderLoaderImageExample.java`](examples/ExternalShaderLoaderImageExample.java).
The example is intentionally limited to the public API boundary and does not
import VulkanMod internals. It does not claim shader compilation, programmable
passes, or a full shader-pack loader.
