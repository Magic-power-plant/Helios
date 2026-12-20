package net.vulkanmod.gpu;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Loads custom GLSL from game resources. Shader inputs, outputs and uniforms use standalone declarations
 * of the form {@code in vec3 Position;} so VulkanMod can assign their locations. Includes are once per stage.
 */
public record ShaderSources(String vertex, String fragment, String geometry,
                            String tessellationControl, String tessellationEvaluation) {
    private static final Pattern IMPORT = Pattern.compile("#\\s*moj_import\\s+(?:<([^>]+)>|\"([^\"]+)\")\\s*");
    private static final Pattern DECLARATION = Pattern.compile(
            "(?:(layout\\s*\\([^)]*\\))\\s+)?(?:(flat|smooth|noperspective|centroid|sample|invariant)\\s+)*"
                    + "(in|out|uniform)\\s+(\\w+)\\s+(\\w+(?:\\s*\\[[^\\]]+\\])?)\\s*;");
    private static final Pattern INTERFACE = Pattern.compile(
            "(?:(?:layout\\s*\\([^)]*\\)|flat|smooth|noperspective|centroid|sample|invariant)\\s*)*(?:in|out|uniform)\\b.*");
    private static final Pattern STAGE_LAYOUT = Pattern.compile("layout\\s*\\([^)]*\\)\\s*(?:in|out)\\s*;");

    public ShaderSources(String vertex, String fragment) {
        this(vertex, fragment, null, null, null);
    }

    public static ShaderSources load(RenderPipeline pipeline) {
        return load(pipeline, Minecraft.getInstance().getResourceManager());
    }

    public static ShaderSources load(RenderPipeline pipeline, ResourceProvider resources) {
        String vertex = loadStage(resources, pipeline, Stage.VERTEX);
        String fragment = loadStage(resources, pipeline, Stage.FRAGMENT);
        String geometry = loadOptionalStage(resources, pipeline, Stage.GEOMETRY);
        String tessControl = loadOptionalStage(resources, pipeline, Stage.TESS_CONTROL);
        String tessEvaluation = loadOptionalStage(resources, pipeline, Stage.TESS_EVALUATION);
        if ((tessControl == null) != (tessEvaluation == null)) {
            throw invalid(pipeline.vertexShader(), "Tessellation control and evaluation stages must be provided together");
        }
        return new ShaderSources(vertex, fragment, geometry, tessControl, tessEvaluation);
    }

    /** Loads stages from the selected Iris ProgramSet, including dimension-specific overrides. */
    public static ShaderSources load(RenderPipeline pipeline, net.vulkanmod.shaderpack.ShaderPack.View view) {
        java.util.Objects.requireNonNull(view, "view");
        String vertex = loadViewStage(view, pipeline, Stage.VERTEX, false);
        String fragment = loadViewStage(view, pipeline, Stage.FRAGMENT, false);
        String geometry = loadViewStage(view, pipeline, Stage.GEOMETRY, true);
        String tessControl = loadViewStage(view, pipeline, Stage.TESS_CONTROL, true);
        String tessEvaluation = loadViewStage(view, pipeline, Stage.TESS_EVALUATION, true);
        if ((tessControl == null) != (tessEvaluation == null)) {
            throw invalid(pipeline.vertexShader(), "Tessellation control and evaluation stages must be provided together");
        }
        return new ShaderSources(vertex, fragment, geometry, tessControl, tessEvaluation);
    }

    public static String loadCompute(ComputePipeline pipeline) {
        return loadCompute(pipeline, Minecraft.getInstance().getResourceManager());
    }

    public static String loadCompute(ComputePipeline pipeline, ResourceProvider resources) {
        ResourceLocation shader = pipeline.shader();
        ResourceLocation path = ResourceLocation.fromNamespaceAndPath(shader.getNamespace(),
                "shaders/" + shader.getPath() + ".csh");
        try {
            return expand(resources, path, new HashSet<>());
        } catch (IOException exception) {
            throw new IllegalArgumentException("Cannot load compute shader " + path + " for pipeline " + pipeline.location(), exception);
        }
    }

    /** Loads a compute program from the selected Iris ProgramSet. */
    public static String loadCompute(ComputePipeline pipeline, net.vulkanmod.shaderpack.ShaderPack.View view) {
        java.util.Objects.requireNonNull(view, "view");
        ResourceLocation shader = pipeline.shader();
        ResourceLocation path = ResourceLocation.fromNamespaceAndPath(shader.getNamespace(),
                "shaders/" + shader.getPath() + ".csh");
        String resolved = view.resolveResourcePath(path.getPath());
        if (!view.contains(resolved)) {
            throw new IllegalArgumentException("Cannot load compute shader " + path + " for pipeline "
                    + pipeline.location());
        }
        try {
            return view.read(resolved);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Cannot load compute shader " + path + " for pipeline "
                    + pipeline.location(), exception);
        }
    }

    private static String loadViewStage(net.vulkanmod.shaderpack.ShaderPack.View view, RenderPipeline pipeline,
                                        Stage stage, boolean optional) {
        ResourceLocation shader = stage == Stage.VERTEX ? pipeline.vertexShader() : pipeline.fragmentShader();
        ResourceLocation path = stagePath(shader, stage);
        String resolved = view.resolveResourcePath(path.getPath());
        if (!view.contains(resolved)) {
            if (optional) return null;
            throw new IllegalArgumentException("Cannot load shader " + path + " for pipeline " + pipeline.location());
        }
        try {
            return normalizeStage(view.read(resolved), path, pipeline, stage);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Cannot load shader " + path + " for pipeline " + pipeline.location(), exception);
        }
    }

    private static String loadStage(ResourceProvider resources, RenderPipeline pipeline, Stage stage) {
        ResourceLocation shader = stage == Stage.VERTEX ? pipeline.vertexShader() : pipeline.fragmentShader();
        ResourceLocation path = stagePath(shader, stage);
        String source;
        try {
            source = expand(resources, path, new HashSet<>());
        } catch (IOException exception) {
            throw new IllegalArgumentException("Cannot load shader " + path + " for pipeline " + pipeline.location(), exception);
        }
        return normalizeStage(source, path, pipeline, stage);
    }

    private static String loadOptionalStage(ResourceProvider resources, RenderPipeline pipeline, Stage stage) {
        ResourceLocation path = stagePath(pipeline.vertexShader(), stage);
        try {
            return normalizeStage(expand(resources, path, new HashSet<>()), path, pipeline, stage);
        } catch (IOException exception) {
            // Only the stage's own read failure means it is absent; a missing include inside a present stage is fatal.
            if (exception.getMessage() != null && exception.getMessage().contains("Cannot read " + path)) return null;
            throw new IllegalArgumentException("Cannot load shader " + path + " for pipeline " + pipeline.location(), exception);
        }
    }

    private static ResourceLocation stagePath(ResourceLocation shader, Stage stage) {
        return ResourceLocation.fromNamespaceAndPath(shader.getNamespace(),
                "shaders/" + shader.getPath() + stage.extension);
    }

    private static String normalizeStage(String source, ResourceLocation path, RenderPipeline pipeline, Stage stage) {
        List<String> attributes = pipeline.vertexFormat().getElementAttributeNames();
        boolean vertex = stage == Stage.VERTEX;
        boolean fragment = stage == Stage.FRAGMENT;
        boolean iris = pipeline.location().getNamespace().equals("vulkanmod")
                && pipeline.location().getPath().startsWith("iris/");
        int input = 0;
        int fragmentOutputs = 0;
        StringBuilder normalized = new StringBuilder();
        for (String line : source.split("\\R")) {
            String declaration = line.strip();
            var match = DECLARATION.matcher(declaration);
            if (!match.matches()) {
                if (STAGE_LAYOUT.matcher(declaration).matches()) {
                    normalized.append(line).append('\n');
                    continue;
                }
                if (INTERFACE.matcher(declaration).matches()) {
                    throw invalid(path, "Unsupported GLSL declaration: " + declaration);
                }
                normalized.append(line).append('\n');
                continue;
            }
            String layout = match.group(1);
            String interpolation = match.group(2);
            String qualifier = match.group(3);
            String type = match.group(4);
            String name = match.group(5);
            if (vertex && qualifier.equals("in")) {
                if (!iris && (input >= attributes.size() || !name.equals(attributes.get(input)))) {
                    throw invalid(path, "Vertex input " + input + " is " + name + ", expected "
                            + (input < attributes.size() ? attributes.get(input) : "no further inputs"));
                }
                input++;
            }
            if (!vertex && qualifier.equals("out")) {
                fragmentOutputs++;
            }
            if (iris) {
                normalized.append(line).append('\n');
                continue;
            }
            if (layout != null) normalized.append(layout).append(' ');
            if (interpolation != null) normalized.append(interpolation).append(' ');
            normalized.append(qualifier).append(' ').append(type).append(' ').append(name).append(";\n");
        }
        if (!vertex && fragmentOutputs == 0) {
            throw invalid(path, "Missing fragment output declaration");
        }
        return normalized.toString();
    }

    private enum Stage {
        VERTEX(".vsh"), FRAGMENT(".fsh"), GEOMETRY(".gsh"), TESS_CONTROL(".tsc"), TESS_EVALUATION(".tes");
        private final String extension;
        Stage(String extension) { this.extension = extension; }
    }

    /** Loads a legacy or GPU API shader from the active resource packs, expanding imports once per stage. */
    public static String loadSource(ResourceProvider resources, ResourceLocation file) throws IOException {
        return expand(resources, file, new HashSet<>());
    }

    private static String expand(ResourceProvider resources, ResourceLocation file, Set<ResourceLocation> included) throws IOException {
        if (!included.add(file)) {
            return "";
        }
        String source;
        try {
            source = net.vulkanmod.shaderpack.ShaderPackManager.loadSource(resources, file);
        } catch (IOException exception) {
            throw new IOException("Cannot read " + file, exception);
        }
        source = net.vulkanmod.vulkan.shader.parser.GlslComments.strip(source);
        StringBuilder output = new StringBuilder();
        for (String line : source.split("\\R")) {
            var directive = IMPORT.matcher(line.strip());
            if (directive.matches()) {
                String parent = file.getPath().substring(0, file.getPath().lastIndexOf('/') + 1);
                boolean relative = directive.group(2) != null;
                String name = relative ? directive.group(2) : directive.group(1);
                ResourceLocation include;
                try {
                    include = net.minecraftforge.client.ForgeHooksClient.getShaderImportLocation(parent, relative, name);
                } catch (RuntimeException exception) {
                    throw new IOException("Invalid shader import in " + file + ": " + line, exception);
                }
                output.append(expand(resources, include, included));
            } else {
                output.append(line).append('\n');
            }
        }
        return output.toString();
    }

    private static IllegalArgumentException invalid(ResourceLocation shader, String reason) {
        return new IllegalArgumentException("Invalid custom shader " + shader + ": " + reason);
    }
}
