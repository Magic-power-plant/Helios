package net.vulkanmod.vulkan;

import com.mojang.blaze3d.platform.GlStateManager;
import net.vulkanmod.integration.opengl.GlClearMask;
import net.vulkanmod.integration.opengl.GlStencilClear;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.NativeImage;
import net.vulkanmod.Initializer;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.dev.PerformanceProbe.Cpu;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.mixin.window.WindowAccessor;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.render.RenderManager;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.chunk.buffer.UploadManager;
import net.vulkanmod.render.profiling.Profiler;
import net.vulkanmod.render.texture.ImageUploadHelper;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.framebuffer.RenderPass;
import net.vulkanmod.vulkan.framebuffer.SwapChain;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.internal.gpu.ManagedGpuResourceManager;
import net.vulkanmod.internal.gpu.RayTracingManager;
import net.vulkanmod.vulkan.pass.DefaultMainPass;
import net.vulkanmod.vulkan.pass.MainPass;
import net.vulkanmod.vulkan.queue.CommandPool;
import net.vulkanmod.vulkan.shader.DescriptorBindCache;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.PipelineState;
import net.vulkanmod.vulkan.shader.Uniforms;
import net.vulkanmod.vulkan.shader.layout.PushConstants;
import net.vulkanmod.vulkan.sync.SwapchainSyncState;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.texture.VulkanImage;
import net.vulkanmod.vulkan.util.VUtil;
import net.vulkanmod.vulkan.util.VkResult;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static net.vulkanmod.vulkan.Vulkan.*;
import static org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT;
import static org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT;
import static org.lwjgl.opengl.GL11.GL_STENCIL_BUFFER_BIT;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.EXTDebugUtils.*;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK10.*;

public class Renderer {
    private static Renderer INSTANCE;

    private static VkDevice device;

    private static boolean swapChainUpdate = false;
    private static boolean suppressSwapChainUpdateRequests = false;
    public static boolean skipRendering = false;

    public static void initRenderer() {
        INSTANCE = new Renderer();
        INSTANCE.init();
    }

    public static Renderer getInstance() {
        return INSTANCE;
    }

    public static void clearInstance() {
        INSTANCE = null;
    }

    public static Drawer getDrawer() {
        return INSTANCE.drawer;
    }

    public static int getCurrentFrame() {
        return currentFrame;
    }

    public static int getCurrentImage() {
        return INSTANCE == null ? SwapchainSyncState.INVALID_IMAGE_INDEX : INSTANCE.acquiredImageState.imageIndex();
    }

    public static boolean hasAcquiredSwapchainImage() {
        return INSTANCE != null && INSTANCE.acquiredImageState.isAcquired();
    }

    /** Queues a DEV camera capture; completion is emitted only after the pre-present copy. */
    public long requestDevCameraCapture(Path outputDir, String fileName) {
        long requestId = this.devCameraCaptureHandoff.request();
        if (this.devCameraCaptureHandoff.status(requestId)
                == net.vulkanmod.dev.DevCameraCaptureHandoff.Status.PENDING) {
            this.devCaptureOutputDir = outputDir;
            this.devCaptureFileName = fileName;
        }
        return requestId;
    }

    public net.vulkanmod.dev.DevCameraCaptureHandoff.Status devCameraCaptureStatus(long requestId) {
        return this.devCameraCaptureHandoff.status(requestId);
    }

    public static long getCurrentSwapchainGeneration() {
        return INSTANCE == null ? -1L : INSTANCE.swapChain.getGeneration();
    }

    private final Set<Pipeline> usedPipelines = new ObjectOpenHashSet<>();
    private Pipeline boundPipeline;
    private long boundPipelineHandle;
    private boolean boundPipelineWritesDepth;
    private boolean graphicsPipelineRejected;
    private net.vulkanmod.integration.opengl.GlSmallState.Snapshot boundSmallState;
    private final DescriptorDrawGate descriptorDrawGate = new DescriptorDrawGate();
    private final DescriptorBindCache graphicsDescriptors = new DescriptorBindCache();
    private long boundIndexBuffer;
    private long boundIndexOffset;
    private int boundIndexType;

    private long lastReadyDrawVersion = Long.MIN_VALUE;
    private Pipeline lastReadyDrawPipeline;
    private long checkedFramebufferVersion = Long.MIN_VALUE;
    private int checkedFramebufferName;
    private int framebufferRejectionError;
    private boolean framebufferReady;
    private enum DrawRejection { FRAMEBUFFER_INCOMPLETE, FRAMEBUFFER_BACKEND, DESCRIPTOR_REJECTED, SCOPED_DESCRIPTOR_STALE, PIPELINE_ZERO }
    private DrawRejection rejectedDrawReason = DrawRejection.DESCRIPTOR_REJECTED;
    private static final long REJECTION_LOG_INTERVAL_NANOS = 5_000_000_000L;
    private static final class RejectionLog { long lastNanos, suppressed; boolean emitted; }
    private final java.util.EnumMap<DrawRejection, RejectionLog> rejectionLogs = new java.util.EnumMap<>(DrawRejection.class);

    /** Logs are bounded independently of the GL error queue: one first message,
     * then at most one message per reason per five seconds, with suppressed count.
     */
    private void logDrawRejection(DrawRejection reason, String detail) {
        logDrawRejection(reason, () -> detail);
    }

    /** The detail is only built when the throttled line is actually written. */
    private void logDrawRejection(DrawRejection reason, java.util.function.Supplier<String> detail) {
        net.vulkanmod.dev.PerformanceProbe.compatibilityFallback(reason.name());
        RejectionLog log = rejectionLogs.computeIfAbsent(reason, ignored -> new RejectionLog());
        long now = System.nanoTime();
        if (!log.emitted || now - log.lastNanos >= REJECTION_LOG_INTERVAL_NANOS) {
            Initializer.LOGGER.warn("event=GL_COMPAT_DRAW_REJECT reason={} detail={} suppressed={} frame={} framebuffer={} program={}",
                    reason, detail.get(), log.suppressed, frameSerial,
                    VRenderSystem.getCompatState().drawFramebuffer(), VRenderSystem.getCompatState().currentProgram());
            log.lastNanos = now; log.suppressed = 0; log.emitted = true;
        } else if (log.suppressed != Long.MAX_VALUE) log.suppressed++;
    }

    private void rejectDraw(DrawRejection reason, String detail) {
        rejectedDrawReason = reason;
        descriptorDrawGate.invalidate();
        lastReadyDrawVersion = Long.MIN_VALUE;
        logDrawRejection(reason, detail);
    }

    /** Reject the complete prepared batch, until a later descriptor bind succeeds. */
    public void rejectDraw() {
        rejectDraw(DrawRejection.DESCRIPTOR_REJECTED, "Sampler/descriptor preparation rejected the complete batch");
    }

    /** Checked at every actual draw, including batched/indirect and cached paths. */
    public static boolean isDrawReady() {
        Renderer renderer = INSTANCE;
        if (renderer == null) return false;
        var state = VRenderSystem.getCompatState();
        long version = state.drawStateVersion();
        int framebufferName = state.drawFramebuffer();
        // Resource bind/delete/reallocation and context restores increment the
        // monotonic draw version. Even a rejected FBO is rechecked on mutation.
        if (renderer.checkedFramebufferVersion != version || renderer.checkedFramebufferName != framebufferName) {
            renderer.framebufferReady = VkGlFramebuffer.validateDrawFramebuffer();
            renderer.framebufferRejectionError = renderer.framebufferReady ? 0
                    : VkGlFramebuffer.glCheckFramebufferStatus(0x8CA9) == net.vulkanmod.integration.opengl.GlFramebufferPlan.COMPLETE ? 0x502 : 0x506;
            renderer.checkedFramebufferVersion = version;
            renderer.checkedFramebufferName = framebufferName;
        } else if (!renderer.framebufferReady) {
            state.errors().record(renderer.framebufferRejectionError);
        }
        if (!renderer.framebufferReady) {
            renderer.logDrawRejection(renderer.framebufferRejectionError == 0x506 ? DrawRejection.FRAMEBUFFER_INCOMPLETE : DrawRejection.FRAMEBUFFER_BACKEND,
                    () -> "Current draw framebuffer is incomplete or has no representable prepared backend "
                            + VkGlFramebuffer.describeDrawFramebuffer());
            return false;
        }
        if (!renderer.descriptorDrawGate.ready()) {
            renderer.logDrawRejection(renderer.rejectedDrawReason, "Prepared batch remains rejected until a successful explicit bind");
            return false;
        }
        if (renderer.graphicsPipelineRejected) {
            renderer.logDrawRejection(DrawRejection.PIPELINE_ZERO, "No valid graphics pipeline variant is bound");
            return false;
        }
        // Unchanged draws perform only primitive/version/identity checks: no full
        // sampler/small-state snapshots, arrays, lambdas or driver queries.
        if (renderer.lastReadyDrawVersion == version && renderer.lastReadyDrawPipeline == renderer.boundPipeline) {
            renderer.recordAttachmentWrites();
            return true;
        }
        if (renderer.boundPipeline instanceof GraphicsPipeline graphics && renderer.boundSmallState != null) {
            var currentSmallState = VRenderSystem.captureSmallState();
            if (!renderer.boundSmallState.equals(currentSmallState)) {
                renderer.bindGraphicsPipeline(graphics);
                if (renderer.graphicsPipelineRejected || renderer.boundPipelineHandle == 0L) return false;
            }
        }
        version = state.drawStateVersion();
        boolean ready = renderer.descriptorDrawGate.prepareVersioned(renderer.boundPipeline, version,
                () -> net.vulkanmod.integration.opengl.GlSamplerBindings.snapshot(state.samplers(), state.cubeMapSeamless()),
                () -> { if (renderer.boundPipeline != null) renderer.uploadAndBindUBOs(renderer.boundPipeline); },
                () -> {
                    state.errors().record(net.vulkanmod.integration.opengl.GlCompatErrors.GL_INVALID_OPERATION);
                    renderer.rejectDraw(DrawRejection.SCOPED_DESCRIPTOR_STALE,
                            "Context/resource draw version changed after scoped preparation or pipeline owner changed; prepare again");
                });
        if (ready) {
            renderer.recordAttachmentWrites();
            renderer.lastReadyDrawVersion = state.drawStateVersion();
            renderer.lastReadyDrawPipeline = renderer.boundPipeline;
        }
        return ready;
    }

    private void recordAttachmentWrites() {
        if (boundRenderPass != null) {
            boundRenderPass.clearState().onDraw(boundPipelineHandle == 0 || boundPipelineWritesDepth);
        }
    }

    private Drawer drawer;

    private SwapChain swapChain;

