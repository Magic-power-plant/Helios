# Lifecycle

The observable states are:

- UNAVAILABLE — no usable backend or access is available.
- DISCOVERED — metadata was registered; no initialization was attempted.
- LOADING — explicit initialization is in progress.
- INITIALIZED — reserved for a backend that has completed initialization but
  is not yet serving work.
- ACTIVE — backend services are usable.
- DEGRADED — the backend remains usable with a reported limitation.
- SHUTTING_DOWN — shutdown is in progress.
- SHUTDOWN — backend resources were released.
- FAILED — an operation failed; the failure category explains why.

The normal path is:

    DISCOVERED -> LOADING -> ACTIVE
                         \-> DEGRADED
                         \-> FAILED
    ACTIVE/DEGRADED -> SHUTTING_DOWN -> SHUTDOWN

Initialization can be retried after FAILED. Helios invokes registered
backend shutdown during addon shutdown, clears registrations, and deactivates
the access object. A retained ExtensionContext must not be used after
onShutdown.

When Helios's extension/native-backend lifecycle is deactivated, registered
backends are given an opportunity to shut down before their registrations are
discarded. Deactivation first prevents new registration and initialization,
then processes the existing registrations. A discovered-but-never-initialized
backend is discarded without unnecessary native shutdown work. One backend
failing during shutdown is logged and does not prevent other registered
backends from being processed; a failed shutdown is not reported as
successful.

No lifecycle method is asynchronous in Phase 2.5. Backend implementations may
use private worker threads, but the lifecycle result is returned only after the
requested transition has completed or failed.
