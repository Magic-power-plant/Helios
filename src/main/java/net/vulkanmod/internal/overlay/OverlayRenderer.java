package net.vulkanmod.internal.overlay;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.vulkanmod.Initializer;
import net.vulkanmod.api.overlay.OverlayRenderContext;
import net.vulkanmod.api.overlay.OverlayInstanceLayout;
import net.vulkanmod.api.overlay.OverlayScissor;
import net.vulkanmod.internal.gpu.ManagedGpuResourceManager;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.vulkan.Drawer;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.vulkanmod.vulkan.memory.buffer.StorageBuffer;
import net.vulkanmod.vulkan.memory.buffer.VertexBuffer;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Core-owned standard Vulkan renderer for the public logical overlay batches. */
public final class OverlayRenderer {
    public static final OverlayRenderer INSTANCE = new OverlayRenderer();

    private static final int INITIAL_CAPACITY = 2048;
    private static final int INSTANCE_STRIDE = OverlayInstanceLayout.STRIDE_BYTES;

    private GraphicsPipeline pipeline;
    private StorageBuffer instanceBuffer;
    private VertexBuffer[] quadBuffers;
    private ByteBuffer quadVertices;
    private int frameCapacity;
    private long growthCount;
    private int lastFrameSlot = -1;
    private int lastFirstInstance = -1;
    private int lastUploadedInstances;
    private int lastDrawInstances;

    private OverlayRenderer() {
    }

    public synchronized void initialize() {
        if (pipeline != null || Renderer.getInstance() == null) {
            return;
        }
        int frames = Renderer.getFramesNum();
        if (frames <= 0) {
            return;
        }
        try {
            frameCapacity = INITIAL_CAPACITY;
            growthCount = 0L;
            lastFrameSlot = -1;
            lastFirstInstance = -1;
            lastUploadedInstances = 0;
            lastDrawInstances = 0;
            instanceBuffer = new StorageBuffer(totalBufferBytes(frames, frameCapacity));
            pipeline = PipelineManager.createOverlayPipeline(instanceBuffer);
            quadVertices = createQuadVertices();
            createQuadBuffers(frames);
        } catch (Throwable failure) {
            Initializer.LOGGER.warn("Helios standard overlay pipeline initialization failed", failure);
            shutdown();
        }
    }

    public void render(OverlayRenderContext context, List<OverlayDrawListImpl.Command> commands,
                       OverlayMetricsCollector metrics) {
        if (commands.isEmpty() || !Renderer.isRecording()) {
            return;
        }
        if (!OverlayApiRenderer.ENABLED && !ensureInitialized()) {
            return;
        }

        List<Prepared> prepared = prepare(commands);
        if (prepared.isEmpty()) {
            return;
        }
        if (OverlayApiRenderer.ENABLED) {
            try {
                OverlayApiRenderer.INSTANCE.render(context, prepared, metrics);
            } finally {
                releasePayloads(prepared);
            }
            return;
        }
        try {
            Map<OverlayBatchImpl, Integer> requiredUploadCounts = new IdentityHashMap<>();
            for (Prepared command : prepared) {
                requiredUploadCounts.putIfAbsent(command.batch(), command.requiredUploadCount());
            }
            int totalInstances = requiredUploadCounts.values().stream().mapToInt(Integer::intValue).sum();
            ensureCapacity(totalInstances);

            long start = metrics.enabled() ? System.nanoTime() : 0L;
            Drawer drawer = Renderer.getDrawer();
            int frame = Renderer.getCurrentFrame();
            int cursor = 0;
            lastFrameSlot = frame;
            lastFirstInstance = -1;
            lastUploadedInstances = 0;
            lastDrawInstances = 0;
            Map<OverlayBatchImpl, Integer> firstInstances = new IdentityHashMap<>();
            Map<OverlayBatchImpl, Integer> uploadedCounts = new IdentityHashMap<>();

            VRenderSystem.prepareGuiDrawPipelineState();
            VRenderSystem.setPrimitiveTopologyGL(GL11.GL_TRIANGLES);
            VulkanImage previousTexture = VTextureSelector.getBoundTexture(0);
            try {
                Renderer renderer = Renderer.getInstance();
                renderer.bindGraphicsPipeline(pipeline);
                for (Prepared command : prepared) {
                    OverlayBatchImpl batch = command.batch();
                    Integer firstInstance = firstInstances.get(batch);
                    if (firstInstance == null) {
                        firstInstance = frame * frameCapacity + cursor;
                        firstInstances.put(batch, firstInstance);
                        if (lastFirstInstance < 0) {
                            lastFirstInstance = firstInstance;
                        }
                        int uploadCount = command.requiredUploadCount();
                        OverlayBatchImpl.Payload payload = command.payload();
                        if (payload == null || payload.instanceCount() < uploadCount) {
                            continue;
                        }
                        int dstOffset = Math.multiplyExact(firstInstance, INSTANCE_STRIDE);
                        int bytes = Math.multiplyExact(uploadCount, INSTANCE_STRIDE);
                        instanceBuffer.copyBuffer(payload.bytes().duplicate(), bytes, dstOffset);
                        uploadedCounts.put(batch, uploadCount);
                        lastUploadedInstances += uploadCount;
                        metrics.upload(bytes);
                        cursor += uploadCount;
                    }

                    int uploadedCount = uploadedCounts.getOrDefault(batch, 0);
                    int drawCount = Math.min(command.instanceCount(), uploadedCount);
                    if (drawCount <= 0) {
                        continue;
                    }
                    VulkanImage texture = ManagedGpuResourceManager.resolveOverlayTexture(batch.texture());
                    if (texture == null) {
                        continue;
                    }
                    VTextureSelector.bindTexture(0, texture);
                    renderer.uploadAndBindUBOs(pipeline);
                    applyScissor(command.scissor(), context);
                    IndexBuffer indexBuffer = drawer.getQuadsIndexBuffer().getIndexBuffer();
                    drawer.drawIndexedInstanced(quadBuffers[frame], indexBuffer, 6,
                            indexBuffer.indexType.value, drawCount, firstInstance);
                    lastDrawInstances += drawCount;
                    metrics.draw(drawCount);
                }
            } finally {
                VTextureSelector.bindTexture(0, previousTexture);
                VRenderSystem.disableScissor();
                if (metrics.enabled()) {
                    metrics.cpuSubmission(System.nanoTime() - start);
                }
            }
        } finally {
            releasePayloads(prepared);
        }
    }

