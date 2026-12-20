package net.vulkanmod.render.shaderpack;

import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.ShaderSources;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.shaderpack.pipeline.IrisShaderReflection;
import net.vulkanmod.shaderpack.pipeline.ShaderPackComputeProgram;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Builds backend-neutral compute pipeline descriptions from an Iris compute program. */
public final class IrisComputePipelineFactory {
    private static final Pattern STORAGE_IMAGE = Pattern.compile(
            "(?m)^\\s*layout\\s*\\([^)]*\\)\\s*uniform\\s+image2D\\s+([A-Za-z_]\\w*)\\s*;\\s*$");

    private IrisComputePipelineFactory() {
    }

    public static ComputePipeline create(ShaderPackComputeProgram program) {
        return create(program, null);
    }

    public static ComputePipeline create(ShaderPackComputeProgram program,
                                         net.vulkanmod.shaderpack.ShaderPack.View view) {
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath("vulkanmod", "iris/compute/" + program.name());
        ResourceLocation shader = ResourceLocation.fromNamespaceAndPath("minecraft", program.name());
        ComputePipeline shell = new ComputePipeline(location, shader, java.util.Map.of(), Set.of(),
                java.util.List.of(), Set.of());
        String source = view == null ? ShaderSources.loadCompute(shell) : ShaderSources.loadCompute(shell, view);
        IrisShaderReflection.Reflection reflection = IrisShaderReflection.reflect(source, "");
        Set<String> storageImages = new HashSet<>();
        Matcher images = STORAGE_IMAGE.matcher(source);
        while (images.find()) storageImages.add(images.group(1));

        ComputePipeline.Builder builder = ComputePipeline.builder(location).withShader(shader);
        reflection.uniforms().forEach((name, type) -> {
            int length = reflection.uniformArrayLengths().getOrDefault(name, 1);
            if (length > 1) builder.withUniformArray(name, uniformType(type), length);
            else builder.withUniform(name, uniformType(type));
        });
        reflection.samplers().forEach(name -> builder.withSampler(name,
                reflection.samplerTypes().get(name), reflection.samplerArrayLengths().getOrDefault(name, 1)));
        reflection.storageBuffers().forEach(builder::withStorageBuffer);
        storageImages.forEach(builder::withStorageImage);
        return builder.build();
    }

    private static UniformType uniformType(String type) {
        return switch (type) {
            case "float" -> UniformType.FLOAT;
            case "int", "bool" -> UniformType.INT;
            case "vec2" -> UniformType.VEC2;
            case "vec3" -> UniformType.VEC3;
            case "vec4" -> UniformType.VEC4;
            case "mat4" -> UniformType.MAT4;
            default -> throw new IllegalArgumentException("Unsupported Iris compute uniform type " + type);
        };
    }
}
