package net.vulkanmod.render;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.pipeline.MainTarget;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager.DestFactor;
import com.mojang.blaze3d.platform.GlStateManager.SourceFactor;
import com.mojang.blaze3d.shaders.BlendMode;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EffectInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.vulkanmod.Initializer;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.gpu.BlendFunction;
import net.vulkanmod.gpu.DepthTestFunction;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.RenderPass;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.gpu.vulkan.VulkanTextures;
import net.vulkanmod.interfaces.EffectMixed;
import net.vulkanmod.interfaces.RenderTargetClearAccess;
import net.vulkanmod.render.texture.ImageUploadHelper;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.IntSupplier;

import static org.lwjgl.vulkan.VK10.VK_FORMAT_D32_SFLOAT;

/** Routes Vulkan post effects into GPU API texture passes when their inputs and attachments are representable. */
public final class PostGpuRouting {
    public static final boolean ENABLED = Boolean.getBoolean("vulkanmod.postGpuApi") && BackendSelection.isVulkan();
    private static long nextPipelineId;

    static {
        if (ENABLED) {
            Initializer.LOGGER.info("Offscreen post effects go through the GPU API");
        }
    }

    private PostGpuRouting() {}

    public static boolean supportsTransparency() {
        return ENABLED && Vulkan.getDefaultDepthFormat() == VK_FORMAT_D32_SFLOAT;
    }

