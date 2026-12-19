package net.vulkanmod.shaderpack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

public final class ShaderPack implements AutoCloseable {
    private static final Pattern CONST_OPTION = Pattern.compile(
            "(?m)^([ \\t]*const\\s+(?:(?:lowp|mediump|highp|precise)\\s+)*(?:int|float|bool)\\s+"
                    + "([A-Za-z_]\\w*)\\s*=\\s*)([^;]+);");
    private static final Pattern DEFINE_OPTION = Pattern.compile(
            "(?m)^[ \\t]*#[ \\t]*define[ \\t]+([A-Za-z_]\\w*)(?:[ \\t]+(.*))?$");

    private final ShaderPackEntry entry;
    private final PackSource source;
    private final ShaderPackProperties properties;
    private final List<ShaderPackProgram> programs;
    private final Map<String, String> options;
    private final Set<String> macroOptions;
    private final Set<String> overriddenOptions;
    private final Map<String, String> includePaths = new LinkedHashMap<>();
    private boolean closed;

    private ShaderPack(ShaderPackEntry entry, PackSource source, ShaderPackProperties properties,
                       List<ShaderPackProgram> programs, Map<String, String> options, Set<String> macroOptions,
                       Set<String> overriddenOptions) {
        this.entry = entry;
        this.source = source;
        this.properties = properties;
        this.programs = List.copyOf(programs);
        this.options = Map.copyOf(options);
        this.macroOptions = Set.copyOf(macroOptions);
        this.overriddenOptions = Set.copyOf(overriddenOptions);
    }

