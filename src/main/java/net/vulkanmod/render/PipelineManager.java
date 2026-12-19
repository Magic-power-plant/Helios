package net.vulkanmod.render;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.chunk.build.thread.ThreadBuilderPack;
import net.vulkanmod.render.shader.ShaderLoadUtil;
import net.vulkanmod.render.vertex.CustomVertexFormat;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.Uniforms;
import net.vulkanmod.vulkan.shader.uniform.TerrainUniformSources;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.VertexInputLayout;
import net.vulkanmod.vulkan.shader.SPIRVUtils.ShaderKind;
import net.vulkanmod.vulkan.memory.buffer.StorageBuffer;

import java.nio.ByteOrder;
import java.util.List;
import java.util.function.Function;

import static org.lwjgl.vulkan.VK10.VK_FORMAT_R8G8B8A8_UNORM;
import static org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16_UINT;
import static org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16B16A16_SINT;
import static org.lwjgl.vulkan.VK10.VK_FORMAT_R32G32B32A32_UINT;
import static org.lwjgl.vulkan.VK10.VK_VERTEX_INPUT_RATE_VERTEX;

public abstract class PipelineManager {
    /** Legacy startup request and readback. Live buffers use the frozen encoding. */
    @Deprecated
    public static VertexFormat terrainVertexFormat;
    private static volatile TerrainGeometryEncoding terrainEncoding;

    public static synchronized void setTerrainVertexFormat(VertexFormat format) {
        if (terrainEncoding != null && !terrainEncoding.format().equals(format)) {
            throw new IllegalStateException("Terrain format is fixed at renderer startup");
        }
        terrainVertexFormat = format;
    }

    public static TerrainGeometryEncoding terrainEncoding() {
        TerrainGeometryEncoding encoding = terrainEncoding;
        if (encoding == null) {
            throw new IllegalStateException("Terrain layout has not been initialized");
        }
        return encoding;
    }

    public static void requireFullTerrainLayout() {
        if (terrainEncoding == TerrainGeometryEncoding.COMPACT_SHORT_XYZ) {
            throw new IllegalStateException("Register custom terrain providers before renderer startup or start with -Dvulkanmod.fullTerrain=true");
        }
    }

    static GraphicsPipeline
            terrainShader, terrainShaderEarlyZ, cutoutFogVariant, sphericalCutout,
            fastBlitPipeline, targetBlitPipeline, cloudsPipeline,
            positionPipeline, positionTexPipeline,
            positionColorPipeline, positionColorNormalPipeline, positionColorLightmapPipeline,
            positionTexColorPipeline, positionColorTexPipeline,
            positionColorTexLightmapPipeline, positionTexLightmapColorPipeline, positionTexColorNormalPipeline,
            particlePipeline;

    private static Function<TerrainRenderType, GraphicsPipeline> shaderGetter;

    public static synchronized void init() {
        if (terrainEncoding == null) {
            VertexFormat requested = Boolean.getBoolean("vulkanmod.fullTerrain")
                    ? CustomVertexFormat.COMPRESSED_TERRAIN : terrainVertexFormat;
            TerrainGeometryEncoding encoding = TerrainGeometryEncoding.select(requested,
                    shaderGetter != null, ThreadBuilderPack.hasCustomConstructor());
            terrainVertexFormat = encoding.format();
            terrainEncoding = encoding;
            Initializer.LOGGER.info("Terrain vertex layout: {} ({} bytes)", encoding, encoding.vertexStride());
        }
        createBasicPipelines();
    }

    public static void setDefaultShader() {
        shaderGetter = null;
    }

