package net.vulkanmod.internal.overlay;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.Initializer;
import net.vulkanmod.api.overlay.OverlayInstanceLayout;
import net.vulkanmod.api.overlay.OverlayRenderContext;
import net.vulkanmod.api.overlay.OverlayScissor;
import net.vulkanmod.gpu.BlendFunction;
import net.vulkanmod.gpu.CommandEncoder;
import net.vulkanmod.gpu.DepthTestFunction;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.gpu.RenderPass;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.gpu.vulkan.VulkanTextures;
import net.vulkanmod.internal.gpu.ManagedGpuResourceManager;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The standard overlay renderer on the GPU API (phase 1 of moving VulkanMod's own draw code onto it). Same output
 * as {@link OverlayRenderer}'s direct Vulkan path, selected with {@code -Dvulkanmod.overlayGpuApi=true}.
 * <p>
 * All batches of a dispatch go into one streamed storage buffer; each draw finds its batch through the
 * {@code InstanceBase} uniform rather than a first-instance offset, which OpenGL shaders cannot see.
 */
final class OverlayApiRenderer {
    static final boolean ENABLED = Boolean.getBoolean("vulkanmod.overlayGpuApi");
    static final OverlayApiRenderer INSTANCE = new OverlayApiRenderer();

    private static final int INITIAL_CAPACITY = 2048;
    private static final int STRIDE = OverlayInstanceLayout.STRIDE_BYTES;
    private static final ResourceLocation SHADER = ResourceLocation.fromNamespaceAndPath("vulkanmod", "overlay/overlay_2d");
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(SHADER)
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withVertexFormat(DefaultVertexFormat.POSITION_COLOR_TEX, VertexFormat.Mode.QUADS)
            .withUniform("ProjMat", UniformType.MAT4)
            .withUniform("ModelViewMat", UniformType.MAT4)
            .withUniform("ColorModulator", UniformType.VEC4)
            .withUniform("InstanceBase", UniformType.INT)
            .withSampler("Sampler0")
            .withStorageBuffer("OverlayInstances")
            .withBlend(BlendFunction.TRANSLUCENT)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withCull(false)
            .build();

    private GpuBuffer quad;
    private GpuBuffer quadIndices;
    private GpuBuffer instances;
    private ByteBuffer staging;
    private int capacity;
    private long growthCount;

    private OverlayApiRenderer() {
    }

    void render(OverlayRenderContext context, List<OverlayRenderer.Prepared> prepared, OverlayMetricsCollector metrics) {
        long start = metrics.enabled() ? System.nanoTime() : 0L;
        GpuDevice device = GpuDevice.get();
        this.ensureResources(device);

        // Lay out every batch's payload once, in first-use order.
        Map<OverlayBatchImpl, Integer> firstInstances = new IdentityHashMap<>();
        Map<OverlayBatchImpl, Integer> uploadedCounts = new IdentityHashMap<>();
        int total = 0;
        for (OverlayRenderer.Prepared command : prepared) {
            if (!firstInstances.containsKey(command.batch())) {
                firstInstances.put(command.batch(), total);
                OverlayBatchImpl.Payload payload = command.payload();
                int count = command.requiredUploadCount();
                if (payload != null && payload.instanceCount() >= count) {
                    uploadedCounts.put(command.batch(), count);
                    total += count;
                }
            }
        }
        if (total == 0) {
            return;
        }
        this.ensureCapacity(device, total);
        ByteBuffer data = MemoryUtil.memSlice(this.staging, 0, total * STRIDE);
        for (Map.Entry<OverlayBatchImpl, Integer> uploaded : uploadedCounts.entrySet()) {
            OverlayBatchImpl batch = uploaded.getKey();
            int count = uploaded.getValue();
            OverlayBatchImpl.Payload payload = null;
            for (OverlayRenderer.Prepared command : prepared) {
                if (command.batch() == batch) {
                    payload = command.payload();
                    break;
                }
            }
            ByteBuffer source = payload.bytes().duplicate();
            source.limit(source.position() + count * STRIDE);
            MemoryUtil.memCopy(source, MemoryUtil.memSlice(data, firstInstances.get(batch) * STRIDE, count * STRIDE));
            metrics.upload(count * STRIDE);
        }

        CommandEncoder encoder = device.createCommandEncoder();
        encoder.writeToBuffer(this.instances.slice(0, (long) total * STRIDE), data);
        try (RenderPass pass = encoder.createRenderPass(() -> "vulkanmod overlay")) {
            pass.setPipeline(PIPELINE);
            pass.bindStorageBuffer("OverlayInstances", this.instances);
            pass.setVertexBuffer(this.quad);
            pass.setIndexBuffer(this.quadIndices, VertexFormat.IndexType.SHORT);
            for (OverlayRenderer.Prepared command : prepared) {
                int drawCount = Math.min(command.instanceCount(), uploadedCounts.getOrDefault(command.batch(), 0));
                if (drawCount <= 0) {
                    continue;
                }
                VulkanImage texture = ManagedGpuResourceManager.resolveOverlayTexture(command.batch().texture());
                if (texture == null) {
                    continue;
                }
                pass.bindTexture("Sampler0", VulkanTextures.wrap(texture, "vulkanmod overlay batch"));
                pass.setUniform("InstanceBase", firstInstances.get(command.batch()));
                applyScissor(pass, command.scissor(), context);
                pass.drawIndexed(0, 0, 6, drawCount);
                metrics.draw(drawCount);
            }
        } finally {
            if (metrics.enabled()) {
                metrics.cpuSubmission(System.nanoTime() - start);
            }
        }
    }

    private static void applyScissor(RenderPass pass, OverlayScissor scissor, OverlayRenderContext context) {
        if (scissor == null) {
            pass.disableScissor();
            return;
        }
        // Framebuffer pixels from the lower left, as the pass expects.
        int x = Math.max(0, scissor.x());
        int y = Math.max(0, scissor.y());
        pass.enableScissor(x, y, Math.max(0, Math.min(scissor.width(), context.framebufferWidth() - x)),
                Math.max(0, Math.min(scissor.height(), context.framebufferHeight() - y)));
    }

    private void ensureResources(GpuDevice device) {
        if (this.quad != null) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer vertices = stack.malloc(4 * DefaultVertexFormat.POSITION_COLOR_TEX.getVertexSize());
            putVertex(vertices, 0, 0);
            putVertex(vertices, 1, 0);
            putVertex(vertices, 1, 1);
            putVertex(vertices, 0, 1);
            vertices.flip();
            this.quad = device.createBuffer(() -> "vulkanmod overlay quad", GpuBuffer.USAGE_VERTEX, vertices);
            ByteBuffer indices = stack.malloc(6 * Short.BYTES);
            indices.putShort((short) 0).putShort((short) 1).putShort((short) 2)
                    .putShort((short) 2).putShort((short) 3).putShort((short) 0).flip();
            this.quadIndices = device.createBuffer(() -> "vulkanmod overlay quad indices", GpuBuffer.USAGE_INDEX, indices);
        }
        this.allocateInstances(device, INITIAL_CAPACITY);
        Initializer.LOGGER.info("Overlay renderer drawing through the GPU API ({} backend)", device.getBackendName());
    }

    private static void putVertex(ByteBuffer vertices, float x, float y) {
        vertices.putFloat(x).putFloat(y).putFloat(0.0F).putInt(0xFFFFFFFF).putFloat(x).putFloat(y);
    }

    private void ensureCapacity(GpuDevice device, int required) {
        if (required <= this.capacity) {
            return;
        }
        int newCapacity = this.capacity;
        while (newCapacity < required) {
            newCapacity = Math.multiplyExact(newCapacity, 2);
        }
        this.instances.close();
        this.allocateInstances(device, newCapacity);
        this.growthCount++;
    }

    private void allocateInstances(GpuDevice device, int capacity) {
        int bytes = Math.multiplyExact(capacity, STRIDE);
        this.instances = device.createBuffer(() -> "vulkanmod overlay instances",
                GpuBuffer.USAGE_STORAGE | GpuBuffer.USAGE_STREAM | GpuBuffer.USAGE_COPY_DST, bytes);
        if (this.staging != null) {
            MemoryUtil.memFree(this.staging);
        }
        this.staging = MemoryUtil.memAlloc(bytes);
        this.capacity = capacity;
    }

    /** After a device reset the old Vulkan objects are gone with the device: forget them without freeing. */
    void invalidateForDeviceReset() {
        this.quad = null;
        this.quadIndices = null;
        this.instances = null;
        this.capacity = 0;
    }

    void shutdown() {
        for (GpuBuffer buffer : new GpuBuffer[]{this.quad, this.quadIndices, this.instances}) {
            if (buffer != null) {
                buffer.close();
            }
        }
        this.invalidateForDeviceReset();
        if (this.staging != null) {
            MemoryUtil.memFree(this.staging);
            this.staging = null;
        }
    }
}