    private int framesNum;
    private List<VkCommandBuffer> mainCommandBuffers;
    private long[] imageAvailableSemaphores;
    // This semaphore is never referenced by an in-flight submit. Rotate it only after retirement.
    private long spareAcquireSemaphore;
    private ArrayList<Long> presentReadySemaphores;
    private ArrayList<Long> inFlightFences;
    private List<CommandPool.CommandBuffer> transferCbs;
    private long[] frameSubmissionSerials;

    private Framebuffer boundFramebuffer;
    private final int[] scissorBox = new int[4];
    private boolean invertedViewport;
    private boolean smallViewportKnown;
    private float smallLineWidth=1.0f;
    private float smallViewportX,smallViewportY,smallViewportWidth,smallViewportHeight;
    private RenderPass boundRenderPass;

    private static int currentFrame = 0;
    private static int lastReset = -1;
    private final SwapchainSyncState acquiredImageState = new SwapchainSyncState();
    private long frameSerial;
    private long submissionSerial;
    private VkCommandBuffer currentCmdBuffer;
    private final DynamicDepthBiasState depthBiasState = new DynamicDepthBiasState(
            (constant, slope) -> vkCmdSetDepthBias(currentCmdBuffer, constant, 0.0F, slope));
    private boolean recordingCmds = false;
    private boolean recreatingSwapChain = false;
    private boolean devPrePresentCaptureDone = false;
    private int devPrePresentCaptureFrames = 0;
    private boolean devCaptureRequestedForFrame = false;
    private boolean devCaptureRecordedForFrame = false;
    private final net.vulkanmod.dev.DevCameraCaptureHandoff devCameraCaptureHandoff =
            new net.vulkanmod.dev.DevCameraCaptureHandoff();
    private long devCaptureCameraRequestForFrame = 0L;
    private long devCaptureLastCompletedSequence = -1L;
    private long devCaptureSequenceForFrame = -1L;
    private Buffer devCaptureBuffer;
    private int devCaptureWidth;
    private int devCaptureHeight;
    private int devCaptureValidationErrorsBefore;
    private String devCaptureScreenName;
    private Path devCaptureOutputDir;
    private String devCaptureFileName;
    private boolean devCaptureExitAfterPresent;
    int recursion = 0;

    MainPass mainPass;

    private boolean resourcesCleaned;

    public Renderer() {
        device = Vulkan.getVkDevice();
        framesNum = net.vulkanmod.config.SharedRenderSettings.frameQueueSize();
    }

    public static void setLineWidth(float width) {
        if (INSTANCE.boundFramebuffer == null) {
            return;
        }
        vkCmdSetLineWidth(INSTANCE.currentCmdBuffer, width);
        INSTANCE.smallLineWidth=width;
    }

    private void init() {
        MemoryManager.createInstance(Renderer.getFramesNum());
        Vulkan.createStagingBuffers();

        swapChain = new SwapChain();
        mainPass = DefaultMainPass.create();

        Drawer newDrawer = new Drawer();
        newDrawer.createResources(framesNum);
        drawer = newDrawer;

        Uniforms.setupDefaultUniforms();
        PipelineManager.init();
        UploadManager.createInstance();

        allocateCommandBuffers();
        createSyncObjects();
        ManagedGpuResourceManager.activateRuntime();
        net.vulkanmod.internal.overlay.OverlayManager.activateRuntime();
    }

    private void allocateCommandBuffers() {
        if (mainCommandBuffers != null) {
            mainCommandBuffers.forEach(commandBuffer -> vkFreeCommandBuffers(device, Vulkan.getCommandPool(), commandBuffer));
        }

        mainCommandBuffers = new ArrayList<>(framesNum);

        try (MemoryStack stack = stackPush()) {
            VkCommandBufferAllocateInfo allocInfo = VkCommandBufferAllocateInfo.calloc(stack);
            allocInfo.sType(VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO);
            allocInfo.commandPool(getCommandPool());
            allocInfo.level(VK_COMMAND_BUFFER_LEVEL_PRIMARY);
            allocInfo.commandBufferCount(framesNum);

            PointerBuffer pCommandBuffers = stack.mallocPointer(framesNum);

            int vkResult = vkAllocateCommandBuffers(device, allocInfo, pCommandBuffers);
            if (vkResult != VK_SUCCESS) {
                throw new RuntimeException("Failed to allocate command buffers: %s".formatted(VkResult.decode(vkResult)));
            }

            for (int i = 0; i < framesNum; i++) {
                mainCommandBuffers.add(new VkCommandBuffer(pCommandBuffers.get(i), device));
            }
        }

        if (transferCbs != null) {
            transferCbs.forEach(commandBuffer -> {
                Synchronization.checkResult(vkResetCommandBuffer(commandBuffer.handle, 0), "Reset transfer commands");
                commandBuffer.reset();
            });
        }

        transferCbs = new ArrayList<>(framesNum);

        for (int i = 0; i < framesNum; i++) {
            transferCbs.add(DeviceManager.getTransferQueue().getCommandPool().getCommandBuffer());
        }
    }

    private void createSyncObjects() {
        createFrameSyncObjects();
        if (!PerformanceProbe.OFFSCREEN) createPresentSyncObjects();
    }

    private void createFrameSyncObjects() {
        imageAvailableSemaphores = new long[framesNum];
        inFlightFences = new ArrayList<>(framesNum);
        frameSubmissionSerials = new long[framesNum];

        try (MemoryStack stack = stackPush()) {

            VkSemaphoreCreateInfo semaphoreInfo = VkSemaphoreCreateInfo.calloc(stack);
            semaphoreInfo.sType(VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO);

            VkFenceCreateInfo fenceInfo = VkFenceCreateInfo.calloc(stack);
            fenceInfo.sType(VK_STRUCTURE_TYPE_FENCE_CREATE_INFO);
            fenceInfo.flags(VK_FENCE_CREATE_SIGNALED_BIT);

            LongBuffer pImageAvailableSemaphore = stack.mallocLong(1);
            Synchronization.checkResult(vkCreateSemaphore(device, semaphoreInfo, null, pImageAvailableSemaphore),
                    "Create spare acquisition semaphore");
            spareAcquireSemaphore = pImageAvailableSemaphore.get(0);
            LongBuffer pFence = stack.mallocLong(1);

            for (int i = 0; i < framesNum; i++) {

                Synchronization.checkResult(vkCreateSemaphore(device, semaphoreInfo, null, pImageAvailableSemaphore),
                        "Create image acquisition semaphore");
                imageAvailableSemaphores[i] = pImageAvailableSemaphore.get(0);
                Synchronization.checkResult(vkCreateFence(device, fenceInfo, null, pFence), "Create frame fence");
                inFlightFences.add(pFence.get(0));

                Vulkan.setDebugLabel(stack, VK_OBJECT_TYPE_SEMAPHORE, pImageAvailableSemaphore.get(0),
                        "AcquireSemaphore[frame=" + i + "]");
                Vulkan.setDebugLabel(stack, VK_OBJECT_TYPE_FENCE, pFence.get(0),
                        "FrameFence[frame=" + i + "]");

            }

        }
    }

    private void createPresentSyncObjects() {
        int imageCount = swapChain.getImagesNum();
        presentReadySemaphores = new ArrayList<>(imageCount);

        try (MemoryStack stack = stackPush()) {
            VkSemaphoreCreateInfo semaphoreInfo = VkSemaphoreCreateInfo.calloc(stack);
            semaphoreInfo.sType(VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO);
            LongBuffer pSemaphore = stack.mallocLong(1);

            for (int i = 0; i < imageCount; i++) {
                if (vkCreateSemaphore(device, semaphoreInfo, null, pSemaphore) != VK_SUCCESS) {
                    throw new RuntimeException("Failed to create presentation semaphore for swapchain image: " + i);
                }
                presentReadySemaphores.add(pSemaphore.get(0));
                Vulkan.setDebugLabel(stack, VK_OBJECT_TYPE_SEMAPHORE, pSemaphore.get(0),
                        "PresentSemaphore[generation=" + swapChain.getGeneration() + ",image=" + i + "]");
            }
        }
    }

    public void preInitFrame() {
        Profiler p = Profiler.getMainProfiler();
        p.pop();
        p.round();
        p.push("Frame_ops");

        // runTick might be called recursively,
        // this check forces sync to avoid upload corruption
        if (lastReset == currentFrame) {
            submitUploads();
            waitFences();
        }
        lastReset = currentFrame;

        if (!UploadManager.ASYNC_SECTIONS) {
            uploadFrameSections();
        } else if (UploadManager.INSTANCE.hasPendingUploads()) {
            UploadManager.INSTANCE.syncUploads();
        }
    }

    private void uploadFrameSections() {
        WorldRenderer worldRenderer = WorldRenderer.getInstance();
        if (worldRenderer != null) worldRenderer.uploadSections();
        UploadManager.INSTANCE.submitFrameUploads();
    }

    /**
     * True while the recording frame was opened on demand ({@link #beginFrameOnDemand}) by work before Minecraft's own
     * frame start, e.g. a screen binding a render target during the client tick.
     */
    private boolean frameOpenedOnDemand;

    /** Opens a frame for GPU work issued before Minecraft's own frame start (render target binds, render passes). */
    public void beginFrameOnDemand() {
        if (this.recordingCmds || this.recursion != 0) return;
        beginFrame();
        if (this.recordingCmds) this.frameOpenedOnDemand = true;
    }

