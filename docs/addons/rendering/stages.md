# Render stages

RenderStage names are stable observation labels over the Forge 1.20.1 events
currently used by the adapter, except `FINAL_COMPOSITE`, which is the
Helios-owned world-composition boundary. They are not Vulkan render-pass names and do
not grant permission to insert, reorder, or mutate renderer work.

| API stage | Support | Current Forge boundary | Safe assumption |
| --- | --- | --- | --- |
| BEFORE_WORLD | supported | RenderLevelStageEvent.AFTER_SKY | The callback runs at the Forge boundary after the sky stage; it is not a promise that no world work has happened. |
| AFTER_WORLD | supported | RenderLevelStageEvent.AFTER_LEVEL | The callback runs at Forge's level-stage boundary after the level work represented by that event; it is not the final swapchain or composite boundary. |
| BEFORE_PARTICLES | supported | RenderLevelStageEvent.AFTER_TRANSLUCENT_BLOCKS | The callback runs after the translucent-block stage and before the Forge particle stage represented by the current event sequence. |
| AFTER_PARTICLES | supported | RenderLevelStageEvent.AFTER_PARTICLES | The callback runs at the Forge particle-stage boundary. |
| BEFORE_UI | supported | RenderGuiEvent.Pre | The callback runs when Forge posts the GUI pre-event. It does not expose a framebuffer or permit UI replacement. |
| AFTER_UI | supported | RenderGuiEvent.Post | The callback runs when Forge posts the GUI post-event. It is not a final compositor or swapchain guarantee. |
| FINAL_COMPOSITE | supported | Helios world-finalization boundary | Read-only notification after the core world compositor and before hand/UI; it is not a Forge event, swapchain access, or after-present callback. |

RenderHooks.isStageSupported is the authoritative check for the current
installation. Registering an unsupported stage is a no-op subscription and
does not install a render hook.

Supported callbacks are delivered synchronously from the Forge event
dispatcher. An addon exception is logged and does not escape into the
renderer or prevent other addon callbacks from running.
