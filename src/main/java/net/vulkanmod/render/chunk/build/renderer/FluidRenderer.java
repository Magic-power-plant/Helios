package net.vulkanmod.render.chunk.build.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.vulkanmod.integration.frapi.api.client.render.fluid.v1.FluidRenderHandler;
import net.vulkanmod.integration.frapi.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.vulkanmod.integration.frapi.api.client.render.fluid.v1.FluidRendering;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.vulkanmod.render.chunk.build.light.LightPipeline;
import net.vulkanmod.render.chunk.build.light.data.QuadLightData;
import net.vulkanmod.render.chunk.build.thread.BuilderResources;
import net.vulkanmod.render.chunk.cull.QuadFacing;
import net.vulkanmod.render.chunk.util.Util;
import net.vulkanmod.render.model.quad.ModelQuad;
import net.vulkanmod.render.model.quad.ModelQuadFlags;
import net.vulkanmod.render.model.quad.QuadUtils;
import net.vulkanmod.render.vertex.TerrainBufferBuilder;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.vulkan.util.ColorUtil;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;

@SuppressWarnings({"deprecation", "unused"})
public class FluidRenderer implements FluidRendering.DefaultRenderer {
    private static final float MAX_FLUID_HEIGHT = 0.8888889F;
    private static final ResourceLocation WATER_STILL = ResourceLocation.parse("minecraft:block/water_still");
    private static final ResourceLocation WATER_FLOW = ResourceLocation.parse("minecraft:block/water_flow");
    private static final ResourceLocation WATER_OVERLAY = ResourceLocation.parse("minecraft:block/water_overlay");
    private static final ResourceLocation LAVA_STILL = ResourceLocation.parse("minecraft:block/lava_still");
    private static final ResourceLocation LAVA_FLOW = ResourceLocation.parse("minecraft:block/lava_flow");
    private static boolean warnedMissingFluidHandler;
    private static boolean warnedMissingFluidSprite;

    private final BlockPos.MutableBlockPos mBlockPos = new BlockPos.MutableBlockPos();

    private final ModelQuad modelQuad = new ModelQuad();

    BuilderResources resources;

    private final LightPipeline smoothLightPipeline;
    private final LightPipeline flatLightPipeline;

    private final int[] quadColors = new int[4];
    private final FallbackFluidHandler fallbackFluidHandler = new FallbackFluidHandler();
    public FluidRenderer(LightPipeline flatLightPipeline, LightPipeline smoothLightPipeline) {
        this.smoothLightPipeline = smoothLightPipeline;
        this.flatLightPipeline = flatLightPipeline;
    }

    public void setResources(BuilderResources resources) {
        this.resources = resources;
    }

    public void renderLiquid(BlockState blockState, FluidState fluidState, BlockPos blockPos) {
        FluidRenderHandler handler = FluidRenderHandlerRegistry.INSTANCE.get(fluidState.getType());

        TerrainRenderType renderType = TerrainRenderType.getRemapped(
                TerrainRenderType.get(ItemBlockRenderTypes.getRenderLayer(fluidState)));
        var terrainBuilder = this.resources.builderPack.builder(renderType);
        terrainBuilder.setBlockAttributes(shaderMaterialState(blockState, fluidState), blockPos);
        TerrainBufferBuilder bufferBuilder = terrainBuilder.getBufferBuilder(QuadFacing.UNDEFINED.ordinal());

        // Fallback to water/lava in case there's no handler
        if (handler == null) {
            boolean isLava = fluidState.is(FluidTags.LAVA);
            handler = FluidRenderHandlerRegistry.INSTANCE.get(isLava ? Fluids.LAVA : Fluids.WATER);
        }

        if (handler == null) {
            handler = this.createForgeFluidHandler(fluidState, this.resources.getRegion(), blockPos);
        }

        if (handler == null) {
            if (!warnedMissingFluidHandler) {
                warnedMissingFluidHandler = true;
                net.vulkanmod.Initializer.LOGGER.warn("Skipping fluid render because no FluidRenderHandler is registered on this Forge path");
            }
            return;
        }

        FluidRendering.render(handler, this.resources.getRegion(),blockPos, bufferBuilder, blockState, fluidState, this);
    }

    private static BlockState shaderMaterialState(BlockState blockState, FluidState fluidState) {
        if (fluidState.is(FluidTags.WATER)) {
            return Blocks.WATER.defaultBlockState();
        }
        if (fluidState.is(FluidTags.LAVA)) {
            return Blocks.LAVA.defaultBlockState();
        }
        return blockState;
    }

