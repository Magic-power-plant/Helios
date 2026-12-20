package net.vulkanmod.vulkan.shader.parser;

import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.UBO;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringTokenizer;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GlslConverter {
    ShaderStage shaderStage;
    private State state;

    private UniformParser uniformParser;
    private InputOutputParser inOutParser;

    private java.util.List<String> vertexAttributeNames;

    private String vshConverted;
    private String fshConverted;
    private String gshConverted;
    private String tscConverted;
    private String tesConverted;
    private String cshConverted;
    private String fragCoordTransformName;
    private static final Pattern FRAGMENT_COORDINATE = Pattern.compile(
            "(?m)^[\\t ]*#\\s*(?:if|ifdef|ifndef|elif)\\b(?:\\\\\\r?\\n|[^\\r\\n])*|\"(?:\\\\.|[^\"\\\\])*\"|\\bgl_FragCoord\\b");
    private static final Pattern FRAGMENT_COORDINATE_DECLARATION = Pattern.compile(
            "\\bin\\s+(?:(?:highp|mediump|lowp)\\s+)?vec4\\s+gl_FragCoord\\s*;");

    /** Numbers vertex inputs by these names (pipeline location order) instead of declaration order. */
    public GlslConverter withVertexAttributes(java.util.List<String> names) {
        this.vertexAttributeNames = names;
        return this;
    }

    /** Preserves the lower-left fragment-coordinate contract of legacy OpenGL ShaderInstance sources. */
    public void processLegacy(String vertShader, String fragShader) {
        this.process(vertShader, fragShader, null, null, null, null, true);
    }

    public String getFragCoordTransformName() {
        return this.fragCoordTransformName;
    }

    public void process(String vertShader, String fragShader) {
        this.process(vertShader, fragShader, null, null, null, null);
    }

    /** A custom pipeline supplies its own sampler slots and may omit the uniform block. */
    public void process(String vertShader, String fragShader, ToIntFunction<String> samplerSlots) {
        this.process(vertShader, fragShader, null, null, null, samplerSlots);
    }

    public void process(String vertShader, String fragShader, String geometryShader,
                        String tessControlShader, String tessEvaluationShader) {
        this.process(vertShader, fragShader, geometryShader, tessControlShader, tessEvaluationShader, null);
    }

    public void process(String vertShader, String fragShader, String geometryShader,
                        String tessControlShader, String tessEvaluationShader,
                        ToIntFunction<String> samplerSlots) {
        this.process(vertShader, fragShader, geometryShader, tessControlShader, tessEvaluationShader,
                samplerSlots, false);
    }

    private void process(String vertShader, String fragShader, String geometryShader,
                         String tessControlShader, String tessEvaluationShader,
                         ToIntFunction<String> samplerSlots, boolean legacyCoordinates) {
        this.cshConverted = null;
        this.gshConverted = null;
        this.tscConverted = null;
        this.tesConverted = null;
        vertShader = GlslComments.strip(vertShader);
        fragShader = GlslComments.strip(fragShader);
        geometryShader = geometryShader == null ? null : GlslComments.strip(geometryShader);
        tessControlShader = tessControlShader == null ? null : GlslComments.strip(tessControlShader);
        tessEvaluationShader = tessEvaluationShader == null ? null : GlslComments.strip(tessEvaluationShader);
        if ((tessControlShader == null) != (tessEvaluationShader == null)) {
            throw new IllegalArgumentException("Tessellation control and evaluation sources must be provided together");
        }
        this.fragCoordTransformName = null;
        // Explicit builtin redeclarations own their origin/pixel-center convention.
        if (legacyCoordinates && !FRAGMENT_COORDINATE_DECLARATION.matcher(fragShader).find()) {
            Matcher coordinate = FRAGMENT_COORDINATE.matcher(fragShader);
            StringBuilder replaced = new StringBuilder();
            while (coordinate.find()) {
                if (!coordinate.group().equals("gl_FragCoord")) continue;
                if (this.fragCoordTransformName == null) {
                    String name = "vulkanmod_LegacyFragCoordTransform";
                    while (vertShader.contains(name) || fragShader.contains(name)) name += "_";
                    this.fragCoordTransformName = name;
                }
                String name = this.fragCoordTransformName;
                String expression = "(vec4(gl_FragCoord.x, " + name + ".x + " + name
                        + ".y * gl_FragCoord.y, gl_FragCoord.zw))";
                coordinate.appendReplacement(replaced, Matcher.quoteReplacement(expression));
            }
            if (this.fragCoordTransformName != null) {
                coordinate.appendTail(replaced);
                fragShader = "uniform vec2 " + this.fragCoordTransformName + ";\n" + replaced;
            }
        }
        Map<String, Integer> constants = new HashMap<>();
        collectIntegerConstants(vertShader, constants);
        collectIntegerConstants(fragShader, constants);
        if (geometryShader != null) collectIntegerConstants(geometryShader, constants);
        if (tessControlShader != null) collectIntegerConstants(tessControlShader, constants);
        if (tessEvaluationShader != null) collectIntegerConstants(tessEvaluationShader, constants);
        vertShader = lowerSamplerArrays(vertShader, constants);
        fragShader = lowerSamplerArrays(fragShader, constants);
        if (geometryShader != null) geometryShader = lowerSamplerArrays(geometryShader, constants);
        if (tessControlShader != null) tessControlShader = lowerSamplerArrays(tessControlShader, constants);
        if (tessEvaluationShader != null) tessEvaluationShader = lowerSamplerArrays(tessEvaluationShader, constants);
        this.uniformParser = new UniformParser(samplerSlots, constants);
        this.inOutParser = new InputOutputParser(this, this.vertexAttributeNames, constants);

        StringBuilder vshOut = this.parseStage(vertShader, ShaderStage.Vertex);
        StringBuilder tscOut = tessControlShader == null ? null : this.parseStage(tessControlShader, ShaderStage.TessControl);
        StringBuilder tesOut = tessEvaluationShader == null ? null : this.parseStage(tessEvaluationShader, ShaderStage.TessEvaluation);
        StringBuilder gshOut = geometryShader == null ? null : this.parseStage(geometryShader, ShaderStage.Geometry);
        StringBuilder fshOut = this.parseStage(fragShader, ShaderStage.Fragment);

        this.inOutParser.resolveFragmentInputs(fshOut, this.uniformParser, legacyCoordinates);

        String uniformBlock = this.uniformParser.createUniformsCode();
        String samplers = this.uniformParser.createSamplersCode();
        finishStage(vshOut, uniformBlock, samplers);
        finishStage(fshOut, uniformBlock, samplers);
        if (tscOut != null) finishStage(tscOut, uniformBlock, samplers);
        if (tesOut != null) finishStage(tesOut, uniformBlock, samplers);
        if (gshOut != null) finishStage(gshOut, uniformBlock, samplers);

        this.vshConverted = vshOut.toString();
        this.fshConverted = fshOut.toString();
        this.tscConverted = tscOut == null ? null : tscOut.toString();
        this.tesConverted = tesOut == null ? null : tesOut.toString();
        this.gshConverted = gshOut == null ? null : gshOut.toString();
    }

    private StringBuilder parseStage(String source, ShaderStage stage) {
        this.setShaderStage(stage);
        StringBuilder output = new StringBuilder();
        for (String line : source.split("\n")) {
            String parsedLine = this.parseLine(line);
            if (parsedLine != null) output.append(parsedLine).append('\n');
        }
        output.insert(0, this.inOutParser.createInOutCode());
        return output;
    }

    private static void finishStage(StringBuilder output, String uniformBlock, String samplers) {
        output.insert(0, uniformBlock);
        output.insert(0, samplers);
        output.insert(0, "#version 450\n\n");
    }

    private static final Pattern SAMPLER_ARRAY_DECLARATION = Pattern.compile(
            "^\\s*uniform\\s+(sampler2D(?:Array)?(?:Shadow)?)\\s+(\\w+)\\s*\\[\\s*(\\w+)\\s*\\]\\s*;\\s*$");
    private static final Set<String> SAMPLE_INTRINSICS = Set.of("texture", "textureLod", "textureGrad");

    private record SamplerArray(String type, String name, int length) {}
    private record SampleCall(String intrinsic, SamplerArray array, int argumentCount) {}

    private static String lowerSamplerArrays(String source, Map<String, Integer> constants) {
        List<SamplerArray> arrays = new ArrayList<>();
        StringBuilder replaced = new StringBuilder();
        for (String line : source.split("\n", -1)) {
            Matcher matcher = SAMPLER_ARRAY_DECLARATION.matcher(line);
            if (!matcher.matches()) {
                replaced.append(line).append('\n');
                continue;
            }
            String size = matcher.group(3);
            int length = size.matches("\\d+[uU]?") ? Integer.parseInt(size.replaceAll("[uU]$", ""))
                    : constants.getOrDefault(size, 0);
            if (length <= 0) throw new IllegalArgumentException("Unresolved sampler array size '" + size + "'");
            SamplerArray array = new SamplerArray(matcher.group(1), matcher.group(2), length);
            arrays.add(array);
            for (int index = 0; index < length; index++) {
                replaced.append("uniform ").append(array.type()).append(' ')
                        .append(array.name()).append("_vulkanmod_element_").append(index).append(";\n");
            }
        }
        if (arrays.isEmpty()) return source;

        Set<SampleCall> calls = new LinkedHashSet<>();
        String rewritten = rewriteSampleCalls(replaced.toString(), arrays, calls);
        for (SamplerArray array : arrays) {
            Pattern literal = Pattern.compile("\\b" + Pattern.quote(array.name()) + "\\s*\\[\\s*(\\d+)\\s*\\]");
            Matcher matcher = literal.matcher(rewritten);
            StringBuffer buffer = new StringBuffer();
            while (matcher.find()) {
                int index = Integer.parseInt(matcher.group(1));
                if (index >= array.length()) throw new IllegalArgumentException("Sampler array index out of range: " + array.name());
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(
                        array.name() + "_vulkanmod_element_" + index));
            }
            matcher.appendTail(buffer);
            rewritten = buffer.toString();
            Pattern dynamic = Pattern.compile("\\b" + Pattern.quote(array.name()) + "\\s*\\[");
            if (dynamic.matcher(rewritten).find()) {
                throw new UnsupportedOperationException("Dynamic Vulkan sampler array " + array.name()
                        + " is only supported as the sampler argument of texture/textureLod/textureGrad");
            }
        }
        StringBuilder helpers = new StringBuilder();
        for (SampleCall call : calls) appendSamplerHelper(helpers, call);
        StringBuilder prototypes = new StringBuilder();
        for (SampleCall call : calls) {
            String coordinate = switch (call.array().type()) {
                case "sampler2D" -> "vec2";
                case "sampler2DShadow", "sampler2DArray" -> "vec3";
                case "sampler2DArrayShadow" -> "vec4";
                default -> throw new IllegalArgumentException("Unsupported sampler array type " + call.array().type());
            };
            String result = call.array().type().endsWith("Shadow") ? "float" : "vec4";
            String extra = switch (call.intrinsic()) {
                case "texture" -> call.argumentCount() == 3 ? ", float bias" : "";
                case "textureLod" -> ", float lod";
                case "textureGrad" -> ", vec2 ddx, vec2 ddy";
                default -> "";
            };
            prototypes.append(result).append(" vulkanmod_").append(call.intrinsic()).append('_')
                    .append(call.array().name()).append("(int index, ").append(coordinate).append(" uv")
                    .append(extra).append(");\n");
        }
        int versionEnd = rewritten.indexOf('\n');
        if (versionEnd < 0) return prototypes + rewritten + "\n" + helpers;
        return rewritten.substring(0, versionEnd + 1) + prototypes + rewritten.substring(versionEnd + 1)
                + "\n" + helpers;
    }

    private static String rewriteSampleCalls(String source, List<SamplerArray> arrays, Set<SampleCall> calls) {
        StringBuilder output = new StringBuilder();
        int index = 0;
        while (index < source.length()) {
            if (!Character.isJavaIdentifierStart(source.charAt(index))) {
                output.append(source.charAt(index++));
                continue;
            }
            int end = index + 1;
            while (end < source.length() && Character.isJavaIdentifierPart(source.charAt(end))) end++;
            String word = source.substring(index, end);
            int open = skipWhitespace(source, end);
            if (!SAMPLE_INTRINSICS.contains(word) || open >= source.length() || source.charAt(open) != '(') {
                output.append(word);
                index = end;
                continue;
            }
            int close = findClosing(source, open);
            if (close < 0) {
                output.append(word);
                index = end;
                continue;
            }
            String arguments = source.substring(open + 1, close);
            int comma = findTopLevelComma(arguments);
            String first = comma < 0 ? arguments : arguments.substring(0, comma);
            SamplerArray matched = null;
            String samplerIndex = null;
            for (SamplerArray array : arrays) {
                Matcher matcher = Pattern.compile("^\\s*" + Pattern.quote(array.name())
                        + "\\s*\\[\\s*([^]]+?)\\s*]\\s*$").matcher(first);
                if (matcher.matches()) {
                    matched = array;
                    samplerIndex = matcher.group(1);
                    break;
                }
            }
            if (matched == null) {
                output.append(source, index, close + 1);
            } else {
                int argumentCount = comma < 0 ? 1 : 2 + countTopLevelCommas(arguments.substring(comma + 1));
                calls.add(new SampleCall(word, matched, argumentCount));
                output.append("vulkanmod_").append(word).append('_').append(matched.name())
                        .append('(').append(samplerIndex)
                        .append(comma < 0 ? "" : arguments.substring(comma)).append(')');
            }
            index = close + 1;
        }
        return output.toString();
    }

    private static void appendSamplerHelper(StringBuilder output, SampleCall call) {
        SamplerArray array = call.array();
        String coordinate = switch (array.type()) {
            case "sampler2D" -> "vec2";
            case "sampler2DShadow", "sampler2DArray" -> "vec3";
            case "sampler2DArrayShadow" -> "vec4";
            default -> throw new IllegalArgumentException("Unsupported sampler array type " + array.type());
        };
        String result = array.type().endsWith("Shadow") ? "float" : "vec4";
        String extra = switch (call.intrinsic()) {
            case "texture" -> call.argumentCount() == 3 ? ", float bias" : "";
            case "textureLod" -> ", float lod";
            case "textureGrad" -> ", vec2 ddx, vec2 ddy";
            default -> "";
        };
        String args = switch (call.intrinsic()) {
            case "texture" -> call.argumentCount() == 3 ? ", bias" : "";
            case "textureLod" -> ", lod";
            case "textureGrad" -> ", ddx, ddy";
            default -> "";
        };
        output.append(result).append(" vulkanmod_").append(call.intrinsic()).append('_').append(array.name())
                .append("(int index, ").append(coordinate).append(" uv").append(extra).append(") {\n");
        for (int element = 0; element < array.length(); element++) {
            output.append("  ").append(element == 0 ? "if" : "else if").append(" (index == ")
                    .append(element).append(") return ").append(call.intrinsic()).append('(')
                    .append(array.name()).append("_vulkanmod_element_").append(element)
                    .append(", uv").append(args).append(");\n");
        }
        output.append("  return ").append(call.intrinsic()).append('(').append(array.name())
                .append("_vulkanmod_element_0, uv").append(args).append(");\n}\n");
    }

    private static int skipWhitespace(String source, int index) {
        while (index < source.length() && Character.isWhitespace(source.charAt(index))) index++;
        return index;
    }

    private static int findClosing(String source, int open) {
        int depth = 0;
        char quote = 0;
        for (int index = open; index < source.length(); index++) {
            char current = source.charAt(index);
            if (quote != 0) {
                if (current == '\\') index++;
                else if (current == quote) quote = 0;
                continue;
            }
            if (current == '"' || current == '\'') quote = current;
            else if (current == '(') depth++;
            else if (current == ')' && --depth == 0) return index;
        }
        return -1;
    }

    private static int findTopLevelComma(String text) {
        int depth = 0;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (current == '(' || current == '[' || current == '{') depth++;
            else if (current == ')' || current == ']' || current == '}') depth--;
            else if (current == ',' && depth == 0) return index;
        }
        return -1;
    }

    private static int countTopLevelCommas(String text) {
        int count = 0;
        int depth = 0;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (current == '(' || current == '[' || current == '{') depth++;
            else if (current == ')' || current == ']' || current == '}') depth--;
            else if (current == ',' && depth == 0) count++;
        }
        return count;
    }

    public void processCompute(String computeSource) {
        this.processCompute(computeSource, null);
    }

    public void processCompute(String computeSource, ToIntFunction<String> samplerSlots) {
        this.vshConverted = null;
        this.fshConverted = null;
        this.gshConverted = null;
        this.tscConverted = null;
        this.tesConverted = null;
        this.fragCoordTransformName = null;
        computeSource = GlslComments.strip(computeSource);
        computeSource = computeSource.replaceAll("(?m)^\\s*#version\\s+\\d+.*$", "");
        Map<String, Integer> computeConstants = collectIntegerConstants(computeSource);
        computeSource = lowerSamplerArrays(computeSource, computeConstants);

        this.uniformParser = new UniformParser(samplerSlots, computeConstants);
        this.inOutParser = new InputOutputParser(this, this.vertexAttributeNames, computeConstants);
        this.setShaderStage(ShaderStage.Compute);

        StringBuilder cshOut = new StringBuilder();
        for (String line : computeSource.split("\n")) {
            String parsedLine = this.parseLine(line);
            if (parsedLine != null) {
                cshOut.append(parsedLine).append("\n");
            }
        }

        cshOut.insert(0, this.uniformParser.createUniformsCode());
        cshOut.insert(0, this.uniformParser.createSamplersCode());
        cshOut.insert(0, "#version 450\n\n");
        this.cshConverted = cshOut.toString();
    }

    private String parseLine(String line) {
        StringTokenizer tokenizer = new StringTokenizer(line);
        if (!tokenizer.hasMoreTokens()) {
            return "\n";
        }

        String token = tokenizer.nextToken();

        // Interpolation/auxiliary qualifiers before in/out (e.g. "flat out int additive;"). Without this the line
        // was passed through untouched and lacked the layout(location) SPIR-V requires.
        StringBuilder qualifiers = new StringBuilder();
        while (INTERPOLATION_QUALIFIERS.contains(token) && tokenizer.hasMoreTokens()) {
            qualifiers.append(token).append(' ');
            token = tokenizer.nextToken();
        }
        if (!qualifiers.isEmpty() && !token.equals("in") && !token.equals("out")) {
            return CodeParser.parseCodeLine(line);
        }
        this.inOutParser.setQualifiers(qualifiers.toString());

        switch (token) {
            case "uniform" -> this.state = State.MATCHING_UNIFORM;
            case "in", "out" -> this.state = State.MATCHING_IN_OUT;
            case "#version" -> {
                return null;
            }
            case "#moj_import" -> {
                if (tokenizer.countTokens() != 1) {
                    throw new IllegalArgumentException("Token count != 1");
                }
                String include = tokenizer.nextToken();
                include = include.replace("<", "").replace(">", "").replace("\"", "");
                return String.format("#include \"%s\"", include);
            }
            default -> {
                return CodeParser.parseCodeLine(line);
            }
        }

        if (tokenizer.countTokens() < 2) {
            throw new IllegalArgumentException("Less than 3 tokens present");
        }

        feedToken(token);
        while (tokenizer.hasMoreTokens()) {
            feedToken(tokenizer.nextToken());
        }
        if (this.state == State.MATCHING_UNIFORM) {
            this.uniformParser.endLine();
        }

        return null;
    }

    private static final java.util.Set<String> INTERPOLATION_QUALIFIERS =
            java.util.Set.of("flat", "smooth", "noperspective", "centroid", "sample");

    private static final Pattern CONST_INT =Pattern.compile("^\\s*const\\s+u?int\\s+(\\w+)\\s*=\\s*(\\d+)[uU]?\\s*;");
    private static final Pattern DEFINE_INT = Pattern.compile("^\\s*#\\s*define\\s+(\\w+)\\s+(\\d+)[uU]?\\s*(?://.*)?$");

    /** Global integer literals usable as uniform array sizes. Non-literal initialisers are left unresolved. */
    private static Map<String, Integer> collectIntegerConstants(String source) {
        return collectIntegerConstants(source, new HashMap<>());
    }

    private static Map<String, Integer> collectIntegerConstants(String source, Map<String, Integer> constants) {
        for (String line : source.split("\n")) {
            Matcher matcher = CONST_INT.matcher(line);
            if (!matcher.find()) {
                matcher = DEFINE_INT.matcher(line);
                if (!matcher.find()) continue;
            }
            try {
                constants.putIfAbsent(matcher.group(1), Integer.parseInt(matcher.group(2)));
            } catch (NumberFormatException ignored) {
                // Out of int range: not a usable array size.
            }
        }
        return constants;
    }

    private void feedToken(String token) {
        switch (this.state) {
            case MATCHING_UNIFORM -> this.uniformParser.parseToken(token);
            case MATCHING_IN_OUT -> this.inOutParser.parseToken(token);
        }
    }

    private void setShaderStage(ShaderStage shaderStage) {
        this.shaderStage = shaderStage;
        this.uniformParser.setCurrentUniforms(shaderStage);
        this.inOutParser.setShaderStage(shaderStage);
    }

    public UBO getUBO() {
        return this.uniformParser.getUbo();
    }

    public List<ImageDescriptor> getSamplerList() {
        return this.uniformParser.getSamplers();
    }

    public String getVshConverted() {
        return this.vshConverted;
    }

    public String getFshConverted() {
        return this.fshConverted;
    }

    public String getGshConverted() {
        return this.gshConverted;
    }

    public String getTscConverted() {
        return this.tscConverted;
    }

    public String getTesConverted() {
        return this.tesConverted;
    }

    public String getCshConverted() {
        return this.cshConverted;
    }

    enum ShaderStage {
        Vertex,
        TessControl,
        TessEvaluation,
        Geometry,
        Fragment,
        Compute
    }

    enum State {
        MATCHING_UNIFORM,
        MATCHING_IN_OUT
    }
}
