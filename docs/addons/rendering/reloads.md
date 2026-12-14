# Resource reload notifications

Use context.events().resourceReload() for a completion notification:

    context.events().resourceReload().register(event ->
        context.logger().info("Resources reloaded: generation {}", event.generation()));

The current Forge adapter registers one client reload listener. Helios
delivers ResourceReloadEvent synchronously from that listener's apply phase,
after the client resource reload has reached the notification boundary. No
background callback worker is created; addons should keep handlers short and
must not assume that this event is a render-stage callback.

Generation is a monotonically increasing adapter counter for delivered reload
notifications. It is not a resource-manager version or a GPU fence value.

Each registration is independent. Registering the same callback twice produces
two deliveries; closing one subscription removes one registration. Listener
exceptions are logged and do not stop other listeners.

The manager clears subscriptions during addon shutdown. An addon must treat its
ExtensionContext and subscriptions as invalid after onShutdown and must not
retain or re-register renderer state from a completed lifecycle.

Phase 2 does not provide shader replacement, pipeline creation, texture
ownership, material registration, reload ordering controls, or GPU resource
creation. Addons may rebuild their own CPU-side state after the notification.
