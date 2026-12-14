package net.vulkanmod.mixin.render;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.BlendMode;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.util.GsonHelper;
import net.vulkanmod.interfaces.ArrayUniform;
import net.vulkanmod.interfaces.ShaderMixed;
import net.vulkanmod.render.shader.ShaderLoadUtil;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.descriptor.UBO;
import net.vulkanmod.vulkan.shader.layout.Uniform.Info;
import net.vulkanmod.vulkan.shader.parser.GlslConverter;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.util.MappedBuffer;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

@Mixin(value = ShaderInstance.class, priority = 500)
public abstract class ShaderInstanceM implements ShaderMixed {
    @Unique
    private static final Set<String> VULKANMOD$PREFER_BUNDLED_SHADERS = Set.of(
            "rendertype_entity_alpha",
            "rendertype_entity_cutout",
            "rendertype_entity_cutout_no_cull",
            "rendertype_entity_cutout_no_cull_z_offset",
            "rendertype_entity_decal",
            "rendertype_entity_no_outline",
            "rendertype_entity_shadow",
            "rendertype_entity_smooth_cutout",
            "rendertype_entity_solid",
            "rendertype_entity_translucent",
            "rendertype_entity_translucent_cull",
            "rendertype_entity_translucent_emissive",
            "rendertype_armor_entity_glint",
            "rendertype_armor_glint",
            "rendertype_entity_glint",
            "rendertype_entity_glint_direct",
            "rendertype_glint",
            "rendertype_glint_direct",
            "rendertype_glint_translucent",
            "rendertype_leash",
            "rendertype_lines",
            "rendertype_text",
            "rendertype_text_background",
            "rendertype_text_background_see_through",
            "rendertype_text_intensity",
            "rendertype_text_intensity_see_through",
            "rendertype_text_see_through",
            "rendertype_translucent_moving_block"
    );

    @Unique
    private static final Logger VULKANMOD$LOGGER = LogUtils.getLogger();

    @Shadow @Final private Map<String, Uniform> uniformMap;
    @Shadow @Final private Map<String, Object> samplerMap;
    @Shadow @Final private List<String> samplerNames;
    @Shadow @Final private String name;
    @Shadow @Final private VertexFormat vertexFormat;
    @Shadow @Final private BlendMode blend;

    @Shadow @Final @Nullable public Uniform MODEL_VIEW_MATRIX;
    @Shadow @Final @Nullable public Uniform PROJECTION_MATRIX;
    @Shadow @Final @Nullable public Uniform INVERSE_VIEW_ROTATION_MATRIX;
    @Shadow @Final @Nullable public Uniform TEXTURE_MATRIX;
    @Shadow @Final @Nullable public Uniform SCREEN_SIZE;
    @Shadow @Final @Nullable public Uniform COLOR_MODULATOR;
    @Shadow @Final @Nullable public Uniform LIGHT0_DIRECTION;
    @Shadow @Final @Nullable public Uniform LIGHT1_DIRECTION;
    @Shadow @Final @Nullable public Uniform GLINT_ALPHA;
    @Shadow @Final @Nullable public Uniform FOG_START;
    @Shadow @Final @Nullable public Uniform FOG_END;
    @Shadow @Final @Nullable public Uniform FOG_COLOR;
    @Shadow @Final @Nullable public Uniform FOG_SHAPE;
    @Shadow @Final @Nullable public Uniform LINE_WIDTH;
    @Shadow @Final @Nullable public Uniform GAME_TIME;
    @Shadow @Final @Nullable public Uniform CHUNK_OFFSET;

    @Unique
    private GraphicsPipeline vulkanmod$pipeline;
    @Unique
    private boolean vulkanmod$isLegacy;