    private FluidRenderHandler createForgeFluidHandler(FluidState fluidState, BlockAndTintGetter region, BlockPos blockPos) {
        IClientFluidTypeExtensions extensions = IClientFluidTypeExtensions.of(fluidState);
        ResourceLocation stillLocation = extensions != IClientFluidTypeExtensions.DEFAULT ? extensions.getStillTexture(fluidState, region, blockPos) : null;
        ResourceLocation flowingLocation = extensions != IClientFluidTypeExtensions.DEFAULT ? extensions.getFlowingTexture(fluidState, region, blockPos) : null;
        ResourceLocation overlayLocation = extensions != IClientFluidTypeExtensions.DEFAULT ? extensions.getOverlayTexture(fluidState, region, blockPos) : null;

        if (stillLocation == null || flowingLocation == null) {
            return this.createVanillaFluidHandler(fluidState);
        }

        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite stillSprite = atlas.getSprite(stillLocation);
        TextureAtlasSprite flowingSprite = atlas.getSprite(flowingLocation);
        TextureAtlasSprite overlaySprite = overlayLocation != null ? atlas.getSprite(overlayLocation) : null;

        return fallbackFluidHandler.configure(stillSprite, flowingSprite, overlaySprite, extensions, false);
    }

    private FluidRenderHandler createVanillaFluidHandler(FluidState fluidState) {
        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        boolean isLava = fluidState.is(FluidTags.LAVA);

        TextureAtlasSprite stillSprite = atlas.getSprite(isLava ? LAVA_STILL : WATER_STILL);
        TextureAtlasSprite flowingSprite = atlas.getSprite(isLava ? LAVA_FLOW : WATER_FLOW);
        TextureAtlasSprite overlaySprite = isLava ? null : atlas.getSprite(WATER_OVERLAY);

        return fallbackFluidHandler.configure(stillSprite, flowingSprite, overlaySprite, null, true);
    }

    private static final class FallbackFluidHandler implements FluidRenderHandler {
        private final TextureAtlasSprite[] sprites = new TextureAtlasSprite[3];
        private IClientFluidTypeExtensions extensions;
        private boolean vanillaColor;

        private FallbackFluidHandler configure(TextureAtlasSprite still, TextureAtlasSprite flowing,
                                               TextureAtlasSprite overlay, IClientFluidTypeExtensions extensions,
                                               boolean vanillaColor) {
            this.sprites[0] = still;
            this.sprites[1] = flowing;
            this.sprites[2] = overlay;
            this.extensions = extensions;
            this.vanillaColor = vanillaColor;
            return this;
        }

        @Override
        public TextureAtlasSprite[] getFluidSprites(BlockAndTintGetter view, BlockPos pos, FluidState state) {
            return this.sprites;
        }

        @Override
        public int getFluidColor(BlockAndTintGetter view, BlockPos pos, FluidState state) {
            if (!this.vanillaColor) {
                return this.extensions.getTintColor(state, view, pos);
            }
            return state.is(FluidTags.WATER)
                    ? view.getBlockTint(pos, BiomeColors.WATER_COLOR_RESOLVER)
                    : 0xFFFFFFFF;
        }
    }

    private boolean isFaceOccludedByState(BlockGetter blockGetter, float h, Direction direction, BlockPos blockPos, BlockState blockState) {
        mBlockPos.set(blockPos).move(Direction.DOWN);

        if (blockState.canOcclude()) {
            VoxelShape occlusionShape = blockState.getOcclusionShape(blockGetter, blockPos);

            if (occlusionShape == Shapes.block()) {
                return direction != Direction.UP;
            } else if (occlusionShape.isEmpty()) {
                return false;
            }

            VoxelShape voxelShape = Shapes.box(0.0, 0.0, 0.0, 1.0, h, 1.0);
            return !Shapes.joinIsNotEmpty(voxelShape, occlusionShape, net.minecraft.world.phys.shapes.BooleanOp.ONLY_FIRST);
        } else {
            return false;
        }
    }

