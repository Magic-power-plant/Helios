package net.vulkanmod.render.sky;

import com.mojang.blaze3d.platform.GlStateManager;
import net.vulkanmod.render.vertex.MeshUploadData;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.render.VBO;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.util.ColorUtil;
import net.vulkanmod.mixin.texture.image.NativeImageAccessor;
import org.apache.commons.lang3.Validate;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;

public class CloudRenderer {
    private static final ResourceLocation TEXTURE_LOCATION = ResourceLocation.parse("textures/environment/clouds.png");

    private static final int DIR_NEG_Y_BIT = 1 << 0;
    private static final int DIR_POS_Y_BIT = 1 << 1;
    private static final int DIR_NEG_X_BIT = 1 << 2;
    private static final int DIR_POS_X_BIT = 1 << 3;
    private static final int DIR_NEG_Z_BIT = 1 << 4;
    private static final int DIR_POS_Z_BIT = 1 << 5;

    private static final byte Y_BELOW_CLOUDS = 0;
    private static final byte Y_ABOVE_CLOUDS = 1;
    private static final byte Y_INSIDE_CLOUDS = 2;

    private static final int CELL_WIDTH = 12;
    private static final int CELL_HEIGHT = 4;

    private CloudGrid cloudGrid;

    private int prevCloudX;
    private int prevCloudZ;
    private byte prevCloudY;

    private CloudStatus prevCloudsType;

    private static final boolean DISTANT_LOD = Boolean.getBoolean("vulkanmod.devMode")
            && Boolean.getBoolean("vulkanmod.performance.cloudLod");
    private int prevDistance;
    private int lastDrawTick;
    private int vertexCount;
    private VBO cloudBuffer;

    public CloudRenderer() {
        loadTexture();
    }

    public void evictIdle(int tick) {
        if (cloudBuffer != null && tick - lastDrawTick >= 200) resetBuffer();
    }

    public void loadTexture() {
        resetBuffer();
        this.cloudGrid = createCloudGrid(TEXTURE_LOCATION);
    }

