package net.vulkanmod.vulkan.shader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.util.GsonHelper;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.framebuffer.RenderPass;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.buffer.UniformBuffer;
import net.vulkanmod.vulkan.shader.SPIRVUtils.SPIRV;
import net.vulkanmod.vulkan.shader.SPIRVUtils.ShaderKind;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.ManualUBO;
import net.vulkanmod.vulkan.shader.descriptor.StorageBufferDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.TexelBufferDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.UBO;
import net.vulkanmod.vulkan.shader.layout.AlignedStruct;
import net.vulkanmod.vulkan.shader.layout.PushConstants;
import net.vulkanmod.vulkan.shader.layout.Uniform;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.util.MappedBuffer;
import org.apache.commons.lang3.Validate;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.*;

public abstract class Pipeline {

    private static final VkDevice DEVICE = Vulkan.getVkDevice();
    protected static final long PIPELINE_CACHE = createPipelineCache();
    protected static final List<Pipeline> PIPELINES = new LinkedList<>();

    private static long createPipelineCache() {
        try (MemoryStack stack = stackPush()) {

            VkPipelineCacheCreateInfo cacheCreateInfo = VkPipelineCacheCreateInfo.calloc(stack);
            cacheCreateInfo.sType(VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO);

            LongBuffer pPipelineCache = stack.mallocLong(1);

            if (vkCreatePipelineCache(DEVICE, cacheCreateInfo, null, pPipelineCache) != VK_SUCCESS) {
                throw new RuntimeException("Failed to create graphics pipeline");
            }

            return pPipelineCache.get(0);
        }
    }

    public static void destroyPipelineCache() {
        vkDestroyPipelineCache(DEVICE, PIPELINE_CACHE, null);
    }

    public static void recreateDescriptorSets(int frames) {
        PIPELINES.forEach(pipeline -> {
            pipeline.destroyDescriptorSets();
            pipeline.createDescriptorSets(frames);
        });
    }

    public final String name;

    protected long descriptorSetLayout;
    protected long pipelineLayout;

    protected DescriptorSets[] descriptorSets;
    protected List<UBO> buffers;
    protected List<StorageBufferDescriptor> storageBuffers;
    protected List<TexelBufferDescriptor> texelBuffers = List.of();
    protected ManualUBO manualUBO;
    protected List<ImageDescriptor> imageDescriptors;
    protected PushConstants pushConstants;
    private long lastUsedSubmissionSerial;

    public Pipeline(String name) {
        this.name = name;
    }

    protected void createDescriptorSetLayout() {
        try (MemoryStack stack = stackPush()) {
            int bindingsSize = this.buffers.size() + this.imageDescriptors.size() + this.storageBuffers.size()
                    + this.texelBuffers.size();

            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(bindingsSize, stack);
            int descriptorIndex = 0;

            for (UBO ubo : this.buffers) {
                VkDescriptorSetLayoutBinding uboLayoutBinding = bindings.get(descriptorIndex++);
                uboLayoutBinding.binding(ubo.getBinding());
                uboLayoutBinding.descriptorCount(1);
                uboLayoutBinding.descriptorType(ubo.getType());
                uboLayoutBinding.pImmutableSamplers(null);
                uboLayoutBinding.stageFlags(ubo.getStages(this instanceof ComputePipeline));
            }

            for (ImageDescriptor imageDescriptor : this.imageDescriptors) {
                VkDescriptorSetLayoutBinding samplerLayoutBinding = bindings.get(descriptorIndex++);
                samplerLayoutBinding.binding(imageDescriptor.getBinding());
                samplerLayoutBinding.descriptorCount(1);
                samplerLayoutBinding.descriptorType(imageDescriptor.getType());
                samplerLayoutBinding.pImmutableSamplers(null);
                samplerLayoutBinding.stageFlags(imageDescriptor.getStages());
            }

            for (StorageBufferDescriptor storageBuffer : this.storageBuffers) {
                VkDescriptorSetLayoutBinding storageLayoutBinding = bindings.get(descriptorIndex++);
                storageLayoutBinding.binding(storageBuffer.getBinding());
                storageLayoutBinding.descriptorCount(1);
                storageLayoutBinding.descriptorType(storageBuffer.getType());
                storageLayoutBinding.pImmutableSamplers(null);
                storageLayoutBinding.stageFlags(storageBuffer.getStages());
            }

            for (TexelBufferDescriptor texelBuffer : this.texelBuffers) {
                VkDescriptorSetLayoutBinding texelLayoutBinding = bindings.get(descriptorIndex++);
                texelLayoutBinding.binding(texelBuffer.getBinding());
                texelLayoutBinding.descriptorCount(1);
                texelLayoutBinding.descriptorType(texelBuffer.getType());
                texelLayoutBinding.pImmutableSamplers(null);
                texelLayoutBinding.stageFlags(texelBuffer.getStages());
            }

            VkDescriptorSetLayoutCreateInfo layoutInfo = VkDescriptorSetLayoutCreateInfo.calloc(stack);
            layoutInfo.sType(VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO);
            layoutInfo.pBindings(bindings);

            LongBuffer pDescriptorSetLayout = stack.mallocLong(1);

            if (vkCreateDescriptorSetLayout(DeviceManager.vkDevice, layoutInfo, null, pDescriptorSetLayout) != VK_SUCCESS) {
                throw new RuntimeException("Failed to create descriptor set layout");
            }

            this.descriptorSetLayout = pDescriptorSetLayout.get(0);
        }
    }