    public static boolean shouldRenderFace(BlockAndTintGetter blockAndTintGetter, BlockPos blockPos, FluidState fluidState, BlockState blockState, Direction direction, BlockState adjBlockState) {

        if (adjBlockState.getFluidState().getType().isSame(fluidState.getType()))
            return false;

        // self-occlusion by waterlogging
        if (blockState.canOcclude()) {
            return !blockState.isFaceSturdy(blockAndTintGetter, blockPos, direction);
        }

        return true;
    }

    public BlockState getAdjBlockState(BlockAndTintGetter blockAndTintGetter, int x, int y, int z, Direction dir) {
        mBlockPos.set(x + dir.getStepX(), y + dir.getStepY(), z + dir.getStepZ());
        return blockAndTintGetter.getBlockState(mBlockPos);
    }

    public void render(FluidRenderHandler handler, BlockAndTintGetter world, BlockPos pos, VertexConsumer vertexConsumer, BlockState blockState, FluidState fluidState) {
        render(handler, blockState, fluidState, pos, (TerrainBufferBuilder) vertexConsumer);
    }

    public void render(FluidRenderHandler handler, BlockState blockState, FluidState fluidState, BlockPos blockPos, TerrainBufferBuilder bufferBuilder) {
        BlockAndTintGetter region = this.resources.getRegion();

        int color = handler.getFluidColor(region, blockPos, fluidState);
        TextureAtlasSprite[] sprites = handler.getFluidSprites(region, blockPos, fluidState);
        if (!hasRequiredFluidSprites(sprites)) {
            handler = this.createVanillaFluidHandler(fluidState);
            color = handler.getFluidColor(region, blockPos, fluidState);
            sprites = handler.getFluidSprites(region, blockPos, fluidState);
        }

        if (!hasRequiredFluidSprites(sprites)) {
            if (!warnedMissingFluidSprite) {
                warnedMissingFluidSprite = true;
                net.vulkanmod.Initializer.LOGGER.warn("Skipping fluid render because required fluid sprites are missing");
            }
            return;
        }

        float r = ColorUtil.ARGB.unpackR(color);
        float g = ColorUtil.ARGB.unpackG(color);
        float b = ColorUtil.ARGB.unpackB(color);

        final int posX = blockPos.getX();
        final int posY = blockPos.getY();
        final int posZ = blockPos.getZ();

        boolean useAO = blockState.getLightEmission() == 0 && Minecraft.useAmbientOcclusion();
        LightPipeline lightPipeline = useAO ? this.smoothLightPipeline : this.flatLightPipeline;

        BlockState downState = getAdjBlockState(region, posX, posY, posZ, Direction.DOWN);
        BlockState upState = getAdjBlockState(region, posX, posY, posZ, Direction.UP);
        BlockState northState = getAdjBlockState(region, posX, posY, posZ, Direction.NORTH);
        BlockState southState = getAdjBlockState(region, posX, posY, posZ, Direction.SOUTH);
        BlockState westState = getAdjBlockState(region, posX, posY, posZ, Direction.WEST);
        BlockState eastState = getAdjBlockState(region, posX, posY, posZ, Direction.EAST);

//        boolean rUf = !isNeighborSameFluid(fluidState, upFluid);
        boolean rUf = shouldRenderFace(region, blockPos, fluidState, blockState, Direction.UP, upState);
        boolean rDf = shouldRenderFace(region, blockPos, fluidState, blockState, Direction.DOWN, downState)
                && !isFaceOccludedByState(region, MAX_FLUID_HEIGHT, Direction.DOWN, blockPos, downState);
        boolean rNf = shouldRenderFace(region, blockPos, fluidState, blockState, Direction.NORTH, northState);
        boolean rSf = shouldRenderFace(region, blockPos, fluidState, blockState, Direction.SOUTH, southState);
        boolean rWf = shouldRenderFace(region, blockPos, fluidState, blockState, Direction.WEST, westState);
        boolean rEf = shouldRenderFace(region, blockPos, fluidState, blockState, Direction.EAST, eastState);

        if (!(rUf || rDf || rEf || rWf || rNf || rSf))
            return;

        float brightnessUp = region.getShade(Direction.UP, true);

        Fluid fluid = fluidState.getType();
        float height = this.getHeight(region, fluid, blockPos, blockState);
        float neHeight;
        float nwHeight;
        float seHeight;
        float swHeight;
        if (height >= 1.0F) {
            neHeight = 1.0F;
            nwHeight = 1.0F;
            seHeight = 1.0F;
            swHeight = 1.0F;
        } else {
            float s = this.getHeight(region, fluid, mBlockPos.set(blockPos).move(Direction.NORTH), northState);
            float t = this.getHeight(region, fluid, mBlockPos.set(blockPos).move(Direction.SOUTH), southState);
            float u = this.getHeight(region, fluid, mBlockPos.set(blockPos).move(Direction.EAST), eastState);
            float v = this.getHeight(region, fluid, mBlockPos.set(blockPos).move(Direction.WEST), westState);
            neHeight = this.calculateAverageHeight(region, fluid, height, s, u, mBlockPos.set(blockPos).move(Direction.NORTH).move(Direction.EAST));
            nwHeight = this.calculateAverageHeight(region, fluid, height, s, v, mBlockPos.set(blockPos).move(Direction.NORTH).move(Direction.WEST));
            seHeight = this.calculateAverageHeight(region, fluid, height, t, u, mBlockPos.set(blockPos).move(Direction.SOUTH).move(Direction.EAST));
            swHeight = this.calculateAverageHeight(region, fluid, height, t, v, mBlockPos.set(blockPos).move(Direction.SOUTH).move(Direction.WEST));
        }

        float x0 = (posX & 15);
        float y0 = (posY & 15);
        float z0 = (posZ & 15);
//            float x = 0.001F;
        float y = rDf ? 0.001F : 0.0F;

        modelQuad.setFlags(0);

        if (rUf && !isFaceOccludedByState(region, Math.min(Math.min(nwHeight, swHeight), Math.min(seHeight, neHeight)), Direction.UP, blockPos, upState)) {
            float u0, u1, u2, u3;
            float v0, v1, v2, v3;

            nwHeight -= 0.001F;
            swHeight -= 0.001F;
            seHeight -= 0.001F;
            neHeight -= 0.001F;
            Vec3 vec3 = fluidState.getFlow(region, blockPos);
            TextureAtlasSprite sprite;

            if (vec3.x == 0.0 && vec3.z == 0.0) {
                sprite = sprites[0];
                u0 = sprite.getU(0.0F);
                v0 = sprite.getV(0.0F);
                u1 = u0;
                v1 = sprite.getV(16.0F);
                u2 = sprite.getU(16.0F);
                v2 = v1;
                u3 = u2;
                v3 = v0;
            } else {
                sprite = sprites[1];
                float ah = (float) Mth.atan2(vec3.z, vec3.x) - 1.5707964F;
                float ai = Mth.sin(ah) * 0.25F;
                float aj = Mth.cos(ah) * 0.25F;

                u0 = sprite.getU(8.0F + (-aj - ai) * 16.0F);
                v0 = sprite.getV(8.0F + (-aj + ai) * 16.0F);
                u1 = sprite.getU(8.0F + (-aj + ai) * 16.0F);
                v1 = sprite.getV(8.0F + (aj + ai) * 16.0F);
                u2 = sprite.getU(8.0F + (aj + ai) * 16.0F);
                v2 = sprite.getV(8.0F + (aj - ai) * 16.0F);
                u3 = sprite.getU(8.0F + (aj - ai) * 16.0F);
                v3 = sprite.getV(8.0F + (-aj - ai) * 16.0F);
            }

            float uA = (u0 + u1 + u2 + u3) / 4.0F;
            float vA = (v0 + v1 + v2 + v3) / 4.0F;
            float ai = sprites[0].uvShrinkRatio();
            u0 = Mth.lerp(ai, u0, uA);
            u1 = Mth.lerp(ai, u1, uA);
            u2 = Mth.lerp(ai, u2, uA);
            u3 = Mth.lerp(ai, u3, uA);
            v0 = Mth.lerp(ai, v0, vA);
            v1 = Mth.lerp(ai, v1, vA);
            v2 = Mth.lerp(ai, v2, vA);
            v3 = Mth.lerp(ai, v3, vA);

            float brightness = brightnessUp;

            setVertex(modelQuad, 0, 0.0f, nwHeight, 0.0f, u0, v0);
            setVertex(modelQuad, 1, 0.0f, swHeight, 1.0f, u1, v1);
            setVertex(modelQuad, 2, 1.0f, seHeight, 1.0f, u2, v2);
            setVertex(modelQuad, 3, 1.0f, neHeight, 0.0f, u3, v3);

            updateQuad(this.modelQuad, blockPos, lightPipeline, Direction.UP);
            updateColor(r, g, b, brightness);

            putQuad(modelQuad, bufferBuilder, x0, y0, z0, false, -1);

            if (fluidState.shouldRenderBackwardUpFace(region, blockPos.above())) {
                putQuad(modelQuad, bufferBuilder, x0, y0, z0, true, -1);
            }

        }

        if (rDf) {
            float u0, u1, v0, v1;

            u0 = sprites[0].getU0();
            u1 = sprites[0].getU1();
            v0 = sprites[0].getV0();
            v1 = sprites[0].getV1();

            float brightness = region.getShade(Direction.DOWN, true);

            setVertex(modelQuad, 0, 0.0f, y, 1.0f, u0, v1);
            setVertex(modelQuad, 1, 0.0f, y, 0.0f, u0, v0);
            setVertex(modelQuad, 2, 1.0f, y, 0.0f, u1, v0);
            setVertex(modelQuad, 3, 1.0f, y, 1.0f, u1, v1);

            updateQuad(this.modelQuad, blockPos, lightPipeline, Direction.DOWN);
            updateColor(r, g, b, brightness);

            putQuad(modelQuad, bufferBuilder, x0, y0, z0, false);
        }

        modelQuad.setFlags(ModelQuadFlags.IS_PARALLEL | ModelQuadFlags.IS_ALIGNED);

        for (Direction direction : Util.XZ_DIRECTIONS) {
            float h1;
            float h2;

            float x1;
            float z1;
            float x2;
            float z2;

            final float E = 0.001f;
            final float E2 = 0.999f;

            BlockState adjState;
            switch (direction) {
                case NORTH -> {
                    if (!rNf)
                        continue;

                    h1 = nwHeight;
                    h2 = neHeight;
                    x1 = 0.0f;
                    x2 = 1.0f;
                    z1 = E;
                    z2 = E;

                    adjState = northState;
                }
                case SOUTH -> {
                    if (!rSf)
                        continue;

                    h1 = seHeight;
                    h2 = swHeight;
                    x1 = 1.0f;
                    x2 = 0.0f;
                    z1 = E2;
                    z2 = E2;

                    adjState = southState;
                }
                case WEST -> {
                    if (!rWf)
                        continue;

                    h1 = swHeight;
                    h2 = nwHeight;
                    x1 = E;
                    x2 = E;
                    z1 = 1.0f;
                    z2 = 0.0f;

                    adjState = westState;
                }
                case EAST -> {
                    if (!rEf)
                        continue;

                    h1 = neHeight;
                    h2 = seHeight;
                    x1 = E2;
                    x2 = E2;
                    z1 = 0.0f;
                    z2 = 1.0f;

                    adjState = eastState;
                }

                default -> {
                    continue;
                }
            }

            if (isFaceOccludedByState(region, Math.max(h1, h2), direction, blockPos, adjState))
                continue;

            TextureAtlasSprite sprite = sprites[1];
            boolean isOverlay = false;

            if (sprites.length > 2 && sprites[2] != null) {
                if (FluidRenderHandlerRegistry.INSTANCE.isBlockTransparent(adjState.getBlock())) {
                    sprite = sprites[2];
                    isOverlay = true;
                }
            }

            float u0 = sprite.getU(0.0F);
            float u1 = sprite.getU(8.0F);
            float v0 = sprite.getV((1.0F - h1) * 8.0F);
            float v1 = sprite.getV((1.0F - h2) * 8.0F);
            float v2 = sprite.getV(8.0F);

            float brightness = region.getShade(direction, true);

            setVertex(modelQuad, 0, x2, h2, z2, u1, v1);
            setVertex(modelQuad, 1, x2, y, z2, u1, v2);
            setVertex(modelQuad, 2, x1, y, z1, u0, v2);
            setVertex(modelQuad, 3, x1, h1, z1, u0, v0);

            updateQuad(this.modelQuad, blockPos, lightPipeline, direction);
            updateColor(r, g, b, brightness);

            putQuad(modelQuad, bufferBuilder, x0, y0, z0, false);

            if (!isOverlay) {
                putQuad(modelQuad, bufferBuilder, x0, y0, z0, true);
            }

        }
    }

