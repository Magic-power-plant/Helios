package net.vulkanmod.vulkan.shader;

import net.vulkanmod.dev.PerformanceProbe;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.vulkanmod.interfaces.VertexFormatMixed;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import org.apache.commons.lang3.Validate;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.List;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.*;

public class GraphicsPipeline extends Pipeline {
    private final Object2LongMap<PipelineState> graphicsPipelines = new Object2LongOpenHashMap<>();

    private final VertexFormat vertexFormat;
    public VertexFormat getVertexFormat() { return vertexFormat; }
    private final VertexInputLayout vertexInputLayout;
    public VertexInputLayout getVertexInputLayout() { return vertexInputLayout; }
    private final VertexInputDescription vertexInputDescription;

    private long vertShaderModule = 0;
    private long geomShaderModule = 0;
    private long tessControlShaderModule = 0;
    private long tessEvaluationShaderModule = 0;
    private long fragShaderModule = 0;
    private final int tessellationPatchControlPoints;
    /**
     * Base winding for the pipeline's vertex/model convention. This is not
     * the semantic GL front-face query state; the two are intentionally kept
     * separate so compatibility state cannot invert stock Minecraft meshes.
     */
    private final int frontFace;
    private final boolean rasterizerDiscard;
    GraphicsPipeline(Builder builder) {
        super(builder.shaderPath);
        rasterizerDiscard = builder.rasterizerDiscard;
        this.buffers = builder.UBOs;
        this.storageBuffers = builder.storageBuffers;
        if (builder.texelBuffers != null) this.texelBuffers = builder.texelBuffers;
        this.manualUBO = builder.manualUBO;
        this.imageDescriptors = builder.imageDescriptors;
        this.pushConstants = builder.pushConstants;
        this.vertexFormat = builder.vertexFormat;
        this.vertexInputLayout = builder.vertexInputLayout;
        this.frontFace = builder.frontFace;
        this.tessellationPatchControlPoints = builder.tessellationPatchControlPoints;
        this.vertexInputDescription = this.vertexInputLayout != null
                ? new VertexInputDescription(this.vertexInputLayout)
                : new VertexInputDescription(this.vertexFormat);

        createDescriptorSetLayout();
        createPipelineLayout();
        createShaderModules(builder.vertShaderSPIRV, builder.geomShaderSPIRV,
                builder.tessControlShaderSPIRV, builder.tessEvaluationShaderSPIRV, builder.fragShaderSPIRV);

        if (builder.renderPass != null) {
            graphicsPipelines.put(PipelineState.DEFAULT, this.createGraphicsPipeline(PipelineState.DEFAULT));
        }

        createDescriptorSets(Renderer.getFramesNum());

        PIPELINES.add(this);
    }