    public void renderClouds(ClientLevel level, float ticks, float partialTicks, double camX, double camY, double camZ) {
        Minecraft minecraft = Minecraft.getInstance();

        double cloudHeight = level.effects().getCloudHeight();
        double timeOffset = (ticks + partialTicks) * 0.03F;
        double centerX = (camX + timeOffset);
        double centerZ = camZ + 0.33F * CELL_WIDTH;
        double centerY = cloudHeight - (float) camY + 0.33F;

        int centerCellX = (int) Math.floor(centerX / CELL_WIDTH);
        int centerCellZ = (int) Math.floor(centerZ / CELL_WIDTH);

        byte yState;
        if (centerY < -4.0f) {
            yState = Y_BELOW_CLOUDS;
        }
        else if (centerY > 0.0f) {
            yState = Y_ABOVE_CLOUDS;
        }
        else {
            yState = Y_INSIDE_CLOUDS;
        }

        lastDrawTick = (int) ticks;
        int distance = Mth.ceil(Math.min(minecraft.options.getEffectiveRenderDistance(), 128) * 16.0F / CELL_WIDTH);
        if (centerCellX != this.prevCloudX || centerCellZ != this.prevCloudZ
                || distance != this.prevDistance
                || (minecraft.options.getCloudsType() != this.prevCloudsType)
                || (this.prevCloudY != yState)
                || this.cloudBuffer == null) {
            this.prevCloudX = centerCellX;
            this.prevCloudZ = centerCellZ;
            this.prevCloudsType = minecraft.options.getCloudsType();
            this.prevCloudY = yState;
            this.prevDistance = distance;
            this.resetBuffer();
            this.buildClouds(Tesselator.getInstance(), centerCellX, centerCellZ, centerY, distance);
        }

        if (vertexCount == 0) return;
        PerformanceProbe.count(PerformanceProbe.Count.CLOUD_VERTICES, vertexCount);

        float xTranslation = (float) (centerX - (centerCellX * CELL_WIDTH));
        float yTranslation = (float) (centerY);
        float zTranslation = (float) (centerZ - (centerCellZ * CELL_WIDTH));

        Renderer.getInstance().getMainPass().rebindMainTarget();

        PoseStack poseStack = RenderSystem.getModelViewStack();
        poseStack.pushPose();
        poseStack.translate(-xTranslation, yTranslation, -zTranslation);
        VRenderSystem.applyModelViewMatrix(poseStack.last().pose());
        VRenderSystem.calculateMVP();

        VRenderSystem.setModelOffset(-xTranslation, 0, -zTranslation);

        Vec3 cloudColor = level.getCloudColor(partialTicks);
        VRenderSystem.setShaderColor((float) cloudColor.x, (float) cloudColor.y, (float) cloudColor.z, 0.8f);

        GraphicsPipeline pipeline = PipelineManager.getCloudsPipeline();
        VRenderSystem.enableBlend();
        VRenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        VRenderSystem.enableDepthTest();
        VRenderSystem.depthFunc(GL11.GL_LEQUAL);
        GlStateManager._enableDepthTest();
        GlStateManager._depthMask(true);
        GlStateManager._colorMask(true, true, true, true);
        GlStateManager._disablePolygonOffset();
        VRenderSystem.setPolygonModeGL(GL11.GL_FILL);
        VRenderSystem.setPrimitiveTopologyGL(GL11.GL_TRIANGLES);

        boolean fastClouds = this.prevCloudsType == CloudStatus.FAST;
        boolean insideClouds = yState == Y_INSIDE_CLOUDS;
        boolean disableCull = insideClouds || (fastClouds && centerY <= 0.0f);

        if (disableCull) {
            VRenderSystem.disableCull();
        } else {
            VRenderSystem.enableCull();
        }

        if (!fastClouds) {
            VRenderSystem.colorMask(false, false, false, false);
            this.cloudBuffer.bind(pipeline);
            this.cloudBuffer.draw();

            VRenderSystem.colorMask(true, true, true, true);
        }


        this.cloudBuffer.bind(pipeline);
        this.cloudBuffer.draw();

        poseStack.popPose();
        VRenderSystem.enableCull();
        VRenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        VRenderSystem.setModelOffset(0.0f, 0.0f, 0.0f);
    }

    public void resetBuffer() {
        if (this.cloudBuffer != null) {
            this.cloudBuffer.close();
            this.cloudBuffer = null;
            this.vertexCount = 0;
        }
    }