    private static boolean hasRequiredFluidSprites(TextureAtlasSprite[] sprites) {
        return sprites != null && sprites.length >= 2 && sprites[0] != null && sprites[1] != null;
    }

    private float calculateAverageHeight(BlockAndTintGetter blockAndTintGetter, Fluid fluid, float f, float g, float h, BlockPos blockPos) {
        if (!(h >= 1.0F) && !(g >= 1.0F)) {
            float weightedHeight = 0.0F;
            float weight = 0.0F;
            if (h > 0.0F || g > 0.0F) {
                float i = this.getHeight(blockAndTintGetter, fluid, blockPos);
                if (i >= 1.0F) {
                    return 1.0F;
                }
                if (i >= 0.8F) {
                    weightedHeight += i * 10.0F;
                    weight += 10.0F;
                } else if (i >= 0.0F) {
                    weightedHeight += i;
                    weight += 1.0F;
                }
            }

            if (f >= 0.8F) {
                weightedHeight += f * 10.0F;
                weight += 10.0F;
            } else if (f >= 0.0F) {
                weightedHeight += f;
                weight += 1.0F;
            }
            if (h >= 0.8F) {
                weightedHeight += h * 10.0F;
                weight += 10.0F;
            } else if (h >= 0.0F) {
                weightedHeight += h;
                weight += 1.0F;
            }
            if (g >= 0.8F) {
                weightedHeight += g * 10.0F;
                weight += 10.0F;
            } else if (g >= 0.0F) {
                weightedHeight += g;
                weight += 1.0F;
            }
            return weightedHeight / weight;
        } else {
            return 1.0F;
        }
    }

