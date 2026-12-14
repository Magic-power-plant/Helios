package net.vulkanmod.vulkan.shader.parser;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.UBO;
import net.vulkanmod.vulkan.shader.layout.AlignedStruct;
import net.vulkanmod.vulkan.texture.VTextureSelector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UniformParser {
    private static final Pattern DECLARATOR = Pattern.compile("(\\w+)\\s*(?:\\[\\s*(\\w+)\\s*])?");
    private static final Pattern INTEGER = Pattern.compile("\\d+[uU]?");

    private final StageUniforms[] stageUniforms = new StageUniforms[GlslConverter.ShaderStage.values().length];
    private StageUniforms currentUniforms;
    List<Uniform> globalUniforms = new ArrayList<>();

    private String type;
    private final StringBuilder declarator = new StringBuilder();

    private UBO ubo;
    private List<ImageDescriptor> imageDescriptors;

    private final ToIntFunction<String> samplerSlots;
    private final Map<String, Integer> integerConstants;

    public UniformParser(ToIntFunction<String> samplerSlots) {
        this(samplerSlots, Map.of());
    }

    /** {@code integerConstants}: global {@code const int}/{@code #define} values, for array sizes such as {@code [COUNT]}. */
    public UniformParser(ToIntFunction<String> samplerSlots, Map<String, Integer> integerConstants) {
        this.samplerSlots = samplerSlots;
        this.integerConstants = integerConstants;
        for (int i = 0; i < this.stageUniforms.length; ++i) {
            this.stageUniforms[i] = new StageUniforms();
        }
    }

    public boolean parseToken(String token) {
        if (token.matches("uniform")) {
            return false;
        }

        if (this.type == null) {
            this.type = token;
            return false;
        }

        // The declarator may be split across tokens, e.g. "values [ COUNT ] ;".
        this.declarator.append(token);
        if (!token.endsWith(";")) {
            return false;
        }

        Uniform uniform = parseDeclarator(this.type, removeSemicolon(this.declarator.toString()));
        if ("sampler2D".equals(uniform.type)) {
            if (uniform.arrayLength != 0) {
                throw new IllegalArgumentException("Sampler arrays are not supported: " + uniform.name);
            }
            if (!this.currentUniforms.samplers.contains(uniform)) {
                this.currentUniforms.samplers.add(uniform);
            }
        } else {
            if (!this.globalUniforms.contains(uniform)) {
                this.globalUniforms.add(uniform);
            }
        }

        this.resetSate();
        return true;
    }

    private Uniform parseDeclarator(String type, String text) {
        Matcher matcher = DECLARATOR.matcher(text);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Unsupported uniform declarator: " + type + " " + text);
        }
        String size = matcher.group(2);
        if (size == null) {
            return new Uniform(type, matcher.group(1), 0);
        }
        int length;
        if (INTEGER.matcher(size).matches()) {
            length = Integer.parseInt(size.replaceAll("[uU]$", ""));
        } else {
            Integer constant = this.integerConstants.get(size);
            if (constant == null) {
                throw new IllegalArgumentException("Unresolved array size '" + size + "' for uniform " + matcher.group(1));
            }
            length = constant;
        }
        if (length <= 0) {
            throw new IllegalArgumentException("Uniform array " + matcher.group(1) + " has non-positive length " + length);
        }
        return new Uniform(type, matcher.group(1), length);
    }

    /** A uniform declaration must end on its own line; never carry a partial declarator into the next one. */
    public void endLine() {
        if (this.type != null) {
            String partial = this.type + " " + this.declarator;
            this.resetSate();
            throw new IllegalArgumentException("Unterminated uniform declaration: " + partial.trim());
        }
    }

    public void setCurrentUniforms(GlslConverter.ShaderStage shaderStage) {
        this.currentUniforms = stageUniforms[shaderStage.ordinal()];
    }

    private void resetSate() {
        this.type = null;
        this.declarator.setLength(0);
    }

    public String createUniformsCode() {
        if (this.globalUniforms.isEmpty()) {
            this.ubo = null;
            return "";
        }
        StringBuilder builder = new StringBuilder();
        this.ubo = this.createUBO();

        builder.append(String.format("layout(binding = %d) uniform UniformBufferObject {\n", 0));
        for (Uniform uniform : this.globalUniforms) {
            // Array sizes are emitted as literals: the block precedes the shader's own constant declarations.
            if (uniform.arrayLength != 0) {
                builder.append(String.format("%s %s[%d];\n", uniform.type, uniform.name, uniform.arrayLength));
            } else {
                builder.append(String.format("%s %s;\n", uniform.type, uniform.name));
            }
        }
        builder.append("};\n\n");

        return builder.toString();
    }

    public String createSamplersCode() {
        StringBuilder builder = new StringBuilder();
        this.imageDescriptors = createSamplerList();

        for (ImageDescriptor imageDescriptor : this.imageDescriptors) {
            builder.append(String.format("layout(binding = %d) uniform %s %s;\n", imageDescriptor.getBinding(), imageDescriptor.qualifier, imageDescriptor.name));
        }
        builder.append("\n");

        return builder.toString();
    }

    private UBO createUBO() {
        AlignedStruct.Builder builder = new AlignedStruct.Builder();

        for (Uniform uniform : this.globalUniforms) {
            if (uniform.arrayLength != 0) {
                builder.addArrayUniformInfo(uniform.type, uniform.name, uniform.arrayLength);
            } else {
                builder.addUniformInfo(uniform.type, uniform.name);
            }
        }

        return builder.buildUBO(0, Pipeline.Builder.getStageFromString("all"));
    }

    private List<ImageDescriptor> createSamplerList() {
        int currentLocation = 1;
        List<ImageDescriptor> descriptors = new ObjectArrayList<>();

        var slots = new LinkedHashMap<Uniform, Integer>();
        for (StageUniforms stageUniforms : this.stageUniforms) {
            for (Uniform uniform : stageUniforms.samplers) {
                slots.computeIfAbsent(uniform, sampler -> this.samplerSlots == null
                        ? VTextureSelector.getTextureIdx(sampler.name) : this.samplerSlots.applyAsInt(sampler.name));
            }
        }

        // Reserve both stages' known slots before numbering custom samplers. For example,
        // CosmicSampler0 follows Sampler2 and Sampler0 but must not overwrite the light map.
        var occupied = new HashSet<>(slots.values());
        for (var entry : slots.entrySet()) {
            int imageIdx = entry.getValue();
            if (imageIdx < 0) {
                imageIdx = currentLocation - 1;
                if (occupied.contains(imageIdx)) {
                    imageIdx = 0;
                    while (occupied.contains(imageIdx)) imageIdx++;
                }
                occupied.add(imageIdx);
            }
            Uniform sampler = entry.getKey();
            descriptors.add(new ImageDescriptor(currentLocation++, sampler.type, sampler.name, imageIdx));
        }
        return descriptors;
    }

    public static String removeSemicolon(String s) {
        int last = s.length() - 1;
        if (s.charAt(last) != ';') {
            throw new IllegalArgumentException("last char is not ;");
        }
        return s.substring(0, last);
    }

    public UBO getUbo() {
        return this.ubo;
    }

    public List<ImageDescriptor> getSamplers() {
        return this.imageDescriptors;
    }

    /** {@code arrayLength} is 0 for a non-array uniform. */
    public record Uniform(String type, String name, int arrayLength) {}

    private static class StageUniforms {
        List<Uniform> samplers = new ArrayList<>();
    }
}
