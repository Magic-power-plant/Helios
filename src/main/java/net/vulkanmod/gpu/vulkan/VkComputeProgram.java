package net.vulkanmod.gpu.vulkan;

import net.vulkanmod.gpu.ComputeDispatch;
import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.GpuBufferSlice;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.gpu.UniformValue;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.shader.parser.GlslConverter;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.util.MappedBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkMemoryBarrier;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.lwjgl.vulkan.VK10.*;

final class VkComputeProgram {
    private static final int FIRST_STORAGE_BINDING = 64;
    private static final Pattern BUFFER_BLOCK = Pattern.compile("\\bbuffer\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\{");
    private static final Pattern IMAGE_DECLARATION = Pattern.compile(
            "(?m)^\\s*layout\\s*\\(\\s*([^,)]+)\\s*(?:,[^)]*)?\\)\\s*uniform\\s+image2D\\s+(\\w+)\\s*;\\s*$");
    final net.vulkanmod.vulkan.shader.ComputePipeline computePipeline;
    private final ComputePipeline pipeline;
    private final Map<String, MappedBuffer> buffers = new HashMap<>();
    private Buffer placeholder;

    VkComputeProgram(ComputePipeline pipeline, String source) {
        String name = pipeline.location().toString().replace(':', '_').replace('/', '_');
        this.pipeline = pipeline;
        try {
            GlslConverter converter = new GlslConverter();
            Map<String, String> imageFormats = new HashMap<>();
            Matcher images = IMAGE_DECLARATION.matcher(source);
            StringBuffer stripped = new StringBuffer();
            while (images.find()) {
                imageFormats.put(images.group(2), images.group(1).trim());
                images.appendReplacement(stripped, "uniform image2D " + images.group(2) + ";");
            }
            images.appendTail(stripped);
            String prepared = assignStorageBindings(pipeline, stripped.toString());
            converter.processCompute(prepared, sampler -> pipeline.samplerSlot(sampler));
            String converted = converter.getCshConverted();
            for (var entry : imageFormats.entrySet()) {
                Pattern injected = Pattern.compile("layout\\s*\\(\\s*rgba8\\s*,\\s*binding\\s*=\\s*(\\d+)\\s*\\)"
                        + "\\s*uniform\\s+image2D\\s+" + Pattern.quote(entry.getKey()) + "\\s*;");
                Matcher matcher = injected.matcher(converted);
                if (matcher.find()) {
                    converted = converted.substring(0, matcher.start()) + "layout(" + entry.getValue()
                            + ", binding = " + matcher.group(1) + ") uniform image2D " + entry.getKey() + ";"
                            + converted.substring(matcher.end());
                }
            }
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
            for (ImageDescriptor image : converter.getSamplerList()) {
                boolean declared = image.isStorageImage() ? pipeline.storageImages().contains(image.name)
                        : pipeline.samplers().contains(image.name);
                if (!declared) {
                    throw new IllegalArgumentException("Undeclared compute image/sampler '" + image.name + "'");
                }
            }
            Pipeline.Builder builder = new Pipeline.Builder(null, name);
            builder.setUniforms(ubo == null ? List.of() : List.of(ubo), converter.getSamplerList());
            if (!pipeline.storageBuffers().isEmpty()) {
                this.placeholder = new Buffer(VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, MemoryTypes.GPU_MEM);
                this.placeholder.createBuffer(16);
                for (int index = 0; index < pipeline.storageBuffers().size(); index++) {
                    builder.addStorageBuffer(FIRST_STORAGE_BINDING + index, VK_SHADER_STAGE_COMPUTE_BIT, this.placeholder);
                }
            }
            builder.compileComputeShader(name, converted);
            this.computePipeline = builder.createComputePipeline();
        } catch (RuntimeException | Error failure) {
            this.freeBuffers();
            this.freePlaceholder();
            if (failure instanceof RuntimeException exception) {
                throw new IllegalArgumentException("Vulkan compute pipeline " + pipeline.location() + ": "
                        + exception.getMessage(), exception);
            }
            throw failure;
        }
    }

    private static String assignStorageBindings(ComputePipeline pipeline, String source) {
        List<String> names = pipeline.storageBuffers();
        for (int index = 0; index < names.size(); index++) {
            String name = names.get(index);
            Pattern layout = Pattern.compile("layout\\s*\\(\\s*std430\\s*(?:,\\s*binding\\s*=\\s*\\d+)?\\s*\\)"
                    + "((?:\\s*(?:readonly|writeonly|restrict|coherent|volatile))*)\\s*buffer\\s+"
                    + Pattern.quote(name) + "\\b");
            Matcher matcher = layout.matcher(source);
            if (matcher.find()) {
                String replacement = "layout(std430, binding = " + (FIRST_STORAGE_BINDING + index) + ")"
                        + matcher.group(1) + " buffer " + name;
                source = source.substring(0, matcher.start()) + replacement + source.substring(matcher.end());
            }
        }
        Matcher blocks = BUFFER_BLOCK.matcher(source);
        while (blocks.find()) {
            if (!names.contains(blocks.group(1))) {
                throw new IllegalArgumentException("Undeclared storage buffer '" + blocks.group(1) + "'");
            }
        }
        return source;
    }

    void writeUniforms(Map<String, UniformValue> uniforms) {
        this.buffers.forEach((name, buffer) -> arrayValue(name, uniforms).writePackedTo(buffer.buffer));
    }

