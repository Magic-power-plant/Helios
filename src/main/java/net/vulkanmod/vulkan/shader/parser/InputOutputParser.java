package net.vulkanmod.vulkan.shader.parser;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import static net.vulkanmod.vulkan.shader.parser.UniformParser.removeSemicolon;

public class InputOutputParser {
    private final AttributeSet vertInAttributes = new AttributeSet();
    private final AttributeSet vertOutAttributes = new AttributeSet();
    private final List<Attribute> unmatchedInputs = new ObjectArrayList<>();
    private static final Pattern MATRIX = Pattern.compile("(d?)mat([234])(?:x([234]))?");
    /** Fragment outputs keep their declared names; arrays (fragData[2]) take consecutive locations. */
    private final AttributeSet fragOutAttributes = new AttributeSet();

    private GlslConverter.ShaderStage shaderStage;

    private String ioType;
    private String type;
    private String name;
    /** Interpolation qualifiers of the current declaration ("flat ", "" when none). */
    private String qualifiers = "";

    /** Vertex format attribute names in pipeline location order, or null to number inputs by declaration. */
    private final List<String> vertexAttributeNames;
    private int nextUnboundVertexLocation;

    public InputOutputParser(GlslConverter converterInstance) {
        this(converterInstance, null);
    }

    /**
     * GL binds a ShaderInstance's vertex inputs by name ({@code glBindAttribLocation} in vertex format order), so
     * the order a shader declares them in is irrelevant there. The Vulkan pipeline gives format element i location
     * i: each named input takes its element's location, otherwise a shader declaring {@code Color} before
     * {@code UV0} would read texture coordinates as colour. Inputs the format lacks follow its locations.
     */
    public InputOutputParser(GlslConverter converterInstance, List<String> vertexAttributeNames) {
        this.vertexAttributeNames = vertexAttributeNames == null ? null : List.copyOf(vertexAttributeNames);
        this.nextUnboundVertexLocation = this.vertexAttributeNames == null ? 0 : this.vertexAttributeNames.size();
    }

    private void addVertexInput(String type, String name) {
        if (this.vertexAttributeNames == null) {
            this.vertInAttributes.add(type, name);
            return;
        }
        int location = this.vertexAttributeNames.indexOf(name);
        if (location < 0) {
            location = this.nextUnboundVertexLocation;
            this.nextUnboundVertexLocation += locations(type, name);
        }
        this.vertInAttributes.attributes.add(new Attribute(location, type, name));
    }

    /** Qualifiers (e.g. "flat ") preceding in/out on the line being parsed. */
    public void setQualifiers(String qualifiers) {
        this.qualifiers = qualifiers == null ? "" : qualifiers;
    }

    public boolean parseToken(String token) {
        if (this.ioType == null) {
            this.ioType = token;
        } else if (this.type == null) {
            this.type = token;
        } else if (this.name == null) {
            this.name = removeSemicolon(token);

            if (this.shaderStage == GlslConverter.ShaderStage.Vertex) {
                switch (this.ioType) {
                    case "in" -> this.addVertexInput(this.type, this.name);
                    case "out" -> this.vertOutAttributes.add(this.type, this.name, this.qualifiers);
                }
            } else {
                switch (this.ioType) {
                    case "in" -> {
                        if (!this.vertOutAttributes.contains(this.type, this.name)) {
                            this.unmatchedInputs.add(new Attribute(-1, this.type, this.name));
                        }
                    }
                    case "out" -> this.fragOutAttributes.add(this.type, this.name);
                }
            }

            this.resetState();
            return true;
        }

        return false;
    }

