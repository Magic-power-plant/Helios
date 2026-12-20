package net.vulkanmod.shaderpack;

import net.vulkanmod.shaderpack.pipeline.ShaderPackComputeProgram;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ShaderPack implements AutoCloseable {
    private static final Pattern CONST_OPTION = Pattern.compile(
            "(?m)^([ \\t]*const\\s+(?:(?:lowp|mediump|highp|precise)\\s+)*"
                    + "(?:int|float|bool|ivec2|ivec3|ivec4|vec2|vec3|vec4)\\s+"
                    + "([A-Za-z_]\\w*)\\s*=\\s*)([^;]+);");
    private static final Pattern DEFINE_OPTION = Pattern.compile(
            "(?m)^[ \\t]*#[ \\t]*define[ \\t]+([A-Za-z_]\\w*)(?:[ \\t]+(.*))?$");
    private static final Pattern WORK_GROUPS = Pattern.compile(
            "(?m)^[ \\t]*const\\s+(?:(?:lowp|mediump|highp|precise)\\s+)*ivec3\\s+workGroups\\s*=\\s*"
                    + "ivec3\\s*\\(([^)]*)\\)\\s*;");
    private static final Pattern WORK_GROUPS_RENDER = Pattern.compile(
            "(?m)^[ \\t]*const\\s+(?:(?:lowp|mediump|highp|precise)\\s+)*vec2\\s+workGroupsRender\\s*=\\s*"
                    + "vec2\\s*\\(([^)]*)\\)\\s*;");
    private static final Pattern ARRAY_PROGRAM = Pattern.compile(
            "(?:setup|begin|shadowcomp|prepare|deferred|composite)\\d*");
    private static final Pattern COMPUTE_PROGRAM = Pattern.compile(
            "(?:(?:setup|begin|shadowcomp|prepare|deferred|composite)\\d*|shadow|final)(?:_[a-z])?");

    private final ShaderPackEntry entry;
    private final PackSource source;
    private final ShaderPackProperties properties;
    private final List<ShaderPackProgram> programs;
    private final List<ShaderPackComputeProgram> computePrograms;
    private final Map<String, String> options;
    private final Set<String> macroOptions;
    private final Set<String> overriddenOptions;
    private final Map<String, String> includePaths = new LinkedHashMap<>();
    private boolean closed;

    private ShaderPack(ShaderPackEntry entry, PackSource source, ShaderPackProperties properties,
                       List<ShaderPackProgram> programs, List<ShaderPackComputeProgram> computePrograms,
                       Map<String, String> options, Set<String> macroOptions, Set<String> overriddenOptions) {
        this.entry = entry;
        this.source = source;
        this.properties = properties;
        this.programs = List.copyOf(programs);
        this.computePrograms = List.copyOf(computePrograms);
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
            List<ShaderPackComputeProgram> computePrograms = discoverComputePrograms(source, properties);
            OptionInfo discovered = extractOptions(source);
            Map<String, String> options = new TreeMap<>(discovered.values());
            Set<String> macroOptions = new HashSet<>(discovered.macros());
            validateOverrides(overrides).forEach((name, value) -> {
                if (!options.containsKey(name)) {
                    macroOptions.add(name);
                }
                options.put(name, value);
            });
            return new ShaderPack(entry, source, properties, programs, computePrograms,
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

    public List<ShaderPackComputeProgram> computePrograms() {
        return computePrograms;
    }

    public ShaderPackProgram program(String name) {
        for (ShaderPackProgram program : programs) {
            if (program.name().equals(name)) {
                return program;
            }
        }
        return null;
    }

    /**
     * Returns an immutable view containing root programs overlaid with programs from an Iris dimension
     * directory. A null scope selects the root-only view.
     */
    public View view(DimensionScope dimensionScope) throws IOException {
        ensureOpen();
        if (dimensionScope == null) {
            return new View(null, programs, computePrograms);
        }

        String directory = source.shaderRoot() + "/" + dimensionScope.directoryName();
        Map<String, ShaderPackProgram> selectedPrograms = new LinkedHashMap<>();
        programs.forEach(program -> selectedPrograms.put(program.name(), program));
        discoverPrograms(source, properties, directory)
                .forEach(program -> selectedPrograms.put(program.name(), program));
        List<ShaderPackProgram> dimensionPrograms = new ArrayList<>(selectedPrograms.values());
        dimensionPrograms.sort((left, right) -> compareProgramNames(left.name(), right.name()));

        Map<String, ShaderPackComputeProgram> selectedComputes = new LinkedHashMap<>();
        computePrograms.forEach(program -> selectedComputes.put(program.name(), program));
        discoverComputePrograms(source, properties, directory)
                .forEach(program -> selectedComputes.put(program.name(), program));
        List<ShaderPackComputeProgram> dimensionComputes = new ArrayList<>(selectedComputes.values());
        dimensionComputes.sort((left, right) -> compareProgramNames(left.name(), right.name()));

        return new View(dimensionScope, dimensionPrograms, dimensionComputes);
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
        for (ShaderPackComputeProgram program : computePrograms) {
            if (program.sourcePath().equals(path)) {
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

    public String readRaw(String path) throws IOException {
        ensureOpen();
        return source.read(path);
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
        return discoverPrograms(source, properties, source.shaderRoot());
    }

    private static List<ShaderPackProgram> discoverPrograms(PackSource source,
                                                            ShaderPackProperties properties,
                                                            String directory) {
        Map<String, String> vertex = new LinkedHashMap<>();
        Map<String, String> fragment = new LinkedHashMap<>();
        for (String path : source.paths()) {
            int slash = path.lastIndexOf('/');
            if (!path.substring(0, slash).equals(directory)) {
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
        List<String> names = new ArrayList<>(vertex.keySet());
        names.sort(ShaderPack::compareProgramNames);
        for (String name : names) {
            String vertexPath = vertex.get(name);
            String fragmentPath = fragment.get(name);
            if (fragmentPath != null && isProgramName(name)) {
                programs.add(new ShaderPackProgram(name, vertexPath, fragmentPath,
                        properties.programEnabled(name)));
            }
        }
        return programs;
    }

    private static boolean isProgramName(String name) {
        return name.startsWith("gbuffers_") || name.startsWith("shadow")
                || ARRAY_PROGRAM.matcher(name).matches() || name.equals("final");
    }

    private static List<ShaderPackComputeProgram> discoverComputePrograms(
            PackSource source, ShaderPackProperties properties) throws IOException {
        return discoverComputePrograms(source, properties, source.shaderRoot());
    }

    private static List<ShaderPackComputeProgram> discoverComputePrograms(
            PackSource source, ShaderPackProperties properties, String directory) throws IOException {
        Map<String, String> paths = new LinkedHashMap<>();
        for (String path : source.paths()) {
            int slash = path.lastIndexOf('/');
            if (!path.substring(0, slash).equals(directory)) {
                continue;
            }
            String file = path.substring(slash + 1);
            if (file.endsWith(".csh")) {
                String name = file.substring(0, file.length() - 4);
                if (COMPUTE_PROGRAM.matcher(name).matches()) {
                    paths.put(name, path);
                }
            }
        }

        List<String> names = new ArrayList<>(paths.keySet());
        names.sort(ShaderPack::compareProgramNames);
        List<ShaderPackComputeProgram> programs = new ArrayList<>();
        for (String name : names) {
            String path = paths.get(name);
            String cleaned = stripComments(source.read(path));
            int[] workGroups = {1, 1, 1};
            float[] workGroupsScale = {1.0F, 1.0F};
            Matcher groups = WORK_GROUPS.matcher(cleaned);
            if (groups.find()) {
                String[] values = groups.group(1).split(",", -1);
                if (values.length != 3) {
                    throw new IllegalArgumentException("Compute program " + name
                            + " must declare workGroups with three components");
                }
                for (int index = 0; index < values.length; index++) {
                    workGroups[index] = parseInteger(values[index].trim());
                }
            }
            Matcher relative = WORK_GROUPS_RENDER.matcher(cleaned);
            if (relative.find()) {
                String[] values = relative.group(1).split(",", -1);
                if (values.length != 2) {
                    throw new IllegalArgumentException("Compute program " + name
                            + " must declare workGroupsRender with two components");
                }
                for (int index = 0; index < values.length; index++) {
                    workGroupsScale[index] = parseFloat(values[index].trim());
                }
            }
            programs.add(new ShaderPackComputeProgram(name, path, properties.programEnabled(name),
                    workGroups[0], workGroups[1], workGroups[2],
                    workGroupsScale[0], workGroupsScale[1]));
        }
        return programs;
    }

    public enum DimensionScope {
        OVERWORLD("minecraft:overworld", "world0"),
        NETHER("minecraft:the_nether", "world-1"),
        END("minecraft:the_end", "world1");

        private final String dimensionId;
        private final String directoryName;

        DimensionScope(String dimensionId, String directoryName) {
            this.dimensionId = dimensionId;
            this.directoryName = directoryName;
        }

        public String dimensionId() {
            return dimensionId;
        }

        public String directoryName() {
            return directoryName;
        }

        /** Maps a Minecraft dimension id to its Iris directory, or empty for null/custom dimensions. */
        public static Optional<DimensionScope> fromDimensionId(String dimensionId) {
            for (DimensionScope scope : values()) {
                if (scope.dimensionId.equals(dimensionId)) {
                    return Optional.of(scope);
                }
            }
            return Optional.empty();
        }
    }

    public final class View {
        private final DimensionScope dimensionScope;
        private final List<ShaderPackProgram> programs;
        private final List<ShaderPackComputeProgram> computePrograms;

        private View(DimensionScope dimensionScope, List<ShaderPackProgram> programs,
                     List<ShaderPackComputeProgram> computePrograms) {
            this.dimensionScope = dimensionScope;
            this.programs = List.copyOf(programs);
            this.computePrograms = List.copyOf(computePrograms);
        }

        public Optional<DimensionScope> dimensionScope() {
            return Optional.ofNullable(dimensionScope);
        }

        public List<ShaderPackProgram> programs() {
            return programs;
        }

        public List<ShaderPackComputeProgram> computePrograms() {
            return computePrograms;
        }

        public ShaderPackProgram program(String name) {
            for (ShaderPackProgram program : programs) {
                if (program.name().equals(name)) {
                    return program;
                }
            }
            return null;
        }

        public boolean isPathEnabled(String path) {
            ensureOpen();
            for (ShaderPackProgram program : programs) {
                if (program.vertexPath().equals(path) || program.fragmentPath().equals(path)) {
                    return program.enabled();
                }
            }
            for (ShaderPackComputeProgram program : computePrograms) {
                if (program.sourcePath().equals(path)) {
                    return program.enabled();
                }
            }
            return true;
        }

        public boolean contains(String path) {
            ensureOpen();
            return source.contains(path);
        }

        /** Maps a direct shader-root resource to its dimension override when that file exists. */
        public String resolveResourcePath(String rootPath) {
            ensureOpen();
            Objects.requireNonNull(rootPath, "rootPath");
            if (dimensionScope == null) {
                return rootPath;
            }
            String prefix = source.shaderRoot() + "/";
            if (!rootPath.startsWith(prefix)) {
                return rootPath;
            }
            String relative = rootPath.substring(prefix.length());
            if (relative.isEmpty() || relative.indexOf('/') >= 0
                    || relative.indexOf('\\') >= 0 || relative.indexOf('\0') >= 0) {
                return rootPath;
            }
            String dimensionPath = prefix + dimensionScope.directoryName() + "/" + relative;
            return source.contains(dimensionPath) ? dimensionPath : rootPath;
        }

        public String read(String path) throws IOException {
            ensureOpen();
            return ShaderPack.this.read(resolveResourcePath(path));
        }

        public String readRaw(String path) throws IOException {
            ensureOpen();
            return ShaderPack.this.readRaw(resolveResourcePath(path));
        }

        public String preprocessSource(String source, String path) throws IOException {
            ensureOpen();
            return ShaderPack.this.preprocessSource(source, path);
        }

        public String resolveInclude(String includingPath, String includePath, boolean relative) throws IOException {
            ensureOpen();
            return ShaderPack.this.resolveInclude(includingPath, includePath, relative);
        }
    }

    private static int compareProgramNames(String left, String right) {
        int leftSuffix = computeSuffixStart(left);
        int rightSuffix = computeSuffixStart(right);
        String leftBase = leftSuffix < 0 ? left : left.substring(0, leftSuffix);
        String rightBase = rightSuffix < 0 ? right : right.substring(0, rightSuffix);
        int baseComparison = compareBaseNames(leftBase, rightBase);
        if (baseComparison != 0) {
            return baseComparison;
        }
        if (leftSuffix >= 0 && rightSuffix >= 0) {
            return Character.compare(left.charAt(left.length() - 1), right.charAt(right.length() - 1));
        }
        if (leftSuffix >= 0) {
            return 1;
        }
        if (rightSuffix >= 0) {
            return -1;
        }
        return 0;
    }

    private static int compareBaseNames(String left, String right) {
        int leftNumber = trailingNumberStart(left);
        int rightNumber = trailingNumberStart(right);
        if (leftNumber >= 0 && rightNumber >= 0
                && left.substring(0, leftNumber).equals(right.substring(0, rightNumber))) {
            String leftDigits = trimLeadingZeros(left.substring(leftNumber));
            String rightDigits = trimLeadingZeros(right.substring(rightNumber));
            int lengthComparison = Integer.compare(leftDigits.length(), rightDigits.length());
            if (lengthComparison != 0) {
                return lengthComparison;
            }
            int digitComparison = leftDigits.compareTo(rightDigits);
            if (digitComparison != 0) {
                return digitComparison;
            }
        }
        if (leftNumber >= 0 && rightNumber < 0
                && left.substring(0, leftNumber).equals(right)) {
            return 1;
        }
        if (rightNumber >= 0 && leftNumber < 0
                && right.substring(0, rightNumber).equals(left)) {
            return -1;
        }
        return left.compareTo(right);
    }

    private static int trailingNumberStart(String value) {
        int index = value.length();
        while (index > 0 && Character.isDigit(value.charAt(index - 1))) {
            index--;
        }
        return index == value.length() ? -1 : index;
    }

    private static int computeSuffixStart(String value) {
        int suffix = value.length() - 2;
        return suffix >= 0 && value.charAt(suffix) == '_'
                && value.charAt(value.length() - 1) >= 'a'
                && value.charAt(value.length() - 1) <= 'z' ? suffix : -1;
    }

    private static String trimLeadingZeros(String value) {
        int index = 0;
        while (index < value.length() - 1 && value.charAt(index) == '0') {
            index++;
        }
        return value.substring(index);
    }

    private static int parseInteger(String value) {
        String normalized = value.replaceFirst("[uUlL]+$", "");
        try {
            return Integer.parseInt(normalized);
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("Invalid compute work group component: " + value, failure);
        }
    }

    private static float parseFloat(String value) {
        String normalized = value.replaceFirst("[fFdD]+$", "");
        try {
            return Float.parseFloat(normalized);
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("Invalid compute work group scale: " + value, failure);
        }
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
        String cleaned = stripComments(source);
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

    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("(?m)//.*$", "");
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