    @Inject(method = "<init>(Lnet/minecraft/server/packs/resources/ResourceProvider;Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/blaze3d/vertex/VertexFormat;)V", at = @At("RETURN"))
    private void vulkanmod$createPipeline(ResourceProvider resourceProvider, ResourceLocation shaderLocation, VertexFormat vertexFormat, CallbackInfo ci) {
        this.vulkanmod$pipeline = null;
        this.vulkanmod$isLegacy = false;

        String shaderPath = shaderLocation.getPath();
        boolean preferBundled = VULKANMOD$PREFER_BUNDLED_SHADERS.contains(shaderPath);

        if (preferBundled && this.vulkanmod$hasBundledPipeline(shaderPath)) {
            try {
                this.vulkanmod$pipeline = this.vulkanmod$compileBundledPipeline(shaderPath);
                this.vulkanmod$isLegacy = false;
                return;
            } catch (Exception e) {
                VULKANMOD$LOGGER.error("Failed to compile bundled Vulkan pipeline for shader {}", shaderLocation, e);
                this.vulkanmod$pipeline = null;
            }
        }

        try {
            this.vulkanmod$pipeline = this.vulkanmod$compileLegacyPipeline(resourceProvider, shaderLocation);
            this.vulkanmod$isLegacy = this.vulkanmod$pipeline != null;
            if (this.vulkanmod$pipeline != null) {
                return;
            }
        } catch (Exception e) {
            VULKANMOD$LOGGER.warn("Falling back to bundled Vulkan pipeline for shader {}", shaderLocation, e);
            this.vulkanmod$pipeline = null;
            this.vulkanmod$isLegacy = false;
        }

        if (this.vulkanmod$hasBundledPipeline(shaderPath)) {
            try {
                this.vulkanmod$pipeline = this.vulkanmod$compileBundledPipeline(shaderPath);
                this.vulkanmod$isLegacy = false;
            } catch (Exception e) {
                VULKANMOD$LOGGER.error("Failed to compile bundled Vulkan pipeline for shader {}", shaderLocation, e);
            }
        }
    }

    @Override
    public GraphicsPipeline getPipeline() {
        return this.vulkanmod$pipeline;
    }

    /**
     * @author
     * @reason Explicit apply binds this shader and its samplers, without overwriting caller-owned uniforms.
     */
    @Overwrite
    public void apply() {
        RenderSystem.assertOnRenderThread();
        net.vulkanmod.integration.opengl.GlProgramRuntime.minecraftShaderSelected();
        this.blend.apply();

        var renderer = net.vulkanmod.vulkan.Renderer.getInstance();
        if (this.vulkanmod$pipeline == null) {
            // Never let an unsuccessful apply inherit an unrelated draw's pipeline.
            renderer.restoreGraphicsPipeline(null);
            return;
        }

        // The converted pipeline owns sampler slot assignment. JSON sampler order
        // can differ from GLSL declaration order, especially for named samplers.
        for (var descriptor : this.vulkanmod$pipeline.getImageDescriptors()) {
            Object sampler = this.samplerMap.get(descriptor.name);
            int textureId = sampler == null ? RenderSystem.getShaderTexture(descriptor.imageIdx)
                    : Math.max(vulkanmod$getSamplerTextureId(sampler), 0);
            if (sampler != null) {
                RenderSystem.setShaderTexture(descriptor.imageIdx, textureId);
            }
            VTextureSelector.bindShaderTexture(descriptor, textureId, this.name);
        }

        renderer.bindGraphicsPipeline(this.vulkanmod$pipeline);
        // Upload at draw time, after the draw's topology and final uniform values
        // are known. apply() itself must not emit descriptors for an earlier draw.
    }

    @Unique
    private static int vulkanmod$getSamplerTextureId(Object sampler) {
        if (sampler instanceof RenderTarget renderTarget) {
            int textureId = renderTarget.getColorTextureId();
            return textureId > 0 ? textureId : -1;
        }

        if (sampler instanceof AbstractTexture abstractTexture) {
            int textureId = abstractTexture.getId();
            return textureId > 0 ? textureId : -1;
        }

        if (sampler instanceof Integer textureId) {
            return textureId > 0 ? textureId : -1;
        }

        return -1;
    }

