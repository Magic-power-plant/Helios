# Events

## Client ready

Register a client-ready listener from `onInitialize`:

```java
context.events().client().onReady(event ->
        context.logger().info("Helios API ready: {}", event.apiVersion()));
```

This event fires after accepted extensions have initialized. If an extension
is registered after client setup, a newly registered ready listener receives
the current ready notification immediately.

## World render stages

```java
EventSubscription subscription = context.events().worldRender().register(event -> {
    if ("AFTER_LEVEL".equals(event.stageId())) {
        // Observe the stage; do not mutate renderer state.
    }
});
```

The event is a small adapter over Forge's `RenderLevelStageEvent` and exposes
only a stable stage ID and partial tick. The Forge listener is attached lazily
when the first addon subscribes, so no addon means no world-render callback
dispatch or per-frame listener allocation. Listener exceptions are logged and
isolated from the renderer.

Close a subscription when it is no longer needed:

```java
subscription.close();
```

## Resource reload

Resource reload completion is available through the same event root:

    context.events().resourceReload().register(event ->
            context.logger().info("Reload generation {}", event.generation()));

This is a notification only; it does not provide shader replacement or
pipeline creation.
