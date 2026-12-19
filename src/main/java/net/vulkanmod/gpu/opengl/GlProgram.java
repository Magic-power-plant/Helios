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
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class GlProgram {
    private final int id;
    private final long context;
    private final List<Uniform> uniforms = new ArrayList<>();
    private final List<Sampler> samplers = new ArrayList<>();
    /** Storage binding point per declared block, or -1 if the linker dropped the block. */
    private final int[] storageBindings;
    private boolean closed;

    GlProgram(RenderPipeline pipeline, ShaderSources sources) {
        this.context = GlDeviceBackend.requireContext();
        if (!pipeline.storageBuffers().isEmpty() && !org.lwjgl.opengl.GL.getCapabilities().OpenGL43) {
            throw invalid(pipeline, "Storage buffers require OpenGL 4.3");
        }
        this.storageBindings = new int[pipeline.storageBuffers().size()];
        int vertex = compile(pipeline, GL20.GL_VERTEX_SHADER, withStorageVersion(pipeline, sources.vertex()));
        int fragment = 0;
        int program = 0;
        boolean success = false;
        try {
            fragment = compile(pipeline, GL20.GL_FRAGMENT_SHADER, withStorageVersion(pipeline, sources.fragment()));
            program = GL20.glCreateProgram();
            if (program == 0) {
                throw invalid(pipeline, "Could not create shader program");
            }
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
        GlDeviceBackend.requireContext();
        int shader = GL20.glCreateShader(stage);
        if (shader == 0) {
            throw invalid(pipeline, "Could not create shader object");
        }
        try {
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
                String reason = GL20.glGetShaderInfoLog(shader);
                throw invalid(pipeline, (stage == GL20.GL_VERTEX_SHADER ? "Vertex" : "Fragment") + " stage: " + reason);
            }
            return shader;
        } catch (RuntimeException | Error failure) {
            GL20.glDeleteShader(shader);
            throw failure;
        }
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

    void draw(Map<String, UniformValue> values, int[] textures, int[] samplers, int fallbackTexture,
              List<GpuBufferSlice> storageBuffers, Runnable commands) {
        this.checkOpen();
        boolean independentSamplers = org.lwjgl.opengl.GL.getCapabilities().OpenGL33;
        int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int[] previousTextures = new int[this.samplers.size()];
        int[] previousSamplers = independentSamplers ? new int[this.samplers.size()] : null;
        int[] previousStorage = this.storageBindings.length == 0 ? null : new int[this.storageBindings.length];
        int[] previousStorageOffsets = this.storageBindings.length == 0 ? null : new int[this.storageBindings.length];
        int[] previousStorageSizes = this.storageBindings.length == 0 ? null : new int[this.storageBindings.length];
        int previousStorageGeneric = 0;
        int savedTextures = 0;
        int savedSamplers = 0;
        boolean storageCaptured = false;
        try {
            for (int index = 0; index < this.samplers.size(); index++) {
                int unit = this.samplers.get(index).unit();
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                previousTextures[index] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                savedTextures++;
                if (independentSamplers) {
                    previousSamplers[index] = GL30.glGetIntegeri(org.lwjgl.opengl.GL33.GL_SAMPLER_BINDING, unit);
                    savedSamplers++;
                }
            }
            if (previousStorage != null) {
                previousStorageGeneric = GL11.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING);
                for (int index = 0; index < previousStorage.length; index++) {
                    previousStorage[index] = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, index);
                    previousStorageOffsets[index] = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_START, index);
                    previousStorageSizes[index] = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_SIZE, index);
                }
                storageCaptured = true;
            }
            GL20.glUseProgram(this.id);
            for (Uniform uniform : this.uniforms) {
                upload(uniform.location(), values.get(uniform.name()));
            }
            for (Sampler sampler : this.samplers) {
                int unit = sampler.unit();
                GL20.glUniform1i(sampler.location(), unit);
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                int texture = textures[unit];
                if (texture == 0) {
                    texture = sampler.numbered() ? RenderSystem.getShaderTexture(unit) : fallbackTexture;
                }
                GlStateManager._bindTexture(texture);
                if (independentSamplers) {
                    org.lwjgl.opengl.GL33.glBindSampler(unit, samplers[unit]);
                }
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
            if (storageCaptured) {
                for (int index = 0; index < previousStorage.length; index++) {
                    if (this.storageBindings[index] < 0) {
                        continue;
                    }
                    if (previousStorage[index] == 0) {
                        GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, index, 0);
                    } else if (previousStorageSizes[index] == 0) {
                        GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, index, previousStorage[index]);
                    } else {
                        GL30.glBindBufferRange(GL43.GL_SHADER_STORAGE_BUFFER, index, previousStorage[index],
                                previousStorageOffsets[index], previousStorageSizes[index]);
                    }
                }
                GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, previousStorageGeneric);
            }
            for (int index = 0; index < savedTextures; index++) {
                int unit = this.samplers.get(index).unit();
                GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                GlStateManager._bindTexture(previousTextures[index]);
                if (index < savedSamplers) {
                    org.lwjgl.opengl.GL33.glBindSampler(unit, previousSamplers[index]);
                }
            }
            GlStateManager._activeTexture(previousActive);
            GL20.glUseProgram(previousProgram);
        }
    }

    private void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException("OpenGL shader program is closed");
        }
        if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() != this.context) {
            throw new IllegalStateException("OpenGL shader program requires its creating context to be current");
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
        if (!this.closed) {
            this.closed = true;
            if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() == this.context) {
                GL20.glDeleteProgram(this.id);
            }
        }
    }

    private static IllegalArgumentException invalid(RenderPipeline pipeline, String reason) {
        return new IllegalArgumentException("OpenGL pipeline " + pipeline.location() + ": " + reason);
    }

    private record Uniform(String name, int location) {}
    private record Sampler(int location, int unit, boolean numbered) {}
}
