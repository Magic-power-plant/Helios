package net.vulkanmod.vulkan.shader;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.objects.Object2ReferenceOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.vulkanmod.integration.minecraft.client.renderer.fog.FogData;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.uniform.TerrainUniformSources;
import net.vulkanmod.vulkan.util.MappedBuffer;

import java.util.function.Supplier;

public class Uniforms {
    private static final float GUI_NO_FOG_START = 1_000_000.0F;
    private static final float GUI_NO_FOG_END = 1_000_001.0F;

    public static Object2ReferenceOpenHashMap<String, Supplier<Integer>> vec1i_uniformMap = new Object2ReferenceOpenHashMap<>();

    public static Object2ReferenceOpenHashMap<String, Supplier<Float>> vec1f_uniformMap = new Object2ReferenceOpenHashMap<>();
    public static Object2ReferenceOpenHashMap<String, Supplier<MappedBuffer>> vec2f_uniformMap = new Object2ReferenceOpenHashMap<>();
    public static Object2ReferenceOpenHashMap<String, Supplier<MappedBuffer>> vec3f_uniformMap = new Object2ReferenceOpenHashMap<>();
    public static Object2ReferenceOpenHashMap<String, Supplier<MappedBuffer>> vec4f_uniformMap = new Object2ReferenceOpenHashMap<>();
    public static Object2ReferenceOpenHashMap<String, Supplier<MappedBuffer>> vec2i_uniformMap = new Object2ReferenceOpenHashMap<>();
    public static Object2ReferenceOpenHashMap<String, Supplier<MappedBuffer>> vec3i_uniformMap = new Object2ReferenceOpenHashMap<>();
    public static Object2ReferenceOpenHashMap<String, Supplier<MappedBuffer>> vec4i_uniformMap = new Object2ReferenceOpenHashMap<>();

    public static Object2ReferenceOpenHashMap<String, Supplier<MappedBuffer>> mat4f_uniformMap = new Object2ReferenceOpenHashMap<>();
    public static Object2ReferenceOpenHashMap<String, Supplier<MappedBuffer>> mat3f_uniformMap = new Object2ReferenceOpenHashMap<>();

    @FunctionalInterface
    public interface FloatSupplier extends Supplier<Float> {
        float getAsFloat();

        @Override
        default Float get() {
            return getAsFloat();
        }
    }

    private static void registerFloat(String name, FloatSupplier source) {
        vec1f_uniformMap.put(name, source);
    }

    public static void setupDefaultUniforms() {

        //Mat4
        mat4f_uniformMap.put("ModelViewMat", VRenderSystem::getModelViewMatrix);
        mat4f_uniformMap.put("ProjMat", VRenderSystem::getProjectionMatrix);
        mat4f_uniformMap.put("MVP", VRenderSystem::getMVP);
        mat4f_uniformMap.put("TextureMat", VRenderSystem::getTextureMatrix);

        //Vec1i
        vec1i_uniformMap.put("EndPortalLayers", () -> 15);
        vec1i_uniformMap.put("FogShape", () -> RenderSystem.getShaderFogShape().getIndex());

        //Vec1
        registerFloat("FogStart", Uniforms::getFogStart);
        registerFloat("FogEnd", Uniforms::getFogEnd);
        registerFloat("FogEnvironmentalStart", Uniforms::getFogEnvironmentalStart);
        registerFloat("FogEnvironmentalEnd", Uniforms::getFogEnvironmentalEnd);
        registerFloat("FogRenderDistanceStart", Uniforms::getFogStart);
        registerFloat("FogRenderDistanceEnd", Uniforms::getFogEnd);
        registerFloat("FogSkyEnd", Uniforms::getFogSkyEnd);
        registerFloat("FogCloudsEnd", Uniforms::getFogCloudsEnd);
        registerFloat("LineWidth", RenderSystem::getShaderLineWidth);
        registerFloat("GlintAlpha", RenderSystem::getShaderGlintAlpha);
        registerFloat("GameTime", RenderSystem::getShaderGameTime);
        registerFloat("AlphaCutout", () -> VRenderSystem.alphaCutout);
        registerFloat("SkyDarken", Uniforms::getSkyDarken);
        registerFloat("WorldDarken", Uniforms::getWorldDarken);

        //Vec2
        vec2f_uniformMap.put("ScreenSize", VRenderSystem::getScreenSize);

        //Vec3
        vec3f_uniformMap.put("Light0_Direction", () -> VRenderSystem.lightDirection0);
        vec3f_uniformMap.put("Light1_Direction", () -> VRenderSystem.lightDirection1);
        vec3f_uniformMap.put("ModelOffset", () -> VRenderSystem.modelOffset);
        vec3f_uniformMap.put("ChunkOffset", () -> VRenderSystem.modelOffset);

        //Vec4
        vec4f_uniformMap.put("ColorModulator", VRenderSystem::getShaderColor);
        vec4f_uniformMap.put("FogColor", VRenderSystem::getShaderFogColor);

        // Area origins are push constants. These built-in sources stay fixed within one terrain layer.
        TerrainUniformSources.builtin(mat4f_uniformMap.get("MVP"));
        TerrainUniformSources.builtin(vec4f_uniformMap.get("FogColor"));
        for (String name : new String[]{"FogEnvironmentalStart", "FogEnvironmentalEnd",
                "FogRenderDistanceStart", "FogRenderDistanceEnd", "FogSkyEnd", "FogCloudsEnd", "AlphaCutout"}) {
            TerrainUniformSources.builtin(vec1f_uniformMap.get(name));
        }
    }