    protected void createPipelineLayout() {
        try (MemoryStack stack = stackPush()) {
            // ===> PIPELINE LAYOUT CREATION <===

            VkPipelineLayoutCreateInfo pipelineLayoutInfo = VkPipelineLayoutCreateInfo.calloc(stack);
            pipelineLayoutInfo.sType(VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO);
            pipelineLayoutInfo.pSetLayouts(stack.longs(this.descriptorSetLayout));

            if (this.pushConstants != null) {
                VkPushConstantRange.Buffer pushConstantRange = VkPushConstantRange.calloc(1, stack);
                pushConstantRange.size(this.pushConstants.getSize());
                pushConstantRange.offset(0);
                pushConstantRange.stageFlags(this.pushConstants.stages());

                pipelineLayoutInfo.pPushConstantRanges(pushConstantRange);
            }

            LongBuffer pPipelineLayout = stack.longs(VK_NULL_HANDLE);

            if (vkCreatePipelineLayout(DEVICE, pipelineLayoutInfo, null, pPipelineLayout) != VK_SUCCESS) {
                throw new RuntimeException("Failed to create pipeline layout");
            }

            pipelineLayout = pPipelineLayout.get(0);
        }
    }

    protected void createDescriptorSets(int frames) {
        descriptorSets = new DescriptorSets[frames];
        for (int i = 0; i < frames; ++i) {
            descriptorSets[i] = new DescriptorSets(this);
        }
    }

    public void scheduleCleanUp() {
        if (lastUsedSubmissionSerial > 0L) {
            MemoryManager.getInstance().addSubmissionOp(lastUsedSubmissionSerial, this::cleanUp);
        } else {
            MemoryManager.getInstance().addGpuRetirementOp(this::cleanUp);
        }
    }

    public void markUsed(long submissionSerial) {
        if (submissionSerial > lastUsedSubmissionSerial) {
            lastUsedSubmissionSerial = submissionSerial;
        }
    }

    public abstract void cleanUp();

    protected void destroyDescriptorSets() {
        for (DescriptorSets descriptorSets : this.descriptorSets) {
            if (descriptorSets != null) descriptorSets.cleanUp();
        }

        this.descriptorSets = null;
    }

    public ManualUBO getManualUBO() {
        return this.manualUBO;
    }

    public void resetDescriptorPool(int i) {
        if (this.descriptorSets != null)
            this.descriptorSets[i].resetIdx();

    }

    public PushConstants getPushConstants() {
        return this.pushConstants;
    }