    private void buildClouds(Tesselator tesselator, int centerCellX, int centerCellZ, double cloudY, int renderDistance) {
        final float upFaceBrightness = 1.0f;
        final float xDirBrightness = 0.9f;
        final float downFaceBrightness = 0.7f;
        final float zDirBrightness = 0.8f;

        boolean insideClouds = this.prevCloudY == Y_INSIDE_CLOUDS;
        boolean fancyClouds = this.prevCloudsType == CloudStatus.FANCY;

        BufferBuilder bufferBuilder = tesselator.getBuilder();
        bufferBuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        if (fancyClouds) {

            for (int cellX = -renderDistance; cellX < renderDistance; ++cellX) {
                for (int cellZ = -renderDistance; cellZ < renderDistance; ++cellZ) {
                    int cellIdx = this.cloudGrid.getWrappedIdx(centerCellX + cellX, centerCellZ + cellZ);
                    byte renderFaces = this.cloudGrid.renderFaces[cellIdx];
                    int baseColor = this.cloudGrid.pixels[cellIdx];

                    float x = cellX * CELL_WIDTH;
                    float z = cellZ * CELL_WIDTH;

                    if ((renderFaces & DIR_POS_Y_BIT) != 0 && cloudY <= 0.0f) {
                        final int color = ColorUtil.ARGB.multiplyRGB(baseColor, upFaceBrightness);
                        putVertex(bufferBuilder, x + CELL_WIDTH, CELL_HEIGHT, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH, CELL_HEIGHT, z +       0.0f, color);
                        putVertex(bufferBuilder, x +       0.0f, CELL_HEIGHT, z +       0.0f, color);
                        putVertex(bufferBuilder, x +       0.0f, CELL_HEIGHT, z + CELL_WIDTH, color);
                    }

                    if ((renderFaces & DIR_NEG_Y_BIT) != 0 && cloudY >= -CELL_HEIGHT) {
                        final int color = ColorUtil.ARGB.multiplyRGB(baseColor, downFaceBrightness);
                        putVertex(bufferBuilder, x +       0.0f, 0.0f, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x +       0.0f, 0.0f, z +       0.0f, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH, 0.0f, z +       0.0f, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH, 0.0f, z + CELL_WIDTH, color);
                    }

                    // Preserve both horizontal surfaces and the volume around the camera.
                    if (DISTANT_LOD && !insideClouds && cellX * cellX + cellZ * cellZ > 16) continue;

                    if ((renderFaces & DIR_POS_X_BIT) != 0 && (x < 1.0f || insideClouds)) {
                        final int color = ColorUtil.ARGB.multiplyRGB(baseColor, xDirBrightness);
                        putVertex(bufferBuilder, x + CELL_WIDTH, CELL_HEIGHT, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH,     0.0f, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH,     0.0f, z +       0.0f, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH, CELL_HEIGHT, z +       0.0f, color);
                    }

                    if ((renderFaces & DIR_NEG_X_BIT) != 0 && (x > -1.0f || insideClouds)) {
                        final int color = ColorUtil.ARGB.multiplyRGB(baseColor, xDirBrightness);
                        putVertex(bufferBuilder, x + 0.0f, CELL_HEIGHT, z + 0.0f, color);
                        putVertex(bufferBuilder, x + 0.0f, 0.0f, z + 0.0f, color);
                        putVertex(bufferBuilder, x + 0.0f, 0.0f, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x + 0.0f, CELL_HEIGHT, z + CELL_WIDTH, color);
                    }

                    if ((renderFaces & DIR_POS_Z_BIT) != 0 && (z < 1.0f || insideClouds)) {
                        final int color = ColorUtil.ARGB.multiplyRGB(baseColor, zDirBrightness);
                        putVertex(bufferBuilder, x +       0.0f, CELL_HEIGHT, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x +       0.0f,     0.0f, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH,     0.0f, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH, CELL_HEIGHT, z + CELL_WIDTH, color);
                    }

                    if ((renderFaces & DIR_NEG_Z_BIT) != 0 && (z > -1.0f || insideClouds)) {
                        final int color = ColorUtil.ARGB.multiplyRGB(baseColor, zDirBrightness);
                        putVertex(bufferBuilder, x + CELL_WIDTH, CELL_HEIGHT, z + 0.0f, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH,     0.0f, z + 0.0f, color);
                        putVertex(bufferBuilder, x +       0.0f,     0.0f, z + 0.0f, color);
                        putVertex(bufferBuilder, x +       0.0f, CELL_HEIGHT, z + 0.0f, color);
                    }

                }
            }
        }
        else {

            for (int cellX = -renderDistance; cellX < renderDistance; ++cellX) {
                for (int cellZ = -renderDistance; cellZ < renderDistance; ++cellZ) {
                    int cellIdx = this.cloudGrid.getWrappedIdx(centerCellX + cellX, centerCellZ + cellZ);
                    byte renderFaces = this.cloudGrid.renderFaces[cellIdx];
                    int baseColor = this.cloudGrid.pixels[cellIdx];

                    float x = cellX * CELL_WIDTH;
                    float z = cellZ * CELL_WIDTH;

                    if ((renderFaces & DIR_NEG_Y_BIT) != 0) {
                        final int color = ColorUtil.ARGB.multiplyRGB(baseColor, upFaceBrightness);
                        putVertex(bufferBuilder, x +       0.0f, 0.0f, z + CELL_WIDTH, color);
                        putVertex(bufferBuilder, x +       0.0f, 0.0f, z +       0.0f, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH, 0.0f, z +       0.0f, color);
                        putVertex(bufferBuilder, x + CELL_WIDTH, 0.0f, z + CELL_WIDTH, color);
                    }

                }
            }
        }

        BufferBuilder.RenderedBuffer renderedBuffer = bufferBuilder.end();
        VBO next = new VBO(true);
        try {
            BufferBuilder.DrawState state = renderedBuffer.drawState();
            // VBO.upload copies these sequential quads before the builder's slice is released.
            next.upload(MeshUploadData.borrowed(new MeshUploadData.DrawState(state.format(), state.vertexCount(),
                    state.indexCount(), state.mode(), state.indexType(), state.indexOnly(), state.sequentialIndex()),
                    renderedBuffer.vertexBuffer(), null));
            vertexCount = state.vertexCount();
            cloudBuffer = next;
        } catch (RuntimeException | Error failure) {
            next.close();
            throw failure;
        } finally {
            renderedBuffer.release();
        }
    }