    public static Effect describe(String name, JsonObject config, String vertexName, String fragmentName,
                                  boolean vanillaProgram) {
        ResourceLocation effect = ResourceLocation.parse(name);
        ResourceLocation label = ResourceLocation.fromNamespaceAndPath("vulkanmod",
                "post_effect/" + effect.getNamespace() + "/" + effect.getPath() + "/" + ++nextPipelineId);
        RenderPipeline.Builder builder = RenderPipeline.builder(label)
                .withVertexShader(shader(vertexName)).withFragmentShader(shader(fragmentName))
                .withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.QUADS)
                .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false).withCull(false);
        for (var node : GsonHelper.getAsJsonArray(config, "uniforms", new JsonArray())) {
            JsonObject uniform = GsonHelper.convertToJsonObject(node, "uniform");
            builder.withUniform(GsonHelper.getAsString(uniform, "name"),
                    uniformType(GsonHelper.getAsString(uniform, "type"), GsonHelper.getAsInt(uniform, "count")));
        }
        for (var node : GsonHelper.getAsJsonArray(config, "samplers", new JsonArray())) {
            builder.withSampler(GsonHelper.getAsString(GsonHelper.convertToJsonObject(node, "sampler"), "name"));
        }
        BlendFunction blend = blend(GsonHelper.getAsJsonObject(config, "blend", null));
        // The outline's first pass inherits blending disabled on the old Vulkan path: the previous frame's
        // final blit cached this same mode, then compositing disabled it. Preserve that silhouette brightness.
        boolean stockOutline = vanillaProgram && effect.equals(ResourceLocation.tryParse("minecraft:entity_outline"));
        if (blend != null && !stockOutline) {
            builder.withBlend(blend);
        }
        return new Effect(name, builder.build());
    }

    private static ResourceLocation shader(String program) {
        ResourceLocation location = ResourceLocation.parse(program);
        return ResourceLocation.fromNamespaceAndPath(location.getNamespace(), "program/" + location.getPath());
    }

    private static UniformType uniformType(String type, int count) {
        if (type.equals("float")) {
            return switch (count) {
                case 1 -> UniformType.FLOAT;
                case 2 -> UniformType.VEC2;
                case 3 -> UniformType.VEC3;
                case 4 -> UniformType.VEC4;
                default -> throw new IllegalArgumentException("Unsupported post-effect float count " + count);
            };
        }
        if (type.equals("matrix4x4") && count == 16) return UniformType.MAT4;
        if (type.equals("int") && count == 1) return UniformType.INT;
        throw new IllegalArgumentException("Unsupported post-effect uniform " + type + " with " + count + " components");
    }

    @Nullable
    private static BlendFunction blend(@Nullable JsonObject blend) {
        if (blend == null || EffectInstance.parseBlendNode(blend).isOpaque()) {
            return null;
        }
        String source = GsonHelper.getAsString(blend, "srcrgb", "one");
        String destination = GsonHelper.getAsString(blend, "dstrgb", "zero");
        boolean separate = blend.has("srcalpha") || blend.has("dstalpha");
        int op = BlendMode.stringToBlendFunc(GsonHelper.getAsString(blend, "func", "add"));
        for (BlendFunction.Operation operation : BlendFunction.Operation.values()) {
            if (operation != BlendFunction.Operation.INHERIT && operation.glValue() == op) {
                return new BlendFunction(sourceFactor(source), destFactor(destination),
                        sourceFactor(separate ? GsonHelper.getAsString(blend, "srcalpha", "one") : source),
                        destFactor(separate ? GsonHelper.getAsString(blend, "dstalpha", "zero") : destination), operation);
            }
        }
        throw new IllegalArgumentException("Unsupported post-effect blend operation " + op);
    }

    private static SourceFactor sourceFactor(String name) {
        int value = BlendMode.stringToBlendFactor(name);
        for (SourceFactor factor : SourceFactor.values()) {
            if (factor.value == value) return factor;
        }
        throw new IllegalArgumentException("Unsupported source blend factor " + name);
    }

    private static DestFactor destFactor(String name) {
        int value = BlendMode.stringToBlendFactor(name);
        for (DestFactor factor : DestFactor.values()) {
            if (factor.value == value) return factor;
        }
        throw new IllegalArgumentException("Unsupported destination blend factor " + name);
    }

    public static boolean process(EffectInstance effect, RenderTarget input, RenderTarget output, Matrix4f projection,
                                  float time, List<IntSupplier> auxAssets, List<String> auxNames,
                                  List<Integer> auxWidths, List<Integer> auxHeights) {
        // The main target uses a different viewport orientation and has no ordinary GL framebuffer.
        if (!ENABLED || net.vulkanmod.interfaces.PrimaryMainTarget.isPrimary(output) || !Renderer.isRecording() || projection == null) {
            return false;
        }
        EffectMixed access = EffectMixed.of(effect);
        Effect routed = access.getGpuPostEffect();
        if (routed == null) {
            return false;
        }
        GpuDevice device = GpuDevice.get();
        GpuTexture color = texture(output.getColorTextureId(), GpuTexture.USAGE_RENDER_ATTACHMENT);
        GpuTexture depth = output.useDepth ? texture(output.getDepthTextureId(), GpuTexture.USAGE_RENDER_ATTACHMENT) : null;
        if (color == null || color.format().isDepth() || color.width() != output.width || color.height() != output.height
                || (output.useDepth && (depth == null || !depth.format().isDepth()
                || depth.width() != color.width() || depth.height() != color.height()))) {
            return false;
        }
        Map<String, Sample> samples = new HashMap<>();
        for (String name : routed.pipeline.samplers()) {
            int id;
            int auxiliary = auxNames.lastIndexOf(name);
            if (auxiliary >= 0) {
                id = auxAssets.get(auxiliary).getAsInt();
            } else if (name.equals("DiffuseSampler")) {
                id = input.getColorTextureId();
            } else {
                IntSupplier supplier = access.getPostSampler(name);
                if (supplier == null) return false;
                id = supplier.getAsInt();
            }
            VulkanImage image = image(id);
            GpuTexture texture = texture(image, GpuTexture.USAGE_TEXTURE_BINDING);
            if (texture == null || texture == color || texture == depth) {
                return false;
            }
            samples.put(name, new Sample(device.createTextureView(texture), image));
        }
        if (!device.preparePipeline(routed.pipeline)) {
            return false;
        }
        for (String name : routed.pipeline.uniforms().keySet()) {
            if (effect.getUniform(name) == null) return false;
        }

        var window = Minecraft.getInstance().getWindow();
        effect.safeGetUniform("ProjMat").set(projection);
        effect.safeGetUniform("InSize").set((float) input.width, (float) input.height);
        effect.safeGetUniform("OutSize").set((float) output.width, (float) output.height);
        effect.safeGetUniform("Time").set(time);
        effect.safeGetUniform("ScreenSize").set((float) window.getWidth(), (float) window.getHeight());
        for (int i = 0; i < auxAssets.size(); i++) {
            effect.safeGetUniform("AuxSize" + i).set(auxWidths.get(i).floatValue(), auxHeights.get(i).floatValue());
        }

        GpuBuffer quad = routed.quad(device, output.width, output.height);
        GpuTextureView colorView = device.createTextureView(color, 0, 1);
        GpuTextureView depthView = depth == null ? null : device.createTextureView(depth, 0, 1);
        int clearColor = ((RenderTargetClearAccess) output).vulkanmod$getClearArgb();
        input.unbindWrite();
        // Main-target inputs were just rendered in this command buffer. Transition before opening the output pass,
        // so the descriptor path does not pick the upload command buffer for these frame-local barriers.
        Renderer.getInstance().endRenderPass();
        ImageUploadHelper.INSTANCE.submitCommands();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (Sample sample : samples.values()) {
                sample.image().readOnlyLayout(stack, Renderer.getCommandBuffer());
            }
        }
        try (var encoder = device.createCommandEncoder();
             RenderPass pass = encoder.createRenderPass(() -> "Post effect " + routed.name, colorView,
                     OptionalInt.of(clearColor), depthView, depth == null ? OptionalDouble.empty() : OptionalDouble.of(1.0))) {
            pass.setPipeline(routed.pipeline);
            samples.forEach((name, sample) -> pass.bindTexture(name, sample.view()));
            routed.pipeline.uniforms().forEach((name, type) -> setUniform(pass, effect, name, type));
            pass.setVertexBuffer(quad);
            pass.draw(0, 4);
        } finally {
            effect.clear();
            output.unbindWrite();
            input.unbindRead();
            for (Object asset : auxAssets) {
                if (asset instanceof RenderTarget target) target.unbindRead();
            }
        }
        if (!routed.drew) {
            routed.drew = true;
            Initializer.LOGGER.debug("Routed post effect {} through the GPU API", routed.name);
        }
        return true;
    }

    private static void setUniform(RenderPass pass, EffectInstance effect, String name, UniformType type) {
        var uniform = effect.getUniform(name);
        if (type == UniformType.INT) {
            pass.setUniform(name, uniform.getIntBuffer().get(0));
            return;
        }
        int components = switch (type) {
            case FLOAT -> 1;
            case VEC2 -> 2;
            case VEC3 -> 3;
            case VEC4 -> 4;
            case MAT4 -> 16;
            case INT -> throw new AssertionError();
        };
        float[] values = new float[components];
        uniform.getFloatBuffer().get(0, values);
        pass.setUniform(name, values);
    }

    @Nullable
    private static GpuTexture texture(int id, int usage) {
        return texture(image(id), usage);
    }

    @Nullable
    private static VulkanImage image(int id) {
        VkGlTexture texture = VkGlTexture.getTexture(id);
        return texture == null ? null : texture.getVulkanImage();
    }

    @Nullable
    private static GpuTexture texture(@Nullable VulkanImage image, int usage) {
        if (image == null || !VulkanTextures.supports(image)) return null;
        GpuTexture wrapped = VulkanTextures.texture(image);
        return (wrapped.usage() & usage) != 0 ? wrapped : null;
    }

    private record Sample(GpuTextureView view, VulkanImage image) {}

    /** Data and geometry owned by one EffectInstance. */
    public static final class Effect implements AutoCloseable {
        private final String name;
        private final RenderPipeline pipeline;
        private GpuBuffer quad;
        private int width;
        private int height;
        private boolean drew;

        private Effect(String name, RenderPipeline pipeline) {
            this.name = name;
            this.pipeline = pipeline;
        }

        private GpuBuffer quad(GpuDevice device, int width, int height) {
            if (this.quad == null || width != this.width || height != this.height) {
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    var vertices = stack.malloc(12 * Float.BYTES);
                    vertices.asFloatBuffer().put(new float[] {
                            0, 0, 500, width, 0, 500, width, height, 500, 0, height, 500
                    });
                    GpuBuffer replacement = device.createBuffer(() -> "Post effect quad", GpuBuffer.USAGE_VERTEX, vertices);
                    if (this.quad != null) this.quad.close();
                    this.quad = replacement;
                    this.width = width;
                    this.height = height;
                }
            }
            return this.quad;
        }

        @Override
        public void close() {
            GpuDevice.discardPipeline(this.pipeline);
            if (this.quad != null) {
                this.quad.close();
                this.quad = null;
            }
        }
    }
}