    public long getHandle(PipelineState state) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.PIPELINE);
        try {

        // Validate cache hits too; Renderer treats zero as a rejected draw.
        boolean independentBlend = DeviceManager.device != null
                && DeviceManager.device.availableFeatures.features().independentBlend();
        if (DeviceManager.deviceProperties != null && state.colorFormats.length > DeviceManager.deviceProperties.limits().maxColorAttachments()
                || !ColorBlendAttachmentState.supported(state.colorFormats, state.attachmentBlendStates,
                state.attachmentColorMasks, independentBlend, DeviceManager.dualSourceDrawBuffers)) {
            net.vulkanmod.vulkan.VRenderSystem.getCompatState().errors().record(
                    net.vulkanmod.integration.opengl.GlCompatErrors.GL_INVALID_OPERATION);
            return 0L;
        }
        if (PipelineState.AssemblyRasterState.decodePolygonMode(state.assemblyRasterState) != VK_POLYGON_MODE_FILL
                && !DeviceManager.fillModeNonSolidEnabled()) {
            net.vulkanmod.vulkan.VRenderSystem.getCompatState().errors().record(0x502); return 0L;
        }
        long existingHandle = graphicsPipelines.getLong(state);
        if (existingHandle != 0L || graphicsPipelines.containsKey(state)) {
            return existingHandle;
        }

        long createdHandle = this.createGraphicsPipeline(state);
        graphicsPipelines.put(state, createdHandle);
        return createdHandle;
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.PIPELINE, perfStart);
        }
    }

    private long createGraphicsPipeline(PipelineState state) {
        try (MemoryStack stack = stackPush()) {
            ByteBuffer entryPoint = stack.UTF8("main");

            boolean hasTessellation = tessControlShaderModule != 0 || tessEvaluationShaderModule != 0;
            Validate.isTrue(!hasTessellation || (tessControlShaderModule != 0 && tessEvaluationShaderModule != 0),
                    "Tessellation pipeline is missing one of its shader stages");
            int shaderStageCount = (rasterizerDiscard ? 1 : 2) + (hasTessellation ? 2 : 0) + (geomShaderModule != 0 ? 1 : 0);
            VkPipelineShaderStageCreateInfo.Buffer shaderStages = VkPipelineShaderStageCreateInfo.calloc(shaderStageCount, stack);

            VkPipelineShaderStageCreateInfo vertShaderStageInfo = shaderStages.get(0);

            vertShaderStageInfo.sType(VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO);
            vertShaderStageInfo.stage(VK_SHADER_STAGE_VERTEX_BIT);
            vertShaderStageInfo.module(vertShaderModule);
            vertShaderStageInfo.pName(entryPoint);

            int nextStageIndex = 1;
            if (hasTessellation) {
                VkPipelineShaderStageCreateInfo tessControlShaderStageInfo = shaderStages.get(nextStageIndex++);
                tessControlShaderStageInfo.sType(VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO);
                tessControlShaderStageInfo.stage(VK_SHADER_STAGE_TESSELLATION_CONTROL_BIT);
                tessControlShaderStageInfo.module(tessControlShaderModule);
                tessControlShaderStageInfo.pName(entryPoint);

                VkPipelineShaderStageCreateInfo tessEvaluationShaderStageInfo = shaderStages.get(nextStageIndex++);
                tessEvaluationShaderStageInfo.sType(VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO);
                tessEvaluationShaderStageInfo.stage(VK_SHADER_STAGE_TESSELLATION_EVALUATION_BIT);
                tessEvaluationShaderStageInfo.module(tessEvaluationShaderModule);
                tessEvaluationShaderStageInfo.pName(entryPoint);
            }
            if (geomShaderModule != 0) {
                VkPipelineShaderStageCreateInfo geomShaderStageInfo = shaderStages.get(nextStageIndex++);
                geomShaderStageInfo.sType(VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO);
                geomShaderStageInfo.stage(VK_SHADER_STAGE_GEOMETRY_BIT);
                geomShaderStageInfo.module(geomShaderModule);
                geomShaderStageInfo.pName(entryPoint);
            }

            if (!rasterizerDiscard) {
                shaderStages.get(nextStageIndex)
                        .sType(VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                        .stage(VK_SHADER_STAGE_FRAGMENT_BIT)
                        .module(fragShaderModule)
                        .pName(entryPoint);
            }

            // ===> VERTEX STAGE <===

            VkPipelineVertexInputStateCreateInfo vertexInputInfo = VkPipelineVertexInputStateCreateInfo.calloc(stack);
            vertexInputInfo.sType(VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO);

            if (vertexInputDescription != null) {
                vertexInputInfo.pVertexBindingDescriptions(vertexInputDescription.bindingDescriptions);
                vertexInputInfo.pVertexAttributeDescriptions(vertexInputDescription.attributeDescriptions);
            }

            // ===> ASSEMBLY STAGE <===

            final int topology = hasTessellation
                    ? VK_PRIMITIVE_TOPOLOGY_PATCH_LIST
                    : PipelineState.AssemblyRasterState.decodeTopology(state.assemblyRasterState);

            VkPipelineInputAssemblyStateCreateInfo inputAssembly = VkPipelineInputAssemblyStateCreateInfo.calloc(stack);
            inputAssembly.sType(VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO);
            inputAssembly.topology(topology);
            inputAssembly.primitiveRestartEnable(false);

            VkPipelineTessellationStateCreateInfo tessellationState = null;
            if (hasTessellation) {
                tessellationState = VkPipelineTessellationStateCreateInfo.calloc(stack);
                tessellationState.sType(VK_STRUCTURE_TYPE_PIPELINE_TESSELLATION_STATE_CREATE_INFO);
                tessellationState.patchControlPoints(Math.max(1, getTessellationPatchControlPoints()));
            }

            // ===> VIEWPORT & SCISSOR

            VkPipelineViewportStateCreateInfo viewportState = VkPipelineViewportStateCreateInfo.calloc(stack);
            viewportState.sType(VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO);

            viewportState.viewportCount(1);
            viewportState.scissorCount(1);
            if (net.vulkanmod.vulkan.device.DeviceManager.depthClipControlEnabled) {
                // Matrices come from GL callers: keep GL's [-w, w] clip-space depth.
                viewportState.pNext(org.lwjgl.vulkan.VkPipelineViewportDepthClipControlCreateInfoEXT.calloc(stack)
                        .sType$Default().negativeOneToOne(true).address());
            }

            // ===> RASTERIZATION STAGE <===

            final int polygonMode = PipelineState.AssemblyRasterState.decodePolygonMode(state.assemblyRasterState);
            final int cullMode = PipelineState.AssemblyRasterState.decodeCullMode(state.assemblyRasterState);

            VkPipelineRasterizationStateCreateInfo rasterizer = VkPipelineRasterizationStateCreateInfo.calloc(stack);
            rasterizer.sType(VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO);
            rasterizer.depthClampEnable(false);
            rasterizer.rasterizerDiscardEnable(rasterizerDiscard);
            net.vulkanmod.integration.opengl.GlSmallStateDescription.rasterization(rasterizer,polygonMode);
            rasterizer.lineWidth(1.0f);
            rasterizer.cullMode(cullMode);
            rasterizer.frontFace(PipelineState.AssemblyRasterState.decodeGlRowOrder(state.assemblyRasterState)
                    ? (this.frontFace == VK_FRONT_FACE_COUNTER_CLOCKWISE ? VK_FRONT_FACE_CLOCKWISE : VK_FRONT_FACE_COUNTER_CLOCKWISE)
                    : this.frontFace);
            rasterizer.depthBiasEnable(true);

            // ===> MULTISAMPLING <===

            VkPipelineMultisampleStateCreateInfo multisampling = VkPipelineMultisampleStateCreateInfo.calloc(stack);
            net.vulkanmod.integration.opengl.GlSmallStateDescription.multisampling(multisampling,state.smallSampleState,stack);

            // ===> DEPTH TEST <===

            VkPipelineDepthStencilStateCreateInfo depthStencil = VkPipelineDepthStencilStateCreateInfo.calloc(stack);
            depthStencil.sType(VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO);
            boolean hasDepthAttachment = state.renderPass.getFramebuffer().hasDepthAttachment();
            boolean hasStencilAttachment = state.renderPass.getFramebuffer().hasStencilAttachment();
            depthStencil.depthTestEnable(hasDepthAttachment && state.depthStencilState.depthTestEnable());
            depthStencil.depthWriteEnable(hasDepthAttachment && state.depthStencilState.depthWriteEnable());
            depthStencil.depthCompareOp(state.depthStencilState.depthCompareOp());
            depthStencil.depthBoundsTestEnable(false);
            depthStencil.minDepthBounds(0.0f); // Optional
            depthStencil.maxDepthBounds(1.0f); // Optional
            depthStencil.stencilTestEnable(hasStencilAttachment && state.depthStencilState.stencilTestEnable());
            setStencilState(depthStencil.front(), state.depthStencilState.front());
            setStencilState(depthStencil.back(), state.depthStencilState.back());

            // ===> COLOR BLENDING <===

            int colorAttachmentCount = state.colorFormats.length;
            VkPipelineColorBlendAttachmentState.Buffer colorBlendAttachment = VkPipelineColorBlendAttachmentState.calloc(colorAttachmentCount, stack);
            for (int i = 0; i < colorAttachmentCount; i++) {
                VkPipelineColorBlendAttachmentState attachmentState = colorBlendAttachment.get(i);
                int blendState = state.attachmentBlendStates[i];

                ColorBlendAttachmentState.configure(attachmentState,
                        state.colorFormats[i], blendState, state.attachmentColorMasks[i]);
            }

            VkPipelineColorBlendStateCreateInfo colorBlending = VkPipelineColorBlendStateCreateInfo.calloc(stack);
            colorBlending.sType(VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO);
            colorBlending.logicOpEnable(PipelineState.LogicOpState.enable(state.logicOp_i));
            colorBlending.logicOp(PipelineState.LogicOpState.decodeFun(state.logicOp_i));
            colorBlending.pAttachments(colorBlendAttachment);
            colorBlending.blendConstants(stack.floats(0.0f, 0.0f, 0.0f, 0.0f));

            // ===> DYNAMIC STATES <===

            VkPipelineDynamicStateCreateInfo dynamicStates = VkPipelineDynamicStateCreateInfo.calloc(stack);
            dynamicStates.sType(VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO);

            // Renderer replays line width on every small-state change, including triangle draws.
            dynamicStates.pDynamicStates(stack.ints(net.vulkanmod.integration.opengl.GlSmallStateDescription.dynamicStates(true)));

            VkGraphicsPipelineCreateInfo.Buffer pipelineInfo = VkGraphicsPipelineCreateInfo.calloc(1, stack);
            pipelineInfo.sType(VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO);
            pipelineInfo.pStages(shaderStages);
            pipelineInfo.pVertexInputState(vertexInputInfo);
            pipelineInfo.pInputAssemblyState(inputAssembly);
            pipelineInfo.pTessellationState(tessellationState);
            pipelineInfo.pViewportState(viewportState);
            pipelineInfo.pRasterizationState(rasterizer);
            pipelineInfo.pMultisampleState(multisampling);
            pipelineInfo.pDepthStencilState(depthStencil);
            pipelineInfo.pColorBlendState(colorBlending);
            pipelineInfo.pDynamicState(dynamicStates);
            pipelineInfo.layout(pipelineLayout);
            pipelineInfo.basePipelineHandle(VK_NULL_HANDLE);
            pipelineInfo.basePipelineIndex(-1);

            if (!Vulkan.DYNAMIC_RENDERING) {
                pipelineInfo.renderPass(state.renderPass.getId());
                pipelineInfo.subpass(0);
            }
            else {
                //dyn-rendering
                VkPipelineRenderingCreateInfoKHR renderingInfo = VkPipelineRenderingCreateInfoKHR.calloc(stack);
                renderingInfo.sType(KHRDynamicRendering.VK_STRUCTURE_TYPE_PIPELINE_RENDERING_CREATE_INFO_KHR);
                int[] colorFormats = new int[colorAttachmentCount];
                for (int i = 0; i < colorAttachmentCount; i++) {
                    colorFormats[i] = state.colorFormats[i];
                }
                renderingInfo.pColorAttachmentFormats(stack.ints(colorFormats));
                renderingInfo.depthAttachmentFormat(state.renderPass.getFramebuffer().hasDepthAttachment()
                        ? state.renderPass.getFramebuffer().getDepthFormat() : VK_FORMAT_UNDEFINED);
                renderingInfo.stencilAttachmentFormat(state.renderPass.getFramebuffer().hasStencilAttachment()
                        ? state.renderPass.getFramebuffer().getStencilFormat() : VK_FORMAT_UNDEFINED);
                pipelineInfo.pNext(renderingInfo);
            }

            LongBuffer pGraphicsPipeline = stack.mallocLong(1);

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.PIPELINE_CREATE);
            Vulkan.checkResult(vkCreateGraphicsPipelines(DeviceManager.vkDevice, PIPELINE_CACHE, pipelineInfo, null, pGraphicsPipeline),
                               "Failed to create graphics pipeline " + this.name);

            long handle = pGraphicsPipeline.get(0);
            Vulkan.setDebugLabel(stack, VK_OBJECT_TYPE_PIPELINE, handle,
                    "GraphicsPipeline:" + this.name + ":" + state);
            return handle;
        }
    }

    private static void setStencilState(VkStencilOpState target,
                                        net.vulkanmod.integration.opengl.DepthStencilAttachmentState.StencilFaceState source) {
        target.failOp(source.failOp())
                .passOp(source.passOp())
                .depthFailOp(source.depthFailOp())
                .compareOp(source.compareOp())
                .compareMask(source.compareMask())
                .writeMask(source.writeMask())
                .reference(source.reference());
    }

    private void createShaderModules(SPIRVUtils.SPIRV vertSpirv, SPIRVUtils.SPIRV geomSpirv,
                                     SPIRVUtils.SPIRV tessControlSpirv, SPIRVUtils.SPIRV tessEvaluationSpirv,
                                     SPIRVUtils.SPIRV fragSpirv) {
        try {
            this.vertShaderModule = createShaderModule(vertSpirv.bytecode());
            if (geomSpirv != null) {
                this.geomShaderModule = createShaderModule(geomSpirv.bytecode());
            }
            if (tessControlSpirv != null) {
                this.tessControlShaderModule = createShaderModule(tessControlSpirv.bytecode());
                this.tessEvaluationShaderModule = createShaderModule(tessEvaluationSpirv.bytecode());
            }
            this.fragShaderModule = createShaderModule(fragSpirv.bytecode());
        } finally {
            // Shaderc result buffers are temporary startup data; Vulkan shader modules keep their own copy.
            vertSpirv.free();
            if (geomSpirv != null) {
                geomSpirv.free();
            }
            if (tessControlSpirv != null) {
                tessControlSpirv.free();
                tessEvaluationSpirv.free();
            }
            fragSpirv.free();
        }
    }

    private int getTessellationPatchControlPoints() {
        return tessellationPatchControlPoints;
    }

    public void cleanUp() {
        vkDestroyShaderModule(DeviceManager.vkDevice, vertShaderModule, null);
        if (geomShaderModule != 0) {
            vkDestroyShaderModule(DeviceManager.vkDevice, geomShaderModule, null);
        }
        if (tessControlShaderModule != 0) {
            vkDestroyShaderModule(DeviceManager.vkDevice, tessControlShaderModule, null);
        }
        if (tessEvaluationShaderModule != 0) {
            vkDestroyShaderModule(DeviceManager.vkDevice, tessEvaluationShaderModule, null);
        }
        vkDestroyShaderModule(DeviceManager.vkDevice, fragShaderModule, null);

        vertexInputDescription.cleanUp();

        destroyDescriptorSets();

        graphicsPipelines.forEach((state, pipeline) -> {
            vkDestroyPipeline(DeviceManager.vkDevice, pipeline, null);
        });
        graphicsPipelines.clear();

        vkDestroyDescriptorSetLayout(DeviceManager.vkDevice, descriptorSetLayout, null);
        vkDestroyPipelineLayout(DeviceManager.vkDevice, pipelineLayout, null);

        PIPELINES.remove(this);
        Renderer.getInstance().removeUsedPipeline(this);
    }

    static class VertexInputDescription {
        final VkVertexInputAttributeDescription.Buffer attributeDescriptions;
        final VkVertexInputBindingDescription.Buffer bindingDescriptions;

        VertexInputDescription(VertexInputLayout layout) {
            this.bindingDescriptions = layout.bindings().isEmpty() ? null
                    : VkVertexInputBindingDescription.calloc(layout.bindings().size());
            this.attributeDescriptions = layout.attributes().isEmpty() ? null
                    : VkVertexInputAttributeDescription.calloc(layout.attributes().size());
            if (this.bindingDescriptions != null) layout.fillBindings(this.bindingDescriptions);
            if (this.attributeDescriptions != null) layout.fillAttributes(this.attributeDescriptions);
        }

        VertexInputDescription(VertexFormat vertexFormat) {
            if (vertexFormat != null && !vertexFormat.getElements().isEmpty()) {
                this.bindingDescriptions = getBindingDescription(vertexFormat);
                this.attributeDescriptions = getAttributeDescriptions(vertexFormat);
            }
            else {
                this.bindingDescriptions = null;
                this.attributeDescriptions = null;
            }
        }

        void cleanUp() {
            if (this.bindingDescriptions != null) {
                MemoryUtil.memFree(this.bindingDescriptions);
            }
            if (this.attributeDescriptions != null) {
                MemoryUtil.memFree(this.attributeDescriptions);
            }
        }
    }

    private static VkVertexInputBindingDescription.Buffer getBindingDescription(VertexFormat vertexFormat) {
        VkVertexInputBindingDescription.Buffer bindingDescription = VkVertexInputBindingDescription.calloc(1);

        bindingDescription.binding(0);
        bindingDescription.stride(vertexFormat.getVertexSize());
        bindingDescription.inputRate(VK_VERTEX_INPUT_RATE_VERTEX);

        return bindingDescription;
    }

    private static VkVertexInputAttributeDescription.Buffer getAttributeDescriptions(VertexFormat vertexFormat) {
        List<VertexFormatElement> elements = vertexFormat.getElements();

        int size = 0;
        for (VertexFormatElement element : elements) {
            if (element.getUsage() != VertexFormatElement.Usage.PADDING) {
                ++size;
            }
        }

        VkVertexInputAttributeDescription.Buffer attributeDescriptions = VkVertexInputAttributeDescription.calloc(size);

        int attributeIndex = 0;

        for (int i = 0; i < elements.size(); ++i) {
            VertexFormatElement formatElement = elements.get(i);
            VertexFormatElement.Usage usage = formatElement.getUsage();
            if (usage == VertexFormatElement.Usage.PADDING) {
                continue;
            }

            VkVertexInputAttributeDescription posDescription = attributeDescriptions.get(attributeIndex++);
            posDescription.binding(0);
            posDescription.location(attributeIndex - 1);

            VertexFormatElement.Type type = formatElement.getType();
            int elementCount = formatElement.getCount();

            switch (usage) {
                case POSITION -> {
                    switch (type) {
                        // Mod formats reuse POSITION for generic float data (e.g. a vec4 per-star size/distance);
                        // a fixed vec3 format would drop the 4th component and the shader would read 1.0.
                        case FLOAT -> {
                            posDescription.format(switch (elementCount) {
                                case 1 -> VK_FORMAT_R32_SFLOAT;
                                case 2 -> VK_FORMAT_R32G32_SFLOAT;
                                case 3 -> VK_FORMAT_R32G32B32_SFLOAT;
                                case 4 -> VK_FORMAT_R32G32B32A32_SFLOAT;
                                default -> throw new IllegalArgumentException("Invalid FLOAT position component count " + elementCount);
                            });
                        }
                        case SHORT -> {
                            posDescription.format(VK_FORMAT_R16G16B16A16_SINT);
                        }
                        case BYTE -> {
                            posDescription.format(VK_FORMAT_R8G8B8A8_SINT);
                        }
                        default -> throw new RuntimeException(String.format("Unsupported POSITION type: %s", type));
                    }

                }

                case COLOR -> {
                    switch (type) {
                        case FLOAT -> {
                            posDescription.format(switch (elementCount) {
                                case 1 -> VK_FORMAT_R32_SFLOAT;
                                case 2 -> VK_FORMAT_R32G32_SFLOAT;
                                case 3 -> VK_FORMAT_R32G32B32_SFLOAT;
                                case 4 -> VK_FORMAT_R32G32B32A32_SFLOAT;
                                default -> throw new IllegalArgumentException("Invalid FLOAT color component count " + elementCount);
                            });
                        }
                        case UBYTE -> {
                            posDescription.format(VK_FORMAT_R8G8B8A8_UNORM);
                        }
                        case UINT -> {
                            posDescription.format(VK_FORMAT_R32_UINT);
                        }
                        default -> throw new RuntimeException(String.format("Unsupported COLOR type: %s", type));
                    }
                }

                case UV -> {
                    switch (type) {
                        case FLOAT -> {
                            posDescription.format(VK_FORMAT_R32G32_SFLOAT);
                        }
                        case SHORT -> {
                            posDescription.format(VK_FORMAT_R16G16_SINT);
                        }
                        case USHORT -> {
                            posDescription.format(VK_FORMAT_R16G16_UINT);
                        }
                        case UINT -> {
                            posDescription.format(VK_FORMAT_R32_UINT);
                        }
                        case BYTE -> {
                            if (elementCount == 4 && formatElement.getIndex() == 2) {
                                posDescription.format(VK_FORMAT_R8G8B8A8_SNORM);
                            }
                            else if (elementCount == 4 && formatElement.getIndex() == 3) {
                                posDescription.format(VK_FORMAT_R8G8B8A8_SINT);
                            }
                            else {
                                throw new RuntimeException(String.format("Unsupported UV BYTE format: index=%d count=%d",
                                        formatElement.getIndex(), elementCount));
                            }
                        }
                        default -> throw new RuntimeException(String.format("Unsupported UV type: %s", type));
                    }
                }

                case NORMAL -> {
                    posDescription.format(VK_FORMAT_R8G8B8A8_SNORM);
                }

                case GENERIC -> {
                    if (type == VertexFormatElement.Type.SHORT && elementCount == 1) {
                        posDescription.format(VK_FORMAT_R16_SINT);
                    }
                    else if (type == VertexFormatElement.Type.INT && elementCount == 1) {
                        posDescription.format(VK_FORMAT_R32_SINT);
                    }
                    else if (type == VertexFormatElement.Type.BYTE && elementCount == 4) {
                        posDescription.format(VK_FORMAT_R8G8B8A8_SINT);
                    }
                    else {
                        throw new RuntimeException(String.format("Unknown format: %s", usage));
                    }
                }

                default -> throw new RuntimeException(String.format("Unknown format: %s", usage));
            }

            posDescription.offset(((VertexFormatMixed) (vertexFormat)).getOffset(i));
        }

        return attributeDescriptions.rewind();
    }
}
