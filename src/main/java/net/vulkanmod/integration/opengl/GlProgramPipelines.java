package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.integration.opengl.shader.GlShaderProgramStore;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.SPIRVUtils;
import net.vulkanmod.vulkan.shader.VertexInputLayout;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkFormatProperties;
import org.lwjgl.vulkan.VkPhysicalDeviceLimits;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.TexelBufferDescriptor;
import net.vulkanmod.vulkan.shader.descriptor.UBO;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.vulkan.VK10.*;

/** Vulkan executables for the explicit compatibility-program owner only. */
public final class GlProgramPipelines {
    /** Result of real context/resource validation. Failure is program status/log,
     * not a GL API error. No program selection, descriptor allocation or draw occurs.
     */
    public record Validation(boolean valid, String log) { }

    public static Validation validate(GlShaderProgramStore store, GlShaderProgramStore.Executable executable) {
        if (store == null || executable == null || !store.isExecutableLive(executable))
            return invalid("No live executable from the most recent successful link");
        if (store.getProgrami(executable.program(), 0x8B82) == 0)
            return invalid("The most recent program link failed; an older current executable cannot validate it");
        if (!executable.samplerUnitsCompatible())
            return invalid("Different active sampler types use the same texture unit");
        // There is deliberately no fallback device/context created by ValidateProgram.
        if (DeviceManager.physicalDevice == null || DeviceManager.deviceProperties == null || DeviceManager.vkDevice == null)
            return invalid("Limited: Vulkan device is not initialized; current resource/device compatibility cannot be proved");
        Renderer renderer = Renderer.getInstance();
        if (renderer == null) return invalid("Limited: renderer/default framebuffer is not initialized");
        var state = VRenderSystem.getCompatState();
        var limits = DeviceManager.deviceProperties.limits();
        boolean[] locations = new boolean[Math.min(GlShaderProgramStore.MAX_VERTEX_ATTRIBS, limits.maxVertexInputAttributes())];
        for (var input : executable.inputs()) {
            int first = input.location(), width = input.locationWidth();
            if (first < 0 || width < 1 || first > locations.length - width)
                return invalid("Linked vertex input exceeds device locations: " + input.name());
            for (int location = first; location < first + width; location++) {
                if (locations[location]) return invalid("Linked vertex inputs overlap at location " + location);
                locations[location] = true;
            }
        }
        int outputLimit = Math.min(state.maxDrawBuffers(), Math.min(limits.maxFragmentOutputAttachments(), limits.maxColorAttachments()));
        if (!net.vulkanmod.integration.opengl.shader.GlFragmentOutputLimits.validateOutputLimit(executable, outputLimit))
            return invalid("Linked fragment output range or dual-source index is not supported by the current device");
        if (!fitsDescriptorLimits(executable, limits))
            return invalid("Linked sampler/uniform descriptor layout exceeds current Vulkan device limits");
        for (var block : executable.uniformBlocks()) {
            int binding = executable.uniformBlockBinding(block.index());
            if (binding < 0 || binding >= net.vulkanmod.gl.GlBufferLimits.UNIFORM_BUFFER_BINDINGS
                    || block.size() < 1)
                return invalid("Uniform block binding or size is unsupported: " + block.name());
            var info = VkGlBuffer.getUniformBindingInfo(binding);
            var buffer = info == null ? null : VkGlBuffer.getBuffer(info.buffer());
            if (buffer == null || buffer.isMapped() || info.offset() < 0 || info.size() < block.size()
                    || info.offset() > buffer.byteSize() || info.size() > buffer.byteSize() - info.offset())
                return invalid("Uniform block has no unmapped, sufficiently large live buffer range: " + block.name());
        }
        if (net.vulkanmod.gl.VkGlFramebuffer.glCheckFramebufferStatus(0x8CA9) != GlFramebufferPlan.COMPLETE)
            return invalid("Current draw framebuffer is incomplete");
        var glFramebuffer = net.vulkanmod.gl.VkGlFramebuffer.getBoundFramebuffer();
        var framebuffer = glFramebuffer == null ? renderer.getBoundFramebuffer() : glFramebuffer.getFramebuffer();
        if (framebuffer == null || glFramebuffer != null && glFramebuffer.getRenderPass() == null)
            return invalid("Limited: current draw framebuffer has no prepared Vulkan backend");
        var framebufferPlan = framebuffer.getCompatPlan();
        if (framebufferPlan != null && framebufferPlan.backendLimitation() != null)
            return invalid("Limited: " + framebufferPlan.backendLimitation());
        if (framebuffer.getColorOutputCount() > outputLimit)
            return invalid("Current draw routing exceeds the device color-output limit");
        boolean[] outputLocations = new boolean[outputLimit];
        for (var output : executable.fragmentOutputs()) {
            if (output.index() != 0) continue; // second blend source: shares location 0, feeds no attachment
            for (int location = output.location(); location < output.location() + output.count(); location++) {
                if (outputLocations[location]) return invalid("Linked fragment outputs overlap at location " + location);
                outputLocations[location] = true;
                var target = framebufferPlan == null ? null : framebufferPlan.colorAtLocation(location);
                if (target != null && output.numericType() != target.category().numericClass())
                    return invalid("Limited: fragment output numeric type does not match its draw attachment: " + output.name());
                if (framebufferPlan == null && location < framebuffer.getColorOutputCount()) {
                    int format = framebuffer.getColorOutputFormat(location);
                    if (format != VK_FORMAT_UNDEFINED && (output.numericType() != 0) != GlSamplerBindings.isIntegerFormat(format))
                        return invalid("Limited: fragment output numeric type does not match the current framebuffer: " + output.name());
                }
            }
        }
        int[] formats = new int[framebuffer.getColorOutputCount()], blends = new int[formats.length], masks = new int[formats.length];
        int sharedBlend = net.vulkanmod.vulkan.shader.PipelineState.BlendState.getState(state);
        int[] explicitBlend = net.vulkanmod.vulkan.shader.PipelineState.perAttachmentBlendStates;
        for (int i = 0; i < formats.length; i++) {
            formats[i] = framebuffer.getColorOutputFormat(i);
            masks[i] = state.indexedColorMask(i);
            blends[i] = explicitBlend != null && i < explicitBlend.length ? explicitBlend[i]
                    : (sharedBlend & ~net.vulkanmod.vulkan.shader.PipelineState.BlendState.ENABLE_BIT)
                    | (state.indexedBlendEnabled(i) ? net.vulkanmod.vulkan.shader.PipelineState.BlendState.ENABLE_BIT : 0);
        }
        boolean independentBlend = DeviceManager.device != null && DeviceManager.device.availableFeatures.features().independentBlend();
        if (!net.vulkanmod.vulkan.shader.ColorBlendAttachmentState.supported(formats, blends, masks, independentBlend, DeviceManager.dualSourceDrawBuffers))
            return invalid("Limited: current indexed blend/mask state requires independentBlend, or dual-source blending exceeds the device limit");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkFormatProperties properties = VkFormatProperties.calloc(stack);
            for (var sampler : executable.samplers()) {
                int unit = executable.samplerUnit(sampler.name());
                if (unit < 0 || unit >= state.samplers().unitCount()) return invalid("Sampler unit out of range: " + sampler.name());
                if (sampler.typeInfo().buffer()) {
                    String problem = GlTexelBuffers.problem(unit, sampler.typeInfo());
                    if (problem != null) return invalid("Sampler " + sampler.name() + ": " + problem);
                    continue;
                }
                var texture = VkGlTexture.getTexture(state.textureBinding(unit, sampler.target()));
                var image = texture == null ? null : texture.getVulkanImage();
                if (image == null || texture.getTarget() != sampler.target() || image.viewType != sampler.typeInfo().viewType())
                    return invalid("Sampler has no image of its linked target/view type: " + sampler.name());
                var effective = state.samplers().effectiveParameters(unit, texture.samplerParameters());
                if (effective == null || !texture.samplingComplete(effective)) return invalid("Sampler/texture combination is incomplete: " + sampler.name());
                int base = texture.baseLevel(), last = Math.min(texture.maxLevel(), image.mipLevels - 1);
                if (base < 0 || last < base) return invalid("Texture sampling mip range is empty: " + sampler.name());
                // Same conservative feedback-loop rule as the descriptor backend;
                // no image view is created merely to validate the program.
                if (framebufferPlan != null) {
                    for (var attachment : framebufferPlan.physicalAttachments())
                        if (attachment.image() == image.getId() && attachment.mip() >= base && attachment.mip() <= last)
                            return invalid("Limited: sampler overlaps an active framebuffer image subresource: " + sampler.name());
                } else {
                    for (var attachment : framebuffer.getColorAttachments()) if (attachment == image)
                        return invalid("Limited: sampler aliases an active framebuffer color image: " + sampler.name());
                    if (framebuffer.getDepthAttachment() == image || framebuffer.getStencilAttachment() == image)
                        return invalid("Limited: sampler aliases an active framebuffer depth/stencil image: " + sampler.name());
                }
                vkGetPhysicalDeviceFormatProperties(DeviceManager.physicalDevice, image.format, properties);
                int[] swizzle = texture.swizzle();
                boolean identity = swizzle[0] == 0x1903 && swizzle[1] == 0x1904 && swizzle[2] == 0x1905 && swizzle[3] == 0x1906;
                var imageInfo = new GlSamplerBindings.ImageInfo(image.format, image.viewType, last - base + 1,
                        properties.optimalTilingFeatures(), identity, image.arrayLayers, image.depth, state.cubeMapSeamless());
                float maxBias = limits.maxSamplerLodBias();
                // Reuse the real format/filter/compare checks and pure descriptor
                // builder, but never allocate or fabricate a Vulkan sampler handle.
                boolean[] representable = {false};
                GlSamplerBindings.resolveParameters(effective, sampler.type(), imageInfo,
                        (parameters, info) -> {
                            representable[0] = GlSamplerDescription.describe(parameters, info.format(), info.mipLevels(),
                                    GlSamplerBindings.isIntegerFormat(info.format()), maxBias, maxBias, ignored -> {}) != null;
                            return 0L; // Validation deliberately returns no native handle.
                        }, ignored -> {});
                if (!representable[0]) return invalid("Limited: sampler format/filter/compare/border state is not representable: " + sampler.name());
            }
        }
        return new Validation(true, "Validated current linked executable, resource bindings and Vulkan device layout; no draw or resource allocation performed");
    }

    private static Validation invalid(String message) { return new Validation(false, message); }

    private record Key(int program, long generation, Object inputLayout, boolean discard) { }
    private record Entry(GlShaderProgramStore.Executable executable, GraphicsPipeline pipeline) { }
    private final Map<Key, Entry> cache = new HashMap<>();
    private long created;

    GraphicsPipeline prepare(GlShaderProgramStore store, GlShaderProgramStore.Executable executable, VertexFormat format) {
        return prepare(store, executable, format, null);
    }

    GraphicsPipeline prepareNative(GlShaderProgramStore store, GlShaderProgramStore.Executable executable, VertexInputLayout layout) {
        if (!validVertexLayout(layout)) return null;
        return prepare(store, executable, null, layout);
    }

    private GraphicsPipeline prepare(GlShaderProgramStore store, GlShaderProgramStore.Executable executable,
                                     VertexFormat format, VertexInputLayout layout) {
        cache.entrySet().removeIf(item -> {
            if (store.isExecutableLive(item.getValue().executable)) return false;
            item.getValue().pipeline.scheduleCleanUp();
            return true;
        });
        // Validate every draw, including cache hits: bindings and backing storage are mutable GL state.
        if (!executable.samplerUnitsCompatible()) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION);
            return null;
        }
        for (var block : executable.uniformBlocks()) {
            if (!VkGlBuffer.validateUniformBinding(executable.uniformBlockBinding(block.index()), block.size())) return null;
        }
        Key key = new Key(executable.program(), executable.generation(), layout == null ? format : layout, GlTransformFeedback.discard);
        Entry entry = cache.get(key);
        if (entry == null) {
            if (!validDeviceLayout(executable)) return null;
            if (layout == null) validateInput(executable, format);
            List<UBO> blocks = new ArrayList<>();
            if (hasPackedUniformBlock(executable)) blocks.add(new PackedBlock(executable));
            for (var block : executable.uniformBlocks()) {
                blocks.add(new GlBufferUniformBlock(block.name(), block.binding(), executable.uniformBlockStages(block.index()),
                        block.size(), () -> executable.uniformBlockBinding(block.index())));
            }
            List<ImageDescriptor> images = new ArrayList<>();
            List<TexelBufferDescriptor> texelBuffers = new ArrayList<>();
            for (var sampler : executable.samplers()) {
                if (sampler.typeInfo().buffer()) texelBuffers.add(new TexelBufferDescriptor(sampler.binding(), sampler.stages(), sampler.name()));
                else images.add(new ImageDescriptor(sampler.binding(), sampler.type(), sampler.name(), sampler.slot()));
            }
            String name = "gl_program_" + executable.program() + "_" + executable.generation();
            Pipeline.Builder builder = layout == null ? new Pipeline.Builder(format, name)
                    : Pipeline.Builder.explicit(layout, name);
            builder.rasterizerDiscard = key.discard();
            builder.setUniforms(blocks, images);
            builder.setTexelBuffers(texelBuffers);
            SPIRVUtils.SPIRV vertex = spirv(executable.vertexSpirv());
            SPIRVUtils.SPIRV fragment = null;
            try {
                fragment = spirv(executable.fragmentSpirv());
                builder.setSPIRVs(vertex, fragment);
                entry = new Entry(executable, builder.createGraphicsPipeline());
            } catch (RuntimeException | Error failure) {
                vertex.free();
                if (fragment != null) fragment.free();
                throw failure;
            }
            cache.put(key, entry);
            created++;
        }
        var state = VRenderSystem.getCompatState();
        Map<Integer, VTextureSelector.TextureBinding> previousBindings = new HashMap<>();
        try {
            for (var sampler : executable.samplers()) {
                int unit = executable.samplerUnit(sampler.name());
                if (unit < 0 || unit >= state.samplers().unitCount()) {
                    state.errors().record(GlCompatErrors.GL_INVALID_OPERATION); return null;
                }
                if (sampler.typeInfo().buffer()) {
                    long view = GlTexelBuffers.bind(unit, sampler.typeInfo());
                    if (view == 0L) return null; // bind recorded the GL error
                    for (TexelBufferDescriptor descriptor : entry.pipeline.getTexelBuffers())
                        if (descriptor.getBinding() == sampler.binding()) descriptor.setView(view);
                    continue;
                }
                var texture = VkGlTexture.getTexture(state.textureBinding(unit,sampler.target()));
                var image = texture == null ? null : texture.getVulkanImage();
                if (image == null || texture.getTarget()!=sampler.target() || image.viewType!=sampler.typeInfo().viewType()) {
                    state.errors().record(GlCompatErrors.GL_INVALID_OPERATION); return null;
                }
                var effective=state.samplers().effectiveParameters(unit,texture.samplerParameters());
                if(!texture.samplingComplete(effective)) {
                    state.errors().record(GlCompatErrors.GL_INVALID_OPERATION); return null;
                }
                previousBindings.computeIfAbsent(sampler.slot(), VTextureSelector::captureBinding);
                int base=texture.baseLevel(), last=Math.min(texture.maxLevel(),image.mipLevels-1);
                if(base<0 || last<base) {
                    state.errors().record(GlCompatErrors.GL_INVALID_OPERATION); return null;
                }
                long view;
                try {view=texture.getSampledView();}
                catch(IllegalArgumentException|IllegalStateException failure) {
                    state.errors().record(GlCompatErrors.GL_INVALID_OPERATION); return null;
                }
                if(view==0L) {state.errors().record(GlCompatErrors.GL_INVALID_OPERATION);return null;}
                VTextureSelector.bindSampledViewFromUnit(sampler.slot(),unit,image,
                        new VTextureSelector.SampledView(view,image.getSampler(),base,last-base+1));
                int[] swizzle=texture.swizzle();
                boolean identity=swizzle[0]==0x1903&&swizzle[1]==0x1904&&swizzle[2]==0x1905&&swizzle[3]==0x1906;
                for(ImageDescriptor descriptor:entry.pipeline.getImageDescriptors())if(descriptor.imageIdx==sampler.slot())
                    descriptor.setCompatibilityTextureParameters(texture.samplerParameters(),identity);
            }
            // Resolve every override before any descriptor update or draw. This
            // runs for cached pipelines too and rereads mutable context state.
            for (ImageDescriptor descriptor : entry.pipeline.getImageDescriptors()) {
                if (descriptor.useSampler && descriptor.tryResolveSampler(descriptor.getImage()) == 0L) {
                    Renderer.getInstance().rejectDraw();
                    return null;
                }
            }
            net.vulkanmod.vulkan.DrawRecorder.bind(entry.pipeline,
                    net.vulkanmod.vulkan.DrawRecorder.Textures.SCOPED_GL_UNITS);
            return entry.pipeline;
        } finally {
            // Vulkan descriptors already hold the selected handles. Restore the
            // selectors immediately so subsequent MC work sees its own units.
            previousBindings.forEach((slot, binding) -> binding.restore(slot));
        }
    }

    private static boolean validVertexLayout(VertexInputLayout layout) {
        if (DeviceManager.deviceProperties == null || DeviceManager.physicalDevice == null) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION); return false;
        }
        var limits = DeviceManager.deviceProperties.limits();
        boolean valid = layout.bindings().size() <= limits.maxVertexInputBindings()
                && layout.attributes().size() <= limits.maxVertexInputAttributes();
        for (var binding : layout.bindings()) valid &= binding.binding() < limits.maxVertexInputBindings()
                && binding.stride() <= Integer.toUnsignedLong(limits.maxVertexInputBindingStride());
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkFormatProperties properties = VkFormatProperties.calloc(stack);
            for (var attribute : layout.attributes()) {
                valid &= attribute.location() < limits.maxVertexInputAttributes()
                        && attribute.offset() <= Integer.toUnsignedLong(limits.maxVertexInputAttributeOffset());
                vkGetPhysicalDeviceFormatProperties(DeviceManager.physicalDevice, attribute.format(), properties);
                valid &= (properties.bufferFeatures() & VK_FORMAT_FEATURE_VERTEX_BUFFER_BIT) != 0;
            }
        }
        if (!valid) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION);
            if (!vertexLimitLogged) {
                vertexLimitLogged = true;
                net.vulkanmod.Initializer.LOGGER.warn("GL native vertex layout rejected: bindings={} attributes={} maxStride={} maxOffset={}",
                        layout.bindings(), layout.attributes(), Integer.toUnsignedLong(limits.maxVertexInputBindingStride()),
                        Integer.toUnsignedLong(limits.maxVertexInputAttributeOffset()));
            }
        }
        return valid;
    }
    private static boolean vertexLimitLogged;

    private static boolean validDeviceLayout(GlShaderProgramStore.Executable executable) {
        if (DeviceManager.deviceProperties == null) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION);
            return false;
        }
        var limits = DeviceManager.deviceProperties.limits();
        int outputLimit=Math.min(VRenderSystem.getCompatState().maxDrawBuffers(),
                Math.min(limits.maxFragmentOutputAttachments(),limits.maxColorAttachments()));
        if(!net.vulkanmod.integration.opengl.shader.GlFragmentOutputLimits.validateOutputLimit(executable,outputLimit)) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION);
            return false;
        }
        if (!fitsDescriptorLimits(executable, limits)) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION);
            net.vulkanmod.Initializer.LOGGER.warn("GL compatibility program {} descriptor layout exceeds Vulkan device limits",
                    executable.program());
            return false;
        }
        return true;
    }

    private static boolean fitsDescriptorLimits(GlShaderProgramStore.Executable executable,
                                                VkPhysicalDeviceLimits limits) {
        // Vulkan exposes uint32_t limits. Some drivers advertise UINT32_MAX, represented as -1 by LWJGL.
        long maxRange = Integer.toUnsignedLong(limits.maxUniformBufferRange());
        if (hasPackedUniformBlock(executable) && executable.uniformSize() > maxRange) return false;
        for (var block : executable.uniformBlocks()) {
            if (block.size() > maxRange) return false;
        }
        int uniforms = executable.uniformBlocks().size() + (hasPackedUniformBlock(executable) ? 1 : 0);
        int samplers = executable.samplers().size();
        return samplers <= Integer.toUnsignedLong(limits.maxDescriptorSetSamplers())
                && samplers <= Integer.toUnsignedLong(limits.maxDescriptorSetSampledImages())
                && uniforms <= Integer.toUnsignedLong(limits.maxDescriptorSetUniformBuffersDynamic())
                && uniforms <= Integer.toUnsignedLong(limits.maxDescriptorSetUniformBuffers())
                && fitsStageLimits(executable, limits, VK_SHADER_STAGE_VERTEX_BIT)
                && fitsStageLimits(executable, limits, VK_SHADER_STAGE_FRAGMENT_BIT);
    }

    private static boolean fitsStageLimits(GlShaderProgramStore.Executable executable,
                                           VkPhysicalDeviceLimits limits, int stage) {
        int uniforms = uniformDescriptorsForStage(executable, stage);
        long samplers = executable.samplers().stream().filter(s -> (s.stages() & stage) != 0).count();
        return samplers <= Integer.toUnsignedLong(limits.maxPerStageDescriptorSamplers())
                && samplers <= Integer.toUnsignedLong(limits.maxPerStageDescriptorSampledImages())
                && uniforms <= Integer.toUnsignedLong(limits.maxPerStageDescriptorUniformBuffers())
                && uniforms + samplers <= Integer.toUnsignedLong(limits.maxPerStageResources());
    }

    private static boolean hasPackedUniformBlock(GlShaderProgramStore.Executable executable) {
        return executable.uniformSize() > 0 && executable.packedUniformStages() != 0;
    }

    private static int uniformDescriptorsForStage(GlShaderProgramStore.Executable executable, int stage) {
        int count = hasPackedUniformBlock(executable) && (executable.packedUniformStages() & stage) != 0 ? 1 : 0;
        for (var block : executable.uniformBlocks()) if ((executable.uniformBlockStages(block.index()) & stage) != 0) count++;
        return count;
    }

    private static SPIRVUtils.SPIRV spirv(byte[] bytes) {
        ByteBuffer data = MemoryUtil.memAlloc(bytes.length);
        data.put(bytes).flip();
        return new SPIRVUtils.SPIRV(data);
    }

    private static void validateInput(GlShaderProgramStore.Executable executable, VertexFormat format) {
        // The engine assigns vertex locations in non-padding element order; names are not MC aliases.
        List<com.mojang.blaze3d.vertex.VertexFormatElement> elements = new ArrayList<>();
        for (var element : format.getElements()) {
            if (element.getUsage() != com.mojang.blaze3d.vertex.VertexFormatElement.Usage.PADDING) elements.add(element);
        }
        for (var input : executable.inputs()) {
            if (input.location() < 0 || input.location() >= elements.size())
                throw new IllegalArgumentException("Program input " + input.name() + " missing from vertex format " + format);
            var element = elements.get(input.location());
            String type = input.type();
            int components = type.equals("float") || type.equals("int") ? 1
                    : type.matches("[iu]?vec[234]") ? type.charAt(type.length() - 1) - '0' : -1;
            if (components != element.getCount())
                throw new IllegalArgumentException("Program input " + input.name() + ':' + type + " disagrees with " + element);
            boolean integerInput = type.startsWith("ivec") || type.startsWith("uvec") || type.equals("int") || type.equals("uint");
            boolean integerElement = element.getUsage() == com.mojang.blaze3d.vertex.VertexFormatElement.Usage.UV
                    && element.getType() != com.mojang.blaze3d.vertex.VertexFormatElement.Type.FLOAT;
            if (integerInput != integerElement)
                throw new IllegalArgumentException("Program input numeric category mismatch: " + input.name());
        }
    }

    long created() { return created; }
    void close() {
        for (var value : cache.values()) value.pipeline.scheduleCleanUp();
        cache.clear();
    }

    /** Independent std140 packing from the program compiler; legacy field layout is untouched. */
    private static final class PackedBlock extends UBO {
        private final GlShaderProgramStore.Executable executable;
        PackedBlock(GlShaderProgramStore.Executable executable) {
            super("GL program " + executable.program(), 0, executable.packedUniformStages(),
                    executable.uniformSize(), List.of());
            this.executable = executable;
        }
        @Override public void update(long ptr) {
            ByteBuffer data = executable.uniformData();
            if (!data.isDirect() || data.remaining() != getSize())
                throw new IllegalStateException("Invalid packed program uniform block");
            MemoryUtil.memCopy(MemoryUtil.memAddress(data), ptr, getSize());
        }
    }
}
