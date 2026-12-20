package net.vulkanmod.shaderpack.pipeline;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IrisShaderReflection {
    private static final Pattern UNIFORM = Pattern.compile(
            "\\buniform\\s+(?:(?:lowp|mediump|highp|precise|flat|smooth|noperspective)\\s+)*"
                    + "([A-Za-z_]\\w*)\\s+([A-Za-z_]\\w*)\\s*(\\[[^\\]]*\\])?\\s*;");
    private static final Pattern STORAGE_BUFFER = Pattern.compile(
            "\\blayout\\s*\\([^)]*\\bstd430\\b[^)]*\\)\\s*"
                    + "(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s+)*"
                    + "buffer\\s+([A-Za-z_]\\w*)\\s*\\{",
            Pattern.DOTALL);
    private static final Set<String> UNIFORM_TYPES = Set.of(
            "float", "int", "bool", "vec2", "vec3", "vec4", "mat4");
    private static final Set<String> SAMPLER_TYPES = Set.of(
            "sampler2D", "sampler2DShadow", "sampler2DArray", "sampler2DArrayShadow");
    private static final Pattern CONST_INT = Pattern.compile("\\bconst\\s+int\\s+(\\w+)\\s*=\\s*(\\d+)\\s*;");
    private static final Pattern DEFINE_INT = Pattern.compile("(?m)^\\s*#\\s*define\\s+(\\w+)\\s+(\\d+)\\s*$");
    private static final Pattern INTEGER = Pattern.compile("\\d+[uU]?");

    private IrisShaderReflection() {
    }

    public static Reflection reflect(String vertexSource, String fragmentSource) {
        return reflect(vertexSource, fragmentSource, new String[0]);
    }

    public static Reflection reflect(String vertexSource, String fragmentSource, String... additionalSources) {
        Objects.requireNonNull(vertexSource, "vertexSource");
        Objects.requireNonNull(fragmentSource, "fragmentSource");
        StringBuilder allSources = new StringBuilder(stripComments(vertexSource)).append('\n')
                .append(stripComments(fragmentSource));
        for (String additional : additionalSources) {
            if (additional != null) allSources.append('\n').append(stripComments(additional));
        }
        String source = allSources.toString();
        Map<String, Integer> constants = new LinkedHashMap<>();
        collectConstants(source, constants);
        Map<String, String> uniforms = new LinkedHashMap<>();
        Map<String, Integer> uniformArrayLengths = new LinkedHashMap<>();
        Set<String> samplers = new LinkedHashSet<>();
        Map<String, String> samplerTypes = new LinkedHashMap<>();
        Map<String, Integer> samplerArrayLengths = new LinkedHashMap<>();
        List<String> storageBuffers = new ArrayList<>();

        Matcher uniform = UNIFORM.matcher(source);
        while (uniform.find()) {
            String type = uniform.group(1);
            String name = uniform.group(2);
            int length = arrayLength(name, uniform.group(3), constants);
            if (SAMPLER_TYPES.contains(type)) {
                samplers.add(name);
                samplerTypes.putIfAbsent(name, type);
                if (length > 0) samplerArrayLengths.put(name, length);
            } else if (UNIFORM_TYPES.contains(type)) {
                uniforms.putIfAbsent(name, type);
                if (length > 0) uniformArrayLengths.put(name, length);
            }
        }

        Matcher storage = STORAGE_BUFFER.matcher(source);
        while (storage.find()) {
            String name = storage.group(1);
            if (!storageBuffers.contains(name)) {
                storageBuffers.add(name);
            }
        }
        return new Reflection(uniforms, samplers, storageBuffers, samplerTypes,
                uniformArrayLengths, samplerArrayLengths);
    }

    private static void collectConstants(String source, Map<String, Integer> constants) {
        Matcher constant = CONST_INT.matcher(source);
        while (constant.find()) constants.putIfAbsent(constant.group(1), Integer.parseInt(constant.group(2)));
        Matcher define = DEFINE_INT.matcher(source);
        while (define.find()) constants.putIfAbsent(define.group(1), Integer.parseInt(define.group(2)));
    }

    private static int arrayLength(String name, String declaration, Map<String, Integer> constants) {
        if (declaration == null) return 0;
        String size = declaration.substring(1, declaration.length() - 1).trim();
        int length;
        if (INTEGER.matcher(size).matches()) {
            length = Integer.parseInt(size.replaceAll("[uU]$", ""));
        } else {
            Integer constant = constants.get(size);
            if (constant == null) {
                throw new UnsupportedOperationException("Unresolved array size '" + size + "' for " + name);
            }
            length = constant;
        }
        if (length <= 0) throw new UnsupportedOperationException("Array " + name + " has non-positive length " + length);
        return length;
    }

    private static String stripComments(String source) {
        StringBuilder result = new StringBuilder(source.length());
        int index = 0;
        char quote = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        while (index < source.length()) {
            char current = source.charAt(index);
            char next = index + 1 < source.length() ? source.charAt(index + 1) : '\0';
            if (lineComment) {
                if (current == '\n' || current == '\r') {
                    lineComment = false;
                    result.append(current);
                } else {
                    result.append(' ');
                }
                index++;
                continue;
            }
            if (blockComment) {
                if (current == '*' && next == '/') {
                    result.append("  ");
                    index += 2;
                    blockComment = false;
                } else {
                    result.append(current == '\n' || current == '\r' ? current : ' ');
                    index++;
                }
                continue;
            }
            if (quote != 0) {
                result.append(current);
                if (current == '\\' && index + 1 < source.length()) {
                    result.append(source.charAt(++index));
                } else if (current == quote) {
                    quote = 0;
                }
                index++;
                continue;
            }
            if (current == '/' && next == '/') {
                result.append("  ");
                index += 2;
                lineComment = true;
            } else if (current == '/' && next == '*') {
                result.append("  ");
                index += 2;
                blockComment = true;
            } else {
                if (current == '"' || current == '\'') {
                    quote = current;
                }
                result.append(current);
                index++;
            }
        }
        return result.toString();
    }

    public record Reflection(Map<String, String> uniforms, Set<String> samplers,
                             List<String> storageBuffers, Map<String, String> samplerTypes,
                             Map<String, Integer> uniformArrayLengths,
                             Map<String, Integer> samplerArrayLengths) {
        public Reflection(Map<String, String> uniforms, Set<String> samplers,
                          List<String> storageBuffers, Map<String, String> samplerTypes) {
            this(uniforms, samplers, storageBuffers, samplerTypes, Map.of(), Map.of());
        }

        public Reflection {
            uniforms = Map.copyOf(uniforms);
            samplers = Set.copyOf(samplers);
            storageBuffers = List.copyOf(storageBuffers);
            samplerTypes = Map.copyOf(samplerTypes);
            uniformArrayLengths = Map.copyOf(uniformArrayLengths);
            samplerArrayLengths = Map.copyOf(samplerArrayLengths);
        }
    }
}