    private static void releasePayloads(List<Prepared> prepared) {
        Map<OverlayBatchImpl.Payload, Boolean> released = new IdentityHashMap<>();
        for (Prepared command : prepared) {
            if (released.put(command.payload(), Boolean.TRUE) == null) {
                command.batch().releasePayload(command.payload());
            }
        }
    }

    public synchronized void invalidateForDeviceReset() {
        OverlayApiRenderer.INSTANCE.invalidateForDeviceReset();
        if (instanceBuffer != null) {
            instanceBuffer.invalidateAfterDeviceReset();
        }
        if (quadBuffers != null) {
            for (VertexBuffer quadBuffer : quadBuffers) {
                if (quadBuffer != null) {
                    quadBuffer.invalidateAfterDeviceReset();
                }
            }
        }
    }

    public synchronized void recreateAfterDeviceResources() {
        if (instanceBuffer == null || Renderer.getInstance() == null) {
            return;
        }
        int frames = Renderer.getFramesNum();
        instanceBuffer.createBuffer(totalBufferBytes(frames, frameCapacity));
        createQuadBuffers(frames);
    }

    public synchronized void shutdown() {
        OverlayApiRenderer.INSTANCE.shutdown();
        if (quadBuffers != null) {
            for (VertexBuffer quadBuffer : quadBuffers) {
                if (quadBuffer != null && quadBuffer.getId() != 0L) {
                    quadBuffer.scheduleFree();
                }
            }
        }
        if (instanceBuffer != null && instanceBuffer.getId() != 0L) {
            instanceBuffer.scheduleFree();
        }
        if (pipeline != null) {
            pipeline.cleanUp();
        }
        if (quadVertices != null) {
            MemoryUtil.memFree(quadVertices);
        }
        pipeline = null;
        instanceBuffer = null;
        quadBuffers = null;
        quadVertices = null;
        frameCapacity = 0;
        growthCount = 0L;
        lastFrameSlot = -1;
        lastFirstInstance = -1;
        lastUploadedInstances = 0;
        lastDrawInstances = 0;
    }

    synchronized boolean isReady() {
        return pipeline != null && instanceBuffer != null && instanceBuffer.getId() != 0L && quadBuffers != null;
    }

    private boolean ensureInitialized() {
        if (pipeline == null) {
            initialize();
        }
        return isReady();
    }