    public long getLayout() {
        return pipelineLayout;
    }

    public List<UBO> getBuffers() {
        return buffers;
    }

    public UBO getUBO(int binding) {
        return getUBO(ubo -> ubo.binding == binding);
    }

    public UBO getUBO(String name) {
        return getUBO(ubo -> ubo.name.equals(name));
    }

    public UBO getUBO(Predicate<UBO> fn) {
        UBO ubo = null;
        for (UBO ubo1 : this.buffers) {
            if (fn.test(ubo1)) {
                ubo = ubo1;
            }
        }

        return ubo;
    }

    public ImageDescriptor getImageDescriptor(String name) {
        return getImageDescriptor(imageDescriptor -> imageDescriptor.name.equals(name));
    }

    public ImageDescriptor getImageDescriptor(Predicate<ImageDescriptor> fn) {
        ImageDescriptor descriptor = null;
        for (ImageDescriptor descriptor1 : this.imageDescriptors) {
            if (fn.test(descriptor1)) {
                descriptor = descriptor1;
            }
        }

        return descriptor;
    }

    public List<ImageDescriptor> getImageDescriptors() {
        return imageDescriptors;
    }

    public List<StorageBufferDescriptor> getStorageBuffers() {
        return this.storageBuffers;
    }

    public List<TexelBufferDescriptor> getTexelBuffers() {
        return this.texelBuffers;
    }

    public void bindDescriptorSets(VkCommandBuffer commandBuffer, int frame) {
        bindDescriptorSets(commandBuffer, frame, null);
    }

    public void bindDescriptorSets(VkCommandBuffer commandBuffer, int frame,
                                   net.vulkanmod.vulkan.framebuffer.Framebuffer intendedFramebuffer) {
        UniformBuffer uniformBuffer = Renderer.getDrawer().getUniformBuffer();
        this.descriptorSets[frame].bindSets(commandBuffer, uniformBuffer, VK_PIPELINE_BIND_POINT_GRAPHICS,
                intendedFramebuffer);
    }

    public void bindDescriptorSets(VkCommandBuffer commandBuffer, UniformBuffer uniformBuffer, int frame) {
        this.descriptorSets[frame].bindSets(commandBuffer, uniformBuffer, VK_PIPELINE_BIND_POINT_GRAPHICS);
    }

    protected static long createShaderModule(ByteBuffer spirvCode) {
        try (MemoryStack stack = stackPush()) {
            VkShaderModuleCreateInfo createInfo = VkShaderModuleCreateInfo.calloc(stack);

            createInfo.sType(VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO);
            createInfo.pCode(spirvCode);

            LongBuffer pShaderModule = stack.mallocLong(1);

            if (vkCreateShaderModule(DEVICE, createInfo, null, pShaderModule) != VK_SUCCESS) {
                throw new RuntimeException("Failed to create shader module");
            }

            return pShaderModule.get(0);
        }
    }

    public static class Builder {
        public boolean rasterizerDiscard;
        final VertexFormat vertexFormat;
        final VertexInputLayout vertexInputLayout;
        final String shaderPath;
        List<UBO> UBOs;
        List<StorageBufferDescriptor> storageBuffers;
        List<TexelBufferDescriptor> texelBuffers;
        ManualUBO manualUBO;
        PushConstants pushConstants;
        List<ImageDescriptor> imageDescriptors;
        int nextBinding;