    public static ShaderPack load(ShaderPackEntry entry, Map<String, String> optionOverrides) throws IOException {
        Objects.requireNonNull(entry, "entry");
        Map<String, String> overrides = optionOverrides == null ? Map.of() : optionOverrides;
        PackSource source = entry.open();
        try {
            String propertiesPath = source.shaderRoot() + "/shaders.properties";
            ShaderPackProperties properties = source.contains(propertiesPath)
                    ? ShaderPackProperties.parse(source.read(propertiesPath))
                    : ShaderPackProperties.parse("");
            List<ShaderPackProgram> programs = discoverPrograms(source, properties);
            OptionInfo discovered = extractOptions(source);
            Map<String, String> options = new TreeMap<>(discovered.values());
            Set<String> macroOptions = new HashSet<>(discovered.macros());
            validateOverrides(overrides).forEach((name, value) -> {
                if (!options.containsKey(name)) {
                    macroOptions.add(name);
                }
                options.put(name, value);
            });
            return new ShaderPack(entry, source, properties, programs,
                    options, macroOptions, overrides.keySet());
        } catch (IOException | RuntimeException failure) {
            try {
                source.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    public String name() {
        return entry.name();
    }

    public List<ShaderPackProgram> programs() {
        return programs;
    }

    public ShaderPackProgram program(String name) {
        for (ShaderPackProgram program : programs) {
            if (program.name().equals(name)) {
                return program;
            }
        }
        return null;
    }

    public ShaderPackProperties properties() {
        return properties;
    }

    public Map<String, String> options() {
        return options;
    }

    public boolean contains(String path) {
        ensureOpen();
        return source.contains(path);
    }

    public boolean isPathEnabled(String path) {
        ensureOpen();
        for (ShaderPackProgram program : programs) {
            if (program.vertexPath().equals(path) || program.fragmentPath().equals(path)) {
                return program.enabled();
            }
        }
        return true;
    }

    public String read(String path) throws IOException {
        ensureOpen();
        String text = source.read(path);
        return isProgramSource(path) ? preprocess(text, path) : text;
    }

    public String preprocessSource(String source, String path) throws IOException {
        ensureOpen();
        return preprocess(source, path);
    }

    public List<String> paths() {
        ensureOpen();
        return source.paths();
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        source.close();
    }

    private String preprocess(String text, String path) throws IOException {
        Map<String, String> defines = new LinkedHashMap<>();
        options.forEach((name, value) -> {
            if (macroOptions.contains(name) && overriddenOptions.contains(name)) {
                defines.put(name, value);
            }
        });
        return GlslPreprocessor.preprocess(applyOptionOverrides(text), path, defines, this::resolveInclude);
    }

    private String applyOptionOverrides(String text) {
        StringBuilder result = new StringBuilder();
        for (String line : text.split("(?<=\n)", -1)) {
            String sourceLine = line.replaceFirst("[\\r\\n]+$", "");
            var define = DEFINE_OPTION.matcher(sourceLine);
            if (define.matches() && macroOptions.contains(define.group(1))
                    && overriddenOptions.contains(define.group(1))) {
                result.append('\n');
            } else {
                var constant = CONST_OPTION.matcher(sourceLine);
                if (constant.matches() && options.containsKey(constant.group(2))
                        && !macroOptions.contains(constant.group(2))
                        && overriddenOptions.contains(constant.group(2))) {
                    result.append(constant.group(1)).append(options.get(constant.group(2))).append(";");
                    if (line.endsWith("\r\n")) {
                        result.append("\r\n");
                    } else if (line.endsWith("\n")) {
                        result.append('\n');
                    } else if (line.endsWith("\r")) {
                        result.append('\r');
                    }
                } else {
                    result.append(line);
                }
            }
        }
        return result.toString();
    }

    public String resolveInclude(String includingPath, String includePath, boolean relative) throws IOException {
        String packPath = includePaths.getOrDefault(includingPath, includingPath);
        String resolved = resolveIncludePath(packPath, includePath, relative);
        String filesystemPath = source.includePath(resolved, this::applyOptionOverrides);
        includePaths.put(filesystemPath, resolved);
        return filesystemPath;
    }

    private String resolveIncludePath(String includingPath, String includePath,
                                      boolean relative) throws IOException {
        Objects.requireNonNull(includePath, "includePath");
        if (includePath.indexOf('\\') >= 0 || includePath.indexOf('\0') >= 0
                || includePath.matches("^[A-Za-z]:.*")) {
            throw new IllegalArgumentException("Invalid include path: " + includePath);
        }

        if (includePath.startsWith("/")) {
            String absolute = includePath.substring(1);
            validateInclude(absolute);
            if (absolute.equals(source.shaderRoot()) || absolute.startsWith(source.shaderRoot() + "/")) {
                return requireInclude(absolute, includingPath, includePath);
            }
            return requireInclude(source.shaderRoot() + "/" + absolute, includingPath, includePath);
        }

        validateInclude(includePath);
        if (!relative && !includePath.startsWith(source.shaderRoot() + "/")) {
            return requireInclude(source.shaderRoot() + "/" + includePath, includingPath, includePath);
        }
        if (includePath.startsWith(source.shaderRoot() + "/")) {
            return requireInclude(includePath, includingPath, includePath);
        }

        int slash = includingPath.lastIndexOf('/');
        String parent = slash >= 0 ? includingPath.substring(0, slash) : source.shaderRoot();
        String candidate = parent + "/" + includePath;
        if (source.contains(candidate)) {
            return candidate;
        }
        return requireInclude(source.shaderRoot() + "/" + includePath, includingPath, includePath);
    }

    private String requireInclude(String path, String includingPath, String includePath) throws IOException {
        if (!source.contains(path)) {
            throw new IOException("Missing include '" + includePath + "' in " + includingPath);
        }
        return path;
    }

    private static List<ShaderPackProgram> discoverPrograms(PackSource source,
                                                             ShaderPackProperties properties) {
        Map<String, String> vertex = new TreeMap<>();
        Map<String, String> fragment = new TreeMap<>();
        for (String path : source.paths()) {
            int slash = path.lastIndexOf('/');
            if (!path.substring(0, slash).equals(source.shaderRoot())) {
                continue;
            }
            String file = path.substring(slash + 1);
            if (file.endsWith(".vsh")) {
                vertex.put(file.substring(0, file.length() - 4), path);
            } else if (file.endsWith(".fsh")) {
                fragment.put(file.substring(0, file.length() - 4), path);
            }
        }

        List<ShaderPackProgram> programs = new ArrayList<>();
        for (Map.Entry<String, String> program : vertex.entrySet()) {
            String name = program.getKey();
            String fragmentPath = fragment.get(name);
            if (fragmentPath != null && isProgramName(name)) {
                programs.add(new ShaderPackProgram(name, program.getValue(), fragmentPath,
                        properties.programEnabled(name)));
            }
        }
        return programs;
    }

    private static boolean isProgramName(String name) {
        return name.startsWith("gbuffers_") || name.startsWith("shadow")
                || name.equals("begin") || name.equals("prepare") || name.equals("deferred")
                || name.equals("composite") || name.equals("final");
    }

    private static OptionInfo extractOptions(PackSource source) throws IOException {
        Map<String, String> options = new LinkedHashMap<>();
        Set<String> macros = new HashSet<>();
        for (String path : source.paths()) {
            if (isProgramSource(path)) {
                collectOptions(source.read(path), options, macros);
            }
        }
        return new OptionInfo(options, macros);
    }

    private static void collectOptions(String source, Map<String, String> options, Set<String> macros) {
        String cleaned = source.replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("(?m)//.*$", "");
        var define = DEFINE_OPTION.matcher(cleaned);
        while (define.find()) {
            String value = define.group(2);
            if (value != null && !value.isBlank()) {
                options.putIfAbsent(define.group(1), value.trim());
                macros.add(define.group(1));
            }
        }
        var constant = CONST_OPTION.matcher(cleaned);
        while (constant.find()) {
            options.putIfAbsent(constant.group(2), constant.group(3).trim());
        }
    }

    private record OptionInfo(Map<String, String> values, Set<String> macros) {}

    private static Map<String, String> validateOverrides(Map<String, String> overrides) {
        Map<String, String> copy = new LinkedHashMap<>();
        overrides.forEach((name, value) -> {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Option name must not be blank");
            }
            copy.put(name, Objects.requireNonNull(value, "option value"));
        });
        return copy;
    }

    private static boolean isProgramSource(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".vsh") || lower.endsWith(".fsh") || lower.endsWith(".glsl")
                || lower.endsWith(".inc") || lower.endsWith(".comp") || lower.endsWith(".csh")
                || lower.endsWith(".geom") || lower.endsWith(".tesc") || lower.endsWith(".tese");
    }

    private static void validateInclude(String path) {
        if (path.isEmpty() || path.startsWith("/")) {
            throw new IllegalArgumentException("Invalid include path: " + path);
        }
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IllegalArgumentException("Invalid include path: " + path);
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Shaderpack is closed");
        }
    }
}
