package net.vulkanmod.render.chunk.build.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.vulkanmod.integration.frapi.api.renderer.v1.mesh.ShadeMode;
import net.vulkanmod.integration.frapi.api.util.TriState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.vulkanmod.integration.minecraft.client.renderer.block.model.BlockStateModel;
import net.vulkanmod.integration.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.chunk.build.frapi.mesh.MutableQuadViewImpl;
import net.vulkanmod.render.chunk.build.frapi.render.AbstractBlockRenderContext;
import net.vulkanmod.render.chunk.build.light.LightPipeline;
import net.vulkanmod.render.chunk.build.light.data.QuadLightData;
import net.vulkanmod.render.chunk.build.thread.BuilderResources;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.chunk.cull.VanillaCube;
import net.vulkanmod.render.chunk.util.Util;
import net.vulkanmod.render.model.quad.QuadUtils;
import net.vulkanmod.render.model.quad.ModelQuadView;
import net.vulkanmod.render.vertex.TerrainBufferBuilder;
import net.vulkanmod.render.vertex.TerrainBuilder;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.vulkan.util.ColorUtil;
import net.vulkanmod.dev.IceWaterProbe;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Vector3f;

import java.util.List;
import java.util.RandomAccess;
import java.util.WeakHashMap;

@SuppressWarnings("deprecation")
public class BlockRenderer extends AbstractBlockRenderContext {
    private Vector3f pos;

    private BuilderResources resources;
    private TerrainBuilder terrainBuilder;
    private boolean usingVanillaFallback;
    // SimpleBakedModel owns fixed quad lists. Keep this cache local to the build worker.
    private final WeakHashMap<SimpleBakedModel, Boolean> cubeModels = new WeakHashMap<>();
    private QuadFacing vanillaFacing = QuadFacing.UNDEFINED;
    private BakedModel blockModel;
    private boolean nonEmissive;
    final boolean backFaceCulling = net.vulkanmod.config.SharedRenderSettings.backFaceCulling();

    private TerrainRenderType renderType;

    public void setResources(BuilderResources resources) {
        this.resources = resources;
    }

    public BlockRenderer(LightPipeline flatLightPipeline, LightPipeline smoothLightPipeline) {
        super();
        this.setupLightPipelines(flatLightPipeline, smoothLightPipeline);

        this.random = new SingleThreadedRandomSource(42L);
    }

    public void renderBlock(BlockState blockState, BlockPos blockPos, Vector3f pos) {
        this.pos = pos;
        this.blockPos = blockPos;
        this.blockState = blockState;
        this.random.setSeed(blockState.getSeed(blockPos));

        RenderType blockLayer = ItemBlockRenderTypes.getChunkRenderType(blockState);
        TerrainRenderType renderType = TerrainRenderType.get(blockLayer);
        renderType = TerrainRenderType.getRemapped(renderType);
        this.renderType = renderType;
        this.terrainBuilder = this.resources.builderPack.builder(renderType);
        // Both model paths establish attributes before their first vertex: processQuad for emitted
        // geometry, renderVanillaModel for vanilla layers. Preserve the stock setup path.
        this.terrainBuilder.setBlockAttributes(blockState, blockPos);

        BlockAndTintGetter renderRegion = this.renderRegion;
        Vec3 offset = blockState.getOffset(renderRegion, blockPos);
        pos.add((float) offset.x, (float) offset.y, (float) offset.z);

        BakedModel bakedModel = Minecraft.getInstance().getBlockRenderer().getBlockModel(blockState);
        this.blockModel = bakedModel;
        this.nonEmissive = blockState.getLightEmission(renderRegion, blockPos) == 0;
        boolean modelAo = bakedModel.useAmbientOcclusion(blockState, blockLayer);
        this.prepareForBlock(blockState, blockPos, modelAo, ChunkSectionLayer.fromRenderType(blockLayer));
        // The shared context uses vanilla's static emission; Forge may override it per position.
        this.defaultAO = this.useAO && this.nonEmissive && modelAo;
        if (bakedModel instanceof BlockStateModel model) {
            this.usingVanillaFallback = false;
            model.emitQuads(this.getEmitter(), renderRegion, blockPos, blockState, this.random, this::isFaceCulled);
            return;
        }

        this.usingVanillaFallback = true;
        try {
            this.renderVanillaModel(bakedModel, blockState);
        } finally {
            this.usingVanillaFallback = false;
            this.vanillaFacing = QuadFacing.UNDEFINED;
        }
    }