        SPIRV vertShaderSPIRV;
        SPIRV geomShaderSPIRV;
        SPIRV tessControlShaderSPIRV;
        SPIRV tessEvaluationShaderSPIRV;
        SPIRV fragShaderSPIRV;
        SPIRV computeShaderSPIRV;
        int tessellationPatchControlPoints = 3;
        int computeLocalSizeX = 1;
        int computeLocalSizeY = 1;
        int computeLocalSizeZ = 1;
        /**
         * Pipeline/model winding is independent from the semantic OpenGL
         * front-face value tracked by the compatibility layer. Minecraft's
         * stock vertex data is authored for the original Vulkan pipeline
         * winding; keeping that base here prevents a GL viewport convention
         * from silently inverting every world pipeline.
         */
        int frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
        private static final Pattern COMPUTE_LOCAL_SIZE = Pattern.compile(
                "layout\\s*\\(([^)]*)\\)\\s*in\\s*;",
                Pattern.CASE_INSENSITIVE);
        private static final Pattern TESSELLATION_PATCH_CONTROL_POINTS = Pattern.compile(
                "layout\\s*\\(\\s*vertices\\s*=\\s*(\\d+)\\s*\\)\\s*out\\s*;",
                Pattern.CASE_INSENSITIVE);

        RenderPass renderPass;

        Function<Uniform.Info, Supplier<MappedBuffer>> uniformSupplierGetter;

        public Builder(VertexFormat vertexFormat, String path) {
            this(vertexFormat, null, path);
        }

        /** Keep the logical writer format when a shader decodes the same bytes through a native layout. */
        public Builder(VertexFormat vertexFormat, VertexInputLayout vertexInputLayout, String path) {
            this.vertexFormat = vertexFormat;
            this.vertexInputLayout = vertexInputLayout;
            this.shaderPath = path;
        }

        public static Builder explicit(VertexInputLayout layout, String path) {
            return new Builder(null, java.util.Objects.requireNonNull(layout, "layout"), path);
        }

        public Builder(VertexFormat vertexFormat) {
            this(vertexFormat, null);
        }

        public Builder() {
            this(null, null);
        }

        public GraphicsPipeline createGraphicsPipeline() {
            Validate.isTrue(this.imageDescriptors != null && this.UBOs != null
                            && this.vertShaderSPIRV != null && this.fragShaderSPIRV != null,
                            "Cannot create Pipeline: resources missing");
            Validate.isTrue((this.tessControlShaderSPIRV == null) == (this.tessEvaluationShaderSPIRV == null),
                    "Tessellation control and evaluation stages must be provided together");
            Validate.isTrue(this.tessellationPatchControlPoints > 0,
                    "Tessellation patch control-point count must be positive");
            if (this.storageBuffers == null) {
                this.storageBuffers = new ArrayList<>();
            }

            if (this.manualUBO != null)
                this.UBOs.add(this.manualUBO);

            validateUniqueDescriptorBindings();
            return new GraphicsPipeline(this);
        }

        public ComputePipeline createComputePipeline() {
            Validate.isTrue(this.imageDescriptors != null && this.UBOs != null && this.computeShaderSPIRV != null,
                            "Cannot create ComputePipeline: resources missing");
            if (this.storageBuffers == null) {
                this.storageBuffers = new ArrayList<>();
            }

            if (this.manualUBO != null)
                this.UBOs.add(this.manualUBO);

            validateUniqueDescriptorBindings();
            return new ComputePipeline(this);
        }

        public void setUniforms(List<UBO> UBOs, List<ImageDescriptor> imageDescriptors) {
            this.UBOs = UBOs;
            this.imageDescriptors = imageDescriptors;
            this.storageBuffers = new ArrayList<>();
        }

        /** Uniform texel buffers (GLSL samplerBuffer); graphics pipelines only. */
        public void setTexelBuffers(List<TexelBufferDescriptor> texelBuffers) {
            this.texelBuffers = List.copyOf(texelBuffers);
        }

        public void setSPIRVs(SPIRV vertShaderSPIRV, SPIRV fragShaderSPIRV) {
            this.vertShaderSPIRV = vertShaderSPIRV;
            this.fragShaderSPIRV = fragShaderSPIRV;
        }

        public void compileShaders(String name, String vsh, String fsh) {
            SPIRV vertex = SPIRVUtils.compileShader(String.format("%s.vsh", name), vsh, ShaderKind.VERTEX_SHADER);
            try {
                this.fragShaderSPIRV = SPIRVUtils.compileShader(String.format("%s.fsh", name), fsh, ShaderKind.FRAGMENT_SHADER);
            } catch (RuntimeException | Error failure) {
                vertex.free();
                throw failure;
            }
            this.vertShaderSPIRV = vertex;
        }

