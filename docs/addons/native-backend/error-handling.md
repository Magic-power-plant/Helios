# Error handling

Public lifecycle calls return NativeBackendStatus snapshots. Backend
implementation exceptions, including UnsatisfiedLinkError, JNI failures, and
C++ exceptions crossing a bridge, must be caught by the addon implementation
and represented by stable NativeBackendFailure categories.

The categories include:

- BACKEND_UNAVAILABLE
- NATIVE_LIBRARY_LOAD_FAILED
- ABI_MISMATCH
- INITIALIZATION_FAILED
- CAPABILITY_UNAVAILABLE
- RUNTIME_FAILURE
- SHUTDOWN_FAILURE

Registration contract errors such as duplicate IDs and incompatible API
versions use NativeBackendException with a stable failure category. The
exception type does not expose a native implementation type.

Failure is safe and observable. Helios does not fall back to a native
backend, load a library, or alter renderer behavior because a backend is
unavailable.