    @Override
    protected VertexConsumer getVertexConsumer(ChunkSectionLayer layer) {
        return null;
    }

    protected void endRenderQuad(MutableQuadViewImpl quad) {
        final TriState aoMode = quad.ambientOcclusion();
        if (!this.usingVanillaFallback && aoMode == TriState.DEFAULT) {
            ChunkSectionLayer layer = quad.renderLayer() == null ? this.defaultLayer : quad.renderLayer();
            this.defaultAO = this.useAO && this.nonEmissive
                    && this.blockModel.useAmbientOcclusion(this.blockState, layer.renderType());
        }
        final boolean ao = this.useAO && (aoMode == TriState.TRUE || (aoMode == TriState.DEFAULT && this.defaultAO));
        final boolean emissive = quad.emissive();
        final boolean vanillaShade = quad.shadeMode() == ShadeMode.VANILLA;

        TerrainRenderType quadRenderType = getRenderType(quad.renderLayer());
        TerrainBuilder terrainBuilder = this.resources.builderPack.builder(quadRenderType);
        terrainBuilder.setBlockAttributes(this.blockState, this.blockPos);

        LightPipeline lightPipeline = ao ? this.smoothLightPipeline : this.flatLightPipeline;

        tintQuad(quad);
        shadeQuad(quad, lightPipeline, emissive, vanillaShade);
        bufferQuad(terrainBuilder, quadRenderType, this.pos, quad, this.quadLightData);
    }

    private TerrainRenderType getRenderType(ChunkSectionLayer layer) {
        if (layer == null) {
            return this.renderType;
        } else {
            TerrainRenderType renderType = TerrainRenderType.get(layer);
            return TerrainRenderType.getRemapped(renderType);
        }
    }

    public void bufferQuad(TerrainBuilder terrainBuilder, TerrainRenderType renderType, Vector3f pos, ModelQuadView quad, QuadLightData quadLightData) {
        terrainBuilder.verifyBlockAttributes(this.blockState, this.blockPos);
        QuadFacing quadFacing = this.usingVanillaFallback ? this.vanillaFacing : quad.getQuadFacing();

        if (!this.backFaceCulling || renderType == TerrainRenderType.TRANSLUCENT || renderType == TerrainRenderType.WATER) {
            quadFacing = QuadFacing.UNDEFINED;
        }

        TerrainBufferBuilder bufferBuilder = terrainBuilder.getBufferBuilder(quadFacing.ordinal());

        int packedNormal = quad.getNormal();

        float[] brightnessArr = quadLightData.br;
        int[] lights = quadLightData.lm;

        // pointed_dripstone's crossed model is emitted with the opposite winding
        // from the other vanilla cutout models. Keep the packed normal/light data
        // unchanged and reverse only the GPU vertex walk for the dedicated shader
        // cutout path, so raster culling removes the coincident back facet.
        boolean reversePointedDripstoneWinding = false;

        // Rotate triangles if needed to fix AO anisotropy
        int idx = this.usingVanillaFallback ? 0 : QuadUtils.getIterationStartIdx(brightnessArr, lights);

        bufferBuilder.ensureCapacity();

        for (byte i = 0; i < 4; ++i) {
            final float x = pos.x() + quad.getX(idx);
            final float y = pos.y() + quad.getY(idx);
            final float z = pos.z() + quad.getZ(idx);

            final int quadColor = quad.getColor(idx);
            final int light = lights[idx];
            int color = IceWaterProbe.debugChunkParity(this.blockPos)
                    && this.blockState.is(Blocks.ICE)
                    ? ColorUtil.ARGB.toRGBA(IceWaterProbe.diagnosticChunkColor(this.blockPos))
                    : ColorUtil.ARGB.toRGBA(quadColor);
            bufferBuilder.vertex(x, y, z, color, quad.getU(idx), quad.getV(idx), light, packedNormal);

            idx = (idx + (reversePointedDripstoneWinding ? 3 : 1)) & 0b11;
        }

    }

