package net.vulkanmod.render.shaderpack;

import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuBufferSlice;
import net.vulkanmod.gpu.GpuDevice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Default {@link IrisBufferProvider}, intended to be constructed and owned by {@code IrisPipelineRuntime} on the
 * render thread. It is deliberately not thread-safe and has no singleton or global registry.
 * <p>
 * Each otherwise-unregistered block gets its own lazily allocated, zero-filled buffer. Separate fallbacks prevent
 * unrelated shader blocks from aliasing one another. The default size is {@link #DEFAULT_SIZE_BYTES}; callers that
 * know their shaders' requirements can supply another positive size to the constructor.
 */
public final class IrisStorageBufferProvider implements IrisBufferProvider {
    /** Default fallback size: 64 KiB per declared storage block. */
    public static final int DEFAULT_SIZE_BYTES = 64 * 1024;

    private static final int FALLBACK_USAGE = GpuBuffer.USAGE_STORAGE | GpuBuffer.USAGE_COPY_DST;
    private static final Pattern STORAGE_BUFFER_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final GpuDevice device;
    private final int defaultSizeBytes;
    private final Map<String, GpuBufferSlice> externalBuffers = new LinkedHashMap<>();
    private final Map<String, GpuBufferSlice> fallbackBuffers = new LinkedHashMap<>();
    private boolean closed;

    public IrisStorageBufferProvider(GpuDevice device) {
        this(device, DEFAULT_SIZE_BYTES);
    }

    public IrisStorageBufferProvider(GpuDevice device, int defaultSizeBytes) {
        this.device = Objects.requireNonNull(device, "device");
        if (defaultSizeBytes <= 0) {
            throw new IllegalArgumentException("Default storage buffer size must be positive: " + defaultSizeBytes);
        }
        this.defaultSizeBytes = defaultSizeBytes;
    }

    public int defaultSizeBytes() {
        return this.defaultSizeBytes;
    }

    /**
     * Resolves names in declaration order. Empty declarations succeed even on devices without storage-buffer support;
     * resolving a nonempty set on such a device fails before any allocation is attempted.
     */
    @Override
    public Map<String, GpuBufferSlice> resolveStorageBuffers(Iterable<String> declaredNames) {
        this.checkOpen();
        List<String> names = validateNames(declaredNames);
        if (names.isEmpty()) {
            return Map.of();
        }
        if (!this.device.supportsStorageBuffers()) {
            throw new UnsupportedOperationException(this.device.getBackendName()
                    + " does not support storage buffers required by Iris blocks " + names);
        }

        Map<String, GpuBufferSlice> resolved = new LinkedHashMap<>();
        for (String name : names) {
            GpuBufferSlice external = this.externalBuffers.get(name);
            if (external != null) {
                this.validateSlice(name, external);
                resolved.put(name, external);
                continue;
            }
            GpuBufferSlice fallback = this.fallbackBuffers.get(name);
            if (fallback == null || fallback.buffer().isClosed()) {
                fallback = this.allocateFallback(name);
            }
            resolved.put(name, fallback);
        }
        return Collections.unmodifiableMap(resolved);
    }

    @Override
    public void register(String name, GpuBufferSlice slice) {
        this.checkOpen();
        validateName(name);
        Objects.requireNonNull(slice, "slice");
        this.validateSlice(name, slice);
        this.externalBuffers.put(name, slice);
    }

    @Override
    public void unregister(String name) {
        this.checkOpen();
        validateName(name);
        this.externalBuffers.remove(name);
    }

    @Override
    public boolean isClosed() {
        return this.closed;
    }

    /**
     * Closes every owned fallback, including fallbacks that were later overridden by an external registration. Keeping
     * them until this point avoids invalidating slices already handed to a render pass or compute dispatch. Closing is
     * idempotent and attempts every owned buffer even if one close fails.
     */
    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        Throwable failure = null;
        try {
            for (GpuBufferSlice fallback : this.fallbackBuffers.values()) {
                try {
                    fallback.buffer().close();
                } catch (RuntimeException | Error exception) {
                    if (failure == null) {
                        failure = exception;
                    } else if (failure != exception) {
                        failure.addSuppressed(exception);
                    }
                }
            }
        } finally {
            this.fallbackBuffers.clear();
            this.externalBuffers.clear();
        }
        if (failure instanceof RuntimeException exception) {
            throw exception;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    private GpuBufferSlice allocateFallback(String name) {
        String label = "Iris storage buffer fallback '" + name + "'";
        GpuBuffer buffer;
        try {
            buffer = this.device.createBuffer(() -> label, FALLBACK_USAGE, this.defaultSizeBytes);
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Failed to allocate Iris storage buffer '" + name + "' ("
                    + this.defaultSizeBytes + " bytes) on " + this.device.getBackendName(), failure);
        }
        if (buffer == null) {
            throw new IllegalStateException("Failed to allocate Iris storage buffer '" + name + "' ("
                    + this.defaultSizeBytes + " bytes) on " + this.device.getBackendName() + ": device returned null");
        }
        if (buffer.isClosed() || buffer.size() != this.defaultSizeBytes
                || (buffer.usage() & FALLBACK_USAGE) != FALLBACK_USAGE) {
            IllegalStateException failure = new IllegalStateException("Iris storage buffer '" + name
                    + "' allocation returned an invalid buffer on " + this.device.getBackendName()
                    + ": expected " + this.defaultSizeBytes + " bytes with usage " + FALLBACK_USAGE
                    + ", got " + buffer.size() + " bytes with usage " + buffer.usage());
            try {
                buffer.close();
            } catch (RuntimeException | Error closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        GpuBufferSlice slice = buffer.slice(0, this.defaultSizeBytes);
        this.fallbackBuffers.put(name, slice);
        return slice;
    }

    private void validateSlice(String name, GpuBufferSlice slice) {
        slice.validateOpen();
        if ((slice.buffer().usage() & GpuBuffer.USAGE_STORAGE) == 0) {
            throw new IllegalArgumentException("Storage buffer '" + name + "' was not created with USAGE_STORAGE");
        }
        long alignment = Math.max(1L, this.device.storageBufferOffsetAlignment());
        if (slice.offset() % alignment != 0) {
            throw new IllegalArgumentException("Storage buffer '" + name + "' offset " + slice.offset()
                    + " is not aligned to " + alignment + " bytes");
        }
    }

    private static List<String> validateNames(Iterable<String> declaredNames) {
        Objects.requireNonNull(declaredNames, "declaredNames");
        List<String> names = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String name : declaredNames) {
            validateName(name);
            if (!seen.add(name)) {
                throw new IllegalArgumentException("Storage buffer declared twice: '" + name + "'");
            }
            names.add(name);
        }
        return names;
    }

    private static void validateName(String name) {
        if (name == null || !STORAGE_BUFFER_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid storage buffer name: " + name);
        }
    }

    private void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException("Iris storage buffer provider is closed");
        }
    }
}
