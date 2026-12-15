package net.vulkanmod.gpu;

import java.util.Objects;

/** A logical sampler resource. Native sampler objects are cached and owned by the active device backend. */
public final class GpuSampler implements AutoCloseable {
    private final SamplerDescription description;
    private boolean closed;

    GpuSampler(SamplerDescription description) {
        this.description = Objects.requireNonNull(description, "description");
    }

    public SamplerDescription description() {
        this.checkOpen();
        return this.description;
    }

    public boolean isClosed() {
        return this.closed;
    }

    public void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException("Sampler is closed");
        }
    }

    @Override
    public void close() {
        this.closed = true;
    }
}