    private UniformValue arrayValue(String name, Map<String, UniformValue> values) {
        int length = this.pipeline.uniformArrayLength(name);
        if (length == 1) return values.get(name);
        UniformType type = this.pipeline.uniformType(name);
        if (type == UniformType.INT) {
            int[] elements = new int[length];
            for (int index = 0; index < length; index++) {
                elements[index] = values.get(net.vulkanmod.gpu.RenderPipeline.uniformElementName(name, index)).integer();
            }
            return UniformValue.ofArray(type, elements);
        }
        int perElement = switch (type) {
            case FLOAT -> 1;
            case VEC2 -> 2;
            case VEC3 -> 3;
            case VEC4 -> 4;
            case MAT4 -> 16;
            case INT -> throw new AssertionError();
        };
        float[] elements = new float[length * perElement];
        for (int index = 0; index < length; index++) {
            UniformValue value = values.get(net.vulkanmod.gpu.RenderPipeline.uniformElementName(name, index));
            for (int component = 0; component < perElement; component++) {
                elements[index * perElement + component] = value.component(component);
            }
        }
        return UniformValue.ofArray(type, elements);
    }


    void bindStorageBuffers(Map<String, GpuBufferSlice> storageBuffers) {
        var descriptors = this.computePipeline.getStorageBuffers();
        for (int index = 0; index < descriptors.size(); index++) {
            GpuBufferSlice slice = storageBuffers.get(this.pipeline.storageBuffers().get(index));
            descriptors.get(index).setBuffer(((VkGpuBuffer) slice.buffer()).deviceBuffer(), slice.offset(), slice.length());
        }
    }

    void dispatch(ComputeDispatch dispatch) {
        if (!Renderer.isRecording()) {
            throw new IllegalStateException("Compute dispatch requires an active Vulkan frame");
        }
        net.vulkanmod.render.texture.ImageUploadHelper.INSTANCE.submitCommands();
        VkGlFramebuffer previous = VkGlFramebuffer.getBoundFramebuffer();
        Renderer.Scissor scissor = Renderer.getScissor();
        Renderer renderer = Renderer.getInstance();
        renderer.endRenderPass();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkCommandBuffer commandBuffer = Renderer.getCommandBuffer();
            this.writeUniforms(dispatch.uniforms());
            this.bindStorageBuffers(dispatch.storageBuffers());
            for (ImageDescriptor descriptor : this.computePipeline.getImageDescriptors()) {
                boolean storage = descriptor.isStorageImage();
                GpuTextureView view = storage ? dispatch.storageImages().get(descriptor.name)
                        : dispatch.samplers().get(descriptor.name);
                VkTexture texture = (VkTexture) view.texture();
                VTextureSelector.SampledView sampled = storage ? null : texture.samplingView(view);
                long imageView = sampled != null ? sampled.handle()
                        : view.baseMipLevel() == 0 && view.mipLevelCount() == texture.mipLevels()
                        ? texture.image.getImageView() : texture.image.getLevelImageView(view.baseMipLevel());
                long sampler = storage ? VK_NULL_HANDLE
                        : descriptor.qualifier.endsWith("Shadow") ? texture.image.getDepthCompareSampler()
                        : sampled != null ? sampled.sampler() : texture.image.getSampler();
                descriptor.setImageBinding(texture.image, imageView, sampler);
                int layout = descriptor.getLayout(texture.image);
                for (int level = view.baseMipLevel(); level < view.baseMipLevel() + view.mipLevelCount(); level++) {
                    if (texture.image.getCurrentLayout(level) != layout) {
                        texture.image.transitionImageLayout(stack, commandBuffer, level, layout);
                    }
                }
            }
            VkMemoryBarrier.Buffer beforeDispatch = VkMemoryBarrier.calloc(1, stack)
                    .sType$Default()
                    .srcAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_SHADER_WRITE_BIT
                            | VK_ACCESS_TRANSFER_WRITE_BIT)
                    .dstAccessMask(VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT);
            vkCmdPipelineBarrier(commandBuffer,
                    VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT
                            | VK_PIPELINE_STAGE_TRANSFER_BIT,
                    VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, beforeDispatch, null, null);
            this.computePipeline.dispatch(commandBuffer, Renderer.getCurrentFrame(),
                    dispatch.groupsX(), dispatch.groupsY(), dispatch.groupsZ());
            VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack)
                    .sType$Default()
                    .srcAccessMask(VK_ACCESS_SHADER_WRITE_BIT)
                    .dstAccessMask(VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT
                            | VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_HOST_READ_BIT);
            vkCmdPipelineBarrier(commandBuffer, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                    VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_ALL_GRAPHICS_BIT
                            | VK_PIPELINE_STAGE_TRANSFER_BIT | VK_PIPELINE_STAGE_HOST_BIT,
                    0, barrier, null, null);
            dispatch.storageImages().values().forEach(view -> ((VkTexture) view.texture()).markWritten(view.baseMipLevel()));
        } finally {
            for (ImageDescriptor descriptor : this.computePipeline.getImageDescriptors()) descriptor.clearImageBinding();
            VkRenderPassBackend.resume(previous);
            Renderer.restoreScissor(scissor);
        }
    }

    void retire() {
        this.computePipeline.scheduleCleanUp();
        this.freePlaceholder();
        this.freeBuffers();
    }

    void close() {
        try {
            this.computePipeline.cleanUp();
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
