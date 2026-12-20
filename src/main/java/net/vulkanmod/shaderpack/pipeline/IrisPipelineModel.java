package net.vulkanmod.shaderpack.pipeline;

import net.vulkanmod.shaderpack.ShaderPack;
import net.vulkanmod.shaderpack.ShaderPackProgram;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IrisPipelineModel {
    private static final List<String> LEGACY_COLOR_BUFFERS = List.of(
            "gcolor", "gdepth", "gnormal", "composite", "gaux1", "gaux2", "gaux3", "gaux4");
    private static final Pattern BUFFER_OPTION = Pattern.compile(
            "^(colortex|depthtex|shadowtex|shadowcolor)(\\d+)(Format|Clear|ClearColor|MipmapEnabled)$");
    private static final Pattern BUFFER_SIZE = Pattern.compile(
            "^size\\.buffer\\.([A-Za-z_]\\w*)(?:\\.(width|height))?$");
    private static final Pattern DRAW_BUFFER_DIRECTIVE = Pattern.compile(
            "/\\*\\s*(DRAWBUFFERS|RENDERTARGETS)\\s*:\\s*([^*]*?)\\s*\\*/");
    private static final Pattern BUFFER_REFERENCE = Pattern.compile(
            "\\b(?:(?:colortex|depthtex|shadowtex|shadowcolor)\\d+|gcolor|gdepth|gnormal|composite|gaux[1-4])\\b");

    private final List<IrisPass> passes;
    private final List<ShaderPackComputeProgram> setupPrograms;
    private final Map<IrisProgramId, IrisGraphicsProgram> graphicsPrograms;
    private final Map<String, IrisBufferSpec> buffers;
    private final Set<String> usedBuffers;
    private final ShaderPack.View shaderPackView;

    private IrisPipelineModel(List<IrisPass> passes, List<ShaderPackComputeProgram> setupPrograms,
                              Map<IrisProgramId, IrisGraphicsProgram> graphicsPrograms,
                              Map<String, IrisBufferSpec> buffers, Set<String> usedBuffers,
                              ShaderPack.View shaderPackView) {
        this.passes = List.copyOf(passes);
        this.setupPrograms = List.copyOf(setupPrograms);
        this.graphicsPrograms = Collections.unmodifiableMap(new EnumMap<>(graphicsPrograms));
        this.buffers = Collections.unmodifiableMap(new LinkedHashMap<>(buffers));
        this.usedBuffers = Set.copyOf(usedBuffers);
        this.shaderPackView = Objects.requireNonNull(shaderPackView, "shaderPackView");
    }

    public static IrisPipelineModel load(ShaderPack pack) {
        return load(pack, null);
    }

    /** Loads root programs overlaid with the selected Iris dimension; null preserves root-only loading. */
    public static IrisPipelineModel load(ShaderPack pack, ShaderPack.DimensionScope dimensionScope) {
        Objects.requireNonNull(pack, "pack");
        ShaderPack.View view;
        try {
            view = pack.view(dimensionScope);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to select shaderpack dimension " + dimensionScope, failure);
        }
        Map<String, ShaderPackProgram> programs = new LinkedHashMap<>();
        view.programs().forEach(program -> programs.put(program.name(), program));
        Map<String, ShaderPackComputeProgram> computes = new LinkedHashMap<>();
        view.computePrograms().forEach(program -> computes.put(program.name(), program));

        Map<String, IrisGraphicsProgram> graphicsByName = new LinkedHashMap<>();
        Map<IrisProgramId, IrisGraphicsProgram> resolved = new EnumMap<>(IrisProgramId.class);
        for (IrisProgramId id : IrisProgramId.values()) {
            IrisProgramId current = id;
            while (current != null) {
                IrisGraphicsProgram graphics = resolveDirect(programs, graphicsByName, view, current.sourceName());
                if (graphics != null) {
                    resolved.put(id, graphics);
                    break;
                }
                current = current.fallback();
            }
        }

        List<IrisPass> passes = new ArrayList<>();
        addNumericPasses(passes, programs, computes, graphicsByName, view, "begin", false);
        addSinglePass(passes, programs, computes, graphicsByName, view, "shadow", true, false);
        addNumericPasses(passes, programs, computes, graphicsByName, view, "shadowcomp", true);
        addNumericPasses(passes, programs, computes, graphicsByName, view, "prepare", false);
        addNumericPasses(passes, programs, computes, graphicsByName, view, "deferred", false);
        addNumericPasses(passes, programs, computes, graphicsByName, view, "composite", false);
        addSinglePass(passes, programs, computes, graphicsByName, view, "final", false, true);

        List<ShaderPackComputeProgram> setupPrograms = new ArrayList<>();
        for (int index = 0; ; index++) {
            String name = index == 0 ? "setup" : "setup" + index;
            List<ShaderPackComputeProgram> compute = computeSlot(name, computes);
            if (compute.isEmpty()) {
                break;
            }
            compute.stream().filter(ShaderPackComputeProgram::enabled).forEach(setupPrograms::add);
        }
        Map<String, IrisBufferSpec> buffers = loadBuffers(pack);
        Set<String> usedBuffers = collectUsedBuffers(view, resolved, passes, setupPrograms, buffers);
        return new IrisPipelineModel(passes, setupPrograms, resolved, buffers, usedBuffers, view);
    }

    public List<IrisPass> passes() {
        return passes;
    }

    public List<ShaderPackComputeProgram> setupPrograms() {
        return setupPrograms;
    }

    public Optional<IrisGraphicsProgram> resolveGraphics(IrisProgramId id) {
        return Optional.ofNullable(graphicsPrograms.get(Objects.requireNonNull(id, "id")));
    }

    public IrisBufferSpec buffer(String name) {
        return buffers.get(Objects.requireNonNull(name, "name"));
    }

    public Map<String, IrisBufferSpec> buffers() {
        return buffers;
    }

    /** Buffers referenced by programs or pass outputs; callers should avoid allocating the full baseline set. */
    public Set<String> usedBufferNames() {
        return usedBuffers;
    }

    /** Resource view matching the ProgramSet selection used to build this model. */
    public ShaderPack.View shaderPackView() {
        return shaderPackView;
    }

    private static IrisGraphicsProgram resolveDirect(Map<String, ShaderPackProgram> programs,
                                                     Map<String, IrisGraphicsProgram> graphicsByName,
                                                      ShaderPack.View view, String name) {
        ShaderPackProgram program = programs.get(name);
        if (program == null || !program.enabled()) {
            return null;
        }
        IrisGraphicsProgram existing = graphicsByName.get(name);
        if (existing != null) {
            return existing;
        }
        List<Integer> drawBuffers;
        try {
            drawBuffers = parseDrawBuffers(view.readRaw(program.fragmentPath()));
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to read fragment shader " + program.fragmentPath(), failure);
        }
        IrisGraphicsProgram graphics = new IrisGraphicsProgram(program, drawBuffers);
        graphicsByName.put(name, graphics);
        return graphics;
    }

    private static void addNumericPasses(List<IrisPass> passes, Map<String, ShaderPackProgram> programs,
                                         Map<String, ShaderPackComputeProgram> computes,
                                          Map<String, IrisGraphicsProgram> graphicsByName, ShaderPack.View view,
                                          String baseName, boolean shadow) {
        for (int index = 0; ; index++) {
            String name = index == 0 ? baseName : baseName + index;
            ShaderPackProgram program = programs.get(name);
            List<ShaderPackComputeProgram> compute = computeSlot(name, computes);
            if (program == null && compute.isEmpty()) {
                break;
            }
            addPass(passes, graphicsByName, view, name, program, compute, shadow, false);
        }
    }

    private static void addSinglePass(List<IrisPass> passes, Map<String, ShaderPackProgram> programs,
                                      Map<String, ShaderPackComputeProgram> computes,
                                       Map<String, IrisGraphicsProgram> graphicsByName, ShaderPack.View view,
                                      String name, boolean shadow, boolean finalPass) {
        addPass(passes, graphicsByName, view, name, programs.get(name), computeSlot(name, computes),
                shadow, finalPass);
    }

    private static void addPass(List<IrisPass> passes, Map<String, IrisGraphicsProgram> graphicsByName,
                                ShaderPack.View view, String name, ShaderPackProgram program,
                                List<ShaderPackComputeProgram> compute, boolean shadow, boolean finalPass) {
        IrisGraphicsProgram graphics = program == null ? null : resolveDirect(
                Map.of(name, program), graphicsByName, view, name);
        List<ShaderPackComputeProgram> enabledCompute = compute.stream()
                .filter(ShaderPackComputeProgram::enabled)
                .toList();
        if (graphics == null && enabledCompute.isEmpty()) {
            return;
        }
        passes.add(new IrisPass(name, graphics, enabledCompute,
                graphics == null ? List.of() : graphics.drawBuffers(), shadow, finalPass));
    }

    private static List<ShaderPackComputeProgram> computeSlot(String name,
                                                               Map<String, ShaderPackComputeProgram> computes) {
        List<ShaderPackComputeProgram> result = new ArrayList<>();
        ShaderPackComputeProgram base = computes.get(name);
        if (base != null) {
            result.add(base);
        }
        for (char suffix = 'a'; suffix <= 'z'; suffix++) {
            ShaderPackComputeProgram compute = computes.get(name + "_" + suffix);
            if (compute == null) {
                break;
            }
            result.add(compute);
        }
        return result;
    }

    private static List<Integer> parseDrawBuffers(String fragmentSource) {
        Matcher matcher = DRAW_BUFFER_DIRECTIVE.matcher(fragmentSource);
        int selectedLocation = -1;
        String selectedType = null;
        String selectedValue = null;
        while (matcher.find()) {
            if (matcher.start() >= selectedLocation) {
                selectedLocation = matcher.start();
                selectedType = matcher.group(1);
                selectedValue = matcher.group(2).trim();
            }
        }
        if (selectedType == null) {
            return List.of(0);
        }
        if ("DRAWBUFFERS".equals(selectedType)) {
            String digits = selectedValue.replaceAll("\\s+", "");
            if (digits.isEmpty()) {
                throw new IllegalArgumentException("DRAWBUFFERS directive must not be empty");
            }
            List<Integer> result = new ArrayList<>(digits.length());
            for (int index = 0; index < digits.length(); index++) {
                char digit = digits.charAt(index);
                if (digit < '0' || digit > '9') {
                    throw new IllegalArgumentException("Invalid DRAWBUFFERS directive: " + selectedValue);
                }
                result.add(digit - '0');
            }
            return List.copyOf(result);
        }

        List<Integer> result = new ArrayList<>();
        for (String part : selectedValue.split(",", -1)) {
            String value = part.trim();
            if (value.isEmpty()) {
                throw new IllegalArgumentException("Invalid RENDERTARGETS directive: " + selectedValue);
            }
            try {
                int buffer = Integer.parseInt(value);
                if (buffer < 0) {
                    throw new NumberFormatException();
                }
                result.add(buffer);
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("Invalid RENDERTARGETS directive: " + selectedValue, failure);
            }
        }
        return List.copyOf(result);
    }

    private static Map<String, IrisBufferSpec> loadBuffers(ShaderPack pack) {
        Set<String> names = new LinkedHashSet<>();
        for (int index = 0; index < 16; index++) {
            names.add("colortex" + index);
        }
        for (int index = 0; index < 4; index++) {
            names.add("depthtex" + index);
            names.add("shadowtex" + index);
            names.add("shadowcolor" + index);
        }
        pack.options().keySet().forEach(key -> {
            Matcher matcher = BUFFER_OPTION.matcher(key);
            if (matcher.matches()) {
                names.add(matcher.group(1) + matcher.group(2));
            }
        });
        pack.properties().raw().keySet().forEach(key -> {
            Matcher matcher = BUFFER_SIZE.matcher(key);
            if (matcher.matches()) {
                names.add(canonicalBufferName(matcher.group(1)));
            }
        });

        Map<String, IrisBufferSpec> buffers = new LinkedHashMap<>();
        for (String name : names) {
            buffers.put(name, bufferSpec(pack, name));
        }
        return buffers;
    }

    private static Set<String> collectUsedBuffers(ShaderPack.View view,
                                                  Map<IrisProgramId, IrisGraphicsProgram> graphics,
                                                  List<IrisPass> passes,
                                                  List<ShaderPackComputeProgram> setup,
                                                  Map<String, IrisBufferSpec> buffers) {
        Set<String> used = new LinkedHashSet<>();
        used.add("colortex0");
        used.add("depthtex0");
        used.add("depthtex1");
        for (IrisGraphicsProgram program : graphics.values()) {
            String prefix = program.program().name().startsWith("shadow") ? "shadowcolor" : "colortex";
            program.drawBuffers().forEach(index -> used.add(prefix + index));
        }
        for (IrisPass pass : passes) {
            String prefix = pass.shadow() ? "shadowcolor" : "colortex";
            pass.drawBuffers().forEach(index -> used.add(prefix + index));
            if (pass.shadow()) {
                used.add("shadowtex0");
                used.add("shadowtex1");
                used.add("shadowcolor0");
            }
        }
        if (!setup.isEmpty()) {
            setup.forEach(program -> collectReferences(view, program.sourcePath(), used));
        }
        view.programs().forEach(program -> {
            collectReferences(view, program.vertexPath(), used);
            collectReferences(view, program.fragmentPath(), used);
        });
        view.computePrograms().forEach(program -> collectReferences(view, program.sourcePath(), used));
        used.retainAll(buffers.keySet());
        return used;
    }

    private static void collectReferences(ShaderPack.View view, String path, Set<String> used) {
        try {
            String source;
            try {
                source = view.read(path);
            } catch (IOException missingInclude) {
                // Directive discovery must still work for malformed packs; compilation will report the include later.
                source = view.readRaw(path);
            }
            Matcher matcher = BUFFER_REFERENCE.matcher(source);
            while (matcher.find()) used.add(canonicalBufferName(matcher.group()));
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to inspect Iris buffer references in " + path, failure);
        }
    }

    private static IrisBufferSpec bufferSpec(ShaderPack pack, String name) {
        Map<String, String> options = pack.options();
        IrisBufferFormat format = parseFormat(option(options, name, "Format"), defaultFormat(name));
        boolean clear = parseBoolean(option(options, name, "Clear"), true);
        float[] clearColor = option(options, name, "ClearColor") == null
                ? defaultClearColor(name)
                : parseClearColor(option(options, name, "ClearColor"));
        boolean mipmap = parseBoolean(option(options, name, "MipmapEnabled"), false);
        double[] scale = parseScale(pack.properties().raw(), name);
        return new IrisBufferSpec(name, format, scale[0], scale[1], clear, clearColor, mipmap);
    }

    private static String option(Map<String, String> options, String name, String suffix) {
        String value = options.get(name + suffix);
        if (value != null) {
            return value;
        }
        int alias = LEGACY_COLOR_BUFFERS.indexOf(name);
        if (alias < 0) {
            int index = colorBufferIndex(name);
            if (index >= 0 && index < LEGACY_COLOR_BUFFERS.size()) {
                return options.get(LEGACY_COLOR_BUFFERS.get(index) + suffix);
            }
            return null;
        }
        return null;
    }

    private static int colorBufferIndex(String name) {
        if (!name.startsWith("colortex")) {
            return -1;
        }
        try {
            return Integer.parseInt(name.substring("colortex".length()));
        } catch (NumberFormatException failure) {
            return -1;
        }
    }

    public static String canonicalBufferName(String name) {
        int alias = LEGACY_COLOR_BUFFERS.indexOf(name);
        return alias < 0 ? name : "colortex" + alias;
    }

    private static IrisBufferFormat defaultFormat(String name) {
        return name.startsWith("depthtex") || name.startsWith("shadowtex")
                ? IrisBufferFormat.DEPTH32F : IrisBufferFormat.RGBA8;
    }

    private static float[] defaultClearColor(String name) {
        if (name.startsWith("shadowcolor") || "colortex1".equals(name)) {
            return new float[]{1.0F, 1.0F, 1.0F, 1.0F};
        }
        if (name.startsWith("colortex")) {
            return "colortex0".equals(name) ? null : new float[]{0.0F, 0.0F, 0.0F, 0.0F};
        }
        return null;
    }

    private static IrisBufferFormat parseFormat(String value, IrisBufferFormat fallback) {
        if (value == null) {
            return fallback;
        }
        String format = unquote(value.trim()).toUpperCase(Locale.ROOT);
        if ("RGBA".equals(format)) {
            format = "RGBA8";
        }
        try {
            return IrisBufferFormat.valueOf(format);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Unsupported Iris buffer format: " + value, failure);
        }
    }

    private static boolean parseBoolean(String value, boolean fallback) {
        if (value == null) {
            return fallback;
        }
        String normalized = unquote(value.trim()).toLowerCase(Locale.ROOT);
        if ("true".equals(normalized) || "1".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized) || "0".equals(normalized)) {
            return false;
        }
        throw new IllegalArgumentException("Invalid boolean buffer option: " + value);
    }

    private static float[] parseClearColor(String value) {
        String normalized = value.trim();
        if (normalized.regionMatches(true, 0, "vec4", 0, 4)) {
            normalized = normalized.substring(4).trim();
        }
        if (normalized.startsWith("(") && normalized.endsWith(")")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        String[] parts = normalized.split(",", -1);
        if (parts.length < 1 || parts.length > 4) {
            throw new IllegalArgumentException("Invalid buffer clear color: " + value);
        }
        float[] color = new float[4];
        for (int index = 0; index < parts.length; index++) {
            color[index] = Float.parseFloat(stripNumericSuffix(parts[index].trim()));
        }
        if (parts.length == 1) {
            color[1] = color[2] = color[3] = color[0];
        } else if (parts.length == 2) {
            color[2] = color[0];
            color[3] = color[1];
        } else if (parts.length == 3) {
            color[3] = 1.0F;
        }
        return color;
    }

    private static double[] parseScale(Map<String, String> properties, String name) {
        String value = properties.get("size.buffer." + name);
        if (value == null) {
            int alias = colorBufferIndex(name);
            if (alias >= 0 && alias < LEGACY_COLOR_BUFFERS.size()) {
                value = properties.get("size.buffer." + LEGACY_COLOR_BUFFERS.get(alias));
            }
        }
        if (value != null) {
            String[] parts = value.trim().split("\\s+", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Expected width and height for size.buffer." + name + ": " + value);
            }
            return new double[]{parseDouble(parts[0]), parseDouble(parts[1])};
        }
        String width = properties.get("size.buffer." + name + ".width");
        String height = properties.get("size.buffer." + name + ".height");
        if (width == null && height == null) {
            return new double[]{1.0, 1.0};
        }
        return new double[]{width == null ? 1.0 : parseDimensionScale(width),
                height == null ? 1.0 : parseDimensionScale(height)};
    }

    private static double parseDimensionScale(String value) {
        String[] parts = value.trim().split("\\s+", -1);
        if (parts.length == 0 || parts[0].isBlank()) {
            throw new IllegalArgumentException("Invalid buffer scale: " + value);
        }
        // Iris accepts "<scale> <absolute-size>"; the runtime currently applies the scale to the window.
        return parseDouble(parts[0]);
    }

    private static double parseDouble(String value) {
        try {
            return Double.parseDouble(stripNumericSuffix(value));
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("Invalid buffer scale: " + value, failure);
        }
    }

    private static String stripNumericSuffix(String value) {
        if (value.length() > 1) {
            char last = value.charAt(value.length() - 1);
            if (last == 'f' || last == 'F' || last == 'd' || last == 'D') {
                return value.substring(0, value.length() - 1);
            }
        }
        return value;
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }
}