        public void compileShaders(String name, String vsh, String gsh, String fsh) {
            compileShaders(name, vsh, gsh, null, null, fsh);
        }

        public void compileShaders(String name, String vsh, String gsh, String tcsh, String tesh, String fsh) {
            this.vertShaderSPIRV = SPIRVUtils.compileShader(String.format("%s.vsh", name), vsh, ShaderKind.VERTEX_SHADER);
            if (gsh != null) {
                this.geomShaderSPIRV = SPIRVUtils.compileShader(String.format("%s.gsh", name), gsh, ShaderKind.GEOMETRY_SHADER);
            }
            if (tcsh != null || tesh != null) {
                Validate.isTrue(tcsh != null && tesh != null,
                        "Tessellation control and evaluation sources must be provided together");
                parseTessellationPatchControlPoints(tcsh);
                this.tessControlShaderSPIRV = SPIRVUtils.compileShader(String.format("%s.tcs", name), tcsh,
                        ShaderKind.TESS_CONTROL_SHADER);
                this.tessEvaluationShaderSPIRV = SPIRVUtils.compileShader(String.format("%s.tes", name), tesh,
                        ShaderKind.TESS_EVALUATION_SHADER);
            }
            this.fragShaderSPIRV = SPIRVUtils.compileShader(String.format("%s.fsh", name), fsh, ShaderKind.FRAGMENT_SHADER);
        }

        private void parseTessellationPatchControlPoints(String source) {
            Matcher matcher = TESSELLATION_PATCH_CONTROL_POINTS.matcher(source);
            if (matcher.find()) {
                this.tessellationPatchControlPoints = Integer.parseInt(matcher.group(1));
            }
        }

        public void compileComputeShader(String name, String csh) {
            parseComputeLocalSize(csh);
            this.computeShaderSPIRV = SPIRVUtils.compileShader(String.format("%s.csh", name), csh, ShaderKind.COMPUTE_SHADER);
        }

        private void parseComputeLocalSize(String source) {
            Matcher layoutMatcher = COMPUTE_LOCAL_SIZE.matcher(source);
            while (layoutMatcher.find()) {
                String layout = layoutMatcher.group(1);
                this.computeLocalSizeX = parseLocalSize(layout, "local_size_x", this.computeLocalSizeX);
                this.computeLocalSizeY = parseLocalSize(layout, "local_size_y", this.computeLocalSizeY);
                this.computeLocalSizeZ = parseLocalSize(layout, "local_size_z", this.computeLocalSizeZ);
            }
        }

        private static int parseLocalSize(String layout, String key, int fallback) {
            Matcher matcher = Pattern.compile("\\b" + key + "\\s*=\\s*(\\d+)").matcher(layout);
            if (!matcher.find()) {
                return fallback;
            }
            return Math.max(1, Integer.parseInt(matcher.group(1)));
        }

        public void setVertShaderSPIRV(SPIRV vertShaderSPIRV) {
            this.vertShaderSPIRV = vertShaderSPIRV;
        }

        public void setFragShaderSPIRV(SPIRV fragShaderSPIRV) {
            this.fragShaderSPIRV = fragShaderSPIRV;
        }

        public void parseBindings(JsonObject jsonObject) {
            this.UBOs = new ArrayList<>();
            this.imageDescriptors = new ArrayList<>();
            this.storageBuffers = new ArrayList<>();

            JsonArray jsonUbos = GsonHelper.getAsJsonArray(jsonObject, "UBOs", null);
            JsonArray jsonManualUbos = GsonHelper.getAsJsonArray(jsonObject, "ManualUBOs", null);
            JsonArray jsonSamplers = GsonHelper.getAsJsonArray(jsonObject, "samplers", null);
            JsonArray jsonPushConstants = GsonHelper.getAsJsonArray(jsonObject, "PushConstants", null);

            if (jsonUbos != null) {
                for (JsonElement jsonelement : jsonUbos) {
                    this.parseUboNode(jsonelement);
                }
            }

            if (jsonManualUbos != null) {
                this.parseManualUboNode(jsonManualUbos.get(0));
            }

            if (jsonSamplers != null) {
                for (JsonElement jsonelement : jsonSamplers) {
                    this.parseSamplerNode(jsonelement);
                }
            }

            if (jsonPushConstants != null) {
                String stages = GsonHelper.getAsString(jsonObject, "PushConstantStages", "vertex");
                this.parsePushConstantNode(jsonPushConstants, getStageFromString(stages));
            }
        }

