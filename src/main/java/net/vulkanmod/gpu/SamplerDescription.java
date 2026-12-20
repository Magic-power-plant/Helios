package net.vulkanmod.gpu;

import java.util.Objects;

/** Backend-neutral state for sampling a texture independently of its storage. */
public record SamplerDescription(FilterMode minFilter, FilterMode magFilter, boolean mipmapped,
                                 AddressMode addressU, AddressMode addressV, boolean compare) {
    public SamplerDescription {
        Objects.requireNonNull(minFilter, "minFilter");
        Objects.requireNonNull(magFilter, "magFilter");
        Objects.requireNonNull(addressU, "addressU");
        Objects.requireNonNull(addressV, "addressV");
    }

    public SamplerDescription(FilterMode minFilter, FilterMode magFilter, boolean mipmapped,
                              AddressMode addressU, AddressMode addressV) {
        this(minFilter, magFilter, mipmapped, addressU, addressV, false);
    }

    public static SamplerDescription nearestClamp() {
        return new SamplerDescription(FilterMode.NEAREST, FilterMode.NEAREST, false,
                AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE);
    }

    public static SamplerDescription nearestCompare() {
        return new SamplerDescription(FilterMode.NEAREST, FilterMode.NEAREST, false,
                AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, true);
    }
}
