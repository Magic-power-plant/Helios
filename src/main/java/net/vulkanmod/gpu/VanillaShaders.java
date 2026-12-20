package net.vulkanmod.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import com.mojang.blaze3d.platform.Window;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Stage-one shader resolution shared by both backends: a pipeline names a core shader program the game renderer
 * already loaded, and its standard uniforms are fed from RenderSystem, as vanilla's own draws do.
 */
public final class VanillaShaders {
    public static final int VANILLA_SAMPLER_COUNT = 12;
    private static final String[] SAMPLER_NAMES = {
            "Sampler0", "Sampler1", "Sampler2", "Sampler3", "Sampler4", "Sampler5",
            "Sampler6", "Sampler7", "Sampler8", "Sampler9", "Sampler10", "Sampler11",
            "Sampler12", "Sampler13", "Sampler14", "Sampler15", "Sampler16", "Sampler17",
            "Sampler18", "Sampler19", "Sampler20", "Sampler21", "Sampler22", "Sampler23",
            "Sampler24", "Sampler25", "Sampler26", "Sampler27", "Sampler28", "Sampler29",
            "Sampler30", "Sampler31"
    };
    private static final boolean VULKAN_BACKEND = vulkanBackend();

    private VanillaShaders() {
    }

    public static String samplerName(int slot) {
        if (slot < 0 || slot >= SAMPLER_NAMES.length) {
            throw new IllegalArgumentException("Sampler slot outside 0..31: " + slot);
        }
        return SAMPLER_NAMES[slot];
    }

    /** Maps Iris' conventional sampler names onto the vanilla RenderSystem sampler slots. */
    public static int vanillaSamplerSlot(String name) {
        if (name == null) return -1;
        int numbered = RenderPipeline.numberedSamplerSlot(name);
        if (numbered != -1) return numbered < VANILLA_SAMPLER_COUNT ? numbered : -1;
        return switch (name) {
            case "gtexture", "texture", "tex" -> 0;
            case "lightmap" -> 2;
            default -> -1;
        };
    }

    public static ShaderInstance resolve(RenderPipeline pipeline) {
        if (pipeline.shaderInstance() != null) {
            return pipeline.shaderInstance();
        }
        ShaderInstance shader = Minecraft.getInstance().gameRenderer.getShader(pipeline.shader());
        if (shader == null) {
            throw new IllegalStateException("Unknown core shader '" + pipeline.shader() + "' for pipeline " + pipeline.location());
        }
        return shader;
    }

    /**
     * Points the numbered samplers at RenderSystem textures before a vanilla-style draw, as VertexBuffer does.
     * Both backends must refresh these: a shader instance can retain sampler values from a previous draw or an
     * explicit GPU pass, and VulkanMod's apply() copies that map back into RenderSystem. Explicit render passes
     * with their own named samplers keep their separate binding path.
     */
    public static void applyRenderSystemSamplers(ShaderInstance shader) {
        for (int i = 0; i < VANILLA_SAMPLER_COUNT; i++) {
            shader.setSampler(samplerName(i), RenderSystem.getShaderTexture(i));
        }
    }