    private static void putVertex(BufferBuilder bufferBuilder, float x, float y, float z, int color) {
        bufferBuilder.vertex(x, y, z)
                .color(
                        ColorUtil.ARGB.unpackR(color),
                        ColorUtil.ARGB.unpackG(color),
                        ColorUtil.ARGB.unpackB(color),
                        ColorUtil.ARGB.unpackA(color)
                )
                .endVertex();
    }

    private static CloudGrid createCloudGrid(ResourceLocation textureLocation) {
        ResourceManager resourceManager = Minecraft.getInstance().getResourceManager();

        try {
            Resource resource = resourceManager.getResourceOrThrow(textureLocation);

            try (var inputStream = resource.open(); NativeImage image = NativeImage.read(inputStream)) {

                int width = image.getWidth();
                int height = image.getHeight();
                Validate.isTrue(width == height, "Image width and height must be the same");

                int[] pixels = new int[width * height];
                long pixelsPtr = ((NativeImageAccessor) (Object) image).getPixels();
                for (int i = 0; i < pixels.length; i++) {
                    pixels[i] = MemoryUtil.memGetInt(pixelsPtr + ((long) i * Integer.BYTES));
                }

                return new CloudGrid(pixels, width);
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    static class CloudGrid {
        final int width;
        final int[] pixels;
        final byte[] renderFaces;

        CloudGrid(int[] pixels, int width) {
            this.pixels = pixels;
            this.width = width;

            this.renderFaces = computeRenderFaces();
        }

        byte[] computeRenderFaces() {
            byte[] renderFaces = new byte[pixels.length];

            for (int z = 0; z < this.width; z++) {
                for (int x = 0; x < this.width; x++) {
                    int idx = this.getIdx(x, z);
                    int pixel = this.pixels[idx];

                    if (!hasColor(pixel)) {
                        continue;
                    }

                    byte faces = DIR_NEG_Y_BIT | DIR_POS_Y_BIT;

                    int adjPixel;

                    adjPixel = getTexelWrapped(x - 1, z);
                    if (pixel != adjPixel) {
                        faces |= DIR_NEG_X_BIT;
                    }

                    adjPixel = getTexelWrapped(x + 1, z);
                    if (pixel != adjPixel) {
                        faces |= DIR_POS_X_BIT;
                    }

                    adjPixel = getTexelWrapped(x, z - 1);
                    if (pixel != adjPixel) {
                        faces |= DIR_NEG_Z_BIT;
                    }

                    adjPixel = getTexelWrapped(x, z + 1);
                    if (pixel != adjPixel) {
                        faces |= DIR_POS_Z_BIT;
                    }

                    renderFaces[idx] = faces;
                }
            }

            return renderFaces;
        }

        int getTexelWrapped(int x, int z) {
            if (x < 0) {
                x = this.width - 1;
            }

            if (x > this.width - 1) {
                x = 0;
            }

            if (z < 0) {
                z = this.width - 1;
            }

            if (z > this.width - 1) {
                z = 0;
            }

            return this.pixels[getIdx(x, z)];
        }

        int getWrappedIdx(int x, int z) {
            x = Math.floorMod(x, this.width);
            z = Math.floorMod(z, this.width);

            return this.getIdx(x, z);
        }

        int getIdx(int x, int z) {
            return z * this.width + x;
        }

        private static boolean hasColor(int pixel) {
            return ((pixel >> 24) & 0xFF) > 1;
        }
    }
}