    public void beginFrame() {
        if (Vulkan.isShuttingDown()) {
            skipRendering = true;
            return;
        }

        // Minecraft's frame start while an on-demand frame is still open: keep recording into it. Ending it here
        // (the recursion path below) presented a frame that held only the begin-of-frame clear, since the GUI had
        // not been drawn yet: a full-screen white (menus) / black (world) flash whenever a new screen bound a
        // render target during its init, lasting as long as that screen's slow first frame.
        if (this.frameOpenedOnDemand && this.recordingCmds && this.recursion == 1) {
            this.frameOpenedOnDemand = false;
            return;
        }

        if (this.recursion == 0 && !recreatingSwapChain) {
            net.vulkanmod.integration.render.RenderTargetAllocationScope.drainPendingResize();
        }

        // The render queue size can change on Embeddium's settings screen (shared setting) without a callback here.
        if (!swapChainUpdate && net.vulkanmod.config.SharedRenderSettings.frameQueueSize() != framesNum) {
            swapChainUpdate = true;
        }

        if (swapChainUpdate) {
            recreateSwapChain();
            swapChainUpdate = false;

            if (getSwapChain().getWidth() == 0 && getSwapChain().getHeight() == 0) {
                skipRendering = true;
                Minecraft.getInstance().noRender = true;
            } else {
                skipRendering = false;
                Minecraft.getInstance().noRender = false;
            }
        }

        if (skipRendering) {
            return;
        }

        this.recursion++;

        // In case this is a recursive call end prev frame
        if (this.recursion > 1) {
            this.endFrame();
        }

        PerformanceProbe.cpuBegin();
        this.preInitFrame();

        Profiler p = Profiler.getMainProfiler();
        p.pop();
        p.push("Frame_fence");

        // WSI can find a free image while the GPU finishes the slot's previous commands.
        int imageIndex = PerformanceProbe.OFFSCREEN ? currentFrame : acquireNextImage();
        if (imageIndex == SwapchainSyncState.INVALID_IMAGE_INDEX) {
            PerformanceProbe.cancelAcquire();
            this.recursion--;
            p.pop();
            swapChainUpdate = true;
            skipRendering = true;
            return;
        }

        long fenceStart = PerformanceProbe.startFrameSection(Cpu.FRAME_FENCE_WAIT);
        int frameFenceResult;
        try {
            long fence = inFlightFences.get(currentFrame);
            frameFenceResult = vkGetFenceStatus(device, fence);
            if (frameFenceResult == VK_NOT_READY) {
                frameFenceResult = vkWaitForFences(device, fence, true, VUtil.UINT64_MAX);
            }
        } finally {
            PerformanceProbe.stop(Cpu.FRAME_FENCE_WAIT, fenceStart);
        }
        if (frameFenceResult == VkResult.VK_ERROR_DEVICE_LOST) {
            RayTracingManager.recordDeviceLost("frame-fence-wait");
            throw new RuntimeException("Frame fence wait failed: VK_ERROR_DEVICE_LOST");
        }

        if (frameFenceResult != VK_SUCCESS) {
            throw new RuntimeException("Frame fence wait failed: " + VkResult.decode(frameFenceResult));
        }
        WorldRenderer worldRenderer = WorldRenderer.getInstance();
        if (worldRenderer != null) worldRenderer.retireChunkCulling(currentFrame);
        if (frameSubmissionSerials[currentFrame] > 0L) {
            MemoryManager.getInstance().drainCompletedSubmission(frameSubmissionSerials[currentFrame]);
        }

        PerformanceProbe.retire(currentFrame, frameSubmissionSerials[currentFrame]);
        frameSubmissionSerials[currentFrame] = 0L;

        p.pop();
        p.push("Begin_rendering");

        MemoryManager.getInstance().initFrame(currentFrame);
        // All slot-local write cursors belong to the retired submission until its fence succeeds.
        drawer.resetBuffers(currentFrame);
        drawer.setCurrentFrame(currentFrame);

        resetDescriptors();

        currentCmdBuffer = mainCommandBuffers.get(currentFrame);
        Synchronization.checkResult(vkResetCommandBuffer(currentCmdBuffer, 0), "Reset frame commands");

        if (PerformanceProbe.OFFSCREEN) {
            acquiredImageState.bindOffscreen(imageIndex, swapChain.getGeneration(), swapChain.getImagesNum());
        } else {
            long retired = imageAvailableSemaphores[currentFrame];
            imageAvailableSemaphores[currentFrame] = spareAcquireSemaphore;
            spareAcquireSemaphore = retired;
            acquiredImageState.acquire(imageIndex, swapChain.getGeneration(), swapChain.getImagesNum());
        }
        mainPass.onImageAcquired();
        try (MemoryStack stack = stackPush()) {
            this.beginMainRenderPass(stack);
        }
        p.pop();
    }

    private int acquireNextImage() {
        try (MemoryStack stack = stackPush()) {
            IntBuffer index = stack.mallocInt(1);
            long start = PerformanceProbe.startFrameSection(Cpu.FRAME_ACQUIRE);
            int result;
            try {
                result = vkAcquireNextImageKHR(device, swapChain.getId(), VUtil.UINT64_MAX,
                        spareAcquireSemaphore, VK_NULL_HANDLE, index);
            } finally {
                PerformanceProbe.stop(Cpu.FRAME_ACQUIRE, start);
            }
            if (result == VK_ERROR_OUT_OF_DATE_KHR) return SwapchainSyncState.INVALID_IMAGE_INDEX;
            // SUBOPTIMAL still signals the semaphore. Submit and present before rebuilding.
            if (result == VK_SUBOPTIMAL_KHR) swapChainUpdate = true;
            else Synchronization.checkResult(result, "Acquire swapchain image");
            return index.get(0);
        }
    }

    private void beginMainRenderPass(MemoryStack stack) {
        // The slot has retired, so replaced area buffers are now freed against this frame's fence.
        if (UploadManager.ASYNC_SECTIONS) uploadFrameSections();
        frameSerial++;
        beginRecordingCommands(stack);
        mainPass.begin(currentCmdBuffer, stack);
    }

    private void beginRecordingCommands(MemoryStack stack) {
        VkCommandBufferBeginInfo beginInfo = VkCommandBufferBeginInfo.calloc(stack);
        beginInfo.sType(VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO);
        beginInfo.flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);

        VkCommandBuffer commandBuffer = currentCmdBuffer;

        int vkResult = vkBeginCommandBuffer(commandBuffer, beginInfo);
        if (vkResult != VK_SUCCESS) {
            throw new RuntimeException("Failed to begin recording command buffer: %s".formatted(VkResult.decode(vkResult)));
        }