    private static void createBasicPipelines() {
        VertexFormat terrainInput = terrainEncoding.compressed()
                ? terrainEncoding.format() : CustomVertexFormat.COMPRESSED_TERRAIN;
        terrainShaderEarlyZ = createTerrainPipeline(terrainInput, "terrain_earlyZ", "terrain_earlyZ", "");
        terrainShader = createTerrainPipeline(terrainInput, "terrain", "terrain", "");
        cutoutFogVariant = createCutoutFogVariant(terrainInput);
        sphericalCutout = cutoutFogVariant == null && terrainInput == CustomVertexFormat.COMPACT_TERRAIN
                ? createTerrainPipeline(terrainInput, "terrain", "terrain_spherical", "#define SPHERICAL_FOG\n")
                : null;
        fastBlitPipeline = createPipeline("blit", CustomVertexFormat.NONE);
        targetBlitPipeline = createPipeline("blit_target", CustomVertexFormat.NONE);
        cloudsPipeline = createPipeline("clouds", DefaultVertexFormat.POSITION_COLOR);
        positionPipeline = createCorePipeline("position", DefaultVertexFormat.POSITION);
        positionTexPipeline = createCorePipeline("position_tex", DefaultVertexFormat.POSITION_TEX);
        positionColorPipeline = createCorePipeline("position_color", DefaultVertexFormat.POSITION_COLOR);
        positionColorNormalPipeline = createPipeline("minecraft/core", "position_color_normal", DefaultVertexFormat.POSITION_COLOR_NORMAL);
        positionColorLightmapPipeline = createCorePipeline("position_color_lightmap", DefaultVertexFormat.POSITION_COLOR_LIGHTMAP);
        positionTexColorPipeline = createCorePipeline("position_tex_color", DefaultVertexFormat.POSITION_TEX_COLOR);
        positionColorTexPipeline = createCorePipeline("position_color_tex", DefaultVertexFormat.POSITION_COLOR_TEX);
        positionColorTexLightmapPipeline = createCorePipeline("position_color_tex_lightmap", DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
        positionTexLightmapColorPipeline = createCorePipeline("position_tex_lightmap_color", DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR);
        positionTexColorNormalPipeline = createPipeline("minecraft/core", "position_tex_color_normal", DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        particlePipeline = createPipeline("minecraft/core", "particle", DefaultVertexFormat.PARTICLE);
    }

    /** Core-owned standard textured 2D pipeline used by the addon overlay queue. */
    public static GraphicsPipeline createOverlayPipeline(StorageBuffer instanceBuffer) {
        String configName = "overlay_2d";
        Pipeline.Builder pipelineBuilder = new Pipeline.Builder(DefaultVertexFormat.POSITION_COLOR_TEX, configName);
        final String path = ShaderLoadUtil.resolveShaderPath("core");
        JsonObject config = ShaderLoadUtil.getJsonConfig(path, configName);
        pipelineBuilder.parseBindings(config);
        pipelineBuilder.addStorageBuffer(4, org.lwjgl.vulkan.VK10.VK_SHADER_STAGE_VERTEX_BIT, instanceBuffer);
        ShaderLoadUtil.loadShaders(pipelineBuilder, config, configName, path);
        GraphicsPipeline pipeline = pipelineBuilder.createGraphicsPipeline();
        for (var buffer : pipeline.getBuffers()) {
            buffer.setUseGlobalBuffer(true);
        }
        return pipeline;
    }

    private static GraphicsPipeline createPipeline(String configName, VertexFormat vertexFormat) {
        return createPipeline("basic", configName, vertexFormat);
    }

    private static GraphicsPipeline createCorePipeline(String configName, VertexFormat vertexFormat) {
        return createPipeline("core", configName, vertexFormat);
    }

    private static GraphicsPipeline createPipeline(String shaderRoot, String configName, VertexFormat vertexFormat) {
        Pipeline.Builder pipelineBuilder = new Pipeline.Builder(vertexFormat, configName);

        final String path = ShaderLoadUtil.resolveShaderPath(shaderRoot);
        JsonObject config = ShaderLoadUtil.getJsonConfig(path, configName);
        pipelineBuilder.parseBindings(config);

        ShaderLoadUtil.loadShaders(pipelineBuilder, config, configName, path);

        var pipeline = pipelineBuilder.createGraphicsPipeline();

        for (var buffer : pipeline.getBuffers()) {
            buffer.setUseGlobalBuffer(true);
        }

        return pipeline;
    }

    private static GraphicsPipeline createCutoutFogVariant(VertexFormat input) {
        boolean vertexFog = Boolean.getBoolean("vulkanmod.cutoutVertexFog");
        if (!vertexFog && !Boolean.getBoolean("vulkanmod.cutoutSharedFog")) return null;
        String define = vertexFog ? "CUTOUT_VERTEX_FOG" : "CUTOUT_SHARED_FOG";
        String name = vertexFog ? "terrain_vertex_fog" : "terrain_shared_fog";
        return createTerrainPipeline(input, "terrain", name, "#define " + define + "\n");
    }

    private static GraphicsPipeline createTerrainPipeline(VertexFormat input, String configName, String name, String defines) {
        String path = ShaderLoadUtil.resolveShaderPath("basic");
        JsonObject config = ShaderLoadUtil.getJsonConfig(path, configName);
        VertexInputLayout layout = null;
        String vertexDefines = defines;
        if (input == CustomVertexFormat.COMPACT_TERRAIN && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                && Boolean.getBoolean("vulkanmod.packedTerrainInput")) {
            layout = new VertexInputLayout(
                    List.of(new VertexInputLayout.Binding(0, input.getVertexSize(), VK_VERTEX_INPUT_RATE_VERTEX)),
                    List.of(new VertexInputLayout.Attribute(0, 0, VK_FORMAT_R32G32B32A32_UINT, 0)));
            vertexDefines += "#define PACKED_TERRAIN_INPUT\n";
        } else if (input == CustomVertexFormat.COMPACT_TERRAIN && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
            layout = new VertexInputLayout(
                    List.of(new VertexInputLayout.Binding(0, input.getVertexSize(), VK_VERTEX_INPUT_RATE_VERTEX)),
                    List.of(new VertexInputLayout.Attribute(0, 0, VK_FORMAT_R16G16B16A16_SINT, 0),
                            new VertexInputLayout.Attribute(1, 0, VK_FORMAT_R16G16_UINT, 8),
                            new VertexInputLayout.Attribute(2, 0, VK_FORMAT_R8G8B8A8_UNORM, 12)));
            vertexDefines += "#define NORMALIZED_TERRAIN_COLOR\n";
        }
        Pipeline.Builder builder = new Pipeline.Builder(input, layout, name);
        builder.parseBindings(config);
        String vertex = ShaderLoadUtil.getShaderSource(path, configName, config.get("vertex").getAsString(), ShaderKind.VERTEX_SHADER);
        String fragment = ShaderLoadUtil.getShaderSource(path, configName, config.get("fragment").getAsString(), ShaderKind.FRAGMENT_SHADER);
        builder.compileShaders(name, withDefines(vertex, vertexDefines), withDefines(fragment, defines));
        GraphicsPipeline pipeline = builder.createGraphicsPipeline();
        for (var buffer : pipeline.getBuffers()) buffer.setUseGlobalBuffer(true);
        return pipeline;
    }

    private static String withDefines(String source, String defines) {
        if (defines.isEmpty()) return source;
        int afterVersion = source.indexOf('\n') + 1;
        return source.substring(0, afterVersion) + defines + source.substring(afterVersion);
    }

    public static boolean isBuiltinTerrainShader(GraphicsPipeline pipeline) {
        return pipeline != null && (pipeline == terrainShader || pipeline == terrainShaderEarlyZ
                || pipeline == cutoutFogVariant || pipeline == sphericalCutout);
    }

    public static GraphicsPipeline getTerrainShader(TerrainRenderType renderType) {
        if (shaderGetter != null) return shaderGetter.apply(renderType);
        if (renderType == TerrainRenderType.CUTOUT_MIPPED) {
            if (cutoutFogVariant != null) return cutoutFogVariant;
            if (sphericalCutout != null && sharedFogRange()) return sphericalCutout;
        }
        return renderType == TerrainRenderType.TRANSLUCENT || renderType == TerrainRenderType.WATER
                ? terrainShaderEarlyZ : terrainShader;
    }

    private static boolean sharedFogRange() {
        var fog = VRenderSystem.getFogData();
        return fog != null && fog.environmentalStart == fog.renderDistanceStart
                && fog.environmentalEnd == fog.renderDistanceEnd
                && TerrainUniformSources.stable(Uniforms.vec1f_uniformMap.get("FogEnvironmentalStart"))
                && TerrainUniformSources.stable(Uniforms.vec1f_uniformMap.get("FogEnvironmentalEnd"))
                && TerrainUniformSources.stable(Uniforms.vec1f_uniformMap.get("FogRenderDistanceStart"))
                && TerrainUniformSources.stable(Uniforms.vec1f_uniformMap.get("FogRenderDistanceEnd"));
    }

    public static synchronized void setShaderGetter(Function<TerrainRenderType, GraphicsPipeline> consumer) {
        requireFullTerrainLayout();
        shaderGetter = consumer;
    }

    public static GraphicsPipeline getTerrainDirectShader(RenderType renderType) {
        return terrainShader;
    }

    public static GraphicsPipeline getTerrainIndirectShader(RenderType renderType) {
        return terrainShaderEarlyZ;
    }

    public static GraphicsPipeline getFastBlitPipeline() {
        return fastBlitPipeline;
    }

    /** {@link #getFastBlitPipeline()} with the rows flipped, for blitting offscreen render targets. */
    public static GraphicsPipeline getTargetBlitPipeline() {
        return targetBlitPipeline;
    }

    public static GraphicsPipeline getCloudsPipeline() {
        return cloudsPipeline;
    }

    public static GraphicsPipeline getImmediatePipeline(VertexFormat format) {
        if (format == DefaultVertexFormat.POSITION) {
            return positionPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_TEX) {
            return positionTexPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_COLOR) {
            return positionColorPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_COLOR_NORMAL) {
            return positionColorNormalPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_COLOR_LIGHTMAP) {
            return positionColorLightmapPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_TEX_COLOR) {
            return positionTexColorPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_COLOR_TEX) {
            return positionColorTexPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP) {
            return positionColorTexLightmapPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR) {
            return positionTexLightmapColorPipeline;
        }

        if (format == DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL) {
            return positionTexColorNormalPipeline;
        }

        if (format == DefaultVertexFormat.PARTICLE) {
            return particlePipeline;
        }

        return null;
    }

    public static void destroyPipelines() {
        GraphicsPipeline[] pipelines = {
                terrainShaderEarlyZ, terrainShader, cutoutFogVariant, sphericalCutout, fastBlitPipeline, targetBlitPipeline, cloudsPipeline,
                positionPipeline, positionTexPipeline, positionColorPipeline, positionColorNormalPipeline,
                positionColorLightmapPipeline, positionTexColorPipeline, positionColorTexPipeline,
                positionColorTexLightmapPipeline, positionTexLightmapColorPipeline, positionTexColorNormalPipeline,
                particlePipeline
        };
        for (GraphicsPipeline pipeline : pipelines) {
            if (pipeline != null) pipeline.cleanUp();
        }
    }
}
