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
        ShaderInstance shaderInstance,
        Map<String, Integer> uniformArrayLengths,
        Map<String, Integer> samplerArrayLengths,
        Map<String, String> samplerTypes,
        ResourceLocation geometryShader,
        ResourceLocation tessellationControlShader,
        ResourceLocation tessellationEvaluationShader
) {
    public static final int MAX_CUSTOM_SAMPLERS = 32;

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
        uniformArrayLengths = Map.copyOf(uniformArrayLengths);
        samplerArrayLengths = Map.copyOf(samplerArrayLengths);
        samplerTypes = Map.copyOf(samplerTypes);
        Map<String, UniformType> expandedUniforms = new java.util.LinkedHashMap<>(uniforms);
        uniformArrayLengths.forEach((name, length) -> {
            UniformType type = expandedUniforms.remove(name);
            if (type == null) throw new IllegalArgumentException("Missing type for uniform array " + name);
            if (length <= 0) throw new IllegalArgumentException("Uniform array " + name + " has non-positive length");
            for (int index = 0; index < length; index++) {
                expandedUniforms.put(uniformElementName(name, index), type);
            }
        });
        uniforms = Map.copyOf(expandedUniforms);
        Set<String> expandedSamplers = new java.util.LinkedHashSet<>(samplers);
        samplerArrayLengths.forEach((name, length) -> {
            if (!expandedSamplers.contains(name)) throw new IllegalArgumentException("Missing sampler array " + name);
            if (length <= 0) throw new IllegalArgumentException("Sampler array " + name + " has non-positive length");
            expandedSamplers.remove(name);
            for (int index = 0; index < length; index++) expandedSamplers.add(samplerElementName(name, index));
        });
        samplers = Set.copyOf(expandedSamplers);
        List<String> declaredBases = samplerBases(samplers, samplerArrayLengths);
        Map<String, String> resolvedSamplerTypes = new java.util.LinkedHashMap<>();
        Map<String, String> declaredSamplerTypes = samplerTypes;
        for (String name : declaredBases) {
            resolvedSamplerTypes.put(name, declaredSamplerTypes.getOrDefault(name, "sampler2D"));
        }
        samplerTypes = Map.copyOf(resolvedSamplerTypes);
        if ((legacy == Legacy.SHADER) != (shaderInstance != null)) {
            throw new IllegalArgumentException("Pipeline " + location + ": a shader instance goes with Legacy.SHADER only");
        }
        if (legacy != Legacy.NONE && (vertexShader != null || geometryShader != null
                || tessellationControlShader != null || tessellationEvaluationShader != null)) {
            throw new IllegalArgumentException("Pipeline " + location + ": legacy pipelines cannot use custom shaders");
        }
        if ((tessellationControlShader == null) != (tessellationEvaluationShader == null)) {
            throw new IllegalArgumentException("Pipeline " + location + " requires both tessellation stages");
        }
        if (legacy == Legacy.BOUND ? shader != null || vertexShader != null || fragmentShader != null
                || geometryShader != null || tessellationControlShader != null || tessellationEvaluationShader != null
                : shader == null ? vertexShader == null || fragmentShader == null
                : vertexShader != null || fragmentShader != null || geometryShader != null
                || tessellationControlShader != null || tessellationEvaluationShader != null) {
            throw new IllegalArgumentException("Pipeline " + location + " requires either a core shader or custom shader stages");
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
            if (!name.matches("[A-Za-z_][A-Za-z0-9_]*") || uniforms.containsKey(name) || samplers.contains(name)
                    || uniformArrayLengths.containsKey(name) || samplerArrayLengths.containsKey(name)) {
                throw new IllegalArgumentException("Invalid or clashing storage buffer name: " + name);
            }
        }
        for (String name : declaredBases) {
            validateSamplerName(name);
            if (uniforms.containsKey(name) || uniformArrayLengths.containsKey(name)) {
                throw new IllegalArgumentException("Name declared as both a uniform and a sampler: " + name);
            }
        }
        Set<Integer> samplerUnits = new java.util.HashSet<>();
        for (String name : declaredBases) {
            int first = samplerSlot(name, samplers, samplerArrayLengths, location);
            int length = samplerArrayLengths.getOrDefault(name, 1);
            for (int index = 0; index < length; index++) {
                if (!samplerUnits.add(first + index)) {
                    throw new IllegalArgumentException("Sampler units overlap at " + (first + index));
                }
            }
        }
        if (samplerUnits.size() > MAX_CUSTOM_SAMPLERS) {
            throw new IllegalArgumentException("A custom pipeline supports up to " + MAX_CUSTOM_SAMPLERS + " sampler units");
        }
        Objects.requireNonNull(vertexFormat, "vertexFormat");
        Objects.requireNonNull(vertexFormatMode, "vertexFormatMode");
        Objects.requireNonNull(blendFunction, "blendFunction");
        Objects.requireNonNull(depthTestFunction, "depthTestFunction");
    }

    public RenderPipeline(ResourceLocation location, String shader, VertexFormat vertexFormat,
                          VertexFormat.Mode vertexFormatMode, Optional<BlendFunction> blendFunction,
                          DepthTestFunction depthTestFunction, boolean writeDepth, boolean writeColor,
                          boolean writeAlpha, boolean cull, ResourceLocation vertexShader,
                          ResourceLocation fragmentShader, Map<String, UniformType> uniforms,
                          Set<String> samplers, List<String> storageBuffers, Legacy legacy,
                          ShaderInstance shaderInstance) {
        this(location, shader, vertexFormat, vertexFormatMode, blendFunction, depthTestFunction,
                writeDepth, writeColor, writeAlpha, cull, vertexShader, fragmentShader, uniforms, samplers,
                storageBuffers, legacy, shaderInstance, Map.of(), Map.of(), Map.of(), null, null, null);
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
    private static final java.util.regex.Pattern NUMBERED_SAMPLER =
            java.util.regex.Pattern.compile("Sampler(?:[0-9]|[12][0-9]|3[01])");

    static void validateSamplerName(String name) {
        if (name == null || !SAMPLER_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid sampler name: " + name);
        }
    }

    public int samplerSlot(String name) {
        return samplerSlot(name, this.samplers, this.samplerArrayLengths, this.location);
    }

    private static int samplerSlot(String name, Set<String> samplers, Map<String, Integer> arrayLengths,
                                   ResourceLocation location) {
        String base = samplerBaseName(name, arrayLengths);
        int element = samplerElementIndex(name, arrayLengths);
        if (element >= 0) return samplerSlot(base, samplers, arrayLengths, location) + element;
        name = base;
        int slot = numberedSamplerSlot(name);
        if (slot != -1) {
            validateSamplerRange(name, slot, arrayLengths);
            return slot;
        }
        slot = VanillaShaders.vanillaSamplerSlot(name);
        if (slot != -1) {
            validateSamplerRange(name, slot, arrayLengths);
            return slot;
        }
        if (!samplers.contains(name) && !arrayLengths.containsKey(name)) {
            throw new IllegalArgumentException("Undeclared sampler '" + name + "' for pipeline " + location);
        }
        java.util.Set<Integer> occupied = new java.util.HashSet<>();
        List<String> bases = samplerBases(samplers, arrayLengths);
        for (String sampler : bases) {
            int reserved = numberedSamplerSlot(sampler);
            if (reserved == -1) reserved = VanillaShaders.vanillaSamplerSlot(sampler);
            if (reserved != -1) {
                int length = arrayLengths.getOrDefault(sampler, 1);
                for (int index = 0; index < length; index++) occupied.add(reserved + index);
            }
        }
        var names = bases.stream().filter(sampler -> numberedSamplerSlot(sampler) == -1
                && VanillaShaders.vanillaSamplerSlot(sampler) == -1).sorted().toList();
        int remaining = names.indexOf(name);
        for (int customIndex = 0; customIndex <= remaining; customIndex++) {
            String sampler = names.get(customIndex);
            int length = arrayLengths.getOrDefault(sampler, 1);
            int first = firstFreeSamplerRange(occupied, length);
            if (customIndex == remaining) return first;
            for (int index = 0; index < length; index++) occupied.add(first + index);
        }
        throw new IllegalStateException("No slot for sampler '" + name + "'");
    }

    private static int firstFreeSamplerRange(Set<Integer> occupied, int length) {
        for (int first = 0; first <= MAX_CUSTOM_SAMPLERS - length; first++) {
            boolean free = true;
            for (int index = 0; index < length; index++) {
                if (occupied.contains(first + index)) { free = false; break; }
            }
            if (free) return first;
        }
        throw new IllegalStateException("No consecutive sampler units");
    }

    private static void validateSamplerRange(String name, int first, Map<String, Integer> arrayLengths) {
        if (first < 0 || first + arrayLengths.getOrDefault(name, 1) > MAX_CUSTOM_SAMPLERS) {
            throw new IllegalArgumentException("Sampler array exceeds available texture units: " + name);
        }
    }

    public static String uniformElementName(String name, int index) {
        return name + "[" + index + "]";
    }

    public static String samplerElementName(String name, int index) {
        return name + "_vulkanmod_element_" + index;
    }

    public String samplerBaseName(String name) {
        return samplerBaseName(name, this.samplerArrayLengths);
    }

    private static String samplerBaseName(String name, Map<String, Integer> arrayLengths) {
        for (var entry : arrayLengths.entrySet()) {
            for (int index = 0; index < entry.getValue(); index++) {
                if (samplerElementName(entry.getKey(), index).equals(name)) return entry.getKey();
            }
        }
        return name;
    }

    public int samplerElementIndex(String name) {
        return samplerElementIndex(name, this.samplerArrayLengths);
    }

    private static int samplerElementIndex(String name, Map<String, Integer> arrayLengths) {
        for (var entry : arrayLengths.entrySet()) {
            for (int index = 0; index < entry.getValue(); index++) {
                if (samplerElementName(entry.getKey(), index).equals(name)) return index;
            }
        }
        return -1;
    }

    public List<String> samplerBases() {
        return samplerBases(this.samplers, this.samplerArrayLengths);
    }

    private static List<String> samplerBases(Set<String> samplers, Map<String, Integer> arrayLengths) {
        java.util.Set<String> bases = new java.util.LinkedHashSet<>(arrayLengths.keySet());
        samplers.stream().filter(name -> samplerElementIndex(name, arrayLengths) < 0).forEach(bases::add);
        return bases.stream().sorted().toList();
    }

    public List<String> samplerElements(String name) {
        String base = samplerBaseName(name);
        int length = samplerArrayLengths.getOrDefault(base, 1);
        if (length == 1) return List.of(base);
        List<String> elements = new ArrayList<>(length);
        for (int index = 0; index < length; index++) elements.add(samplerElementName(base, index));
        return elements;
    }

    public String samplerType(String name) {
        return samplerTypes.get(samplerBaseName(name));
    }

    public UniformType uniformType(String name) {
        UniformType type = uniforms.get(name);
        if (type != null) return type;
        for (var entry : uniformArrayLengths.entrySet()) {
            if (name.equals(entry.getKey())) return uniforms.get(uniformElementName(name, 0));
        }
        return null;
    }

    public int uniformArrayLength(String name) {
        return uniformArrayLengths.getOrDefault(name, 1);
    }

    public boolean hasExtraStages() {
        return geometryShader != null || tessellationControlShader != null || tessellationEvaluationShader != null;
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
        throw new IllegalArgumentException("Unknown sampler '" + name + "'; expected Sampler0..Sampler31");
    }

    public static Builder builder(ResourceLocation location) {
        return new Builder(location);
    }

    public static final class Builder {
        private final ResourceLocation location;
        private String shader;
        private ResourceLocation vertexShader;
        private ResourceLocation fragmentShader;
        private ResourceLocation geometryShader;
        private ResourceLocation tessellationControlShader;
        private ResourceLocation tessellationEvaluationShader;
        private final Map<String, UniformType> uniforms = new HashMap<>();
        private final Map<String, Integer> uniformArrayLengths = new java.util.LinkedHashMap<>();
        private final Set<String> samplers = new HashSet<>();
        private final Map<String, Integer> samplerArrayLengths = new java.util.LinkedHashMap<>();
        private final Map<String, String> samplerTypes = new java.util.LinkedHashMap<>();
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

        public Builder withGeometryShader(ResourceLocation shader) {
            this.geometryShader = Objects.requireNonNull(shader, "geometryShader");
            return this;
        }

        public Builder withTessellationControlShader(ResourceLocation shader) {
            this.tessellationControlShader = Objects.requireNonNull(shader, "tessellationControlShader");
            return this;
        }

        public Builder withTessellationEvaluationShader(ResourceLocation shader) {
            this.tessellationEvaluationShader = Objects.requireNonNull(shader, "tessellationEvaluationShader");
            return this;
        }

        public Builder withUniform(String name, UniformType type) {
            this.uniforms.put(Objects.requireNonNull(name, "name"), Objects.requireNonNull(type, "type"));
            this.uniformArrayLengths.remove(name);
            return this;
        }

        public Builder withUniformArray(String name, UniformType type, int length) {
            withUniform(name, type);
            if (length <= 0) throw new IllegalArgumentException("Uniform array length must be positive");
            this.uniformArrayLengths.put(name, length);
            return this;
        }

        public Builder withSampler(String name) {
            return withSampler(name, "sampler2D", 1);
        }

        public Builder withSampler(String name, int length) {
            return withSampler(name, "sampler2D", length);
        }

        public Builder withSampler(String name, String type, int length) {
            validateSamplerName(name);
            if (length <= 0) throw new IllegalArgumentException("Sampler array length must be positive");
            this.samplers.add(name);
            this.samplerTypes.put(name, Objects.requireNonNull(type, "type"));
            if (length > 1) this.samplerArrayLengths.put(name, length);
            else this.samplerArrayLengths.remove(name);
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
                    Legacy.NONE, null, this.uniformArrayLengths, this.samplerArrayLengths, this.samplerTypes,
                    this.geometryShader, this.tessellationControlShader, this.tessellationEvaluationShader);
        }
    }
}
