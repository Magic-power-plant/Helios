# Coordinate and orientation contract

This contract describes renderer-facing facts available to independent addons.
It is not an Iris, OptiFine, or shader-pack transformation contract. An addon
owns any format-specific conversion it performs.

## Domains

| Domain | Current rule |
|---|---|
| Managed RGBA8 upload | Row-major pixels; row zero is the image's top row. Each pixel is RGBA8. |
| Framebuffer/image origin | Top-left for the managed-image/compositor contract. |
| Vulkan viewport | Renderer and framebuffer use `viewport.y = height + y` and a negative `viewport.height = -height`. |
| Logical fullscreen triangle | `(0,0), (2,0), (0,2)`; this is metadata for a logical fullscreen domain. |
| Stock physical blit triangle | `(0,1), (2,1), (0,-1)`; preserve the existing `DrawUtil.blitToScreen()` convention. |
| Explicit stock inverted variant | `(0,0), (2,0), (0,2)`. It is a named stock variant, not a global replacement. |
| `gl_FragCoord` | Physical framebuffer/texel domain for the current viewport; do not apply another height-minus-one conversion. |
| `texelFetch` | Use the sampled image's requested mip dimensions, not window or viewport height. |
| Storage image access | Use that storage image's own dimensions and row direction. |
| NDC/depth | NDC increases upward and the Vulkan depth range is zero-to-one; depth reconstruction is a domain conversion, not a universal UV flip. |

`RenderCoordinateContract` is the typed API view of these facts. It does not
provide a context-free `flipY()` helper. No addon should change the global
camera, projection, swapchain, framebuffer orientation, or stock blit UVs to
repair a pack-specific conversion.

## Asymmetric example

For a `W × H` RGBA8 managed image, upload four different corner colors and put
a one-pixel marker at the row-major location near logical `(0.23, 0.71)`:

```text
top-left     = red       top-right    = green
bottom-left  = blue      bottom-right = yellow
marker       = magenta at x = round(0.23 * (W - 1)), y = round(0.71 * (H - 1))
```

The expected displayed marker must remain in the bottom portion at the same
horizontal location after compositor submission and resize. A test that uses
symmetrical colors cannot distinguish a vertical mirror or double conversion.
The public fixture introduced in 0.8 is intentionally upload-only and reports
`shaderExecution=false`; it does not claim programmable shader execution.

## Ownership and testing

VulkanMod owns its render passes, command buffers, synchronization, and image
layout transitions. Addons submit only through the public managed-image and
compositor methods. Test initial size, resize/swapchain recreation, resource
reload, dimension changes, and shutdown independently. A source-level constant
test is useful, but orientation is only a runtime PASS when asymmetric pixels
are read back from the actual world-final/compositor output.