        public void setUniformSupplierGetter(Function<Uniform.Info, Supplier<MappedBuffer>> uniformSupplierGetter) {
            this.uniformSupplierGetter = uniformSupplierGetter;
        }

        public void addSamplerBindings(List<ShaderResourceBinding> bindings) {
            for (ShaderResourceBinding binding : bindings) {
                if ("buffer".equals(binding.type())) {
                    continue;
                }
                if (!isImageDescriptorType(binding.type())) {
                    continue;
                }
                int imageIdx = VTextureSelector.reserveTextureIdx(binding.name());
                int descriptorType = descriptorTypeFor(binding.type());
                ImageDescriptor existingBinding = getImageDescriptorByBinding(binding.binding());
                if (existingBinding != null) {
                    if (existingBinding.getType() == descriptorType && existingBinding.imageIdx == imageIdx) {
                        continue;
                    }
                    throw new IllegalStateException("Descriptor binding " + binding.binding()
                            + " in pipeline " + this.shaderPath
                            + " is used by both image descriptor " + existingBinding.name
                            + " (slot " + existingBinding.imageIdx + ", type " + existingBinding.getType() + ") and "
                            + binding.name() + " (slot " + imageIdx + ", type " + descriptorType + ")");
                }
                ImageDescriptor existingName = getImageDescriptorByName(binding.name());
                if (existingName != null) {
                    if (existingName.getBinding() == binding.binding()
                            && existingName.getType() == descriptorType
                            && existingName.imageIdx == imageIdx) {
                        continue;
                    }
                    ImageDescriptor conflictingBinding = getImageDescriptorByBinding(binding.binding());
                    if (conflictingBinding != null && conflictingBinding != existingName) {
                        throw new IllegalStateException("Descriptor binding " + binding.binding()
                                + " in pipeline " + this.shaderPath
                                + " is used by both image descriptor " + conflictingBinding.name
                                + " (slot " + conflictingBinding.imageIdx + ", type " + conflictingBinding.getType() + ") and "
                                + binding.name() + " (slot " + imageIdx + ", type " + descriptorType + ")");
                    }
                    this.imageDescriptors.remove(existingName);
                }
                this.imageDescriptors.add(new ImageDescriptor(binding.binding(), binding.type(), binding.name(), imageIdx,
                        descriptorType));
                if (binding.binding() >= this.nextBinding) {
                    this.nextBinding = binding.binding() + 1;
                }
            }
        }

        private static boolean isImageDescriptorType(String type) {
            return type.startsWith("sampler")
                    || type.startsWith("isampler")
                    || type.startsWith("usampler")
                    || type.contains("image");
        }

        private static int descriptorTypeFor(String type) {
            return type.contains("image")
                    ? VK_DESCRIPTOR_TYPE_STORAGE_IMAGE
                    : VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        }

        private ImageDescriptor getImageDescriptorByBinding(int binding) {
            for (ImageDescriptor descriptor : this.imageDescriptors) {
                if (descriptor.getBinding() == binding) {
                    return descriptor;
                }
            }
            return null;
        }

        private ImageDescriptor getImageDescriptorByName(String name) {
            for (ImageDescriptor descriptor : this.imageDescriptors) {
                if (descriptor.name.equals(name)) {
                    return descriptor;
                }
            }
            return null;
        }