        recordingCmds = true;
        graphicsDescriptors.reset();
        boundIndexBuffer = 0;
        submissionSerial++;
        net.vulkanmod.dev.PerformanceProbe.gpuBegin(commandBuffer, currentFrame);
        // Pass startup may already draw; initialize the new command buffer first.
        resetDynamicState(commandBuffer);
    }

    public void endFrame() {
        if (skipRendering || !recordingCmds)
            return;

        if (this.recursion == 0) {
            return;
        }
        this.recursion--;
        this.frameOpenedOnDemand = false;

        Profiler p = Profiler.getMainProfiler();
        p.push("End_rendering");

        prepareSafeDevCaptureForFrame();
        mainPass.end(currentCmdBuffer);
        this.boundRenderPass = null;
        this.boundFramebuffer = null;
        VkGlFramebuffer.resetBoundFramebuffer();

        submitUploads();
        Synchronization.INSTANCE.finishFrameUploads(Vulkan.getStagingBuffer());

        submitFrame();
        recordingCmds = false;

        p.pop();
        p.push("Post_rendering");
        net.vulkanmod.dev.PerformanceProbe.cpuEnd();
    }

    private void submitCommands(MemoryStack stack, VkSubmitInfo submitInfo, boolean finalSubmit) {
        Synchronization.checkResult(vkResetFences(device, inFlightFences.get(currentFrame)), "Reset frame fence");
        int acquiredWaitImage = acquiredImageState.consumeAcquireWait(swapChain.getGeneration());
        boolean acquireWaitAdded = acquiredWaitImage != SwapchainSyncState.INVALID_IMAGE_INDEX;
        int waitSemaphoreCount = Synchronization.INSTANCE.prepareSubmit(stack, submitInfo,
                acquireWaitAdded ? imageAvailableSemaphores[currentFrame] : VK_NULL_HANDLE);

        int result;
        long start = PerformanceProbe.startFrameSection(Cpu.FRAME_SUBMIT);
        try {
            result = DeviceManager.getGraphicsQueue().submit(submitInfo, inFlightFences.get(currentFrame));
        } finally {
            PerformanceProbe.stop(Cpu.FRAME_SUBMIT, start);
        }
        if (result != VK_SUCCESS) {
            if (result == VkResult.VK_ERROR_DEVICE_LOST) RayTracingManager.recordDeviceLost("frame-submit");
            throw new RuntimeException("Failed to submit draw command buffer: " + VkResult.decode(result));
        }
        frameSubmissionSerials[currentFrame] = submissionSerial;
        PerformanceProbe.submitted(submissionSerial, currentFrame, acquiredImageState.imageIndex(),
                waitSemaphoreCount, acquireWaitAdded, finalSubmit);
    }

    private void present(MemoryStack stack, LongBuffer ready) {
        VkPresentInfoKHR presentInfo = VkPresentInfoKHR.calloc(stack);
        presentInfo.sType(VK_STRUCTURE_TYPE_PRESENT_INFO_KHR);

        // LWJGL derives waitSemaphoreCount from the buffer's remaining elements.
        presentInfo.pWaitSemaphores(ready);
        if (presentInfo.waitSemaphoreCount() != 1) {
            throw new IllegalStateException("Presentation requires one render-finished semaphore");
        }

        presentInfo.swapchainCount(1);
        presentInfo.pSwapchains(stack.longs(swapChain.getId()));

        presentInfo.pImageIndices(stack.ints(acquiredImageState.imageIndex()));

        int vkResult;
        long presentStart = PerformanceProbe.startFrameSection(Cpu.FRAME_PRESENT);
        try {
            vkResult = DeviceManager.getPresentQueue().present(presentInfo);
        } finally {
            PerformanceProbe.stop(Cpu.FRAME_PRESENT, presentStart);
        }

        if (vkResult == VK_ERROR_OUT_OF_DATE_KHR || vkResult == VK_SUBOPTIMAL_KHR) {
            swapChainUpdate = true;
        } else if (vkResult != VK_SUCCESS) {
            Synchronization.checkResult(vkResult, "Present rendered frame");
        }
    }

    private void submitFrame() {
        if (Vulkan.isShuttingDown()) {
            throw new IllegalStateException("frame submission attempted after Vulkan shutdown began");
        }

        if (!acquiredImageState.isUsable(swapChain.getGeneration(), swapChain.getImagesNum())) {
            throw new IllegalStateException("attempted to submit without an acquired swapchain image");
        }

        try (MemoryStack stack = stackPush()) {
            VkSubmitInfo submitInfo = VkSubmitInfo.calloc(stack).sType$Default()
                    .pCommandBuffers(stack.pointers(currentCmdBuffer));
            LongBuffer ready = null;
            if (!PerformanceProbe.OFFSCREEN) {
                // Reacquiring this image, not the slot fence, protects its presentation semaphore.
                ready = stack.longs(presentReadySemaphores.get(acquiredImageState.imageIndex()));
                submitInfo.pSignalSemaphores(ready);
            }
            submitCommands(stack, submitInfo, true);
            finishSafeDevCaptureAfterSubmit(stack);
            if (PerformanceProbe.OFFSCREEN) {
                acquiredImageState.invalidate();
            } else {
                present(stack, ready);
                acquiredImageState.markPresented(swapChain.getGeneration());
            }

            if (this.devCaptureExitAfterPresent) {
                this.devCaptureExitAfterPresent = false;
                Minecraft.getInstance().stop();
                System.exit(0);
            }

            // Semaphore waited command buffers will be reset right after waiting this command buffer's fence
            Synchronization.INSTANCE.scheduleCbReset();

            currentFrame = (currentFrame + 1) % framesNum;
        }
    }

    private void prepareSafeDevCaptureForFrame() {
        this.devCaptureRequestedForFrame = false;
        this.devCaptureRecordedForFrame = false;
        this.devCaptureCameraRequestForFrame = 0L;
        long cameraRequestId = this.devCameraCaptureHandoff.pendingRequestId();
        boolean cameraRequest = cameraRequestId != 0L;
        if (cameraRequest && !Boolean.getBoolean("vulkanmod.devMode")) {
            this.devCameraCaptureHandoff.fail(cameraRequestId);
            Initializer.LOGGER.warn("VULKANMOD_SAFE_CAPTURE_FAIL cameraRequestId={} reason=dev_mode_disabled",
                    cameraRequestId);
            return;
        }
        boolean multiShot = Boolean.getBoolean("vulkanmod.devScreenCaptureMultiShot");
        long requestedSequence = Long.getLong("vulkanmod.devScreenCaptureSequence", 0L);
        if (!cameraRequest && ((!multiShot && this.devPrePresentCaptureDone)
                || (multiShot && (requestedSequence <= 0L || requestedSequence <= this.devCaptureLastCompletedSequence))
                || !Boolean.getBoolean("vulkanmod.devMode")
                || !Boolean.getBoolean("vulkanmod.devScreenCapture"))) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (!cameraRequest && minecraft == null) {
            this.devPrePresentCaptureFrames = 0;
            return;
        }

        boolean loadingOverlayTarget = false;
        if (!cameraRequest) {
            String target = System.getProperty("vulkanmod.devScreenCaptureTarget", "").trim();
            boolean worldTarget = "WORLD".equalsIgnoreCase(target)
                    || "CLOUDS".equalsIgnoreCase(target);
            loadingOverlayTarget = "LOADING".equalsIgnoreCase(target)
                    || "LoadingOverlay".equalsIgnoreCase(target);
            boolean phase6Target = worldTarget || "SchematicEditScreen".equalsIgnoreCase(target) || "PonderUI".equalsIgnoreCase(target);
            if (phase6Target && !Boolean.getBoolean("vulkanmod.devScreenCaptureReady")) {
                this.devPrePresentCaptureFrames = 0;
                return;
            }
            if (worldTarget && minecraft.level == null) {
                this.devPrePresentCaptureFrames = 0;
                return;
            }
            if (minecraft.screen == null && !worldTarget && !loadingOverlayTarget) {
                this.devPrePresentCaptureFrames = 0;
                return;
            }
            if (loadingOverlayTarget && minecraft.getOverlay() == null) {
                this.devPrePresentCaptureFrames = 0;
                return;
            }
            if (!target.isEmpty() && !worldTarget && !loadingOverlayTarget && (minecraft.screen == null
                    || (!minecraft.screen.getClass().getSimpleName().equals(target)
                    && !minecraft.screen.getClass().getName().equals(target)))) {
                this.devPrePresentCaptureFrames = 0;
                return;
            }

            this.devPrePresentCaptureFrames++;
            int requiredFrames = Integer.getInteger("vulkanmod.devScreenCaptureFrameDelay", 5);
            if (this.devPrePresentCaptureFrames < requiredFrames) {
                return;
            }
        }

        if (!this.swapChain.isTransferSourceUsageEnabled()) {
            if (cameraRequest) {
                this.devCameraCaptureHandoff.fail(cameraRequestId);
                Initializer.LOGGER.warn("VULKANMOD_SAFE_CAPTURE_FAIL cameraRequestId={} reason=swapchain_transfer_src_usage_disabled",
                        cameraRequestId);
            } else {
                this.devPrePresentCaptureDone = true;
            }
            Initializer.LOGGER.warn("VULKANMOD_SAFE_CAPTURE_BLOCKED reason=swapchain_transfer_src_usage_disabled generation={} imageIndex={}",
                    this.swapChain.getGeneration(), this.acquiredImageState.imageIndex());
            return;
        }

        this.devCaptureWidth = this.swapChain.getWidth();
        this.devCaptureHeight = this.swapChain.getHeight();
        this.devCaptureScreenName = cameraRequest ? "WORLD" : loadingOverlayTarget ? "LoadingOverlay"
                : minecraft.screen == null ? "WORLD" : minecraft.screen.getClass().getName();
        this.devCaptureSequenceForFrame = cameraRequest ? -1L : multiShot ? requestedSequence : -1L;
        this.devCaptureCameraRequestForFrame = cameraRequest ? cameraRequestId : 0L;
        if (!cameraRequest) {
            this.devCaptureOutputDir = Path.of(System.getProperty("vulkanmod.devScreenCaptureDir",
                    "run/runtime_validation/render_state_visual"));
            this.devCaptureFileName = System.getProperty("vulkanmod.devScreenCaptureName",
                    minecraft.screen == null ? "world" : minecraft.screen.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT));
        }
        long byteSize = (long) this.devCaptureWidth * this.devCaptureHeight * 4L;
        this.devCaptureBuffer = new Buffer(VK_BUFFER_USAGE_TRANSFER_DST_BIT, MemoryTypes.HOST_MEM);
        this.devCaptureBuffer.createBuffer(byteSize);
        this.devCaptureValidationErrorsBefore = net.vulkanmod.dev.VulkanValidationProbe.errorCount();
        this.devCaptureRequestedForFrame = true;
        Initializer.LOGGER.info("VULKANMOD_SAFE_CAPTURE_REQUEST screen={} source=swapchain cameraRequestId={} generation={} imageIndex={}",
                this.devCaptureScreenName, this.devCaptureCameraRequestForFrame,
                this.swapChain.getGeneration(), this.acquiredImageState.imageIndex());
    }

    /** Records the capture copy inside the already-acquired frame submission, before present. */
    public void recordSafeDevCaptureBeforePresent(VkCommandBuffer commandBuffer) {
        if (!this.devCaptureRequestedForFrame) {
            return;
        }
        if (!this.acquiredImageState.isAcquired()
                || !this.acquiredImageState.isUsable(this.swapChain.getGeneration(), this.swapChain.getImagesNum())) {
            throw new IllegalStateException("safe capture requested without a usable acquired swapchain image");
        }

        VulkanImage image = this.swapChain.getColorAttachment();
        try (MemoryStack stack = stackPush()) {
            int previousLayout = image.getCurrentLayout();
            image.transitionImageLayout(stack, commandBuffer, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
            ImageUtil.copyImageToBufferCmd(stack, commandBuffer, this.devCaptureBuffer.getId(), image.getId(),
                    0, this.devCaptureWidth, this.devCaptureHeight, 0, 0, 0, 0, 0);
            image.transitionImageLayout(stack, commandBuffer, previousLayout);
        }
        this.devCaptureRecordedForFrame = true;
    }

    private void finishSafeDevCaptureAfterSubmit(MemoryStack stack) {
        if (!this.devCaptureRequestedForFrame) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        try {
            if (!this.devCaptureRecordedForFrame) {
                throw new IllegalStateException("safe capture was requested but no in-command-buffer copy was recorded");
            }
            int waitResult = vkWaitForFences(device, stack.longs(inFlightFences.get(currentFrame)), true, VUtil.UINT64_MAX);
            if (waitResult != VK_SUCCESS) {
                throw new IllegalStateException("safe capture fence wait failed: " + VkResult.decode(waitResult));
            }

            boolean cameraRequest = this.devCaptureCameraRequestForFrame != 0L;
            Path outputDir = cameraRequest ? this.devCaptureOutputDir : Path.of(System.getProperty("vulkanmod.devScreenCaptureDir",
                    "run/runtime_validation/render_state_visual"));
            String fileName = cameraRequest ? this.devCaptureFileName : System.getProperty("vulkanmod.devScreenCaptureName",
                    minecraft == null || minecraft.screen == null ? "world" : minecraft.screen.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT));
            if (outputDir == null || fileName == null || fileName.isBlank()) {
                throw new IllegalStateException("safe capture output was not configured");
            }
            Files.createDirectories(outputDir);
            Path file = outputDir.resolve(fileName + ".png");
            try (NativeImage image = new NativeImage(this.devCaptureWidth, this.devCaptureHeight, false)) {
                ByteBuffer data = MemoryUtil.memByteBuffer(this.devCaptureBuffer.getDataPtr(),
                        this.devCaptureWidth * this.devCaptureHeight * 4);
                for (int y = 0; y < this.devCaptureHeight; y++) {
                    for (int x = 0; x < this.devCaptureWidth; x++) {
                        int color = data.getInt((x + y * this.devCaptureWidth) * 4);
                        if (this.swapChain.isBGRAformat) {
                            color = net.vulkanmod.vulkan.util.ColorUtil.BGRAtoRGBA(color);
                        }
                        image.setPixelRGBA(x, y, color | 0xFF000000);
                    }
                }
                image.writeToFile(file);
            }
            int validationDeltaErrors = net.vulkanmod.dev.VulkanValidationProbe.errorCountAtLeast(
                    this.devCaptureValidationErrorsBefore);
            Initializer.LOGGER.info("VULKANMOD_SAFE_CAPTURE_PASS file={} screen={} source=swapchain swapchainGeneration={} imageIndex={} validationDeltaErrors={}",
                    file, this.devCaptureScreenName, this.swapChain.getGeneration(),
                    this.acquiredImageState.imageIndex(), validationDeltaErrors);
            this.devPrePresentCaptureDone = true;
            if (cameraRequest) {
                this.devCameraCaptureHandoff.completeAtSafeFrame(this.devCaptureCameraRequestForFrame, true);
                Initializer.LOGGER.info("VULKANMOD_SAFE_CAPTURE_ACK cameraRequestId={} name={}",
                        this.devCaptureCameraRequestForFrame, file.getFileName());
            } else if (Boolean.getBoolean("vulkanmod.devScreenCaptureMultiShot")) {
                this.devCaptureLastCompletedSequence = this.devCaptureSequenceForFrame;
                System.setProperty("vulkanmod.devScreenCaptureCompletedSequence",
                        Long.toString(this.devCaptureSequenceForFrame));
                System.setProperty("vulkanmod.devScreenCaptureCompletedName", file.getFileName().toString());
                Initializer.LOGGER.info("VULKANMOD_SAFE_CAPTURE_ACK sequence={} name={}",
                        this.devCaptureSequenceForFrame, file.getFileName());
            }
        } catch (Exception exception) {
            Initializer.LOGGER.warn("VULKANMOD_SAFE_CAPTURE_FAIL screen={} source=swapchain", this.devCaptureScreenName, exception);
            if (this.devCaptureCameraRequestForFrame != 0L) {
                this.devCameraCaptureHandoff.fail(this.devCaptureCameraRequestForFrame);
                Initializer.LOGGER.warn("VULKANMOD_SAFE_CAPTURE_FAIL cameraRequestId={}",
                        this.devCaptureCameraRequestForFrame, exception);
            }
        } finally {
            if (this.devCaptureBuffer != null) {
                this.devCaptureBuffer.scheduleFree();
                this.devCaptureBuffer = null;
            }
            this.devCaptureRequestedForFrame = false;
            this.devCaptureRecordedForFrame = false;
            this.devCaptureCameraRequestForFrame = 0L;
        }

        boolean multiShot = Boolean.getBoolean("vulkanmod.devScreenCaptureMultiShot");
        boolean exitForSequence = multiShot
                && Long.toString(this.devCaptureSequenceForFrame).equals(
                System.getProperty("vulkanmod.devScreenCaptureExitSequence", ""));
        this.devCaptureExitAfterPresent = this.devPrePresentCaptureDone
                && (Boolean.getBoolean("vulkanmod.devScreenCaptureExit") || exitForSequence);
    }

    /**
     * Called in case draw results are needed before the end of the frame
     */
    public void flushCmds() {
        flushCommands(true);
    }

    /** Submit and wait before a host read; the caller restores its LOAD pass after the copy. */
    public void flushForReadback() {
        flushCommands(false);
    }

    private void flushCommands(boolean beginMainPass) {
        if (!this.recordingCmds)
            return;

        try (MemoryStack stack = stackPush()) {
            this.endRenderPass(currentCmdBuffer);
            Synchronization.checkResult(vkEndCommandBuffer(currentCmdBuffer), "End frame commands for flush");

            VkSubmitInfo submitInfo = VkSubmitInfo.calloc(stack);
            submitInfo.sType(VK_STRUCTURE_TYPE_SUBMIT_INFO);

            submitInfo.pCommandBuffers(stack.pointers(currentCmdBuffer));

            submitUploads();
            waitFences();

            submitCommands(stack, submitInfo, false);

            int frameFenceResult = vkWaitForFences(device, inFlightFences.get(currentFrame), true, VUtil.UINT64_MAX);
            if (frameFenceResult == VkResult.VK_ERROR_DEVICE_LOST) {
                RayTracingManager.recordDeviceLost("frame-fence-wait");
                throw new RuntimeException("Frame fence wait failed: VK_ERROR_DEVICE_LOST");
            }
            if (frameFenceResult != VK_SUCCESS) {
                throw new RuntimeException("Frame fence wait failed: " + VkResult.decode(frameFenceResult));
            }
            MemoryManager.getInstance().drainCompletedSubmission(submissionSerial);

            this.beginRecordingCommands(stack);
            if (beginMainPass) {
                mainPass.resume(currentCmdBuffer, stack);
            }
        }
    }

    public void submitUploads() {
        if (Vulkan.isShuttingDown()) {
            return;
        }

        var transferCb = transferCbs == null ? null : transferCbs.get(currentFrame);

        if (transferCb != null && transferCb.isRecording()) {
            final var transferQueue = DeviceManager.getTransferQueue();
            transferQueue.submitCommands(transferCb, true);

            Synchronization.INSTANCE.addCommandBuffer(transferCb, true);
            // This queue also reads the shared staging range. An image fence on the
            // graphics queue alone cannot establish completion of those reads.
            Synchronization.INSTANCE.addFence(transferCb.getFence());

            transferCbs.set(currentFrame, transferQueue.getCommandPool().getCommandBuffer());
        }

        ImageUploadHelper.INSTANCE.submitCommands();
    }

    /** Record between draws without changing GL bindings, dynamic state or command buffers. */
    public boolean tryRecordTransfer(java.util.function.Consumer<VkCommandBuffer> transfer) {
        if (!recordingCmds || skipRendering || recreatingSwapChain || !RenderSystem.isOnRenderThread()) {
            return false;
        }
        RenderPass resume = null;
        if (boundRenderPass != null) {
            if (!boundRenderPass.isActive() || boundFramebuffer == null) return false;
            if (boundFramebuffer == swapChain) {
                resume = mainPass.loadPass();
            } else {
                VkGlFramebuffer target = VkGlFramebuffer.getBoundFramebuffer();
                if (target == null || target.getFramebuffer() != boundFramebuffer) return false;
                resume = target.getRenderPass();
            }
            if (resume == null) return false;
        }

        ImageUploadHelper.INSTANCE.submitCommands();
        if (resume == null) {
            transfer.accept(currentCmdBuffer);
            return true;
        }
        // Keep the same compatible framebuffer and pipeline. Calling beginRenderPass here
        // would overwrite the physical viewport and scissor and clear the draw binding.
        boundRenderPass.endRenderPass(currentCmdBuffer);
        try {
            transfer.accept(currentCmdBuffer);
        } finally {
            try (MemoryStack stack = stackPush()) {
                // STORE -> LOAD also covers attachments untouched by the transfer itself.
                int stages = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT
                        | VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;
                VkMemoryBarrier.Buffer barrier = VkMemoryBarrier.calloc(1, stack);
                barrier.sType$Default()
                        .srcAccessMask(VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT)
                        .dstAccessMask(VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT
                                | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
                vkCmdPipelineBarrier(currentCmdBuffer, stages, stages, VK_DEPENDENCY_BY_REGION_BIT, barrier, null, null);
                boundFramebuffer.beginRenderPass(currentCmdBuffer, resume, stack);
                boundRenderPass = resume;
            }
        }
        return true;
    }

    public void endRenderPass() {
        endRenderPass(currentCmdBuffer);
    }

    public void endRenderPass(VkCommandBuffer commandBuffer) {
        if (skipRendering || !recordingCmds)
            return;

        if (this.boundRenderPass == null || this.boundFramebuffer == null || !this.boundRenderPass.isActive()) {
            this.boundRenderPass = null;
            this.boundFramebuffer = null;
            VkGlFramebuffer.resetBoundFramebuffer();
            return;
        }

        this.boundRenderPass.endRenderPass(commandBuffer);

        this.boundRenderPass = null;
        this.boundFramebuffer = null;

        VkGlFramebuffer.resetBoundFramebuffer();
    }

    public boolean beginRenderPass(RenderPass renderPass, Framebuffer framebuffer) {
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.TARGET_SWITCHES);
        // NOTE: minimizing can still block rendering here, including texture atlas uploads
        if (skipRendering || recreatingSwapChain || renderPass == null || framebuffer == null)
            return false;

        if (!recordingCmds) {
            this.beginFrameOnDemand();

            if (!acquiredImageState.isUsable(swapChain.getGeneration(), swapChain.getImagesNum())) {
                return false;
            }

            recordingCmds = true;
        }

        if (this.boundFramebuffer != framebuffer || this.boundRenderPass != renderPass) {
            this.endRenderPass(currentCmdBuffer);

            try (MemoryStack stack = stackPush()) {
                framebuffer.beginRenderPass(currentCmdBuffer, renderPass, stack);
            }

            this.boundFramebuffer = framebuffer;
            this.boundRenderPass = renderPass;
            this.boundPipeline = null;
            this.boundPipelineHandle = 0;
            depthBiasState.invalidate();

            Renderer.setViewportState(0, 0, framebuffer.getWidth(), framebuffer.getHeight());
            Renderer.setScissor(0, 0, framebuffer.getWidth(), framebuffer.getHeight());
        }

        return true;
    }

    public void addUsedPipeline(Pipeline pipeline) {
        usedPipelines.add(pipeline);
        pipeline.markUsed(submissionSerial);
    }

    public void removeUsedPipeline(Pipeline pipeline) {
        usedPipelines.remove(pipeline);
    }

    private void waitFences() {
        // Make sure there are no uploads/transitions scheduled
        Synchronization.INSTANCE.waitFences();
        Vulkan.getStagingBuffer().reset();
    }

    private void resetDescriptors() {
        for (Pipeline pipeline : usedPipelines) {
            pipeline.resetDescriptorPool(currentFrame);
        }

        usedPipelines.clear();
        boundPipeline = null;
        boundPipelineHandle = 0;
    }

    @SuppressWarnings("UnreachableCode")
    private void recreateSwapChain() {
        recreatingSwapChain = true;
        try {
            swapChainUpdate = false;
            submitUploads();
            waitFences();
            Vulkan.waitIdle();
            PerformanceProbe.retireAfterIdle(frameSubmissionSerials);

            acquiredImageState.invalidate();
            destroySyncObjects();

            mainCommandBuffers.forEach(commandBuffer -> Synchronization.checkResult(
                    vkResetCommandBuffer(commandBuffer, 0), "Reset commands for swapchain recreation"));
            recordingCmds = false;

            swapChain.recreate();

            int newFramesNum = net.vulkanmod.config.SharedRenderSettings.frameQueueSize();

            if (framesNum != newFramesNum) {
                UploadManager.INSTANCE.submitUploads();
                RayTracingManager.invalidateForMemoryManagerReset();
                net.vulkanmod.internal.gpu.WorldCompositorManager.INSTANCE.invalidateForMemoryManagerReset();
                ManagedGpuResourceManager.invalidateRuntimeForMemoryManagerReset();
                net.vulkanmod.internal.overlay.OverlayRenderer.INSTANCE.invalidateForDeviceReset();

                framesNum = newFramesNum;
                MemoryManager.getInstance().freeAllBuffers();
                MemoryManager.createInstance(newFramesNum);
                createStagingBuffers();
                allocateCommandBuffers();

                net.vulkanmod.internal.overlay.OverlayRenderer.INSTANCE.recreateAfterDeviceResources();

                Pipeline.recreateDescriptorSets(framesNum);

                drawer.createResources(framesNum);
            }

            createSyncObjects();
            this.mainPass.onResize();

            suppressSwapChainUpdateRequests = true;
            try {
                RenderManager.getInstance().notifyResize();
                net.vulkanmod.integration.render.RenderTargetAllocationScope.requestResize(this::notifyWindowResize);
            } finally {
                suppressSwapChainUpdateRequests = false;
            }

            currentFrame = 0;
        } finally {
            recreatingSwapChain = false;
        }
    }

    private void notifyWindowResize() {
        boolean previousRecreating = recreatingSwapChain;
        boolean previousSuppress = suppressSwapChainUpdateRequests;
        recreatingSwapChain = true;
        suppressSwapChainUpdateRequests = true;
        try {
            ((WindowAccessor) (Object) Minecraft.getInstance().getWindow()).getEventHandler().resizeDisplay();
        } finally {
            suppressSwapChainUpdateRequests = previousSuppress;
            recreatingSwapChain = previousRecreating;
        }
    }

    public boolean isRecreatingSwapChain() {
        return recreatingSwapChain;
    }

    public void cleanUpResources() {
        if (resourcesCleaned) {
            return;
        }
        resourcesCleaned = true;
        WorldRenderer worldRenderer = WorldRenderer.getInstance();
        if (worldRenderer != null) {
            worldRenderer.cleanUp();
        }
        destroySyncObjects();
        PerformanceProbe.destroy();
        // Final teardown only (not swap-chain recreation): GL query names must survive a resize.
        net.vulkanmod.integration.opengl.GlQueryObjects.destroy();
        net.vulkanmod.integration.opengl.GlTexelBuffers.destroy();

        if (drawer != null) drawer.cleanUpResources();
        if (mainPass != null) mainPass.cleanUp();
        if (swapChain != null) swapChain.cleanUp();

        net.vulkanmod.internal.overlay.OverlayRenderer.INSTANCE.shutdown();
        PipelineManager.destroyPipelines();
        if (UploadManager.INSTANCE != null) VTextureSelector.getWhiteTexture().free();
    }

    private void destroySyncObjects() {
        if (inFlightFences != null) {
            for (long fence : inFlightFences) vkDestroyFence(device, fence, null);
        }
        if (imageAvailableSemaphores != null) {
            for (long semaphore : imageAvailableSemaphores) vkDestroySemaphore(device, semaphore, null);
        }
        if (presentReadySemaphores != null) {
            for (long semaphore : presentReadySemaphores) {
                vkDestroySemaphore(device, semaphore, null);
            }
        }
        if (spareAcquireSemaphore != VK_NULL_HANDLE) {
            vkDestroySemaphore(device, spareAcquireSemaphore, null);
            spareAcquireSemaphore = VK_NULL_HANDLE;
        }
        imageAvailableSemaphores = null;
        inFlightFences = null;
        presentReadySemaphores = null;
    }

    public void addOnResizeCallback(Runnable runnable) {
        RenderManager.getInstance().addResizeCallback(runnable);
    }

    public void bindGraphicsPipeline(GraphicsPipeline pipeline) {
        // ShaderInstance.apply may select a program before a target/pass is
        // active. Preserve that logical selection, but never emit a command or
        // create a pass-dependent variant until the actual draw can rebind it.
        if (!isRecording() || boundRenderPass == null || !boundRenderPass.isActive()) {
            boundPipeline = pipeline;
            boundPipelineHandle = 0;
            return;
        }
        String phase4PreviousProgram = net.vulkanmod.dev.PerformanceProbe.enterBindingProgram(pipeline.name);
        long phase4EntityPipeline = net.vulkanmod.dev.PerformanceProbe.entityStart(pipeline.name, net.vulkanmod.dev.PerformanceProbe.Cpu.ENTITY_PIPELINE);
        try {
        VkCommandBuffer commandBuffer = currentCmdBuffer;

        // Vanilla's 2D GUI and text render pipelines declare culling in their
        // RenderPipeline metadata, but their screen quads are not a culling
        // surface. Preserve the screen/item/entity semantic boundary before
        // deriving the static Vulkan pipeline key. Item/entity pipelines are
        // intentionally left untouched and keep their scoped canonical state.
        if (VRenderSystem.isGuiRenderPass()
                && ("rendertype_gui".equals(pipeline.name) || "rendertype_text".equals(pipeline.name))) {
            VRenderSystem.disableCull();
        }
        PipelineState currentState = PipelineState.getCurrentPipelineState(boundRenderPass);
        final long handle = pipeline.getHandle(currentState);
        if (handle == 0L) {
            graphicsPipelineRejected = true;
            boundPipelineHandle = 0L;
            boundPipeline = null;
            rejectDraw(DrawRejection.PIPELINE_ZERO, "Graphics pipeline variant was refused by device/state validation");
            return;
        }
        graphicsPipelineRejected = false;
        boundSmallState = VRenderSystem.captureSmallState();

        refreshSmallStateDynamic();
        if (boundPipelineHandle == handle) {
            depthBiasState.emitIfNeeded();
            return;
        }

        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.PIPELINE_BINDS);
        { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PIPELINE);
        try { if (net.vulkanmod.dev.Phase4Commands.ENABLED) net.vulkanmod.dev.Phase4Commands.vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_GRAPHICS, handle); else vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_GRAPHICS, handle); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PIPELINE, commandStart); } }
        boundPipelineHandle = handle;
        boundPipelineWritesDepth = currentState.writesDepth();
        boundPipeline = pipeline;
        // All GraphicsPipeline variants enable dynamic depth bias. Conservatively
        // restore it after every actual bind, independently of logical state changes
        // in VRenderSystem (VUID-vkCmdDraw-None-07834).
        depthBiasState.invalidate();
        depthBiasState.emitIfNeeded();
        addUsedPipeline(pipeline);
    
        } finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.ENTITY_PIPELINE, phase4EntityPipeline); net.vulkanmod.dev.PerformanceProbe.leaveBindingProgram(phase4PreviousProgram); }
    }

    /** Index binding belongs to a recording, including restarts within the same frame slot. */
    public static void bindIndexBuffer(VkCommandBuffer commands, long buffer, long offset, int type) {
        Renderer renderer = INSTANCE;
        if (renderer != null && renderer.recordingCmds && commands == renderer.currentCmdBuffer) {
            if (buffer == renderer.boundIndexBuffer && offset == renderer.boundIndexOffset
                    && type == renderer.boundIndexType && buffer != 0) return;
            renderer.boundIndexBuffer = buffer;
            renderer.boundIndexOffset = offset;
            renderer.boundIndexType = type;
        }
        vkCmdBindIndexBuffer(commands, buffer, offset, type);
    }

    public DescriptorBindCache graphicsDescriptors(VkCommandBuffer commandBuffer) {
        return recordingCmds && currentCmdBuffer == commandBuffer ? graphicsDescriptors : null;
    }

    public void uploadAndBindUBOs(Pipeline pipeline) {
        uploadAndBindUBOs(pipeline,
                boundRenderPass != null && boundRenderPass.isActive() ? boundFramebuffer : null);
    }

    public void uploadAndBindUBOs(Pipeline pipeline, Framebuffer intendedFramebuffer) {
        uploadAndBindUBOs(pipeline, intendedFramebuffer, false);
    }

    /** Descriptor sources belong to a temporary GL-unit preparation scope.
     * After its selectors are restored, a sampler mutation requires a new prepare.
     */
    public void uploadAndBindUBOsScoped(Pipeline pipeline) {
        uploadAndBindUBOs(pipeline,
                boundRenderPass != null && boundRenderPass.isActive() ? boundFramebuffer : null, true);
    }

    private void uploadAndBindUBOs(Pipeline pipeline, Framebuffer intendedFramebuffer, boolean scoped) {
        if (graphicsPipelineRejected) {
            rejectDraw(DrawRejection.PIPELINE_ZERO, "Descriptor upload cannot reopen a rejected graphics pipeline");
            return;
        }
        // Sampling the bound colour attachment (GL feedback loop) reads a snapshot. Taking it completes recorded
        // work and restarts the pass, so the command buffer and framebuffer are read only afterwards.
        Framebuffer descriptorFramebuffer = intendedFramebuffer;
        if (net.vulkanmod.vulkan.shader.AttachmentFeedbackSnapshots.prepare(pipeline, intendedFramebuffer)
                && intendedFramebuffer != null) {
            descriptorFramebuffer = boundRenderPass != null && boundRenderPass.isActive() ? boundFramebuffer : null;
        }
        Framebuffer resolvedFramebuffer = descriptorFramebuffer;
        VkCommandBuffer commandBuffer = currentCmdBuffer;
        try {
            descriptorDrawGate.bindVersioned(pipeline, scoped,
                    () -> pipeline.bindDescriptorSets(commandBuffer, currentFrame, resolvedFramebuffer),
                    () -> net.vulkanmod.integration.opengl.GlSamplerBindings.snapshot(
                            VRenderSystem.getCompatState().samplers(), VRenderSystem.getCompatState().cubeMapSeamless()),
                    () -> VRenderSystem.getCompatState().drawStateVersion());
            lastReadyDrawVersion = Long.MIN_VALUE;
        } catch (net.vulkanmod.integration.opengl.GlSamplerBindings.RejectedDraw rejected) {
            // The sampler resolver already recorded the GL error. Do not let a
            // compatibility failure escape into MC, nor reuse the old descriptors.
            rejectDraw();
        }
    }

    public void pushConstants(Pipeline pipeline) {
        VkCommandBuffer commandBuffer = currentCmdBuffer;

        PushConstants pushConstants = pipeline.getPushConstants();

        try (MemoryStack stack = stackPush()) {
            ByteBuffer buffer = stack.malloc(pushConstants.getSize());
            long ptr = MemoryUtil.memAddress0(buffer);
            pushConstants.update(ptr);

            { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PUSH);

            try {
                PerformanceProbe.count(PerformanceProbe.Count.PUSH_CONSTANTS);
                if (net.vulkanmod.dev.Phase4Commands.ENABLED) {
                    net.vulkanmod.dev.Phase4Commands.nvkCmdPushConstants(commandBuffer, pipeline.getLayout(),
                            pushConstants.stages(), 0, pushConstants.getSize(), ptr);
                } else {
                    nvkCmdPushConstants(commandBuffer, pipeline.getLayout(), pushConstants.stages(), 0, pushConstants.getSize(), ptr);
                }
            }

            finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PUSH, commandStart); } }
        }

    }

    /**
     * Restores a scoped graphics draw after its canonical state and texture selectors were restored.
     * A null entry binding has no Vulkan unbind command: invalidate BOTH caches so no later
     * bound-pipeline consumer can inherit the temporary pipeline, and the next bind is emitted.
     */
    public void restoreGraphicsPipeline(Pipeline previous) {
        boundPipeline = null;
        boundPipelineHandle = 0;
        if (previous instanceof GraphicsPipeline graphics) {
            bindGraphicsPipeline(graphics);
            // A cached pipeline does not imply its textures are still bound (e.g. GUI Sampler2).
            // Actual draw entry points upload and bind descriptors after preparing their resources.
        }
    }

    public Pipeline getBoundPipeline() {
        return boundPipeline;
    }

    public void setBoundFramebuffer(Framebuffer framebuffer) {
        this.boundFramebuffer = framebuffer;
    }

    public Framebuffer getBoundFramebuffer() {
        return boundFramebuffer;
    }

    public boolean isSwapchainPassActive() {
        return recordingCmds && !skipRendering && !recreatingSwapChain && boundFramebuffer == swapChain
                && boundRenderPass != null && boundRenderPass.isActive();
    }

    public void setBoundRenderPass(RenderPass boundRenderPass) {
        this.boundRenderPass = boundRenderPass;
    }

    public RenderPass getBoundRenderPass() {
        return boundRenderPass;
    }

    /**
     * Returns the layout owned by the active legacy render pass for this physical image,
     * or {@link VK10#VK_IMAGE_LAYOUT_UNDEFINED} when the image is not an active attachment.
     */
    public int getActiveAttachmentLayout(VulkanImage image) {
        if (image == null || boundFramebuffer == null || boundRenderPass == null || !boundRenderPass.isActive()) {
            return VK_IMAGE_LAYOUT_UNDEFINED;
        }

        if (boundFramebuffer.getDepthAttachment() == image || boundFramebuffer.getStencilAttachment() == image) {
            return VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
        }
        for (int i = 0; i < boundFramebuffer.getColorAttachmentCount(); i++) {
            if (boundFramebuffer.getColorAttachment(i) == image) {
                return VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
            }
        }
        return VK_IMAGE_LAYOUT_UNDEFINED;
    }

    public void setMainPass(MainPass mainPass) {
        this.mainPass = mainPass;
    }

    public MainPass getMainPass() {
        return this.mainPass;
    }

    /** Explicit per-draw push-constant upload for internal dynamic objects. */
    public void pushConstantsExplicit(Pipeline pipeline, ByteBuffer values) {
        RenderSystem.assertOnRenderThread();
        if (pipeline == null || values == null) {
            throw new IllegalArgumentException("pipeline and push-constant values are required");
        }

        PushConstants pushConstants = pipeline.getPushConstants();
        if (pushConstants == null) {
            throw new IllegalArgumentException("pipeline has no push-constant range: " + pipeline.name);
        }
        if (!values.isDirect()) {
            throw new IllegalArgumentException("explicit push constants must use a direct ByteBuffer");
        }
        if (values.position() != 0 || values.remaining() != pushConstants.getSize()) {
            throw new IllegalArgumentException("push-constant payload size/position mismatch: remaining="
                    + values.remaining() + " declared=" + pushConstants.getSize()
                    + " position=" + values.position());
        }
        if (DeviceManager.deviceProperties == null) {
            throw new IllegalStateException("Vulkan device properties are not available");
        }
        int maxPushConstants = DeviceManager.deviceProperties.limits().maxPushConstantsSize();
        if (pushConstants.getSize() > maxPushConstants) {
            throw new IllegalArgumentException("push-constant payload exceeds device limit: size="
                    + pushConstants.getSize() + " max=" + maxPushConstants);
        }
        if (currentCmdBuffer == null) {
            throw new IllegalStateException("no active Vulkan command buffer");
        }

        ByteBuffer payload = values.slice();
        long ptr = MemoryUtil.memAddress0(payload);
        long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PUSH);
        try {
            if (net.vulkanmod.dev.Phase4Commands.ENABLED) {
                net.vulkanmod.dev.Phase4Commands.nvkCmdPushConstants(currentCmdBuffer, pipeline.getLayout(),
                        pushConstants.stages(), 0, payload.remaining(), ptr);
            } else {
                nvkCmdPushConstants(currentCmdBuffer, pipeline.getLayout(), pushConstants.stages(),
                        0, payload.remaining(), ptr);
            }
        } finally {
            net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PUSH, commandStart);
        }
    }

    /** Internal monotonically increasing identity for exactly-once frame services. */
    public long getFrameSerial() {
        return frameSerial;
    }

    /** A readback can split one frame into several independently retired submissions. */
    public long getSubmissionSerial() {
        return submissionSerial;
    }

    public SwapChain getSwapChain() {
        return swapChain;
    }

    public CommandPool.CommandBuffer getTransferCb() {
        return transferCbs.get(currentFrame);
    }

    private static void resetDynamicState(VkCommandBuffer commandBuffer) {
        INSTANCE.depthBiasState.reset();
        INSTANCE.depthBiasState.emitIfNeeded();

        // A new command buffer owns no dynamic viewport yet. Never replay the
        // previous frame's coordinates when restoring a depth range or blend color.
        INSTANCE.smallViewportKnown = false;
        INSTANCE.boundSmallState = null;
        refreshSmallStateDynamic();
    }

    public static void setDepthBias(float constant, float slope) {
        INSTANCE.depthBiasState.set(constant, slope);
        INSTANCE.depthBiasState.emitIfNeeded();
    }

    /** Records an already validated GL clear plan; does not bypass masks or silently truncate layers. */
    public boolean executeCompatClear(net.vulkanmod.integration.opengl.GlClearPlan plan) {
        var errors = VRenderSystem.getCompatState().errors();
        if (plan == null) { errors.record(0x501); return false; }
        if (plan.empty()) return true;
        if (skipRendering || !recordingCmds || boundFramebuffer == null || boundRenderPass == null || !boundRenderPass.isActive()) {
            errors.record(0x502); return false;
        }
        var region = plan.rect();
        if (region.x() < 0 || region.y() < 0 || region.width() < 0 || region.height() < 0
                || (long) region.x() + region.width() > boundFramebuffer.getWidth()
                || (long) region.y() + region.height() > boundFramebuffer.getHeight()) {
            errors.record(0x502); return false;
        }
        // Layered GL clears cover every layer of the selected attachment. A
        // framebuffer whose other attachments have fewer layers needs a separate
        // single-attachment pass; never issue an out-of-range or layer-zero clear.
        for (var clear : plan.clears()) {
            if (clear.layers() > boundFramebuffer.getLayers()) {
                errors.record(0x502); return false;
            }
        }
        try (MemoryStack stack = stackPush()) {
            VkClearAttachment.Buffer attachment = VkClearAttachment.calloc(1, stack);
            VkClearRect.Buffer rectangle = VkClearRect.calloc(1, stack);
            // Construct and validate everything before recording the first command.
            VkClearAttachment.Buffer attachments = VkClearAttachment.calloc(plan.clears().size(), stack);
            VkClearRect.Buffer rectangles = VkClearRect.calloc(plan.clears().size(), stack);
            for (int i = 0; i < plan.clears().size(); i++) {
                if (!plan.describeOneInFramebuffer(i, attachment, rectangle.get(0),
                        boundFramebuffer.getWidth(), boundFramebuffer.getHeight(), boundFramebuffer.getLayers())) {
                    errors.record(0x502); return false;
                }
                attachments.get(i).set(attachment.get(0));
                if (boundFramebuffer.glRowOrder) {
                    rectangle.get(0).rect().offset().y(region.y());
                }
                rectangles.get(i).set(rectangle.get(0));
            }
            boundRenderPass.clearState().invalidate();
            for (int i = 0; i < plan.clears().size(); i++) {
                attachment.get(0).set(attachments.get(i));
                rectangle.get(0).set(rectangles.get(i));
                PerformanceProbe.clearCommand(boundFramebuffer == swapChain);
                vkCmdClearAttachments(currentCmdBuffer, attachment, rectangle);
            }
            return true;
        }
    }

    /** Full, unmasked color/depth clear on the active swapchain pass, after GL routing and conversion. */
    public void clearMainAttachments(int mask, float r, float g, float b, float a, float depth) {
        var state = boundRenderPass.clearState();
        int required = state.requiredMask(mask, r, g, b, a, depth);
        if (required == 0) return;

        try (MemoryStack stack = stackPush()) {
            var attachments = VkClearAttachment.calloc(Integer.bitCount(required), stack);
            if ((required & GL_COLOR_BUFFER_BIT) != 0) {
                var color = attachments.get(0).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).clearValue().color();
                color.float32(0, r).float32(1, g).float32(2, b).float32(3, a);
            }
            if ((required & GL_DEPTH_BUFFER_BIT) != 0) {
                attachments.get(attachments.limit() - 1).aspectMask(VK_IMAGE_ASPECT_DEPTH_BIT)
                        .clearValue().depthStencil().set(depth, 0);
            }
            var rect = VkClearRect.calloc(1, stack);
            rect.layerCount(1).rect().extent().set(swapChain.getWidth(), swapChain.getHeight());
            PerformanceProbe.clearCommand(true);
            vkCmdClearAttachments(currentCmdBuffer, attachments, rect);
            state.record(required, r, g, b, a, depth);
        }
    }

    public static void clearAttachments(int attachments) {
        clearAttachments(INSTANCE.currentCmdBuffer, attachments);
    }

    public static void clearAttachments(VkCommandBuffer commandBuffer, int attachments) {
        Framebuffer framebuffer = Renderer.getInstance().boundFramebuffer;
        if (framebuffer == null)
            return;

        clearAttachments(commandBuffer, attachments, framebuffer.getWidth(), framebuffer.getHeight());
    }

    public static void clearAttachments(int attachments, int width, int height) {
        clearAttachments(INSTANCE.currentCmdBuffer, attachments, width , height);
    }

    public static void clearAttachments(int attachments, int x, int y, int width, int height) {
        clearAttachments(INSTANCE.currentCmdBuffer, attachments, x, y, width , height);
    }

    public static void clearAttachments(VkCommandBuffer commandBuffer, int attachments, int width, int height) {
        clearAttachments(commandBuffer, attachments, 0, 0, width, height);
    }

    public static void clearAttachments(VkCommandBuffer commandBuffer, int attachments, int x, int y, int width, int height) {
        if (skipRendering)
            return;

        if (commandBuffer == INSTANCE.currentCmdBuffer && INSTANCE.isSwapchainPassActive()
                && (attachments & ~(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT)) == 0
                && x == 0 && y == 0 && width == INSTANCE.swapChain.getWidth() && height == INSTANCE.swapChain.getHeight()
                && INSTANCE.swapChain.getDepthAttachment() != null) {
            var color = VRenderSystem.clearColor;
            INSTANCE.clearMainAttachments(attachments, color.get(0), color.get(1), color.get(2), color.get(3),
                    VRenderSystem.getCompatState().clearDepth());
            return;
        }
        if (INSTANCE.boundRenderPass != null) INSTANCE.boundRenderPass.clearState().invalidate();
        try (MemoryStack stack = stackPush()) {
            Framebuffer framebuffer = Renderer.getInstance().boundFramebuffer;
            //ClearValues have to be different for each attachment to clear,
            //it seems it uses the same buffer: color and depth values override themselves
            VkClearValue colorValue = VkClearValue.calloc(stack);
            colorValue.color().float32(VRenderSystem.clearColor);

            VkClearValue depthValue = VkClearValue.calloc(stack);
            depthValue.depthStencil().set(VRenderSystem.getCompatState().clearDepth(),
                    VRenderSystem.getCompatState().clearStencil());

            boolean clearDepth = (attachments & GL_DEPTH_BUFFER_BIT) != 0;
            boolean clearStencil = (attachments & GL_STENCIL_BUFFER_BIT) != 0;
            if (clearStencil && framebuffer != null && framebuffer.getStencilAttachment() != null) {
                GlStencilClear.Mode stencilMode = GlStencilClear.mode(
                        VRenderSystem.getCompatState().frontStencil().writeMask(), 8);
                if (stencilMode == GlStencilClear.Mode.MASKED_UNSUPPORTED) {
                    GlStencilClear.recordMaskedUnsupported(
                            VRenderSystem.getCompatState().frontStencil().writeMask(),
                            VRenderSystem.getCompatState().clearStencil());
                    VRenderSystem.getCompatState().errors().record(
                            net.vulkanmod.integration.opengl.GlCompatErrors.GL_INVALID_OPERATION);
                    attachments &= ~GL_STENCIL_BUFFER_BIT;
                    clearStencil = false;
                }
                else if (stencilMode == GlStencilClear.Mode.NO_OP) {
                    attachments &= ~GL_STENCIL_BUFFER_BIT;
                    clearStencil = false;
                }
            }
            if (attachments == 0) {
                return;
            }
            // GL: clearing a buffer the draw framebuffer does not have is a no-op, never an error.
            if (clearDepth && (framebuffer == null || framebuffer.getDepthAttachment() == null)) {
                attachments &= ~GL_DEPTH_BUFFER_BIT;
                clearDepth = false;
            }
            if (clearStencil && (framebuffer == null || framebuffer.getStencilAttachment() == null)) {
                attachments &= ~GL_STENCIL_BUFFER_BIT;
                clearStencil = false;
            }
            if (attachments == 0) {
                return;
            }
            boolean combinedDepthStencil = clearDepth && clearStencil
                    && framebuffer != null
                    && framebuffer.getDepthAttachment() != null
                    && framebuffer.getDepthAttachment() == framebuffer.getStencilAttachment();
            final int[] aspectMasks;
            try {
                aspectMasks = GlClearMask.vulkanAspectMasks(attachments, combinedDepthStencil);
            }
            catch (IllegalArgumentException ignored) {
                VRenderSystem.getCompatState().errors().record(
                        net.vulkanmod.integration.opengl.GlCompatErrors.GL_INVALID_VALUE);
                return;
            }
            int attachmentsCount = aspectMasks.length;
            final VkClearAttachment.Buffer pAttachments = VkClearAttachment.malloc(attachmentsCount, stack);
            for (int i = 0; i < aspectMasks.length; i++) {
                VkClearAttachment clear = pAttachments.get(i);
                clear.aspectMask(aspectMasks[i]).colorAttachment(0)
                        .clearValue(aspectMasks[i] == VK_IMAGE_ASPECT_COLOR_BIT ? colorValue : depthValue);
            }

            //Rect to clear
            VkRect2D renderArea = VkRect2D.malloc(stack);
            renderArea.offset().set(x, y);
            renderArea.extent().set(width, height);

            VkClearRect.Buffer pRect = VkClearRect.malloc(1, stack);
            pRect.rect(renderArea);
            pRect.baseArrayLayer(0);
            pRect.layerCount(1);

            PerformanceProbe.clearCommand(framebuffer == INSTANCE.swapChain);
            vkCmdClearAttachments(commandBuffer, pAttachments, pRect);
        }
    }


    public static void setInvertedViewport(int x, int y, int width, int height) {
        setViewportState(x, y + height, width, -height);
    }

    public static void resetViewport() {
        int width = INSTANCE.getSwapChain().getWidth();
        int height = INSTANCE.getSwapChain().getHeight();

        setViewportState(0, 0, width, height);
    }

    public static void setViewportState(int x, int y, int width, int height) {
        GlStateManager._viewport(x, y, width, height);
    }

    private final net.vulkanmod.integration.opengl.GlSmallStateDescription.DynamicCommands smallStateCommands =
            new net.vulkanmod.integration.opengl.GlSmallStateDescription.DynamicCommands() {
                private final float[] constants = new float[4];
                public float[] blendScratch() { return constants; }
                public void blendConstants(float[] values) { vkCmdSetBlendConstants(currentCmdBuffer, values); }
                public void lineWidth(float width) { vkCmdSetLineWidth(currentCmdBuffer, width); }
                public void viewport(VkViewport.Buffer viewport) { vkCmdSetViewport(currentCmdBuffer, 0, viewport); }
            };

    /** Emits only during existing recording; GL state setters must not create or initialize a renderer. */
    public static void refreshSmallStateDynamic() {
        if (INSTANCE == null || !INSTANCE.recordingCmds || INSTANCE.currentCmdBuffer == null) return;
        net.vulkanmod.integration.opengl.GlSmallStateDescription.recordDynamic(VRenderSystem.getCompatState().smallState(),
            INSTANCE.smallViewportKnown,INSTANCE.smallViewportX,INSTANCE.smallViewportY,INSTANCE.smallViewportWidth,INSTANCE.smallViewportHeight,INSTANCE.smallLineWidth,
            INSTANCE.smallStateCommands);
    }

    public static void setViewport(int x, int y, int width, int height) {
        try (MemoryStack stack = stackPush()) {
            setViewport(x, y, width, height, stack);
        }
    }

    public static void setViewport(int x, int y, int width, int height, MemoryStack stack) {
        if (!INSTANCE.recordingCmds)
            return;

        // GL-row-order targets take the GL rectangle as is: the negated form yields a positive Vulkan viewport.
        if (height >= 0 && INSTANCE.boundFramebuffer != null && INSTANCE.boundFramebuffer.glRowOrder) {
            y += height;
            height = -height;
        } else if (height >= 0) {
            // Top-down targets: GL's y is measured from the bottom edge (as setScissor already assumes). Convert to
            // the top edge so a partial viewport (e.g. GuideME's 3D scene inside a GUI) lands where GL puts it.
            // Full-target viewports (y = 0, height = target height) are unchanged.
            int targetHeight = INSTANCE.boundFramebuffer != null ? INSTANCE.boundFramebuffer.getHeight()
                    : INSTANCE.getSwapChain().getHeight();
            y = targetHeight - y - height;
        }
        INSTANCE.invertedViewport = height < 0;
        VkViewport.Buffer viewport = VkViewport.malloc(1, stack);
        viewport.x(x);
        viewport.y(height + y);
        viewport.width(width);
        viewport.height(-height);
        net.vulkanmod.integration.opengl.GlSmallStateDescription.viewport(viewport.get(0),VRenderSystem.getCompatState().smallState(),
                x,height+y,width,-height);
        INSTANCE.smallViewportKnown=true;
        INSTANCE.smallViewportX=x;INSTANCE.smallViewportY=height+y;
        INSTANCE.smallViewportWidth=width;INSTANCE.smallViewportHeight=-height;

        { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_VIEWPORT);

        try { if (net.vulkanmod.dev.Phase4Commands.ENABLED) net.vulkanmod.dev.Phase4Commands.vkCmdSetViewport(INSTANCE.currentCmdBuffer, 0, viewport); else vkCmdSetViewport(INSTANCE.currentCmdBuffer, 0, viewport); }

        finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_VIEWPORT, commandStart); } }
    }

    public static void setScissor(int x, int y, int width, int height) {
        if (!INSTANCE.recordingCmds || INSTANCE.boundFramebuffer == null)
            return;

        try (MemoryStack stack = stackPush()) {
            int framebufferHeight = INSTANCE.boundFramebuffer.getHeight();

            var region = new net.vulkanmod.integration.opengl.GlClearPlan.Rect(x, y, width, height)
                    .intersect(INSTANCE.boundFramebuffer.getWidth(), framebufferHeight);
            VkRect2D.Buffer scissor = VkRect2D.malloc(1, stack);
            int top = INSTANCE.boundFramebuffer.glRowOrder ? region.y() : framebufferHeight - region.y() - region.height();
            scissor.offset().set(region.x(), top);
            scissor.extent().set(region.width(), region.height());
            INSTANCE.trackScissor(scissor.get(0));

            { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_SCISSOR);

            try { if (net.vulkanmod.dev.Phase4Commands.ENABLED) net.vulkanmod.dev.Phase4Commands.vkCmdSetScissor(INSTANCE.currentCmdBuffer, 0, scissor); else vkCmdSetScissor(INSTANCE.currentCmdBuffer, 0, scissor); }

            finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_SCISSOR, commandStart); } }
        }
    }

    public static void resetScissor() {
        if (INSTANCE.boundFramebuffer == null)
            return;

        try (MemoryStack stack = stackPush()) {
            VkRect2D.Buffer scissor = INSTANCE.boundFramebuffer.scissor(stack);
            INSTANCE.trackScissor(scissor.get(0));
            { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_SCISSOR);
            try { if (net.vulkanmod.dev.Phase4Commands.ENABLED) net.vulkanmod.dev.Phase4Commands.vkCmdSetScissor(INSTANCE.currentCmdBuffer, 0, scissor); else vkCmdSetScissor(INSTANCE.currentCmdBuffer, 0, scissor); }
            finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_SCISSOR, commandStart); } }
        }
    }

    private void trackScissor(VkRect2D scissor) {
        this.scissorBox[0] = scissor.offset().x();
        this.scissorBox[1] = scissor.offset().y();
        this.scissorBox[2] = scissor.extent().width();
        this.scissorBox[3] = scissor.extent().height();
    }

    public record Scissor(Framebuffer framebuffer, int x, int y, int width, int height) {
    }

    public static Scissor getScissor() {
        if (!INSTANCE.recordingCmds || INSTANCE.boundFramebuffer == null) {
            return null;
        }
        int[] box = INSTANCE.scissorBox;
        return new Scissor(INSTANCE.boundFramebuffer, box[0], box[1], box[2], box[3]);
    }

    public static void restoreScissor(Scissor scissor) {
        if (scissor != null && INSTANCE.boundFramebuffer == scissor.framebuffer()) {
            int y = scissor.framebuffer().glRowOrder ? scissor.y() : scissor.framebuffer().getHeight() - scissor.y() - scissor.height();
            setScissor(scissor.x(), y, scissor.width(), scissor.height());
        }
    }

    public static boolean hasInvertedViewport() {
        return INSTANCE.invertedViewport;
    }

    public static void pushDebugSection(String s) {
        if (Vulkan.ENABLE_VALIDATION_LAYERS) {
            VkCommandBuffer commandBuffer = INSTANCE.currentCmdBuffer;

            try (MemoryStack stack = stackPush()) {
                VkDebugUtilsLabelEXT markerInfo = VkDebugUtilsLabelEXT.calloc(stack);
                markerInfo.sType(VK_STRUCTURE_TYPE_DEBUG_UTILS_LABEL_EXT);
                ByteBuffer string = stack.UTF8(s);
                markerInfo.pLabelName(string);
                vkCmdBeginDebugUtilsLabelEXT(commandBuffer, markerInfo);
            }
        }
    }

    public static void popDebugSection() {
        if (Vulkan.ENABLE_VALIDATION_LAYERS) {
            VkCommandBuffer commandBuffer = INSTANCE.currentCmdBuffer;

            vkCmdEndDebugUtilsLabelEXT(commandBuffer);
        }
    }

    public static void popPushDebugSection(String s) {
        popDebugSection();
        pushDebugSection(s);
    }

    public static int getFramesNum() {
        return INSTANCE.framesNum;
    }

    public static VkCommandBuffer getCommandBuffer() {
        return INSTANCE.currentCmdBuffer;
    }

    public static boolean isRecording() {
        return INSTANCE.recordingCmds;
    }

    public static void scheduleSwapChainUpdate() {
        if (suppressSwapChainUpdateRequests || (INSTANCE != null && INSTANCE.recreatingSwapChain)) {
            return;
        }

        swapChainUpdate = true;
    }
}
