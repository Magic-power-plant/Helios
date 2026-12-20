package net.vulkanmod.gpu.opengl;

import com.mojang.blaze3d.platform.GlStateManager;
import net.vulkanmod.gpu.ComputeDispatch;
import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.GpuBufferSlice;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.gpu.UniformValue;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class GlComputeProgram {
    private static final Pattern VERSION = Pattern.compile("(?m)^\\s*#version\\s+(\\d+).*$");
    private static final Pattern BUFFER_BLOCK = Pattern.compile("\\bbuffer\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\{");
    private final int id;
    private final long context;
    private final List<Uniform> uniforms = new ArrayList<>();
    private final List<Sampler> samplers = new ArrayList<>();
    private final int compareSampler;
    private final List<StorageImage> storageImages = new ArrayList<>();
    private final int[] storageBindings;
    private boolean closed;

    GlComputeProgram(ComputePipeline pipeline, String source) {
        this.context = GlDeviceBackend.requireContext();
        if (!org.lwjgl.opengl.GL.getCapabilities().OpenGL43) {
            throw invalid(pipeline, "Compute shaders require OpenGL 4.3");
        }
        this.compareSampler = GL33.glGenSamplers();
        GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_COMPARE_MODE, GL33.GL_COMPARE_REF_TO_TEXTURE);
        GL33.glSamplerParameteri(this.compareSampler, GL33.GL_TEXTURE_COMPARE_FUNC, GL11.GL_LEQUAL);
        this.storageBindings = new int[pipeline.storageBuffers().size()];
        String prepared = prepareSource(pipeline, source);
        int shader = compile(pipeline, prepared);
        int program = 0;
        boolean success = false;
        try {
            program = GL20.glCreateProgram();
            if (program == 0) throw invalid(pipeline, "Could not create compute program");
            GL20.glAttachShader(program, shader);
            GL20.glLinkProgram(program);
            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                throw invalid(pipeline, GL20.glGetProgramInfoLog(program));
            }
            this.readUniforms(program, pipeline);
            this.bindStorageBlocks(program, pipeline);
            GL20.glDetachShader(program, shader);
            success = true;
        } finally {
            if (!success && program != 0) GL20.glDeleteProgram(program);
            GL20.glDeleteShader(shader);
        }
        this.id = program;
    }

    private static String prepareSource(ComputePipeline pipeline, String source) {
        List<String> names = pipeline.storageBuffers();
        for (int index = 0; index < names.size(); index++) {
            String name = names.get(index);
            Pattern layout = Pattern.compile("layout\\s*\\(\\s*std430\\s*(?:,\\s*binding\\s*=\\s*\\d+)?\\s*\\)"
                    + "((?:\\s*(?:readonly|writeonly|restrict|coherent|volatile))*)\\s*buffer\\s+"
                    + Pattern.quote(name) + "\\b");
            Matcher matcher = layout.matcher(source);
            if (matcher.find()) {
                String replacement = "layout(std430, binding = " + index + ")" + matcher.group(1)
                        + " buffer " + name;
                source = source.substring(0, matcher.start()) + replacement + source.substring(matcher.end());
            }
        }
        Matcher blocks = BUFFER_BLOCK.matcher(source);
        while (blocks.find()) {
            if (!names.contains(blocks.group(1))) {
                throw invalid(pipeline, "Undeclared storage buffer '" + blocks.group(1) + "'");
            }
        }
        Matcher version = VERSION.matcher(source);
        if (version.find()) {
            if (Integer.parseInt(version.group(1)) < 430) {
                source = source.substring(0, version.start()) + "#version 430 core" + source.substring(version.end());
            }
        } else {
            source = "#version 430 core\n" + source;
        }
        return source;
    }

    private static int compile(ComputePipeline pipeline, String source) {
        int shader = GL20.glCreateShader(GL43.GL_COMPUTE_SHADER);
        if (shader == 0) throw invalid(pipeline, "Could not create compute shader object");
        try {
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
                throw invalid(pipeline, GL20.glGetShaderInfoLog(shader));
            }
            return shader;
        } catch (RuntimeException | Error failure) {
            GL20.glDeleteShader(shader);
            throw failure;
        }
    }

    private void readUniforms(int program, ComputePipeline pipeline) {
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
                int glType = type.get(0);
                if (isSamplerType(glType)) {
                    if (!pipeline.samplers().contains(baseName) && !pipeline.samplerArrayLengths().containsKey(baseName)) {
                        throw invalid(pipeline, "Undeclared sampler '" + baseName + "'");
                    }
                    if (pipeline.samplerArrayLengths().getOrDefault(baseName, 1) != size.get(0)) {
                        throw invalid(pipeline, "Incompatible sampler array length for '" + baseName + "'");
                    }
                    this.samplers.add(new Sampler(location, pipeline.samplerSlot(baseName), size.get(0), baseName));
                } else if (glType == GL43.GL_IMAGE_2D) {
                    if (!pipeline.storageImages().contains(baseName)) {
                        throw invalid(pipeline, "Undeclared storage image '" + baseName + "'");
                    }
                    List<String> names = pipeline.storageImages().stream().sorted().toList();
                    this.storageImages.add(new StorageImage(location, names.indexOf(baseName), baseName));
                } else {
                    UniformType declared = pipeline.uniformType(baseName);
                    if (declared == null || !matchesGlType(declared, glType)) {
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

    private void bindStorageBlocks(int program, ComputePipeline pipeline) {
        if (pipeline.storageBuffers().isEmpty()) return;
        int active = GL43.glGetProgramInterfacei(program, GL43.GL_SHADER_STORAGE_BLOCK, GL43.GL_ACTIVE_RESOURCES);
        for (int index = 0; index < active; index++) {
            String name = GL43.glGetProgramResourceName(program, GL43.GL_SHADER_STORAGE_BLOCK, index);
            if (!pipeline.storageBuffers().contains(name)) {
                throw invalid(pipeline, "Undeclared storage buffer '" + name + "'");
            }
        }
        for (int binding = 0; binding < this.storageBindings.length; binding++) {
            int block = GL43.glGetProgramResourceIndex(program, GL43.GL_SHADER_STORAGE_BLOCK,
                    pipeline.storageBuffers().get(binding));
            if (block == GL31.GL_INVALID_INDEX) {
                this.storageBindings[binding] = -1;
            } else {
                GL43.glShaderStorageBlockBinding(program, block, binding);
                this.storageBindings[binding] = binding;
            }
        }
    }

    void dispatch(ComputeDispatch dispatch) {
        this.checkOpen();
        int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int samplerUnits = this.samplers.stream().mapToInt(sampler -> sampler.length()).sum();
        int[] previousTextures = new int[samplerUnits];
        int[] previousSamplers = new int[samplerUnits];
        boolean independentSamplers = org.lwjgl.opengl.GL.getCapabilities().OpenGL33;
        int[] previousStorage = new int[this.storageBindings.length];
        int[] previousStorageOffsets = new int[this.storageBindings.length];
        int[] previousStorageSizes = new int[this.storageBindings.length];
        int[] previousImages = new int[this.storageImages.size()];
        int[] previousImageFormats = new int[this.storageImages.size()];
        int[] previousImageLevels = new int[this.storageImages.size()];
        int[] previousImageLayered = new int[this.storageImages.size()];
        int[] previousImageAccess = new int[this.storageImages.size()];
        int previousStorageGeneric = 0;
        try {
            int savedUnit = 0;
            for (Sampler sampler : this.samplers) {
                for (int element = 0; element < sampler.length(); element++) {
                    int unit = sampler.unit() + element;
                    GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                    previousTextures[savedUnit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                    if (independentSamplers) {
                        previousSamplers[savedUnit] = GL30.glGetIntegeri(GL33.GL_SAMPLER_BINDING, unit);
                        GL33.glBindSampler(unit, 0);
                    }
                    savedUnit++;
                }
            }
            if (previousStorage.length > 0) {
                previousStorageGeneric = GL11.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING);
                for (int index = 0; index < previousStorage.length; index++) {
                    previousStorage[index] = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_BINDING, index);
                    previousStorageOffsets[index] = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_START, index);
                    previousStorageSizes[index] = GL30.glGetIntegeri(GL43.GL_SHADER_STORAGE_BUFFER_SIZE, index);
                }
            }
            for (int index = 0; index < this.storageImages.size(); index++) {
                int binding = this.storageImages.get(index).binding();
                previousImages[index] = GL30.glGetIntegeri(GL43.GL_IMAGE_BINDING_NAME, binding);
                previousImageFormats[index] = GL30.glGetIntegeri(GL43.GL_IMAGE_BINDING_FORMAT, binding);
                previousImageLevels[index] = GL30.glGetIntegeri(GL43.GL_IMAGE_BINDING_LEVEL, binding);
                previousImageLayered[index] = GL30.glGetIntegeri(GL43.GL_IMAGE_BINDING_LAYERED, binding);
                previousImageAccess[index] = GL30.glGetIntegeri(GL43.GL_IMAGE_BINDING_ACCESS, binding);
            }
            GL20.glUseProgram(this.id);
            for (Uniform uniform : this.uniforms) upload(uniform, dispatch.uniforms());
            for (Sampler sampler : this.samplers) {
                uploadSampler(sampler);
                for (int element = 0; element < sampler.length(); element++) {
                    int unit = sampler.unit() + element;
                    String elementName = sampler.length() == 1 ? sampler.name()
                            : net.vulkanmod.gpu.RenderPipeline.samplerElementName(sampler.name(), element);
                    GpuTextureView view = dispatch.samplers().get(elementName);
                    GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                    GlStateManager._bindTexture(((GlTexture) view.texture()).samplingId(view));
                    if (independentSamplers) {
                        GL33.glBindSampler(unit, dispatch.pipeline().samplerType(sampler.name()).endsWith("Shadow")
                                ? this.compareSampler : 0);
                    }
                }
            }
            for (int index = 0; index < this.storageBindings.length; index++) {
                if (this.storageBindings[index] < 0) continue;
                GpuBufferSlice slice = dispatch.storageBuffers().get(dispatch.pipeline().storageBuffers().get(index));
                GL30.glBindBufferRange(GL43.GL_SHADER_STORAGE_BUFFER, this.storageBindings[index],
                        ((GlBuffer) slice.buffer()).id, slice.offset(), slice.length());
            }
            for (StorageImage image : this.storageImages) {
                GL20.glUniform1i(image.location(), image.binding());
                GpuTextureView view = dispatch.storageImages().get(image.name());
                GlTexture texture = (GlTexture) view.texture();
                GL43.glBindImageTexture(image.binding(), texture.id, view.baseMipLevel(), false, 0,
                        GL43.GL_READ_WRITE, GlTextureFormat.of(texture.format()).internalFormat());
            }
            GL43.glMemoryBarrier(GL43.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT | GL43.GL_SHADER_STORAGE_BARRIER_BIT);
            GL43.glDispatchCompute(dispatch.groupsX(), dispatch.groupsY(), dispatch.groupsZ());
            GL43.glMemoryBarrier(GL43.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT | GL43.GL_SHADER_STORAGE_BARRIER_BIT);
            dispatch.storageImages().values().forEach(view -> ((GlTexture) view.texture()).markWritten());
        } finally {
            for (int index = 0; index < this.storageImages.size(); index++) {
                int binding = this.storageImages.get(index).binding();
                GL43.glBindImageTexture(binding, previousImages[index], previousImageLevels[index],
                        previousImageLayered[index] != 0, 0, previousImageAccess[index], previousImageFormats[index]);
            }
            for (int index = 0; index < previousStorage.length; index++) {
                if (this.storageBindings[index] < 0) continue;
                if (previousStorage[index] == 0) {
                    GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, index, 0);
                } else if (previousStorageSizes[index] == 0) {
                    GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, index, previousStorage[index]);
                } else {
                    GL30.glBindBufferRange(GL43.GL_SHADER_STORAGE_BUFFER, index, previousStorage[index],
                            previousStorageOffsets[index], previousStorageSizes[index]);
                }
            }
            if (previousStorage.length > 0) GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, previousStorageGeneric);
            int restoredUnit = 0;
            for (Sampler sampler : this.samplers) {
                for (int element = 0; element < sampler.length(); element++) {
                    int unit = sampler.unit() + element;
                    GlStateManager._activeTexture(GL13.GL_TEXTURE0 + unit);
                    GlStateManager._bindTexture(previousTextures[restoredUnit]);
                    if (independentSamplers) GL33.glBindSampler(unit, previousSamplers[restoredUnit]);
                    restoredUnit++;
                }
            }
            GlStateManager._activeTexture(previousActive);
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
                    data.put(index, values.get(net.vulkanmod.gpu.RenderPipeline.uniformElementName(
                            uniform.name(), index)).integer());
                }
                GL20.glUniform1iv(uniform.location(), data);
                return;
            }
            var data = stack.mallocFloat(uniform.length() * components);
            for (int index = 0; index < uniform.length(); index++) {
                UniformValue value = values.get(net.vulkanmod.gpu.RenderPipeline.uniformElementName(
                        uniform.name(), index));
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

    private void checkOpen() {
        if (this.closed) throw new IllegalStateException("OpenGL compute program is closed");
        if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() != this.context) {
            throw new IllegalStateException("OpenGL compute program requires its creating context to be current");
        }
    }

    void close() {
        if (!this.closed) {
            this.closed = true;
            if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() == this.context) {
                GL20.glDeleteProgram(this.id);
                GL33.glDeleteSamplers(this.compareSampler);
            }
        }
    }

    private static IllegalArgumentException invalid(ComputePipeline pipeline, String reason) {
        return new IllegalArgumentException("OpenGL compute pipeline " + pipeline.location() + ": " + reason);
    }

    private record Uniform(String name, int location, UniformType type, int length) {}
    private record Sampler(int location, int unit, int length, String name) {}
    private record StorageImage(int location, int binding, String name) {}
}