    private float getHeight(BlockAndTintGetter blockAndTintGetter, Fluid fluid, BlockPos blockPos) {
        BlockState blockState = blockAndTintGetter.getBlockState(blockPos);
        return this.getHeight(blockAndTintGetter, fluid, blockPos, blockState);
    }

    private float getHeight(BlockAndTintGetter blockAndTintGetter, Fluid fluid, BlockPos blockPos, BlockState adjBlockState) {
        FluidState adjFluidState = adjBlockState.getFluidState();
        if (fluid.isSame(adjFluidState.getType())) {
            BlockState blockState2 = blockAndTintGetter.getBlockState(blockPos.relative(Direction.UP));
            return fluid.isSame(blockState2.getFluidState().getType()) ? 1.0F : adjFluidState.getOwnHeight();
        } else {
            return !adjBlockState.isSolid() ? 0.0F : -1.0f;
        }
    }

    private void putQuad(ModelQuad quad, TerrainBufferBuilder bufferBuilder, float xOffset, float yOffset, float zOffset, boolean flip) {
        putQuad(quad, bufferBuilder, xOffset, yOffset, zOffset, flip, -1);
    }

    private void putQuad(ModelQuad quad, TerrainBufferBuilder bufferBuilder, float xOffset, float yOffset, float zOffset, boolean flip, int startIndex) {
        QuadLightData quadLightData = resources.quadLightData;
        int packedNormal = 0;

        // Rotate triangles if needed to fix AO anisotropy
        int k = startIndex >= 0 ? startIndex : QuadUtils.getIterationStartIdx(quadLightData.br);

        bufferBuilder.ensureCapacity();

        int i;
        for (int j = 0; j < 4; j++) {
            i = k;

            final float x = xOffset + quad.getX(i);
            final float y = yOffset + quad.getY(i);
            final float z = zOffset + quad.getZ(i);

            bufferBuilder.vertex(x, y, z, this.quadColors[i], quad.getU(i), quad.getV(i), quadLightData.lm[i], packedNormal);

            k += (flip ? -1 : +1);
            k &= 0b11;
        }

    }

    private void setVertex(ModelQuad quad, int i, float x, float y, float z, float u, float v) {
        quad.setX(i, x);
        quad.setY(i, y);
        quad.setZ(i, z);
        quad.setU(i, u);
        quad.setV(i, v);
    }

    private void updateQuad(ModelQuad quad, BlockPos blockPos, LightPipeline lightPipeline, Direction dir) {
        lightPipeline.calculate(quad, blockPos, resources.quadLightData, null, dir, false);
    }

    private void updateColor(float r, float g, float b, float brightness) {
        QuadLightData quadLightData = resources.quadLightData;

        for (int i = 0; i < 4; i++) {
            float br = quadLightData.br[i] * brightness;
            float r1 = r * br;
            float g1 = g * br;
            float b1 = b * br;

            this.quadColors[i] = ColorUtil.RGBA.pack(r1, g1, b1, 1.0f);
        }
    }
}
