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
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GL40;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class GlProgram {
    private final int id;
    private final long context;
    private final List<Uniform> uniforms = new ArrayList<>();
    private final List<Sampler> samplers = new ArrayList<>();
    private final int compareSampler;
    /** Storage binding point per declared block, or -1 if the linker dropped the block. */
    private final int[] storageBindings;
    private boolean closed;

    GlProgram(RenderPipeline pipeline, ShaderSources sources) {
        this.context = GlDeviceBackend.requireContext();
        this.compareSampler = org.lwjgl.opengl.GL.getCapabilities().OpenGL33 ? GL33.glGenSamplers() : 0;
        if (this.compareSampler != 0) {
            GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_COMPARE_MODE, GL33.GL_COMPARE_REF_TO_TEXTURE);
            GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_COMPARE_FUNC, GL11.GL_LEQUAL);
        }
        if (!pipeline.storageBuffers().isEmpty() && !org.lwjgl.opengl.GL.getCapabilities().OpenGL43) {
            throw invalid(pipeline, "Storage buffers require OpenGL 4.3");
        }
        this.storageBindings = new int[pipeline.storageBuffers().size()];
        int vertex = compile(pipeline, GL20.GL_VERTEX_SHADER, withStorageVersion(pipeline, sources.vertex()));
        int fragment = 0;
        int geometry = 0;
        int tessControl = 0;
        int tessEvaluation = 0;
        int program = 0;
        boolean success = false;
        try {
            fragment = compile(pipeline, GL20.GL_FRAGMENT_SHADER, withStorageVersion(pipeline, sources.fragment()));
            if (sources.geometry() != null) {
                if (!org.lwjgl.opengl.GL.getCapabilities().OpenGL41) throw invalid(pipeline, "Geometry shaders require OpenGL 4.1");
                geometry = compile(pipeline, GL40.GL_GEOMETRY_SHADER, withStageVersion(pipeline, sources.geometry(), 400));
            }
            if (sources.tessellationControl() != null) {
                if (!org.lwjgl.opengl.GL.getCapabilities().OpenGL40) throw invalid(pipeline, "Tessellation shaders require OpenGL 4.0");
                tessControl = compile(pipeline, GL40.GL_TESS_CONTROL_SHADER,
                        withStageVersion(pipeline, sources.tessellationControl(), 400));
                tessEvaluation = compile(pipeline, GL40.GL_TESS_EVALUATION_SHADER,
                        withStageVersion(pipeline, sources.tessellationEvaluation(), 400));
            }
            program = GL20.glCreateProgram();
            if (program == 0) {
                throw invalid(pipeline, "Could not create shader program");
            }
            GL20.glAttachShader(program, vertex);
            GL20.glAttachShader(program, fragment);
            if (geometry != 0) GL20.glAttachShader(program, geometry);
            if (tessControl != 0) GL20.glAttachShader(program, tessControl);
            if (tessEvaluation != 0) GL20.glAttachShader(program, tessEvaluation);
            var attributes = pipeline.vertexFormat().getElementAttributeNames();
            for (int index = 0; index < attributes.size(); index++) {
                GL20.glBindAttribLocation(program, index, attributes.get(index));
            }
            GL20.glLinkProgram(program);
            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                throw invalid(pipeline, GL20.glGetProgramInfoLog(program));
            }
            this.readUniforms(program, pipeline);
            this.bindStorageBlocks(program, pipeline);
            GL20.glDetachShader(program, vertex);
            GL20.glDetachShader(program, fragment);
            if (geometry != 0) GL20.glDetachShader(program, geometry);
            if (tessControl != 0) GL20.glDetachShader(program, tessControl);
            if (tessEvaluation != 0) GL20.glDetachShader(program, tessEvaluation);
            success = true;
        } finally {
            if (!success && program != 0) {
                GL20.glDeleteProgram(program);
            }
            GL20.glDeleteShader(vertex);
            if (fragment != 0) {
                GL20.glDeleteShader(fragment);
            }
            if (geometry != 0) GL20.glDeleteShader(geometry);
            if (tessControl != 0) GL20.glDeleteShader(tessControl);
            if (tessEvaluation != 0) GL20.glDeleteShader(tessEvaluation);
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

    private static String withStageVersion(RenderPipeline pipeline, String source, int minimum) {
        var version = java.util.regex.Pattern.compile("(?m)^\\s*#version\\s+(\\d+).*$").matcher(source);
        if (!version.find()) throw invalid(pipeline, "Shader source has no #version directive");
        if (Integer.parseInt(version.group(1)) >= minimum) return source;
        return source.substring(0, version.start()) + "#version " + minimum + " core" + source.substring(version.end());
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
                String label = stage == GL20.GL_VERTEX_SHADER ? "Vertex" : stage == GL20.GL_FRAGMENT_SHADER ? "Fragment"
                        : stage == GL40.GL_GEOMETRY_SHADER ? "Geometry"
                        : stage == GL40.GL_TESS_CONTROL_SHADER ? "Tessellation control" : "Tessellation evaluation";
                throw invalid(pipeline, label + " stage: " + reason);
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
                String baseName = name.replaceAll("\\[0+\\]$", "");
                int location = GL20.glGetUniformLocation(program, name);
                if (size.get(0) <= 0 || location < 0) {
                    throw invalid(pipeline, "Unsupported active uniform '" + name + "'");
                }
                if (isSamplerType(type.get(0))) {
                    if (!pipeline.samplers().contains(baseName) && !pipeline.samplerArrayLengths().containsKey(baseName)) {
                        throw invalid(pipeline, "Undeclared sampler '" + baseName + "'");
                    }
                    if (pipeline.samplerArrayLengths().getOrDefault(baseName, 1) != size.get(0)) {
                        throw invalid(pipeline, "Incompatible sampler array length for '" + baseName + "'");
                    }
                    this.samplers.add(new Sampler(location, pipeline.samplerSlot(baseName), size.get(0), baseName,
                            type.get(0) == GL30.GL_SAMPLER_2D_SHADOW || type.get(0) == 0x8DC4,
                            net.vulkanmod.gpu.VanillaShaders.vanillaSamplerSlot(baseName)));
                } else {
                    UniformType declared = pipeline.uniformType(baseName);
                    if (declared == null || !matchesGlType(declared, type.get(0))) {
                        throw invalid(pipeline, "Missing or incompatible declaration for active uniform '" + name + "'");
                    }
                    if (pipeline.uniformArrayLength(baseName) != size.get(0)) {
                        throw invalid(pipeline, "Incompatible uniform array length for '" + baseName + "'");
                    }
                    this.uniforms.add(new Uniform(baseName, location, declared, size.get(0)));
                }
            }
        }
    }

    private static boolean isSamplerType(int type) {
        return type == GL20.GL_SAMPLER_2D || type == GL30.GL_SAMPLER_2D_SHADOW
                || type == 0x8DC1 || type == 0x8DC4;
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

    private static boolean matchesGlType(UniformType declared, int actual) {
        return glType(declared) == actual || declared == UniformType.INT && actual == GL20.GL_BOOL;
    }

    void draw(Map<String, UniformValue> values, int[] textures, int[] samplers, int fallbackTexture,
              List<GpuBufferSlice> storageBuffers, Runnable commands) {
        this.checkOpen();
        boolean independentSamplers = org.lwjgl.opengl.GL.getCapabilities().OpenGL33;
        int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int samplerUnits = this.samplers.stream().mapToInt(sampler -> sampler.length()).sum();
        int[] previousTextures = new int[samplerUnits];
        int[] previousSamplers = independentSamplers ? new int[samplerUnits] : null;
        int[] previousStorage = this.storageBindings.length == 0 ? null : new int[this.storageBindings.length];
        int[] previousStorageOffsets = this.storageBindings.length == 0 ? null : new int[this.storageBindings.length];
        int[] previousStorageSizes = this.storageBindings.length == 0 ? null : new int[this.storageBindings.length];
        int previousStorageGeneric = 0;
        int savedTextures = 0;
        int savedSamplers = 0;
        boolean storageCaptured = false;
        try {
            int savedUnit = 0;
            for (Sampler sampler : this.samplers) {
                for (int element = 0; element < sampler.length(); element++) {
                    int unit = sampler.unit() + element;
                    GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                    previousTextures[savedUnit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                    savedUnit++;
                    savedTextures++;
                    if (independentSamplers) {
                        previousSamplers[savedUnit - 1] = GL30.glGetIntegeri(GL33.GL_SAMPLER_BINDING, unit);
                        savedSamplers++;
                    }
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
            for (Uniform uniform : this.uniforms) upload(uniform, values);
            for (Sampler sampler : this.samplers) {
                uploadSampler(sampler);
                for (int element = 0; element < sampler.length(); element++) {
                    int unit = sampler.unit() + element;
                    GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                    int texture = textures[unit];
                    if (texture == 0) {
                        texture = sampler.vanillaSlot() >= 0
                                ? RenderSystem.getShaderTexture(sampler.vanillaSlot()) : fallbackTexture;
                    }
                    GlStateManager._bindTexture(texture);
                    if (independentSamplers) {
                        GL33.glBindSampler(unit, sampler.shadow() && this.compareSampler != 0
                                ? this.compareSampler : samplers[unit]);
                    }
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
            int restoredUnit = 0;
            for (Sampler sampler : this.samplers) {
                for (int element = 0; element < sampler.length(); element++) {
                    int unit = sampler.unit() + element;
                    GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                    GlStateManager._bindTexture(previousTextures[restoredUnit]);
                    if (restoredUnit < savedSamplers) GL33.glBindSampler(unit, previousSamplers[restoredUnit]);
                    restoredUnit++;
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

    private static void upload(Uniform uniform, Map<String, UniformValue> values) {
        if (uniform.length() == 1) {
            upload(uniform.location(), values.get(uniform.name()));
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int components = switch (uniform.type()) {
                case FLOAT, INT -> 1;
                case VEC2 -> 2;
                case VEC3 -> 3;
                case VEC4 -> 4;
                case MAT4 -> 16;
            };
            if (uniform.type() == UniformType.INT) {
                var data = stack.mallocInt(uniform.length());
                for (int index = 0; index < uniform.length(); index++) {
                    data.put(index, values.get(RenderPipeline.uniformElementName(uniform.name(), index)).integer());
                }
                GL20.glUniform1iv(uniform.location(), data);
                return;
            }
            var data = stack.mallocFloat(uniform.length() * components);
            for (int index = 0; index < uniform.length(); index++) {
                UniformValue value = values.get(RenderPipeline.uniformElementName(uniform.name(), index));
                for (int component = 0; component < components; component++) {
                    data.put(index * components + component, value.component(component));
                }
            }
            switch (uniform.type()) {
                case FLOAT -> GL20.glUniform1fv(uniform.location(), data);
                case VEC2 -> GL20.glUniform2fv(uniform.location(), data);
                case VEC3 -> GL20.glUniform3fv(uniform.location(), data);
                case VEC4 -> GL20.glUniform4fv(uniform.location(), data);
                case MAT4 -> GL20.glUniformMatrix4fv(uniform.location(), false, data);
                case INT -> throw new AssertionError();
            }
        }
    }

    private static void uploadSampler(Sampler sampler) {
        if (sampler.length() == 1) {
            GL20.glUniform1i(sampler.location(), sampler.unit());
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var units = stack.mallocInt(sampler.length());
            for (int index = 0; index < sampler.length(); index++) units.put(index, sampler.unit() + index);
            GL20.glUniform1iv(sampler.location(), units);
        }
    }

    void close() {
        if (!this.closed) {
            this.closed = true;
            if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() == this.context) {
                GL20.glDeleteProgram(this.id);
                if (this.compareSampler != 0) GL33.glDeleteSamplers(this.compareSampler);
            }
        }
    }

    private static IllegalArgumentException invalid(RenderPipeline pipeline, String reason) {
        return new IllegalArgumentException("OpenGL pipeline " + pipeline.location() + ": " + reason);
    }

    private record Uniform(String name, int location, UniformType type, int length) {}
    private record Sampler(int location, int unit, int length, String name, boolean shadow, int vanillaSlot) {}
}