        private void validateUniqueDescriptorBindings() {
            Set<Integer> bindings = new HashSet<>();
            for (UBO ubo : this.UBOs) {
                if (!bindings.add(ubo.getBinding())) {
                    throw new IllegalStateException("Duplicate descriptor binding " + ubo.getBinding()
                            + " in pipeline " + this.shaderPath);
                }
            }
            for (ImageDescriptor descriptor : this.imageDescriptors) {
                if (!bindings.add(descriptor.getBinding())) {
                    throw new IllegalStateException("Duplicate descriptor binding " + descriptor.getBinding()
                            + " in pipeline " + this.shaderPath + " for image descriptor " + descriptor.name);
                }
            }
            for (StorageBufferDescriptor descriptor : this.storageBuffers) {
                if (!bindings.add(descriptor.getBinding())) {
                    throw new IllegalStateException("Duplicate descriptor binding " + descriptor.getBinding()
                            + " in pipeline " + this.shaderPath);
                }
            }
            if (this.texelBuffers != null) {
                for (TexelBufferDescriptor descriptor : this.texelBuffers) {
                    if (!bindings.add(descriptor.getBinding())) {
                        throw new IllegalStateException("Duplicate descriptor binding " + descriptor.getBinding()
                                + " in pipeline " + this.shaderPath + " for texel buffer " + descriptor.name);
                    }
                }
            }
        }

        public void addStorageBufferBindings(List<ShaderResourceBinding> bindings,
                                             java.util.function.IntFunction<net.vulkanmod.vulkan.memory.buffer.Buffer> bufferGetter) {
            for (ShaderResourceBinding binding : bindings) {
                if (!"buffer".equals(binding.type())) {
                    continue;
                }
                boolean exists = this.storageBuffers.stream()
                        .anyMatch(descriptor -> descriptor.getBinding() == binding.binding());
                if (exists) {
                    continue;
                }
                var buffer = bufferGetter.apply(binding.logicalIndex());
                if (buffer == null) {
                    throw new IllegalStateException("Shader uses SSBO binding " + binding.logicalIndex()
                            + " but shaders.properties does not define bufferObject." + binding.logicalIndex());
                }
                this.storageBuffers.add(new StorageBufferDescriptor(binding.binding(),
                        VK_SHADER_STAGE_ALL_GRAPHICS | VK_SHADER_STAGE_COMPUTE_BIT, buffer));
                if (binding.binding() >= this.nextBinding) {
                    this.nextBinding = binding.binding() + 1;
                }
            }
        }

        /** Adds a fixed internal storage-buffer binding. */
        public void addStorageBuffer(int binding, int stages,
                                     net.vulkanmod.vulkan.memory.buffer.Buffer buffer) {
            if (this.storageBuffers == null) {
                this.storageBuffers = new ArrayList<>();
            }
            if (buffer == null) {
                throw new IllegalArgumentException("internal storage-buffer binding requires a buffer");
            }
            if (this.storageBuffers.stream().anyMatch(descriptor -> descriptor.getBinding() == binding)) {
                throw new IllegalStateException("Duplicate internal storage-buffer binding " + binding
                        + " in pipeline " + this.shaderPath);
            }
            this.storageBuffers.add(new StorageBufferDescriptor(binding, stages, buffer));
            if (binding >= this.nextBinding) {
                this.nextBinding = binding + 1;
            }
        }

