package net.vulkanmod.gpu;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Immutable description of a custom compute shader and the resources it declares. */
public record ComputePipeline(
        ResourceLocation location,
        ResourceLocation shader,
        Map<String, UniformType> uniforms,
        Set<String> samplers,
        List<String> storageBuffers,
        Set<String> storageImages,
        Map<String, Integer> uniformArrayLengths,
        Map<String, Integer> samplerArrayLengths,
        Map<String, String> samplerTypes
) {
    private static final Pattern RESOURCE_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    public ComputePipeline {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(shader, "shader");
        uniformArrayLengths = Map.copyOf(uniformArrayLengths);
        samplerArrayLengths = Map.copyOf(samplerArrayLengths);
        Map<String, UniformType> expandedUniforms = new LinkedHashMap<>(uniforms);
        uniformArrayLengths.forEach((name, length) -> {
            UniformType type = expandedUniforms.remove(name);
            if (type == null) throw new IllegalArgumentException("Missing type for uniform array " + name);
            if (length <= 0) throw new IllegalArgumentException("Uniform array " + name + " has non-positive length");
            for (int index = 0; index < length; index++) {
                expandedUniforms.put(RenderPipeline.uniformElementName(name, index), type);
            }
        });
        uniforms = Map.copyOf(expandedUniforms);
        Set<String> expandedSamplers = new LinkedHashSet<>(samplers);
        samplerArrayLengths.forEach((name, length) -> {
            if (!expandedSamplers.contains(name)) throw new IllegalArgumentException("Missing sampler array " + name);
            if (length <= 0) throw new IllegalArgumentException("Sampler array " + name + " has non-positive length");
            expandedSamplers.remove(name);
            for (int index = 0; index < length; index++) {
                expandedSamplers.add(RenderPipeline.samplerElementName(name, index));
            }
        });
        samplers = Set.copyOf(expandedSamplers);
        List<String> declaredBases = samplerBases(samplers, samplerArrayLengths);
        Map<String, String> resolvedTypes = new LinkedHashMap<>();
        Map<String, String> declaredSamplerTypes = samplerTypes;
        for (String name : declaredBases) {
            resolvedTypes.put(name, declaredSamplerTypes.getOrDefault(name, "sampler2D"));
        }
        samplerTypes = Map.copyOf(resolvedTypes);
        storageBuffers = List.copyOf(storageBuffers);
        storageImages = Set.copyOf(storageImages);
        for (String name : uniformArrayLengths.keySet()) {
            if (samplerArrayLengths.containsKey(name) || storageBuffers.contains(name) || storageImages.contains(name)) {
                throw new IllegalArgumentException("Uniform array name clashes with another compute resource: " + name);
            }
        }
        for (String name : samplerArrayLengths.keySet()) {
            if (storageBuffers.contains(name) || storageImages.contains(name)) {
                throw new IllegalArgumentException("Sampler array name clashes with another compute resource: " + name);
            }
        }
        validateNames(uniforms.keySet(), samplers, storageBuffers, storageImages);
        Set<Integer> units = new HashSet<>();
        for (String name : declaredBases) {
            int first = samplerSlot(name, samplers, samplerArrayLengths, location);
            int length = samplerArrayLengths.getOrDefault(name, 1);
            for (int index = 0; index < length; index++) {
                if (!units.add(first + index)) throw new IllegalArgumentException("Sampler units overlap at " + (first + index));
            }
        }
        if (units.size() > RenderPipeline.MAX_CUSTOM_SAMPLERS) {
            throw new IllegalArgumentException("A compute pipeline supports up to "
                    + RenderPipeline.MAX_CUSTOM_SAMPLERS + " sampler units");
        }
        if (new HashSet<>(storageBuffers).size() != storageBuffers.size()) {
            throw new IllegalArgumentException("Storage buffer declared twice in " + storageBuffers);
        }
    }

    public ComputePipeline(ResourceLocation location, ResourceLocation shader, Map<String, UniformType> uniforms,
                           Set<String> samplers, List<String> storageBuffers, Set<String> storageImages) {
        this(location, shader, uniforms, samplers, storageBuffers, storageImages,
                Map.of(), Map.of(), Map.of());
    }

    private static void validateNames(Set<String> uniforms, Set<String> samplers, List<String> storageBuffers,
                                      Set<String> storageImages) {
        Set<String> seen = new HashSet<>();
        for (String name : uniforms) addName(seen, name, "uniform");
        for (String name : samplers) addName(seen, name, "sampler");
        for (String name : storageBuffers) addName(seen, name, "storage buffer");
        for (String name : storageImages) addName(seen, name, "storage image");
    }

    private static void addName(Set<String> seen, String name, String kind) {
        boolean uniformElement = "uniform".equals(kind) && name != null
                && name.matches("[A-Za-z_][A-Za-z0-9_]*\\[\\d+]");
        if (name == null || !(uniformElement || RESOURCE_NAME.matcher(name).matches())) {
            throw new IllegalArgumentException("Invalid " + kind + " name: " + name);
        }
        if (!seen.add(name)) {
            throw new IllegalArgumentException("Name declared as more than one compute resource: " + name);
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
        int numbered = RenderPipeline.numberedSamplerSlot(name);
        if (numbered != -1) {
            validateSamplerRange(name, numbered, arrayLengths);
            return numbered;
        }
        int vanilla = VanillaShaders.vanillaSamplerSlot(name);
        if (vanilla != -1) {
            validateSamplerRange(name, vanilla, arrayLengths);
            return vanilla;
        }
        if (!samplers.contains(name) && !arrayLengths.containsKey(name)) {
            throw new IllegalArgumentException("Undeclared sampler '" + name + "' for pipeline " + location);
        }
        List<String> bases = samplerBases(samplers, arrayLengths);
        Set<Integer> occupied = new HashSet<>();
        for (String sampler : bases) {
            int slot = RenderPipeline.numberedSamplerSlot(sampler);
            if (slot == -1) slot = VanillaShaders.vanillaSamplerSlot(sampler);
            if (slot != -1) {
                int length = arrayLengths.getOrDefault(sampler, 1);
                for (int index = 0; index < length; index++) occupied.add(slot + index);
            }
        }
        List<String> custom = bases.stream().filter(sampler -> RenderPipeline.numberedSamplerSlot(sampler) == -1
                && VanillaShaders.vanillaSamplerSlot(sampler) == -1).sorted().toList();
        int remaining = custom.indexOf(name);
        for (int customIndex = 0; customIndex <= remaining; customIndex++) {
            String sampler = custom.get(customIndex);
            int length = arrayLengths.getOrDefault(sampler, 1);
            int first = firstFreeSamplerRange(occupied, length);
            if (customIndex == remaining) return first;
            for (int index = 0; index < length; index++) occupied.add(first + index);
        }
        throw new IllegalStateException("No slot for sampler '" + name + "'");
    }

    private static int firstFreeSamplerRange(Set<Integer> occupied, int length) {
        for (int first = 0; first <= RenderPipeline.MAX_CUSTOM_SAMPLERS - length; first++) {
            boolean free = true;
            for (int index = 0; index < length; index++) {
                if (occupied.contains(first + index)) { free = false; break; }
            }
            if (free) return first;
        }
        throw new IllegalStateException("No consecutive sampler units");
    }

    private static void validateSamplerRange(String name, int first, Map<String, Integer> arrayLengths) {
        if (first < 0 || first + arrayLengths.getOrDefault(name, 1) > RenderPipeline.MAX_CUSTOM_SAMPLERS) {
            throw new IllegalArgumentException("Sampler array exceeds available texture units: " + name);
        }
    }

    public String samplerBaseName(String name) {
        return samplerBaseName(name, this.samplerArrayLengths);
    }

    private static String samplerBaseName(String name, Map<String, Integer> arrayLengths) {
        for (var entry : arrayLengths.entrySet()) {
            for (int index = 0; index < entry.getValue(); index++) {
                if (RenderPipeline.samplerElementName(entry.getKey(), index).equals(name)) return entry.getKey();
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
                if (RenderPipeline.samplerElementName(entry.getKey(), index).equals(name)) return index;
            }
        }
        return -1;
    }

    public List<String> samplerBases() {
        return samplerBases(this.samplers, this.samplerArrayLengths);
    }

    private static List<String> samplerBases(Set<String> samplers, Map<String, Integer> arrayLengths) {
        Set<String> bases = new LinkedHashSet<>(arrayLengths.keySet());
        samplers.stream().filter(name -> samplerElementIndex(name, arrayLengths) < 0).forEach(bases::add);
        return bases.stream().sorted().toList();
    }

    public List<String> samplerElements(String name) {
        String base = samplerBaseName(name);
        int length = samplerArrayLengths.getOrDefault(base, 1);
        if (length == 1) return List.of(base);
        List<String> elements = new ArrayList<>(length);
        for (int index = 0; index < length; index++) elements.add(RenderPipeline.samplerElementName(base, index));
        return elements;
    }

    public String samplerType(String name) {
        return samplerTypes.get(samplerBaseName(name));
    }

    public UniformType uniformType(String name) {
        UniformType type = uniforms.get(name);
        if (type != null) return type;
        for (var entry : uniformArrayLengths.entrySet()) {
            if (name.equals(entry.getKey())) return uniforms.get(RenderPipeline.uniformElementName(name, 0));
        }
        return null;
    }

    public int uniformArrayLength(String name) {
        return uniformArrayLengths.getOrDefault(name, 1);
    }

    public static Builder builder(ResourceLocation location) {
        return new Builder(location);
    }

    public static final class Builder {
        private final ResourceLocation location;
        private ResourceLocation shader;
        private final Map<String, UniformType> uniforms = new HashMap<>();
        private final Map<String, Integer> uniformArrayLengths = new java.util.LinkedHashMap<>();
        private final Set<String> samplers = new LinkedHashSet<>();
        private final Map<String, Integer> samplerArrayLengths = new java.util.LinkedHashMap<>();
        private final Map<String, String> samplerTypes = new java.util.LinkedHashMap<>();
        private final List<String> storageBuffers = new ArrayList<>();
        private final Set<String> storageImages = new LinkedHashSet<>();

        private Builder(ResourceLocation location) {
            this.location = Objects.requireNonNull(location, "location");
        }

        public Builder withShader(ResourceLocation shader) {
            this.shader = Objects.requireNonNull(shader, "shader");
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
            RenderPipeline.validateSamplerName(name);
            if (length <= 0) throw new IllegalArgumentException("Sampler array length must be positive");
            this.samplers.add(name);
            this.samplerTypes.put(name, Objects.requireNonNull(type, "type"));
            if (length > 1) this.samplerArrayLengths.put(name, length);
            else this.samplerArrayLengths.remove(name);
            return this;
        }

        public Builder withStorageBuffer(String name) {
            this.storageBuffers.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        public Builder withStorageImage(String name) {
            this.storageImages.add(Objects.requireNonNull(name, "name"));
            return this;
        }

        public ComputePipeline build() {
            return new ComputePipeline(this.location, this.shader, this.uniforms, this.samplers,
                    this.storageBuffers, this.storageImages, this.uniformArrayLengths,
                    this.samplerArrayLengths, this.samplerTypes);
        }
    }
}
