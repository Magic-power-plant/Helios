# Threading

NativeBackendAccess registration, lookup, initialization, and shutdown are
synchronous calls on the caller's thread. Phase 2.5 does not create a native
invocation thread or a worker pool.

The current ExtensionContext is obtained during Helios addon lifecycle
callbacks. An addon must not assume that a backend lifecycle method runs on
the Minecraft render thread unless the addon itself establishes that
requirement.

If a backend uses private native workers, it owns their synchronization and
must not call back into Helios renderer state from those workers. Any future
asynchronous service must define completion, cancellation, and thread
ownership in its own versioned API.

Lifecycle callbacks should be short enough for the calling lifecycle phase.
They must not block the render loop, submit Vulkan commands, or retain a
NativeBackendContext as a resource handle.