        private void parseUboNode(JsonElement jsonelement) {
            JsonObject uboJson = GsonHelper.convertToJsonObject(jsonelement, "UBO");
            int binding = GsonHelper.getAsInt(uboJson, "binding");
            int type = getStageFromString(GsonHelper.getAsString(uboJson, "type"));

            UBO ubo;
            if (GsonHelper.isArrayNode(uboJson, "fields")) {
                JsonArray fields = GsonHelper.getAsJsonArray(uboJson, "fields");

                AlignedStruct.Builder builder = new AlignedStruct.Builder();

                for (JsonElement field : fields) {
                    JsonObject fieldObject = GsonHelper.convertToJsonObject(field, "uniform");
                    String name = GsonHelper.getAsString(fieldObject, "name");
                    String type2 = GsonHelper.getAsString(fieldObject, "type");
                    int count = GsonHelper.getAsInt(fieldObject, "count");

                    Uniform.Info uniformInfo = Uniform.createUniformInfo(type2, name, count);
                    uniformInfo.setupSupplier();

                    if (!uniformInfo.hasSupplier()) {
                        if (this.uniformSupplierGetter != null) {
                            var uniformSupplier = this.uniformSupplierGetter.apply(uniformInfo);

                            if (uniformSupplier == null) {
                                throw new IllegalStateException("No uniform supplier found for uniform: (%s:%s)".formatted(type2, name));
                            }

                            uniformInfo.setBufferSupplier(uniformSupplier);
                        }
                        else {
                            throw new IllegalStateException("No uniform supplier found for uniform: (%s:%s)".formatted(type2, name));
                        }
                    }

                    builder.addUniformInfo(uniformInfo);
                }

                ubo = builder.buildUBO(binding, type);
            }
            else {
                int size = GsonHelper.getAsInt(uboJson, "size");

                ubo = new UBO("UBO %d".formatted(binding), binding, type, size, null);
                ubo.setUseGlobalBuffer(false);
            }

            if (binding >= this.nextBinding)
                this.nextBinding = binding + 1;

            this.UBOs.add(ubo);
        }

        private void parseManualUboNode(JsonElement jsonelement) {
            JsonObject jsonobject = GsonHelper.convertToJsonObject(jsonelement, "ManualUBO");
            int binding = GsonHelper.getAsInt(jsonobject, "binding");
            int stage = getStageFromString(GsonHelper.getAsString(jsonobject, "type"));
            int size = GsonHelper.getAsInt(jsonobject, "size");

            if (binding >= this.nextBinding)
                this.nextBinding = binding + 1;

            this.manualUBO = new ManualUBO(binding, stage, size);
        }

        private void parseSamplerNode(JsonElement jsonelement) {
            JsonObject jsonobject = GsonHelper.convertToJsonObject(jsonelement, "Sampler");
            String name = GsonHelper.getAsString(jsonobject, "name");
            int binding = GsonHelper.getAsInt(jsonobject, "binding", this.nextBinding);

            int imageIdx = VTextureSelector.getTextureIdx(name);
            ImageDescriptor descriptor = new ImageDescriptor(binding, "sampler2D", name, imageIdx);
            if ("DepthSampler".equals(name) || name.startsWith("depthtex") || name.startsWith("gdepth")) {
                descriptor.setLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL);
            }
            this.imageDescriptors.add(descriptor);
            if (binding >= this.nextBinding) {
                this.nextBinding = binding + 1;
            }
        }

        private void parsePushConstantNode(JsonArray jsonArray, int stages) {
            AlignedStruct.Builder builder = new AlignedStruct.Builder();

            for (JsonElement jsonelement : jsonArray) {
                JsonObject jsonobject2 = GsonHelper.convertToJsonObject(jsonelement, "PushConstants");

                String name = GsonHelper.getAsString(jsonobject2, "name");
                String type2 = GsonHelper.getAsString(jsonobject2, "type");
                int count = GsonHelper.getAsInt(jsonobject2, "count");

                Uniform.Info uniformInfo = Uniform.createUniformInfo(type2, name, count);
                uniformInfo.setupSupplier();

                builder.addUniformInfo(uniformInfo);
            }

            this.pushConstants = builder.buildPushConstant(stages);
        }

        public static int getStageFromString(String s) {
            return switch (s) {
                case "vertex" -> VK_SHADER_STAGE_VERTEX_BIT;
                case "fragment" -> VK_SHADER_STAGE_FRAGMENT_BIT;
                case "vertex_fragment" -> VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
                case "all" -> VK_SHADER_STAGE_ALL_GRAPHICS;
                case "compute" -> VK_SHADER_STAGE_COMPUTE_BIT;

                default -> throw new RuntimeException("cannot identify type..");
            };
        }
    }
}