    /**
     * @author
     * @reason Vulkan path does not need vanilla GL shader clear work.
     */
    @Overwrite
    public void clear() {
    }

    /**
     * @author
     * @reason Release the Vulkan pipeline owned by this ShaderInstance.
     */
    @Overwrite
    public void close() {
        if (this.vulkanmod$pipeline != null) {
            this.vulkanmod$pipeline.scheduleCleanUp();
            this.vulkanmod$pipeline = null;
        }
    }

    @Unique
    private GraphicsPipeline vulkanmod$compileLegacyPipeline(ResourceProvider resourceProvider, ResourceLocation shaderLocation) throws IOException {
        JsonObject jsonObject;
        ResourceLocation configLocation = ResourceLocation.tryBuild(shaderLocation.getNamespace(), "shaders/core/" + shaderLocation.getPath() + ".json");

        try (Reader reader = resourceProvider.openAsReader(configLocation)) {
            jsonObject = GsonHelper.parse(reader);
        }

        String vertexName = GsonHelper.getAsString(jsonObject, "vertex");
        String fragmentName = GsonHelper.getAsString(jsonObject, "fragment");

        String vertexSource = this.vulkanmod$readShaderSource(resourceProvider, vertexName, ".vsh");
        String fragmentSource = this.vulkanmod$readShaderSource(resourceProvider, fragmentName, ".fsh");

        GlslConverter converter = new GlslConverter().withVertexAttributes(vulkanmod$vertexInputNames(this.vertexFormat));
        converter.processLegacy(vertexSource, fragmentSource);

        UBO ubo = converter.getUBO();
        if (ubo != null) this.vulkanmod$setUniformSuppliers(ubo, converter.getFragCoordTransformName());

        Pipeline.Builder builder = new Pipeline.Builder(this.vertexFormat, this.name);
        builder.setUniforms(ubo == null ? java.util.List.of() : Collections.singletonList(ubo), converter.getSamplerList());
        builder.compileShaders(this.name, converter.getVshConverted(), converter.getFshConverted());
        return builder.createGraphicsPipeline();
    }

    /** Attribute names of a vertex format in Vulkan pipeline location order: its elements without padding. */
    @Unique
    private static java.util.List<String> vulkanmod$vertexInputNames(com.mojang.blaze3d.vertex.VertexFormat format) {
        var names = format.getElementAttributeNames();
        var elements = format.getElements();
        java.util.List<String> inputs = new java.util.ArrayList<>(elements.size());
        for (int i = 0; i < elements.size(); i++) {
            if (elements.get(i).getUsage() != com.mojang.blaze3d.vertex.VertexFormatElement.Usage.PADDING) inputs.add(names.get(i));
        }
        return inputs;
    }

    @Unique
    private boolean vulkanmod$hasBundledPipeline(String shaderPath) {
        String path = ShaderLoadUtil.resolveShaderPath("minecraft/core");
        return ShaderLoadUtil.getJsonConfig(path, shaderPath) != null;
    }

    @Unique
    private GraphicsPipeline vulkanmod$compileBundledPipeline(String shaderPath) {
        String path = ShaderLoadUtil.resolveShaderPath("minecraft/core");
        JsonObject config = ShaderLoadUtil.getJsonConfig(path, shaderPath);
        if (config == null) {
            throw new IllegalStateException("Missing bundled shader config for " + shaderPath);
        }

        Pipeline.Builder builder = new Pipeline.Builder(this.vertexFormat, shaderPath);
        builder.setUniformSupplierGetter(this::vulkanmod$getUniformSupplier);
        builder.parseBindings(config);
        ShaderLoadUtil.loadShaders(builder, config, shaderPath, path);
        return builder.createGraphicsPipeline();
    }