    public static Supplier<MappedBuffer> getUniformSupplier(String type, String name) {
        return switch (type) {
            case "mat4" -> Uniforms.mat4f_uniformMap.get(name);
            case "mat3" -> Uniforms.mat3f_uniformMap.get(name);
            case "vec4" -> Uniforms.vec4f_uniformMap.get(name);
            case "vec3" -> Uniforms.vec3f_uniformMap.get(name);
            case "vec2" -> Uniforms.vec2f_uniformMap.get(name);
            case "ivec3" -> Uniforms.vec3i_uniformMap.get(name);
            case "ivec4" -> Uniforms.vec4i_uniformMap.get(name);
            case "ivec2" -> Uniforms.vec2i_uniformMap.get(name);

            default -> null;
        };
    }

    private static FogData getFogDataSafe() {
        return VRenderSystem.getFogData();
    }

    private static float getFogStart() {
        if (VRenderSystem.isGuiRenderPass()) {
            return GUI_NO_FOG_START;
        }

        FogData fogData = getFogDataSafe();
        return fogData != null ? fogData.renderDistanceStart : RenderSystem.getShaderFogStart();
    }

    private static float getFogEnd() {
        if (VRenderSystem.isGuiRenderPass()) {
            return GUI_NO_FOG_END;
        }

        FogData fogData = getFogDataSafe();
        return fogData != null ? fogData.renderDistanceEnd : RenderSystem.getShaderFogEnd();
    }

    private static float getFogEnvironmentalStart() {
        if (VRenderSystem.isGuiRenderPass()) {
            return GUI_NO_FOG_START;
        }

        FogData fogData = getFogDataSafe();
        return fogData != null ? fogData.environmentalStart : getFogStart();
    }

    private static float getFogEnvironmentalEnd() {
        if (VRenderSystem.isGuiRenderPass()) {
            return GUI_NO_FOG_END;
        }

        FogData fogData = getFogDataSafe();
        return fogData != null ? fogData.environmentalEnd : getFogEnd();
    }

    private static float getFogSkyEnd() {
        if (VRenderSystem.isGuiRenderPass()) {
            return GUI_NO_FOG_END;
        }

        FogData fogData = getFogDataSafe();
        return fogData != null ? fogData.skyEnd : getFogEnd();
    }

    private static float getFogCloudsEnd() {
        if (VRenderSystem.isGuiRenderPass()) {
            return GUI_NO_FOG_END;
        }

        FogData fogData = getFogDataSafe();
        return fogData != null ? fogData.cloudEnd : getFogEnd();
    }

    private static float getSkyDarken() {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null ? level.getSkyDarken(1.0f) : 0.0f;
    }

    private static float getWorldDarken() {
        if (VRenderSystem.isGuiRenderPass()) {
            return 0.0f;
        }

        return VRenderSystem.getWorldDarken();
    }
}