    private void renderVanillaModel(BakedModel model, BlockState blockState) {
        ModelData modelData = model.getModelData(this.renderRegion, this.blockPos, blockState, ModelData.EMPTY);
        long seed = blockState.getSeed(this.blockPos);

        TerrainRenderType originalRenderType = this.renderType;
        TerrainBuilder originalTerrainBuilder = this.terrainBuilder;

        this.random.setSeed(seed);
        for (RenderType vanillaRenderType : model.getRenderTypes(blockState, this.random, modelData)) {
            TerrainRenderType terrainRenderType = TerrainRenderType.get(vanillaRenderType);
            if (terrainRenderType == null) {
                continue;
            }

            // Ask the model about the original Forge layer, before terrain-layer remapping.
            this.defaultAO = this.useAO && this.nonEmissive
                    && model.useAmbientOcclusion(blockState, vanillaRenderType);
            terrainRenderType = TerrainRenderType.getRemapped(terrainRenderType);
            this.renderType = terrainRenderType;
            this.terrainBuilder = this.resources.builderPack.builder(terrainRenderType);
            this.terrainBuilder.setBlockAttributes(blockState, this.blockPos);

            boolean cube = canBucketCube(model, vanillaRenderType);
            for (Direction direction : Util.DIRECTIONS) {
                if (this.isFaceCulled(direction)) {
                    continue;
                }

                this.random.setSeed(seed);
                // Preserve the relative order of side faces and unculled geometry at
                // equal-depth edges. The two caps surround UNDEFINED in upload order.
                this.vanillaFacing = cube && direction.getAxis() == Direction.Axis.Y
                        ? QuadFacing.fromDirection(direction) : QuadFacing.UNDEFINED;
                this.renderVanillaQuadList(model.getQuads(blockState, direction, this.random, modelData, vanillaRenderType));
            }

            this.random.setSeed(seed);
            this.vanillaFacing = QuadFacing.UNDEFINED;
            this.renderVanillaQuadList(model.getQuads(blockState, null, this.random, modelData, vanillaRenderType));
        }

        this.renderType = originalRenderType;
        this.terrainBuilder = originalTerrainBuilder;
    }

    private boolean canBucketCube(BakedModel model, RenderType layer) {
        if (!backFaceCulling || model.getClass() != SimpleBakedModel.class
                || terrainBuilder.geometryEncoding() != TerrainGeometryEncoding.COMPACT_SHORT_XYZ
                || (layer != RenderType.solid() && layer != RenderType.cutout() && layer != RenderType.cutoutMipped())
                || !VanillaCube.insideSection(pos)) return false;
        var simple = (SimpleBakedModel) model;
        Boolean cube = cubeModels.get(simple);
        if (cube == null) {
            cube = VanillaCube.matches(simple, blockState, random);
            cubeModels.put(simple, cube);
        }
        return cube;
    }

    private void renderVanillaQuadList(List<BakedQuad> quads) {
        if (quads instanceof RandomAccess) {
            for (int i = 0, size = quads.size(); i < size; i++) {
                renderVanillaQuad(quads.get(i));
            }
        } else {
            for (BakedQuad bakedQuad : quads) renderVanillaQuad(bakedQuad);
        }
    }

    private void renderVanillaQuad(BakedQuad bakedQuad) {
        MutableQuadViewImpl quad = (MutableQuadViewImpl) this.getEmitter();
        quad.fromBakedQuad(bakedQuad);
        this.endRenderQuad(quad);
    }

}