    @Unique
    private Supplier<MappedBuffer> vulkanmod$getUniformSupplier(Info info) {
        Uniform vanillaUniform = this.uniformMap.get(info.name);
        if (vanillaUniform == null) {
            return null;
        }
        if (vanillaUniform instanceof ArrayUniform array) {
            return array.vulkanmod$supplier(info);
        }

        ByteBuffer byteBuffer;
        if (vanillaUniform.getType() <= 3) {
            byteBuffer = MemoryUtil.memByteBuffer(vanillaUniform.getIntBuffer());
        } else if (vanillaUniform.getType() <= 10) {
            byteBuffer = MemoryUtil.memByteBuffer(vanillaUniform.getFloatBuffer());
        } else {
            return null;
        }

        MappedBuffer mappedBuffer = MappedBuffer.createFromBuffer(byteBuffer);
        return () -> mappedBuffer;
    }


    @Unique
    private void vulkanmod$setUniformSuppliers(UBO ubo, @Nullable String fragCoordTransform) {
        for (var uniform : ubo.getUniforms()) {
            if (uniform.getName().equals(fragCoordTransform)) {
                uniform.setSupplier(vulkanmod$legacyFragCoordSupplier());
                continue;
            }
            Supplier<MappedBuffer> supplier = this.vulkanmod$getUniformSupplier(uniform.getInfo());
            if (supplier == null && this.uniformMap.get(uniform.getName()) != null) {
                throw new IllegalStateException("Unsupported uniform type for " + uniform.getName());
            }
            if (supplier == null) supplier = vulkanmod$missingStandardUniform(uniform.getInfo());
            if (supplier != null) {
                uniform.setSupplier(supplier);
            } else {
                VULKANMOD$LOGGER.warn("Legacy shader {} missing vanilla uniform {}", this.name, uniform.getName());
            }
        }
    }

    @Unique
    private static Supplier<MappedBuffer> vulkanmod$legacyFragCoordSupplier() {
        MappedBuffer buffer = MappedBuffer.createFromBuffer(org.lwjgl.BufferUtils.createByteBuffer(2 * Float.BYTES));
        return () -> {
            Renderer renderer = Renderer.getInstance();
            var target = renderer == null ? null : renderer.getBoundFramebuffer();
            if (target == null || target.getHeight() <= 0) {
                throw new IllegalStateException("Legacy fragment coordinates require a bound framebuffer");
            }
            buffer.buffer.putFloat(0, target.glRowOrder ? 0.0F : target.getHeight());
            buffer.buffer.putFloat(Float.BYTES, target.glRowOrder ? 1.0F : -1.0F);
            return buffer;
        };
    }

    @Unique
    private static Supplier<MappedBuffer> vulkanmod$missingStandardUniform(Info info) {
        if ("mat3".equals(info.type) && "IViewRotMat".equals(info.name)) {
            MappedBuffer buffer = MappedBuffer.createFromBuffer(org.lwjgl.BufferUtils.createByteBuffer(9 * Float.BYTES));
            return () -> {
                RenderSystem.getInverseViewRotationMatrix().get(0, buffer.buffer);
                return buffer;
            };
        }
        if ("int".equals(info.type) && "FogShape".equals(info.name)) {
            MappedBuffer buffer = MappedBuffer.createFromBuffer(org.lwjgl.BufferUtils.createByteBuffer(Integer.BYTES));
            return () -> {
                buffer.putInt(0, RenderSystem.getShaderFogShape().getIndex());
                return buffer;
            };
        }
        return null;
    }

    @Unique
    private String vulkanmod$readShaderSource(ResourceProvider resourceProvider, String shaderName, String extension) throws IOException {
        ResourceLocation shaderId = ResourceLocation.tryParse(shaderName);
        if (shaderId == null) {
            throw new IOException("Invalid shader resource location: " + shaderName);
        }

        ResourceLocation sourceLocation = ResourceLocation.tryBuild(shaderId.getNamespace(), "shaders/core/" + shaderId.getPath() + extension);
        return net.vulkanmod.gpu.ShaderSources.loadSource(resourceProvider, sourceLocation);
    }
}
