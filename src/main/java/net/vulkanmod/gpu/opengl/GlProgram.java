package net.vulkanmod.gpu.opengl;

import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuBufferSlice;
import net.vulkanmod.gpu.backend.StorageBlocks;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL43;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.ShaderSources;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.gpu.UniformValue;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class GlProgram {
    private final int id;
    private final List<Uniform> uniforms = new ArrayList<>();
    private final List<Sampler> samplers = new ArrayList<>();
    /** Storage binding point per declared block, or -1 if the linker dropped the block. */
    private final int[] storageBindings;

    GlProgram(RenderPipeline pipeline, ShaderSources sources) {
        int vertex = compile(pipeline, GL20.GL_VERTEX_SHADER, withStorageVersion(pipeline, sources.vertex()));
        this.storageBindings = new int[pipeline.storageBuffers().size()];
        int fragment = 0;
        int program = 0;
        boolean success = false;
        try {
            fragment = compile(pipeline, GL20.GL_FRAGMENT_SHADER, withStorageVersion(pipeline, sources.fragment()));
            program = GL20.glCreateProgram();
            GL20.glAttachShader(program, vertex);
            GL20.glAttachShader(program, fragment);
            var attributes = pipeline.vertexFormat().getElementAttributeNames();
            for (int index = 0; index < attributes.size(); index++) {
                GL20.glBindAttribLocation(program, index, attributes.get(index));
            }
            GL30.glBindFragDataLocation(program, 0, "fragColor");
            GL20.glLinkProgram(program);
            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                throw invalid(pipeline, GL20.glGetProgramInfoLog(program));
            }
            this.readUniforms(program, pipeline);
            this.bindStorageBlocks(program, pipeline);
            GL20.glDetachShader(program, vertex);
            GL20.glDetachShader(program, fragment);
            success = true;
        } finally {
            if (!success && program != 0) {
                GL20.glDeleteProgram(program);
            }
            GL20.glDeleteShader(vertex);
            if (fragment != 0) {
                GL20.glDeleteShader(fragment);
            }
        }
        this.id = program;
    }

    /**
     * Storage blocks (and their {@code readonly} qualifier) need GLSL 4.30: a pipeline that declares them is
     * compiled as {@code #version 430 core}, which accepts the same core-profile sources as 150.
     */
    private static String withStorageVersion(RenderPipeline pipeline, String source) {
        StorageBlocks.check(pipeline, source);
        if (pipeline.storageBuffers().isEmpty()) {
            return source;
        }
        var version = java.util.regex.Pattern.compile("(?m)^\\s*#version\\s+(\\d+).*$").matcher(source);
        if (!version.find()) {
            throw new IllegalArgumentException("Shader source has no #version directive");
        }
        if (Integer.parseInt(version.group(1)) >= 430) {
            return source;
        }
        return source.substring(0, version.start()) + "#version 430 core" + source.substring(version.end());
    }

    private void bindStorageBlocks(int program, RenderPipeline pipeline) {
        if (pipeline.storageBuffers().isEmpty()) {
            return;
        }
        int active = GL43.glGetProgramInterfacei(program, GL43.GL_SHADER_STORAGE_BLOCK, GL43.GL_ACTIVE_RESOURCES);
        for (int index = 0; index < active; index++) {
            String name = GL43.glGetProgramResourceName(program, GL43.GL_SHADER_STORAGE_BLOCK, index);
            if (!pipeline.storageBuffers().contains(name)) {
                throw invalid(pipeline, "Undeclared storage buffer '" + name + "'");
            }
        }
        for (int binding = 0; binding < this.storageBindings.length; binding++) {
            int block = GL43.glGetProgramResourceIndex(program, GL43.GL_SHADER_STORAGE_BLOCK, pipeline.storageBuffers().get(binding));
            if (block == GL31.GL_INVALID_INDEX) {
                this.storageBindings[binding] = -1;
                continue;
            }
            GL43.glShaderStorageBlockBinding(program, block, binding);
            this.storageBindings[binding] = binding;
        }
    }

    private static int compile(RenderPipeline pipeline, int stage, String source) {
        int shader = GL20.glCreateShader(stage);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String reason = GL20.glGetShaderInfoLog(shader);
            GL20.glDeleteShader(shader);
            throw invalid(pipeline, (stage == GL20.GL_VERTEX_SHADER ? "Vertex" : "Fragment") + " stage: " + reason);
        }
        return shader;
    }

    private void readUniforms(int program, RenderPipeline pipeline) {
        int count = GL20.glGetProgrami(program, GL20.GL_ACTIVE_UNIFORMS);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var size = stack.mallocInt(1);
            var type = stack.mallocInt(1);
            for (int index = 0; index < count; index++) {
                String name = GL20.glGetActiveUniform(program, index, size, type);
                int location = GL20.glGetUniformLocation(program, name);
                if (size.get(0) != 1 || location < 0) {
                    throw invalid(pipeline, "Unsupported active uniform '" + name + "'");
                }
                if (type.get(0) == GL20.GL_SAMPLER_2D) {
                    if (!pipeline.samplers().contains(name)) {
                        throw invalid(pipeline, "Undeclared sampler '" + name + "'");
                    }
                    this.samplers.add(new Sampler(location, pipeline.samplerSlot(name), RenderPipeline.numberedSamplerSlot(name) >= 0));
                } else {
                    UniformType declared = pipeline.uniforms().get(name);
                    if (declared == null || glType(declared) != type.get(0)) {
                        throw invalid(pipeline, "Missing or incompatible declaration for active uniform '" + name + "'");
                    }
                    this.uniforms.add(new Uniform(name, location));
                }
            }
        }
    }

    private static int glType(UniformType type) {
        return switch (type) {
            case FLOAT -> GL11.GL_FLOAT;
            case INT -> GL11.GL_INT;
            case VEC2 -> GL20.GL_FLOAT_VEC2;
            case VEC3 -> GL20.GL_FLOAT_VEC3;
            case VEC4 -> GL20.GL_FLOAT_VEC4;
            case MAT4 -> GL20.GL_FLOAT_MAT4;
        };
    }

    void draw(Map<String, UniformValue> values, int[] textures, int[] samplers, List<GpuBufferSlice> storageBuffers, Runnable commands) {
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int[] previousTextures = new int[this.samplers.size()];
        int[] previousSamplers = new int[this.samplers.size()];
        int boundTextures = 0;
        GL20.glUseProgram(this.id);
        try {
            for (Uniform uniform : this.uniforms) {
                upload(uniform.location(), values.get(uniform.name()));
            }
            for (Sampler sampler : this.samplers) {
                int unit = sampler.unit();
                GL20.glUniform1i(sampler.location(), unit);
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                previousTextures[boundTextures++] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                previousSamplers[boundTextures - 1] = GL11.glGetInteger(org.lwjgl.opengl.GL33.GL_SAMPLER_BINDING);
                int texture = textures[unit];
                GlStateManager._bindTexture(texture != 0 || !sampler.numbered() ? texture : RenderSystem.getShaderTexture(unit));
                org.lwjgl.opengl.GL33.glBindSampler(unit, samplers[unit]);
            }
            for (int index = 0; index < this.storageBindings.length; index++) {
                if (this.storageBindings[index] >= 0) {
                    GpuBufferSlice slice = storageBuffers.get(index);
                    GL30.glBindBufferRange(GL43.GL_SHADER_STORAGE_BUFFER, this.storageBindings[index],
                            ((GlBuffer) slice.buffer()).id, slice.offset(), slice.length());
                }
            }
            commands.run();
        } finally {
            // Vanilla never uses storage bindings; clear ours so no buffer stays referenced.
            for (int binding : this.storageBindings) {
                if (binding >= 0) {
                    GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, binding, 0);
                }
            }
            for (int index = 0; index < boundTextures; index++) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + this.samplers.get(index).unit());
                GlStateManager._bindTexture(previousTextures[index]);
                org.lwjgl.opengl.GL33.glBindSampler(this.samplers.get(index).unit(), previousSamplers[index]);
            }
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GL20.glUseProgram(previousProgram);
        }
    }

    private static void upload(int location, UniformValue value) {
        switch (value.type()) {
            case FLOAT -> GL20.glUniform1f(location, value.component(0));
            case INT -> GL20.glUniform1i(location, value.integer());
            case VEC2 -> GL20.glUniform2f(location, value.component(0), value.component(1));
            case VEC3 -> GL20.glUniform3f(location, value.component(0), value.component(1), value.component(2));
            case VEC4 -> GL20.glUniform4f(location, value.component(0), value.component(1), value.component(2), value.component(3));
            case MAT4 -> {
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    var matrix = stack.malloc(16 * Float.BYTES);
                    value.writeTo(matrix);
                    GL20.glUniformMatrix4fv(location, false, matrix.asFloatBuffer());
                }
            }
        }
    }

    void close() {
        GL20.glDeleteProgram(this.id);
    }

    private static IllegalArgumentException invalid(RenderPipeline pipeline, String reason) {
        return new IllegalArgumentException("OpenGL pipeline " + pipeline.location() + ": " + reason);
    }

    private record Uniform(String name, int location) {}
    private record Sampler(int location, int unit, boolean numbered) {}
}