    /**
     * Refreshes standard values for vanilla-style draws only. Explicit ShaderInstance.apply()
     * must preserve uniforms supplied by framebuffer compositors and other mod callers.
     */
    public static void applyRenderSystemUniforms(ShaderInstance shader) {
        long matrixStart = net.vulkanmod.dev.PerformanceProbe.entityMatrixStart(shader.getName());
        try {
            if (shader.MODEL_VIEW_MATRIX != null) shader.MODEL_VIEW_MATRIX.set(RenderSystem.getModelViewMatrix());
            if (shader.PROJECTION_MATRIX != null) shader.PROJECTION_MATRIX.set(RenderSystem.getProjectionMatrix());
            if (shader.INVERSE_VIEW_ROTATION_MATRIX != null) shader.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
            if (shader.TEXTURE_MATRIX != null) shader.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
        } finally {
            net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.ENTITY_MATRIX, matrixStart);
        }
        if (shader.SCREEN_SIZE != null) {
            Window window = Minecraft.getInstance().getWindow();
            shader.SCREEN_SIZE.set((float) window.getWidth(), (float) window.getHeight());
        }
        if (shader.COLOR_MODULATOR != null) shader.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        if (shader.LIGHT0_DIRECTION != null || shader.LIGHT1_DIRECTION != null) RenderSystem.setupShaderLights(shader);
        if (shader.GLINT_ALPHA != null) shader.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
        boolean gui = VULKAN_BACKEND && net.vulkanmod.vulkan.VRenderSystem.isGuiRenderPass();
        if (shader.FOG_START != null) shader.FOG_START.set(gui ? 1_000_000.0F : RenderSystem.getShaderFogStart());
        if (shader.FOG_END != null) shader.FOG_END.set(gui ? 1_000_001.0F : RenderSystem.getShaderFogEnd());
        if (shader.FOG_COLOR != null) shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        if (shader.FOG_SHAPE != null) shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        if (shader.LINE_WIDTH != null) shader.LINE_WIDTH.set(RenderSystem.getShaderLineWidth());
        if (shader.GAME_TIME != null) shader.GAME_TIME.set(RenderSystem.getShaderGameTime());
    }

    /**
     * Writes the standard uniforms into the shader instance: the pass's projection and {@link DynamicTransforms},
     * the rest (fog, lights, time...) from RenderSystem. Vanilla rewrites all of these before each of its draws,
     * except {@code ChunkOffset}, which callers reset with {@link #resetChunkOffset} after drawing.
     */
    public static void applyStandardUniforms(ShaderInstance shader, VertexFormat.Mode mode, Matrix4fc projection, DynamicTransforms transforms) {
        if (shader.MODEL_VIEW_MATRIX != null) shader.MODEL_VIEW_MATRIX.set(new Matrix4f(transforms.modelView()));
        if (shader.PROJECTION_MATRIX != null) shader.PROJECTION_MATRIX.set(new Matrix4f(projection));
        if (shader.CHUNK_OFFSET != null) shader.CHUNK_OFFSET.set(transforms.modelOffset().x(), transforms.modelOffset().y(), transforms.modelOffset().z());
        if (shader.INVERSE_VIEW_ROTATION_MATRIX != null) shader.INVERSE_VIEW_ROTATION_MATRIX.set(RenderSystem.getInverseViewRotationMatrix());
        if (shader.COLOR_MODULATOR != null) {
            shader.COLOR_MODULATOR.set(transforms.colorModulator().x(), transforms.colorModulator().y(),
                    transforms.colorModulator().z(), transforms.colorModulator().w());
        }
        if (shader.GLINT_ALPHA != null) shader.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
        if (shader.FOG_START != null) shader.FOG_START.set(RenderSystem.getShaderFogStart());
        if (shader.FOG_END != null) shader.FOG_END.set(RenderSystem.getShaderFogEnd());
        if (shader.FOG_COLOR != null) shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        if (shader.FOG_SHAPE != null) shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        if (shader.TEXTURE_MATRIX != null) shader.TEXTURE_MATRIX.set(new Matrix4f(transforms.textureMatrix()));
        if (shader.GAME_TIME != null) shader.GAME_TIME.set(RenderSystem.getShaderGameTime());
        if (shader.SCREEN_SIZE != null) {
            Window window = Minecraft.getInstance().getWindow();
            shader.SCREEN_SIZE.set((float) window.getWidth(), (float) window.getHeight());
        }
        if (shader.LINE_WIDTH != null && (mode == VertexFormat.Mode.LINES || mode == VertexFormat.Mode.LINE_STRIP)) {
            shader.LINE_WIDTH.set(transforms.lineWidth());
        }
        RenderSystem.setupShaderLights(shader);
    }

    /** Puts {@code ChunkOffset} back to the zero vanilla's chunk renderer leaves it at. */
    public static void resetChunkOffset(ShaderInstance shader) {
        if (shader.CHUNK_OFFSET != null) {
            shader.CHUNK_OFFSET.set(0.0F, 0.0F, 0.0F);
        }
    }

    private static boolean vulkanBackend() {
        try {
            Class<?> selection = Class.forName("net.vulkanmod.backend.BackendSelection");
            return (boolean) selection.getMethod("isVulkan").invoke(null);
        } catch (ClassNotFoundException missing) {
            // Lightweight shader fixtures compile this class without the backend selector.
            return true;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not query the rendering backend", failure);
        }
    }
}
