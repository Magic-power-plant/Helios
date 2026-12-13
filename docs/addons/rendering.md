# Rendering boundary

The current Extension API version is 1.9.0. See the
[rendering API index](rendering/README.md) for observational hooks and controlled
GPU services.

API 1.1 provides read-only render-stage hooks, frame/camera/world metadata,
target descriptions, and resource-reload notifications. It does not provide a
drawing command, pose-stack, render-pass insertion, swapchain, or
frame-resource API.

API 1.4 activates `RenderStage.FINAL_COMPOSITE` as the read-only notification
after the core world compositor has resolved the world image and before
first-person hand, HUD, screen overlays, and presentation. It is not a Forge
event and does not mean "after present". The controlled compositor service is
documented separately in [`compositor.md`](compositor.md); render hooks remain
observational.

```java
context.render().registerStage(RenderStage.AFTER_WORLD, event ->
        context.logger().info("Observed frame {}", event.frame().frameNumber()));
```

This API prepares VulkanMod for advanced addons. It does not modify the
renderer: existing render order, chunk rendering, shaders, memory,
synchronization, swapchain, UI, and submission remain core-owned. Addons must
not call net.vulkanmod.render or alter Minecraft's render order.
