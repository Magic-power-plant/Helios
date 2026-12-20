package net.vulkanmod.gpu.vulkan;

import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.backend.StorageBlocks;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import static org.lwjgl.vulkan.VK10.*;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.ShaderSources;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.gpu.UniformValue;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.parser.GlslConverter;
import net.vulkanmod.vulkan.util.MappedBuffer;
import org.lwjgl.system.MemoryUtil;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class VkCustomPipeline {
    /** Above the uniform block (0) and the sampler bindings (1..32). */
    private static final int FIRST_STORAGE_BINDING = 36;

    final GraphicsPipeline graphicsPipeline;
    private final RenderPipeline pipeline;
    private final Map<String, MappedBuffer> buffers = new HashMap<>();
    /** Bound to the storage descriptors until a draw supplies its own buffers. */
    private Buffer placeholder;

    VkCustomPipeline(RenderPipeline pipeline, ShaderSources sources) {
        this.pipeline = pipeline;
        String name = pipeline.location().toString().replace(':', '_').replace('/', '_');
        try {
            GlslConverter converter = new GlslConverter()
                    .withVertexAttributes(pipeline.vertexFormat().getElementAttributeNames());
            // Vulkan GLSL names it gl_InstanceIndex; equal here because draws always start at instance 0.
            String vertex = StorageBlocks.assignBindings(pipeline, sources.vertex(), index -> FIRST_STORAGE_BINDING + index)
                    .replaceAll("\\bgl_InstanceID\\b", "gl_InstanceIndex");
            String fragment = StorageBlocks.assignBindings(pipeline, sources.fragment(), index -> FIRST_STORAGE_BINDING + index);
            String geometry = sources.geometry() == null ? null
                    : StorageBlocks.assignBindings(pipeline, sources.geometry(), index -> FIRST_STORAGE_BINDING + index);
            String tessControl = sources.tessellationControl() == null ? null
                    : StorageBlocks.assignBindings(pipeline, sources.tessellationControl(), index -> FIRST_STORAGE_BINDING + index);
            String tessEvaluation = sources.tessellationEvaluation() == null ? null
                    : StorageBlocks.assignBindings(pipeline, sources.tessellationEvaluation(), index -> FIRST_STORAGE_BINDING + index);
            converter.process(vertex, fragment, geometry, tessControl, tessEvaluation, sampler -> {
                if (!pipeline.samplers().contains(sampler)) {
                    throw new IllegalArgumentException("Undeclared sampler '" + sampler + "'");
                }
                return pipeline.samplerSlot(sampler);
            });
            var ubo = converter.getUBO();
            if (ubo != null) {
                for (var uniform : ubo.getUniforms()) {
                    String uniformName = uniform.getName();
                    UniformType type = pipeline.uniformType(uniformName);
                    int actualLength = uniform.getInfo().arrayLength() == 0 ? 1 : uniform.getInfo().arrayLength();
                    if (type == null || !uniform.getInfo().type.equals(type.name().toLowerCase(Locale.ROOT))
                            || actualLength != pipeline.uniformArrayLength(uniformName)) {
                        throw new IllegalArgumentException("Missing or incompatible declaration for uniform '" + uniformName + "'");
                    }
                    MappedBuffer buffer = new MappedBuffer(uniform.getSize() * Integer.BYTES);
                    this.buffers.put(uniformName, buffer);
                    uniform.setSupplier(() -> buffer);
                }
            }
            Pipeline.Builder builder = new Pipeline.Builder(pipeline.vertexFormat(), name);
            builder.setUniforms(ubo == null ? List.of() : List.of(ubo), converter.getSamplerList());
            if (!pipeline.storageBuffers().isEmpty()) {
                this.placeholder = new Buffer(VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, MemoryTypes.GPU_MEM);
                this.placeholder.createBuffer(16);
                for (int index = 0; index < pipeline.storageBuffers().size(); index++) {
                    builder.addStorageBuffer(FIRST_STORAGE_BINDING + index,
                            VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT, this.placeholder);
                }
            }
            if (sources.geometry() != null || sources.tessellationControl() != null || sources.tessellationEvaluation() != null) {
                builder.compileShaders(name, converter.getVshConverted(), converter.getGshConverted(),
                        converter.getTscConverted(), converter.getTesConverted(), converter.getFshConverted());
            } else {
                builder.compileShaders(name, converter.getVshConverted(), converter.getFshConverted());
            }
            this.graphicsPipeline = builder.createGraphicsPipeline();
        } catch (RuntimeException | Error exception) {
            this.freeBuffers();
            this.freePlaceholder();
            if (exception instanceof RuntimeException) {
                throw new IllegalArgumentException("Vulkan pipeline " + pipeline.location() + ": " + exception.getMessage(), exception);
            }
            throw exception;
        }
    }

    void writeUniforms(Map<String, UniformValue> uniforms) {
        // VulkanMod copies these bytes into the current frame's UBO ring during uploadAndBindUBOs.
        this.buffers.forEach((name, buffer) -> arrayValue(name, uniforms).writePackedTo(buffer.buffer));
    }

    private UniformValue arrayValue(String name, Map<String, UniformValue> values) {
        int length = pipeline.uniformArrayLength(name);
        if (length == 1) return values.get(name);
        UniformType type = pipeline.uniformType(name);
        if (type == UniformType.INT) {
            int[] elements = new int[length];
            for (int index = 0; index < length; index++) {
                elements[index] = values.get(RenderPipeline.uniformElementName(name, index)).integer();
            }
            return UniformValue.ofArray(type, elements);
        }
        int components = switch (type) {
            case FLOAT -> 1;
            case VEC2 -> 2;
            case VEC3 -> 3;
            case VEC4, MAT4 -> 4;
            case INT -> throw new AssertionError();
        };
        int perElement = type == UniformType.MAT4 ? 16 : components;
        float[] elements = new float[length * perElement];
        for (int index = 0; index < length; index++) {
            UniformValue value = values.get(RenderPipeline.uniformElementName(name, index));
            for (int component = 0; component < perElement; component++) {
                elements[index * perElement + component] = value.component(component);
            }
        }
        return UniformValue.ofArray(type, elements);
    }

    /** Points the storage descriptors at this draw's buffers, in declaration order. */
    void bindStorageBuffers(List<net.vulkanmod.gpu.GpuBufferSlice> storageBuffers) {
        var descriptors = this.graphicsPipeline.getStorageBuffers();
        for (int index = 0; index < descriptors.size(); index++) {
            var slice = storageBuffers.get(index);
            descriptors.get(index).setBuffer(((VkGpuBuffer) slice.buffer()).deviceBuffer(), slice.offset(), slice.length());
        }
    }

    void retire() {
        this.graphicsPipeline.scheduleCleanUp();
        this.freePlaceholder();
        // The buffers are only CPU-side suppliers; recorded draws already copied their bytes into the UBO ring.
        this.freeBuffers();
    }

    void close() {
        try {
            this.graphicsPipeline.cleanUp();
        } finally {
            this.freeBuffers();
            this.freePlaceholder();
        }
    }

    private void freePlaceholder() {
        if (this.placeholder != null) {
            this.placeholder.scheduleFree();
            this.placeholder = null;
        }
    }

    private void freeBuffers() {
        this.buffers.values().forEach(buffer -> MemoryUtil.memFree(buffer.buffer));
        this.buffers.clear();
    }
}