    /** GL can link an unused input without a producer. Check references after removing declarations. */
    void resolveFragmentInputs(StringBuilder body, UniformParser uniforms, boolean legacy) {
        for (Attribute input : unmatchedInputs) {
            String name = input.name;
            // Supplementaries' spherify reads the shared inverse rotation through an unwritten varying.
            if (legacy && name.equals("frag_IViewRotMat") && input.type.equals("mat3")
                    && uniforms.globalUniforms.contains(new UniformParser.Uniform("mat3", "IViewRotMat", 0))) {
                body.insert(0, "#define frag_IViewRotMat IViewRotMat\n");
                continue;
            }
            int bracket = name.indexOf('[');
            String identifier = bracket < 0 ? name : name.substring(0, bracket);
            if (Pattern.compile("\\b" + Pattern.quote(identifier) + "\\b").matcher(body).find()) {
                throw new IllegalArgumentException("No matching vertex output for fragment input " + name);
            }
        }
    }

    private static int locations(String type, String name) {
        var matrix = MATRIX.matcher(type);
        int count = 1;
        if (matrix.matches()) {
            count = Integer.parseInt(matrix.group(2));
            int rows = matrix.group(3) == null ? count : Integer.parseInt(matrix.group(3));
            if (!matrix.group(1).isEmpty() && rows > 2) count *= 2;
        } else if (type.equals("dvec3") || type.equals("dvec4")) {
            count = 2;
        }
        return Math.multiplyExact(count, arrayLength(name));
    }

    private void resetState() {
        this.ioType = null;
        this.type = null;
        this.name = null;
    }

    public String createInOutCode() {
        StringBuilder builder = new StringBuilder();

        if (this.shaderStage == GlslConverter.ShaderStage.Vertex) {
            for (Attribute attribute : this.vertInAttributes.attributes) {
                builder.append(String.format("layout(location = %d) in %s %s;\n", attribute.location, attribute.type, attribute.name));
            }
            builder.append("\n");

            for (Attribute attribute : this.vertOutAttributes.attributes) {
                builder.append(String.format("layout(location = %d) %sout %s %s;\n", attribute.location, attribute.qualifiers, attribute.type, attribute.name));
            }
            builder.append("\n");
        } else {
            // Fragment inputs mirror the vertex outputs, qualifiers included (integer varyings must be flat).
            for (Attribute attribute : this.vertOutAttributes.attributes) {
                builder.append(String.format("layout(location = %d) %sin %s %s;\n", attribute.location, attribute.qualifiers, attribute.type, attribute.name));
            }
            builder.append("\n");
            if (this.fragOutAttributes.attributes.isEmpty()) {
                builder.append("layout(location = 0) out vec4 fragColor;\n");
            }
            for (Attribute attribute : this.fragOutAttributes.attributes) {
                builder.append(String.format("layout(location = %d) out %s %s;\n", attribute.location, attribute.type, attribute.name));
            }
            builder.append("\n");
        }

        return builder.toString();
    }

    public void setShaderStage(GlslConverter.ShaderStage shaderStage) {
        this.shaderStage = shaderStage;
    }

    /** Locations used by a declarator such as {@code fragData[2]}; a non-literal size counts as one. */
    static int arrayLength(String name) {
        int open = name.indexOf('[');
        int close = name.indexOf(']', open + 1);
        if (open < 0 || close < 0) return 1;
        try {
            return Math.max(1, Integer.parseInt(name.substring(open + 1, close).trim()));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    public record Attribute(int location, String type, String name, String qualifiers) {
        public Attribute(int location, String type, String name) {
            this(location, type, name, "");
        }
    }

    static class AttributeSet {
        List<Attribute> attributes = new ObjectArrayList<>();
        int currentLocation = 0;

        void add(String type, String name) {
            this.add(type, name, "");
        }

        void add(String type, String name, String qualifiers) {
            this.attributes.add(new Attribute(this.currentLocation, type, name, qualifiers));
            this.currentLocation = Math.addExact(this.currentLocation, locations(type, name));
        }

        boolean contains(String type, String name) {
            return this.attributes.stream().anyMatch(attribute -> Objects.equals(attribute.name, name) && Objects.equals(attribute.type, type));
        }
    }
}
