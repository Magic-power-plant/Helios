package net.vulkanmod.gpu;

import java.util.ArrayList;
import java.util.List;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Optional;

/**
 * Immutable description of everything a draw needs besides its data: shader program, vertex layout, primitive mode
 * and fixed-function state. Resource pack reloads recompile changed custom shaders by location.
 * When recompilation fails, the last compiled program remains active.
 *
 * @param location     identity of this pipeline, for caching and debugging
 * @param shader       name of a core shader program known to the game renderer (e.g. {@code position_color})
 * @param storageBuffers names of the custom shaders' {@code layout(std430) buffer} blocks, in binding order
 * @param legacy         how a pipeline adapting legacy rendering gets its program; see {@link Legacy}
 * @param shaderInstance the program of a {@link Legacy#SHADER} pipeline
 */
public record RenderPipeline(
        ResourceLocation location,
        String shader,
        VertexFormat vertexFormat,
        VertexFormat.Mode vertexFormatMode,
        Optional<BlendFunction> blendFunction,
        DepthTestFunction depthTestFunction,
        boolean writeDepth,
        boolean writeColor,
        boolean writeAlpha,
        boolean cull,
        ResourceLocation vertexShader,
        ResourceLocation fragmentShader,
        Map<String, UniformType> uniforms,
        Set<String> samplers,
        List<String> storageBuffers,
        Legacy legacy,
        ShaderInstance shaderInstance
) {
    /**
     * Pipelines that adapt draws issued through legacy entry points (vanilla's immediate draws and vertex
     * buffers). They carry no fixed-function state of their own: blend, depth, cull and so on stay as legacy
     * rendering set them, and are neither applied nor restored around the draw. Uniforms come from the shader
     * instance as legacy code left it, overridden only by a projection or transforms the pass sets explicitly.
     */
    public enum Legacy {
        /** An ordinary pipeline. */
        NONE,
        /** Applies {@code shaderInstance} for the draw and clears it afterwards, as vanilla's draws do. */
        SHADER,
        /** Draws with whatever program legacy code has already applied (vanilla's bind-then-draw). */
        BOUND
    }

    public RenderPipeline {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(legacy, "legacy");
        if ((legacy == Legacy.SHADER) != (shaderInstance != null)) {
            throw new IllegalArgumentException("Pipeline " + location + ": a shader instance goes with Legacy.SHADER only");
        }
        if (legacy != Legacy.NONE && vertexShader != null) {
            throw new IllegalArgumentException("Pipeline " + location + ": legacy pipelines cannot use custom shaders");
        }
        if (legacy == Legacy.BOUND ? shader != null || vertexShader != null || fragmentShader != null
                : shader == null ? vertexShader == null || fragmentShader == null
                : vertexShader != null || fragmentShader != null) {
            throw new IllegalArgumentException("Pipeline " + location + " requires either a core shader or both custom shader stages");
        }
        uniforms = Map.copyOf(uniforms);
        samplers = Set.copyOf(samplers);
        storageBuffers = List.copyOf(storageBuffers);
        if (shader != null && (!uniforms.isEmpty() || !samplers.isEmpty() || !storageBuffers.isEmpty())) {
            throw new IllegalArgumentException("Uniform, sampler and storage buffer declarations require custom shaders");
        }
        if (new HashSet<>(storageBuffers).size() != storageBuffers.size()) {
            throw new IllegalArgumentException("Storage buffer declared twice in " + storageBuffers);
        }
        for (String name : storageBuffers) {
            if (!name.matches("[A-Za-z_][A-Za-z0-9_]*") || uniforms.containsKey(name) || samplers.contains(name)) {
                throw new IllegalArgumentException("Invalid or clashing storage buffer name: " + name);
            }
        }
        if (samplers.size() > 12) {
            throw new IllegalArgumentException("A custom pipeline supports up to 12 samplers");
        }
        for (String name : samplers) {
            validateSamplerName(name);
            if (uniforms.containsKey(name)) {
                throw new IllegalArgumentException("Name declared as both a uniform and a sampler: " + name);
            }
        }
        Objects.requireNonNull(vertexFormat, "vertexFormat");
        Objects.requireNonNull(vertexFormatMode, "vertexFormatMode");
        Objects.requireNonNull(blendFunction, "blendFunction");
        Objects.requireNonNull(depthTestFunction, "depthTestFunction");
    }

    public RenderPipeline(ResourceLocation location, String shader, VertexFormat vertexFormat,
                          VertexFormat.Mode vertexFormatMode, Optional<BlendFunction> blendFunction,
                          DepthTestFunction depthTestFunction, boolean writeDepth, boolean writeColor,
                          boolean writeAlpha, boolean cull) {
        this(location, shader, vertexFormat, vertexFormatMode, blendFunction, depthTestFunction,
                writeDepth, writeColor, writeAlpha, cull, null, null, Map.of(), Set.of(), List.of(), Legacy.NONE, null);
    }

    public boolean isCustom() {
        return this.vertexShader != null;
    }

    public boolean isLegacy() {
        return this.legacy != Legacy.NONE;
    }

    /** See {@link Legacy#SHADER}; prefer {@link LegacyPipelines#of}, which caches these. */
    public static RenderPipeline legacyShader(ResourceLocation location, ShaderInstance shader, VertexFormat format,
                                              VertexFormat.Mode mode) {
        return new RenderPipeline(location, shader.getName(), format, mode, Optional.empty(),
                DepthTestFunction.NO_DEPTH_TEST, false, false, false, false, null, null, Map.of(), Set.of(), List.of(),
                Legacy.SHADER, shader);
    }

    /** See {@link Legacy#BOUND}. */
    public static RenderPipeline legacyBound(ResourceLocation location, VertexFormat format, VertexFormat.Mode mode) {
        return new RenderPipeline(location, null, format, mode, Optional.empty(),
                DepthTestFunction.NO_DEPTH_TEST, false, false, false, false, null, null, Map.of(), Set.of(), List.of(),
                Legacy.BOUND, null);
    }

    private static final java.util.regex.Pattern SAMPLER_NAME = java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final java.util.regex.Pattern NUMBERED_SAMPLER = java.util.regex.Pattern.compile("Sampler(?:[0-9]|1[01])");

    static void validateSamplerName(String name) {
        if (name == null || !SAMPLER_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid sampler name: " + name);
        }
    }

    public int samplerSlot(String name) {
        int slot = numberedSamplerSlot(name);
        if (slot != -1) {
            return slot;
        }
        if (!this.samplers.contains(name)) {
            throw new IllegalArgumentException("Undeclared sampler '" + name + "' for pipeline " + this.location);
        }
        var names = this.samplers.stream().filter(sampler -> numberedSamplerSlot(sampler) == -1).sorted().toList();
        int remaining = names.indexOf(name);
        for (int i = 0; i < 12; i++) {
            if (!this.samplers.contains(VanillaShaders.samplerName(i)) && remaining-- == 0) {
                return i;
            }
        }
        throw new IllegalStateException("No slot for sampler '" + name + "'");
    }

    public static int numberedSamplerSlot(String name) {
        if (name != null && NUMBERED_SAMPLER.matcher(name).matches()) {
            return Integer.parseInt(name.substring("Sampler".length()));
        }
        return -1;
    }

    public static int samplerIndex(String name) {
        int slot = numberedSamplerSlot(name);
        if (slot != -1) {
            return slot;
        }
        throw new IllegalArgumentException("Unknown sampler '" + name + "'; expected Sampler0..Sampler11");
    }

    public static Builder builder(ResourceLocation location) {
        return new Builder(location);
    }

    public static final class Builder {
        private final ResourceLocation location;
        private String shader;
        private ResourceLocation vertexShader;
        private ResourceLocation fragmentShader;
        private final Map<String, UniformType> uniforms = new HashMap<>();
        private final Set<String> samplers = new HashSet<>();
        private final List<String> storageBuffers = new ArrayList<>();
        private VertexFormat vertexFormat;
        private VertexFormat.Mode vertexFormatMode;
        private Optional<BlendFunction> blendFunction = Optional.empty();
        private DepthTestFunction depthTestFunction = DepthTestFunction.LEQUAL_DEPTH_TEST;
        private boolean writeDepth = true;
        private boolean writeColor = true;
        private boolean writeAlpha = true;
        private boolean cull = true;

        private Builder(ResourceLocation location) {
            this.location = location;
        }

        public Builder withShader(String shader) {
            this.shader = shader;
            return this;
        }

        public Builder withVertexShader(ResourceLocation shader) {
            this.vertexShader = Objects.requireNonNull(shader, "vertexShader");
            return this;
        }

        public Builder withFragmentShader(ResourceLocation shader) {
            this.fragmentShader = Objects.requireNonNull(shader, "fragmentShader");
            return this;
        }

        public Builder withUniform(String name, UniformType type) {
            this.uniforms.put(Objects.requireNonNull(name, "name"), Objects.requireNonNull(type, "type"));
            return this;
        }

        public Builder withSampler(String name) {
            validateSamplerName(name);
            this.samplers.add(name);
            return this;
        }

        /**
         * Declares a storage buffer block. The shader writes it as {@code layout(std430) readonly buffer Name { ... };}
         * without a binding (the backends assign one) and indexes per-instance data with {@code gl_InstanceID}.
         */
        public Builder withStorageBuffer(String name) {
            this.storageBuffers.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        public Builder withVertexFormat(VertexFormat vertexFormat, VertexFormat.Mode mode) {
            this.vertexFormat = vertexFormat;
            this.vertexFormatMode = mode;
            return this;
        }

        public Builder withBlend(BlendFunction blendFunction) {
            this.blendFunction = Optional.of(blendFunction);
            return this;
        }

        public Builder withoutBlend() {
            this.blendFunction = Optional.empty();
            return this;
        }

        public Builder withDepthTestFunction(DepthTestFunction depthTestFunction) {
            this.depthTestFunction = depthTestFunction;
            return this;
        }

        public Builder withDepthWrite(boolean writeDepth) {
            this.writeDepth = writeDepth;
            return this;
        }

        public Builder withColorWrite(boolean writeColor, boolean writeAlpha) {
            this.writeColor = writeColor;
            this.writeAlpha = writeAlpha;
            return this;
        }

        public Builder withCull(boolean cull) {
            this.cull = cull;
            return this;
        }

        public RenderPipeline build() {
            return new RenderPipeline(this.location, this.shader, this.vertexFormat, this.vertexFormatMode,
                    this.blendFunction, this.depthTestFunction, this.writeDepth, this.writeColor, this.writeAlpha, this.cull,
                    this.vertexShader, this.fragmentShader, this.uniforms, this.samplers, this.storageBuffers,
                    Legacy.NONE, null);
        }
    }
}
