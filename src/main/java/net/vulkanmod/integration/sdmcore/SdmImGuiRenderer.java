package net.vulkanmod.integration.sdmcore;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import imgui.ImDrawData;
import imgui.ImGui;
import imgui.ImVec4;
import imgui.type.ImInt;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.gpu.*;
import net.vulkanmod.gpu.vulkan.VulkanTextures;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;

/** SDM's existing ImGui command data rendered through Vulkan; no OpenGL context or GL calls. */
public final class SdmImGuiRenderer {
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(ResourceLocation.tryBuild("vulkanmod", "sdm_imgui"))
            .withVertexShader(ResourceLocation.tryBuild("vulkanmod", "core/sdm_imgui"))
            .withFragmentShader(ResourceLocation.tryBuild("vulkanmod", "core/sdm_imgui"))
            .withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.TRIANGLES)
            .withUniform("ProjMat", UniformType.MAT4).withSampler("DiffuseSampler")
            .withBlend(new BlendFunction(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                    com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    BlendFunction.Operation.ADD)).withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false).withCull(false).build();
    private static GpuTexture fontTexture;
    private static int fontId;
    private static boolean initialized;
    private static long frames, draws, fontUploads, vertices, indices, clippedCommands;
    private static long lists, offsetDraws, scissoredDraws;
    private SdmImGuiRenderer() { }

    public static boolean init(String ignoredGlVersion) {
        RenderSystem.assertOnRenderThread();
        if (!BackendSelection.isVulkan()) throw new IllegalStateException("SDM Vulkan renderer selected outside Vulkan backend");
        if (ImDrawData.sizeOfImDrawVert() != 20) throw new UnsupportedOperationException("Unsupported ImDrawVert layout: " + ImDrawData.sizeOfImDrawVert());
        int indexSize = ImDrawData.sizeOfImDrawIdx();
        if (indexSize != 2 && indexSize != 4) throw new UnsupportedOperationException("Unsupported ImDrawIdx size: " + indexSize);
        var io = ImGui.getIO();
        io.setBackendRendererName("VulkanForge_SDM_ImGui");
        io.addBackendFlags(8); // ImGuiBackendFlags.RendererHasVtxOffset
        initialized = true;
        return true;
    }

    public static void newFrame() {
        RenderSystem.assertOnRenderThread();
        if (!initialized) init(null);
        if (fontTexture == null || fontTexture.isClosed()) createFontsTexture();
    }

    public static boolean createFontsTexture() {
        RenderSystem.assertOnRenderThread();
        if (fontTexture != null && !fontTexture.isClosed()) return true;
        ImInt width = new ImInt(), height = new ImInt(), channels = new ImInt();
        ByteBuffer pixels = ImGui.getIO().getFonts().getTexDataAsRGBA32(width, height, channels);
        int w = width.get(), h = height.get();
        if (w <= 0 || h <= 0 || channels.get() != 4 || pixels == null || (long) w * h * 4 > pixels.remaining())
            throw new IllegalStateException("ImGui returned an invalid RGBA font atlas");
        GpuDevice device = GpuDevice.get();
        GpuTexture texture = device.createTexture("SDM ImGui font atlas", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                TextureFormat.RGBA8, w, h);
        int id = 0;
        try {
            texture.setTextureFilter(FilterMode.LINEAR, FilterMode.LINEAR);
            try (CommandEncoder encoder = device.createCommandEncoder()) { encoder.writeToTexture(texture, pixels.duplicate(), 0, 0, w, h); }
            id = VkGlTexture.genTextureId();
            VkGlTexture.bindBorrowedImage(id, VulkanTextures.image(texture));
            ImGui.getIO().getFonts().setTexID(id);
            fontTexture = texture;
            fontId = id;
            fontUploads++;
            return true;
        } catch (RuntimeException | Error failure) {
            if (id != 0) VkGlTexture.glDeleteTextures(id);
            texture.close();
            throw failure;
        }
    }

    public static void renderDrawData(ImDrawData data) {
        RenderSystem.assertOnRenderThread();
        if (data == null || !data.getValid()) throw new IllegalArgumentException("Invalid ImDrawData");
        newFrame();
        float displayWidth = data.getDisplaySizeX(), displayHeight = data.getDisplaySizeY();
        float scaleX = data.getFramebufferScaleX(), scaleY = data.getFramebufferScaleY();
        if (!Float.isFinite(displayWidth) || !Float.isFinite(displayHeight) || !Float.isFinite(scaleX) || !Float.isFinite(scaleY))
            throw new IllegalArgumentException("Non-finite ImGui display parameters");
        int framebufferWidth = (int) (displayWidth * scaleX), framebufferHeight = (int) (displayHeight * scaleY);
        if (framebufferWidth <= 0 || framebufferHeight <= 0) return; // A minimized target has no drawable area.
        float originX = data.getDisplayPosX(), originY = data.getDisplayPosY();
        Matrix4f projection = new Matrix4f().setOrtho(originX, originX + displayWidth,
                originY + displayHeight, originY, -1.0f, 1.0f);
        GpuDevice device = GpuDevice.get();
        if (!device.preparePipeline(PIPELINE)) throw new IllegalStateException("SDM ImGui pipeline preparation failed");
        int indexSize = ImDrawData.sizeOfImDrawIdx();
        VertexFormat.IndexType indexType = indexSize == 2 ? VertexFormat.IndexType.SHORT : VertexFormat.IndexType.INT;
        try (CommandEncoder encoder = device.createCommandEncoder()) {
            for (int list = 0; list < data.getCmdListsCount(); list++) {
                int vertexCount = data.getCmdListVtxBufferSize(list), indexCount = data.getCmdListIdxBufferSize(list);
                if (vertexCount == 0 || indexCount == 0) continue;
                if (vertexCount < 0 || indexCount < 0 || vertexCount > 16_000_000 || indexCount > 48_000_000)
                    throw new IllegalArgumentException("ImGui list exceeds bounded upload limits");
                ByteBuffer source = data.getCmdListVtxBufferData(list).duplicate().order(ByteOrder.nativeOrder());
                if ((long) vertexCount * 20 > source.remaining())
                    throw new IllegalArgumentException("Truncated ImGui vertex buffer");
                ByteBuffer expanded = MemoryUtil.memAlloc(vertexCount * 24).order(ByteOrder.nativeOrder());
                try {
                    int start = source.position();
                    for (int vertex = 0; vertex < vertexCount; vertex++) {
                        int base = start + vertex * 20;
                        expanded.putFloat(source.getFloat(base)).putFloat(source.getFloat(base + 4)).putFloat(0.0f)
                                .putFloat(source.getFloat(base + 8)).putFloat(source.getFloat(base + 12));
                        for (int byteIndex = 0; byteIndex < 4; byteIndex++) expanded.put(source.get(base + 16 + byteIndex));
                    }
                    expanded.flip();
                    // imgui-java 1.88 reuses one scratch buffer for both getters. A duplicate aliases it.
                    ByteBuffer sourceIndices = data.getCmdListIdxBufferData(list).duplicate().order(ByteOrder.nativeOrder());
                    if ((long) indexCount * indexSize > sourceIndices.remaining())
                        throw new IllegalArgumentException("Truncated ImGui index buffer");
                    sourceIndices.limit(sourceIndices.position() + indexCount * indexSize);
                    try (GpuBuffer vb = device.createBuffer(() -> "SDM ImGui vertices", GpuBuffer.USAGE_VERTEX, expanded);
                         GpuBuffer ib = device.createBuffer(() -> "SDM ImGui indices", GpuBuffer.USAGE_INDEX, sourceIndices);
                         RenderPass pass = encoder.createRenderPass(() -> "SDM ImGui original draw list")) {
                        pass.setPipeline(PIPELINE);
                        pass.setUniform("ProjMat", projection);
                        pass.setVertexBuffer(vb);
                        pass.setIndexBuffer(ib, indexType);
                        ImVec4 clip = new ImVec4();
                        for (int command = 0; command < data.getCmdListCmdBufferSize(list); command++) {
                            int count = data.getCmdListCmdBufferElemCount(list, command);
                            if (count == 0) continue;
                            int firstIndex = data.getCmdListCmdBufferIdxOffset(list, command);
                            int baseVertex = data.getCmdListCmdBufferVtxOffset(list, command);
                            if (count < 0 || firstIndex < 0 || baseVertex < 0 || baseVertex >= vertexCount || (long) firstIndex + count > indexCount)
                                throw new IllegalArgumentException("Invalid ImGui command index range");
                            data.getCmdListCmdBufferClipRect(clip, list, command);
                            if (!Float.isFinite(clip.x) || !Float.isFinite(clip.y) || !Float.isFinite(clip.z) || !Float.isFinite(clip.w))
                                throw new IllegalArgumentException("Non-finite ImGui clip rectangle");
                            int x0 = Math.max(0, (int) Math.floor((clip.x - originX) * scaleX));
                            int y0 = Math.max(0, (int) Math.floor((clip.y - originY) * scaleY));
                            int x1 = Math.min(framebufferWidth, (int) Math.ceil((clip.z - originX) * scaleX));
                            int y1 = Math.min(framebufferHeight, (int) Math.ceil((clip.w - originY) * scaleY));
                            if (x1 <= x0 || y1 <= y0) { clippedCommands++; continue; }
                            long textureId = data.getCmdListCmdBufferTextureId(list, command);
                            if (textureId <= 0 || textureId > Integer.MAX_VALUE) throw new IllegalArgumentException("Unsupported ImGui texture ID " + textureId);
                            var texture = VkGlTexture.getTexture((int) textureId);
                            if (texture == null || texture.getVulkanImage() == null || !VulkanTextures.supports(texture.getVulkanImage()))
                                throw new IllegalStateException("Unregistered/unsupported ImGui texture ID " + textureId);
                            pass.bindTexture("DiffuseSampler", VulkanTextures.wrap(texture.getVulkanImage(), "SDM ImGui texture " + textureId));
                            pass.enableScissor(x0, framebufferHeight - y1, x1 - x0, y1 - y0);
                            pass.drawIndexed(baseVertex, firstIndex, count);
                            draws++;
                            if (firstIndex != 0 || baseVertex != 0) offsetDraws++;
                            if (x0 != 0 || y0 != 0 || x1 != framebufferWidth || y1 != framebufferHeight) scissoredDraws++;
                        }
                    }
                    lists++;
                    vertices += vertexCount;
                    indices += indexCount;
                } finally { MemoryUtil.memFree(expanded); }
            }
        }
        frames++;
    }

    public static void destroyFontsTexture() {
        RenderSystem.assertOnRenderThread();
        if (fontId != 0) {
            ImGui.getIO().getFonts().setTexID(0);
            VkGlTexture.glDeleteTextures(fontId);
            fontId = 0;
        }
        if (fontTexture != null) { fontTexture.close(); fontTexture = null; }
    }
    public static void destroyDeviceObjects() { destroyFontsTexture(); GpuDevice.discardPipeline(PIPELINE); }
    public static void shutdown() {
        destroyDeviceObjects();
        if (initialized) { ImGui.getIO().removeBackendFlags(8); ImGui.getIO().setBackendRendererName(null); }
        initialized = false;
    }
    public static Map<String, Long> diagnostics() {
        return Map.of("frames", frames, "draws", draws, "fontUploads", fontUploads,
                "vertices", vertices, "indices", indices, "clippedCommands", clippedCommands,
                "fontTextureId", (long) fontId, "lists", lists, "offsetDraws", offsetDraws, "scissoredDraws", scissoredDraws);
    }
}