    private static List<Prepared> prepare(List<OverlayDrawListImpl.Command> commands) {
        Map<OverlayBatchImpl, Integer> required = new IdentityHashMap<>();
        Map<OverlayBatchImpl, OverlayBatchImpl.Payload> payloads = new IdentityHashMap<>();
        for (OverlayDrawListImpl.Command command : commands) {
            OverlayBatchImpl.Payload payload = payloads.computeIfAbsent(command.batch(), OverlayBatchImpl::acquirePayload);
            if (payload == null) {
                continue;
            }
            int count = Math.min(command.instanceCount(), payload.instanceCount());
            if (count <= 0 && payloads.remove(command.batch(), payload)) {
                command.batch().releasePayload(payload);
            }
        }
        for (Map.Entry<OverlayBatchImpl, OverlayBatchImpl.Payload> entry : payloads.entrySet()) {
            int count = Math.min(maximumRequestedInstances(commands, entry.getKey()),
                    entry.getValue().instanceCount());
            if (count > 0) {
                required.put(entry.getKey(), count);
            }
        }
        List<Prepared> prepared = new ArrayList<>();
        for (OverlayDrawListImpl.Command command : commands) {
            int count = Math.min(command.instanceCount(), required.getOrDefault(command.batch(), 0));
            if (count > 0) {
                prepared.add(new Prepared(command.batch(), count,
                        required.getOrDefault(command.batch(), 0), command.scissor(), payloads.get(command.batch())));
            }
        }
        return prepared;
    }

    /**
     * Returns the largest draw request for one batch in this dispatch.  Keeping
     * this calculation separate makes the upload contract easy to test without
     * requiring a live Vulkan device.
     */
    static int maximumRequestedInstances(List<OverlayDrawListImpl.Command> commands, OverlayBatchImpl batch) {
        int maximum = 0;
        for (OverlayDrawListImpl.Command command : commands) {
            if (command.batch() == batch) {
                maximum = Math.max(maximum, command.instanceCount());
            }
        }
        return maximum;
    }

    private void ensureCapacity(int requiredInstances) {
        if (requiredInstances <= frameCapacity) {
            return;
        }
        int newCapacity = frameCapacity;
        while (newCapacity < requiredInstances) {
            newCapacity = Math.multiplyExact(newCapacity, 2);
        }
        instanceBuffer.growSafely(totalBufferBytes(Renderer.getFramesNum(), newCapacity));
        frameCapacity = newCapacity;
        growthCount++;
    }

    private void createQuadBuffers(int frames) {
        if (quadBuffers != null && quadBuffers.length != frames) {
            for (VertexBuffer quadBuffer : quadBuffers) {
                if (quadBuffer != null && quadBuffer.getId() != 0L) {
                    quadBuffer.scheduleFree();
                }
            }
        }
        int vertexBytes = DefaultVertexFormat.POSITION_COLOR_TEX.getVertexSize() * 4;
        quadBuffers = new VertexBuffer[frames];
        for (int frame = 0; frame < frames; frame++) {
            VertexBuffer buffer = new VertexBuffer(vertexBytes, MemoryTypes.HOST_MEM);
            buffer.copyBuffer(quadVertices.duplicate(), vertexBytes, 0);
            quadBuffers[frame] = buffer;
        }
    }

    private static ByteBuffer createQuadVertices() {
        ByteBuffer vertices = MemoryUtil.memAlloc(DefaultVertexFormat.POSITION_COLOR_TEX.getVertexSize() * 4)
                .order(ByteOrder.nativeOrder());
        putVertex(vertices, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
        putVertex(vertices, 1.0f, 0.0f, 1.0f, 0.0f, 0.0f);
        putVertex(vertices, 1.0f, 1.0f, 1.0f, 1.0f, 0.0f);
        putVertex(vertices, 0.0f, 1.0f, 0.0f, 1.0f, 0.0f);
        return vertices.flip();
    }

    private static void putVertex(ByteBuffer vertices, float x, float y, float u, float v, float z) {
        vertices.putFloat(x).putFloat(y).putFloat(z).putInt(0xFFFFFFFF).putFloat(u).putFloat(v);
    }

    private static int totalBufferBytes(int frames, int capacity) {
        return Math.multiplyExact(Math.multiplyExact(frames, capacity), INSTANCE_STRIDE);
    }

    private static void applyScissor(OverlayScissor scissor, OverlayRenderContext context) {
        if (scissor == null) {
            VRenderSystem.disableScissor();
            return;
        }
        int x = Math.max(0, scissor.x());
        int y = Math.max(0, scissor.y());
        int width = Math.max(0, Math.min(scissor.width(), context.framebufferWidth() - x));
        int height = Math.max(0, Math.min(scissor.height(), context.framebufferHeight() - y));
        VRenderSystem.enableScissor();
        VRenderSystem.setScissorBox(x, y, width, height);
    }

    record Prepared(OverlayBatchImpl batch, int instanceCount, int requiredUploadCount,
                            OverlayScissor scissor,
                            OverlayBatchImpl.Payload payload) {
    }
}
