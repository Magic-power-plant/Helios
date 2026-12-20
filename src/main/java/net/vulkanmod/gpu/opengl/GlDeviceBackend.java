package net.vulkanmod.gpu.opengl;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.vulkanmod.gpu.ComputeDispatch;
import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.CommandEncoder;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.GpuSampler;
import net.vulkanmod.gpu.SamplerDescription;
import net.vulkanmod.gpu.FilterMode;
import net.vulkanmod.gpu.AddressMode;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.TextureFormat;
import net.vulkanmod.gpu.backend.CommandEncoderBackend;
import net.vulkanmod.gpu.backend.ComputeShaderPipelineCache;
import net.vulkanmod.gpu.backend.GpuDeviceBackend;
import net.vulkanmod.gpu.backend.ShaderPipelineCache;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.KHRDebug;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.function.Consumer;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** OpenGL backend: the game's own GL context, through GlStateManager so vanilla's state caches stay right. */
public final class GlDeviceBackend implements GpuDeviceBackend {
    private final ShaderPipelineCache<GlProgram> programs =
            new ShaderPipelineCache<>(GlProgram::new, GlProgram::close, GlProgram::close);
    private final ComputeShaderPipelineCache<GlComputeProgram> computePrograms =
            new ComputeShaderPipelineCache<>(GlComputeProgram::new, GlComputeProgram::close, GlComputeProgram::close);
    private final Map<VertexFormat, Integer> vertexArrays = new IdentityHashMap<>();
    private final Map<Attachments, Integer> framebuffers = new HashMap<>();
    private final Map<SamplerDescription, Integer> samplers = new HashMap<>();
    private GlTexture fallbackTexture;

    private static final int[] PACK_PARAMETERS = {GL11.GL_PACK_ALIGNMENT, GL11.GL_PACK_ROW_LENGTH,
            GL11.GL_PACK_SKIP_ROWS, GL11.GL_PACK_SKIP_PIXELS, GL11.GL_PACK_SWAP_BYTES};
    private static final int[] UNPACK_PARAMETERS = {GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH,
            GL11.GL_UNPACK_SKIP_ROWS, GL11.GL_UNPACK_SKIP_PIXELS, GL11.GL_UNPACK_SWAP_BYTES};
    private final ArrayDeque<Readback> readbacks = new ArrayDeque<>();
    private final Consumer<TickEvent.RenderTickEvent> frameListener = this::onRenderTick;
    private final long context;
    private boolean listenerRegistered;
    private boolean closed;

    public GlDeviceBackend() {
        this.context = requireContext();
        MinecraftForge.EVENT_BUS.addListener(this.frameListener);
        this.listenerRegistered = true;
    }

    static long requireContext() {
        long current = org.lwjgl.glfw.GLFW.glfwGetCurrentContext();
        if (current == 0L) {
            throw new IllegalStateException("OpenGL backend requires a current context");
        }
        return current;
    }

    void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException("OpenGL backend is closed");
        }
        if (!this.isContextCurrent()) {
            throw new IllegalStateException("OpenGL backend requires its creating context to be current");
        }
    }

    boolean isContextCurrent() {
        return org.lwjgl.glfw.GLFW.glfwGetCurrentContext() == this.context;
    }

    boolean isClosed() {
        return this.closed;
    }

    @Override
    public String getBackendName() {
        return "OpenGL";
    }

    @Override
    public net.vulkanmod.gpu.GpuDeviceInfo getDeviceInfo() {
        return readDeviceInfo();
    }

    /** Only reads the caller's current context, without registering a backend frame listener. */
    public static net.vulkanmod.gpu.GpuDeviceInfo readDeviceInfo() {
        if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() == 0L) {
            throw new IllegalStateException("OpenGL device information requires a current context");
        }
        var capabilities = GL.getCapabilities();
        // Do not use GlStateManager._getString: Vulkan replaces that compatibility entry point.
        String vendor = org.lwjgl.opengl.GL11C.glGetString(GL11.GL_VENDOR);
        String renderer = org.lwjgl.opengl.GL11C.glGetString(GL11.GL_RENDERER);
        String version = org.lwjgl.opengl.GL11C.glGetString(GL11.GL_VERSION);
        String glsl = org.lwjgl.opengl.GL11C.glGetString(org.lwjgl.opengl.GL20.GL_SHADING_LANGUAGE_VERSION);
        if (vendor == null || renderer == null || version == null || glsl == null) {
            throw new IllegalStateException("OpenGL device information is unavailable in the current context");
        }
        int maxTextureSize = org.lwjgl.opengl.GL11C.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        long alignment = capabilities.OpenGL31
                ? org.lwjgl.opengl.GL11C.glGetInteger(org.lwjgl.opengl.GL31.GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT) : 1L;
        return new net.vulkanmod.gpu.GpuDeviceInfo("OpenGL", vendor, renderer, version, version, version,
                glsl, maxTextureSize, alignment);
    }

    @Override
    public CommandEncoderBackend createCommandEncoder() {
        this.checkOpen();
        return new CommandEncoderBackend() {
            @Override
            public net.vulkanmod.gpu.backend.RenderPassBackend createRenderPass(List<GpuTextureView> colorTextures,
                    List<java.util.OptionalInt> clearColors, @Nullable GpuTextureView depthTexture,
                    java.util.OptionalDouble clearDepth) {
                GlDeviceBackend.this.checkOpen();
                return this.createRenderPassWithFloatColors(colorTextures,
                        CommandEncoderBackend.toFloatClears(clearColors), depthTexture, clearDepth);
            }

            @Override
            public net.vulkanmod.gpu.backend.RenderPassBackend createRenderPassWithFloatColors(List<GpuTextureView> colorTextures,
                    List<java.util.Optional<CommandEncoder.ClearColor>> clearColors, @Nullable GpuTextureView depthTexture,
                    java.util.OptionalDouble clearDepth) {
                GlDeviceBackend.this.checkOpen();
                return new GlRenderPass(GlDeviceBackend.this, colorTextures, clearColors, depthTexture, clearDepth);
            }

            @Override
            public void dispatch(ComputeDispatch dispatch) {
                GlDeviceBackend.this.checkOpen();
                GlComputeProgram program = GlDeviceBackend.this.computeProgram(dispatch.pipeline());
                if (program == null) {
                    throw new IllegalStateException("Compute pipeline " + dispatch.pipeline().location()
                            + " is unavailable; call prepareComputePipeline before dispatching");
                }
                program.dispatch(dispatch);
            }

            @Override
            public void generateMipmaps(GpuTexture texture) {
                GlDeviceBackend.this.checkOpen();
                GlTexture glTexture = (GlTexture) texture;
                int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
                int previousBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                try {
                    GlStateManager._bindTexture(glTexture.id);
                    GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
                } finally {
                    GlStateManager._bindTexture(previousBinding);
                    GlStateManager._activeTexture(previousActive);
                }
                glTexture.markWritten();
            }

            @Override
            public void resolveTexture(GpuTexture source, GpuTexture destination) {
                GlDeviceBackend.this.checkOpen();
                int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
                int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
                boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
                try {
                    int read = GlDeviceBackend.this.textureFramebuffer((GlTexture) source, 0);
                    int draw = GlDeviceBackend.this.textureFramebuffer((GlTexture) destination, 0);
                    GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
                    GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
                    if (scissor) RenderSystem.disableScissor();
                    int mask = source.format().isDepth() ? GL11.GL_DEPTH_BUFFER_BIT : GL11.GL_COLOR_BUFFER_BIT;
                    GL30.glBlitFramebuffer(0, 0, source.width(), source.height(),
                            0, 0, destination.width(), destination.height(), mask, GL11.GL_NEAREST);
                    ((GlTexture) destination).markWritten();
                } finally {
                    GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
                    GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
                    if (scissor) GlStateManager._enableScissorTest();
                }
            }
        };
    }

    @Override
    public boolean supportsTexture(TextureFormat format, int usage, int width, int height, int mipLevels) {
        return supportsTexture(format, usage, width, height, mipLevels, 1);
    }

    @Override
    public boolean supportsTexture(TextureFormat format, int usage, int width, int height, int mipLevels,
                                   int sampleCount) {
        this.checkOpen();
        int knownUsage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING
                | GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_STORAGE_IMAGE;
        if ((usage & ~knownUsage) != 0 || (usage & knownUsage) == 0 || width <= 0 || height <= 0 || mipLevels <= 0) {
            return false;
        }
        var capabilities = GL.getCapabilities();
        GlTextureFormat glFormat = GlTextureFormat.of(format);
        if ((glFormat.requiresGl30() || (usage & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0) && !capabilities.OpenGL30) {
            return false;
        }
        if ((usage & GpuTexture.USAGE_STORAGE_IMAGE) != 0 && !capabilities.OpenGL42) {
            return false;
        }
        if (sampleCount > 1) {
            if (!capabilities.OpenGL32 || mipLevels != 1
                    || (usage & GpuTexture.USAGE_RENDER_ATTACHMENT) == 0
                    || (usage & GpuTexture.USAGE_STORAGE_IMAGE) != 0) {
                return false;
            }
            int maxSamples = format.isDepth()
                    ? GL11.glGetInteger(0x913D) // GL_MAX_DEPTH_TEXTURE_SAMPLES
                    : GL11.glGetInteger(0x913C); // GL_MAX_COLOR_TEXTURE_SAMPLES
            if (sampleCount > maxSamples) return false;
        }
        int limit = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        int maxMipLevels = Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(width, height));
        return width <= limit && height <= limit && mipLevels <= maxMipLevels;
    }

    @Override
    public GpuTexture createTexture(String label, int usage, TextureFormat format, int width, int height, int mipLevels) {
        return createTexture(label, usage, format, width, height, mipLevels, 1);
    }

    @Override
    public GpuTexture createTexture(String label, int usage, TextureFormat format, int width, int height,
                                    int mipLevels, int sampleCount) {
        return new GlTexture(this, label, usage, format, width, height, mipLevels, sampleCount);
    }

    @Override
    public boolean supportsStorageBuffers() {
        this.checkOpen();
        return GL.getCapabilities().OpenGL43;
    }

    @Override
    public boolean supportsIndependentSamplers() {
        this.checkOpen();
        return GL.getCapabilities().OpenGL33;
    }

    @Override
    public int maxColorAttachments() {
        return Math.max(1, GL11.glGetInteger(GL30.GL_MAX_DRAW_BUFFERS));
    }

    @Override
    public long storageBufferOffsetAlignment() {
        return this.supportsStorageBuffers()
                ? Integer.toUnsignedLong(org.lwjgl.opengl.GL11C.glGetInteger(org.lwjgl.opengl.GL43.GL_SHADER_STORAGE_BUFFER_OFFSET_ALIGNMENT))
                : 1L;
    }

    @Override
    public boolean supportsDebugGroups() {
        this.checkOpen();
        return GL.getCapabilities().GL_KHR_debug;
    }

    @Override
    public Runnable beginDebugGroup(String label) {
        if (!this.supportsDebugGroups()
                || GL11.glGetInteger(KHRDebug.GL_DEBUG_GROUP_STACK_DEPTH) >= GL11.glGetInteger(KHRDebug.GL_MAX_DEBUG_GROUP_STACK_DEPTH)) {
            return () -> {};
        }
        // Some drivers reject messages beyond their debug name length limit.
        int maxLength = GL11.glGetInteger(KHRDebug.GL_MAX_DEBUG_MESSAGE_LENGTH);
        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
            var utf8 = stack.UTF8(label, false);
            if (utf8.remaining() >= maxLength) {
                return () -> {};
            }
            KHRDebug.glPushDebugGroup(KHRDebug.GL_DEBUG_SOURCE_APPLICATION, 0, utf8);
        }
        return () -> {
            if (this.isContextCurrent()) {
                KHRDebug.glPopDebugGroup();
            }
        };
    }

    @Override
    public GpuBuffer createBuffer(@Nullable Supplier<String> label, int usage, ByteBuffer data) {
        this.checkOpen();
        ByteBuffer nativeData = directCopy(data);
        int previous = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int id = 0;
        boolean success = false;
        try {
            id = GlStateManager._glGenBuffers();
            if (id == 0) {
                throw new IllegalStateException("Could not create an OpenGL buffer");
            }
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, id);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, nativeData,
                    (usage & GpuBuffer.USAGE_MAP_READ) != 0 ? GL15.GL_STREAM_READ
                            : (usage & GpuBuffer.USAGE_STREAM) != 0 ? GL15.GL_STREAM_DRAW
                            : (usage & GpuBuffer.USAGE_COPY_DST) != 0 ? GL15.GL_DYNAMIC_DRAW : GL15.GL_STATIC_DRAW);
            GlBuffer buffer = new GlBuffer(usage, nativeData.remaining(), id);
            success = true;
            return buffer;
        } finally {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, previous);
            if (!success && id != 0) {
                GlStateManager._glDeleteBuffers(id);
            }
            if (nativeData != data) {
                MemoryUtil.memFree(nativeData);
            }
        }
    }

    private static ByteBuffer directCopy(ByteBuffer data) {
        if (data.isDirect()) {
            return data;
        }
        ByteBuffer copy = MemoryUtil.memAlloc(data.remaining());
        boolean success = false;
        try {
            copy.put(data.duplicate()).flip();
            success = true;
            return copy;
        } finally {
            if (!success) {
                MemoryUtil.memFree(copy);
            }
        }
    }

    @Override
    public void writeToTexture(GpuTexture texture, ByteBuffer pixels, int mipLevel, int x, int y, int width, int height,
                               int rowLength) {
        this.checkOpen();
        GlTexture glTexture = (GlTexture) texture;
        if (mipLevel == 0 || (x == 0 && y == 0 && width == texture.width(mipLevel) && height == texture.height(mipLevel))) {
            uploadLevel(glTexture, pixels, mipLevel, x, y, width, height, rowLength);
            return;
        }
        // This also works on drivers that accept a direct non-base subimage upload but leave stale texels.
        try (GlTexture upload = new GlTexture(this, texture.label() + " mip upload",
                GpuTexture.USAGE_COPY_SRC, texture.format(), width, height, 1)) {
            uploadLevel(upload, pixels, 0, 0, 0, width, height, rowLength);
            this.copyTextureToTexture(upload, glTexture, 0, mipLevel, 0, 0, x, y, width, height);
        }
    }

    private static void uploadLevel(GlTexture texture, ByteBuffer pixels, int level, int x, int y, int width, int height,
                                    int rowLength) {
        requireContext();
        if (texture.isClosed()) {
            throw new IllegalStateException("Texture is closed: " + texture.label());
        }
        GlTextureFormat format = GlTextureFormat.of(texture.format());
        int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousUnpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        int[] previousUnpack = savePixelStore(UNPACK_PARAMETERS);
        ByteBuffer nativePixels = directCopy(pixels);
        try {
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GlStateManager._bindTexture(texture.id);
            setTightPixelStore(UNPACK_PARAMETERS);
            if (rowLength != width) {
                GlStateManager._pixelStore(GL12.GL_UNPACK_ROW_LENGTH, rowLength);
            }
            if (level == 0) {
                GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, x, y, width, height,
                        format.pixelFormat(), format.pixelType(), nativePixels);
            } else {
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, level, format.internalFormat(), width, height, 0,
                        format.pixelFormat(), format.pixelType(), nativePixels);
            }
            texture.markWritten();
        } finally {
            restorePixelStore(UNPACK_PARAMETERS, previousUnpack);
            GlStateManager._bindTexture(previousTexture);
            GlStateManager._activeTexture(previousActive);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, previousUnpackBuffer);
            if (nativePixels != pixels) {
                MemoryUtil.memFree(nativePixels);
            }
        }
    }

    private static int[] savePixelStore(int[] parameters) {
        int[] values = new int[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            values[i] = GL11.glGetInteger(parameters[i]);
        }
        return values;
    }

    private static void setTightPixelStore(int[] parameters) {
        for (int i = 0; i < parameters.length; i++) {
            GlStateManager._pixelStore(parameters[i], i == 0 ? 1 : 0);
        }
    }

    private static void restorePixelStore(int[] parameters, int[] values) {
        for (int i = 0; i < parameters.length; i++) {
            GlStateManager._pixelStore(parameters[i], values[i]);
        }
    }

    /** Copies a single attachment with a 1:1 framebuffer blit. */
    @Override
    public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int sourceMipLevel, int destinationMipLevel,
                                     int srcX, int srcY, int dstX, int dstY, int width, int height) {
        this.checkOpen();
        int previousRead = GlStateManager._getInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousDraw = GlStateManager._getInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        try {
            int read = this.textureFramebuffer((GlTexture) source, sourceMipLevel);
            int draw = this.textureFramebuffer((GlTexture) destination, destinationMipLevel);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            if (scissor) {
                RenderSystem.disableScissor();
            }
            int mask = source.format().isDepth() ? GL11.GL_DEPTH_BUFFER_BIT : GL11.GL_COLOR_BUFFER_BIT;
            GL30.glBlitFramebuffer(srcX, srcY, srcX + width, srcY + height, dstX, dstY, dstX + width, dstY + height,
                    mask, GL11.GL_NEAREST);
            ((GlTexture) destination).markWritten();
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            if (scissor) {
                GlStateManager._enableScissorTest();
            }
        }
    }

    @Override
    public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, Runnable onDone,
                                    Runnable onCancel, int mipLevel, int x, int y, int width, int height) {
        this.checkOpen();
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousPackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        int[] previousPack = savePixelStore(PACK_PARAMETERS);
        try {
            int framebuffer = this.textureFramebuffer((GlTexture) source, mipLevel);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, ((GlBuffer) destination).id);
            setTightPixelStore(PACK_PARAMETERS);
            GlTextureFormat format = GlTextureFormat.of(source.format());
            GL11.glReadPixels(x, y, width, height, format.pixelFormat(), format.pixelType(), offset);
            long sync = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            if (sync == 0L) {
                throw new IllegalStateException("Could not create a texture readback fence");
            }
            try {
                this.readbacks.addLast(new Readback(sync, onDone, onCancel));
            } catch (RuntimeException | Error failure) {
                GL32.glDeleteSync(sync);
                throw failure;
            }
        } finally {
            restorePixelStore(PACK_PARAMETERS, previousPack);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, previousPackBuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
        }
    }

    @Override
    public void readTexture(GpuTexture source, int mipLevel, int x, int y, int width, int height, ByteBuffer destination) {
        this.checkOpen();
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousPackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        int[] previousPack = savePixelStore(PACK_PARAMETERS);
        try {
            int framebuffer = this.textureFramebuffer((GlTexture) source, mipLevel);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            setTightPixelStore(PACK_PARAMETERS);
            GlTextureFormat format = GlTextureFormat.of(source.format());
            GL11.glReadPixels(x, y, width, height, format.pixelFormat(), format.pixelType(), destination);
        } finally {
            restorePixelStore(PACK_PARAMETERS, previousPack);
            GlStateManager._glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, previousPackBuffer);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
        }
    }

    private void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START || this.closed || !this.isContextCurrent()) {
            return;
        }
        int count = this.readbacks.size();
        for (int i = 0; i < count && !this.readbacks.isEmpty(); i++) {
            Readback readback = this.readbacks.getFirst();
            int status = GL32.glClientWaitSync(readback.sync(), GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 0L);
            if (status == GL32.GL_TIMEOUT_EXPIRED) {
                return;
            }
            this.readbacks.removeFirst();
            GL32.glDeleteSync(readback.sync());
            if (status == GL32.GL_WAIT_FAILED) {
                readback.onCancel().run();
                LogUtils.getLogger().error("OpenGL texture readback fence wait failed");
            } else {
                readback.onDone().run();
            }
        }
    }

    private record Readback(long sync, Runnable onDone, Runnable onCancel) {
    }

    private int textureFramebuffer(GlTexture texture, int level) {
        return this.framebuffer(texture.format().isDepth()
                ? new Attachments(java.util.List.of(), texture, level)
                : new Attachments(java.util.List.of(texture), null, level));
    }

    @Override
    public void writeToBuffer(GpuBuffer buffer, long offset, ByteBuffer data) {
        this.checkOpen();
        GlBuffer glBuffer = (GlBuffer) buffer;
        if (glBuffer.isClosed()) {
            throw new IllegalStateException("Buffer is closed");
        }
        if (offset < 0 || offset > glBuffer.size() - data.remaining()) {
            throw new IllegalArgumentException("Write is outside the buffer");
        }
        ByteBuffer nativeData = directCopy(data);
        int previous = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        try {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, glBuffer.id);
            if ((buffer.usage() & GpuBuffer.USAGE_STREAM) != 0 && offset == 0 && data.remaining() == buffer.size()) {
                // Whole rewrite: orphan the old storage so the driver need not wait for draws still reading it.
                GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buffer.size(), GL15.GL_STREAM_DRAW);
            }
            GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, offset, nativeData);
        } finally {
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, previous);
            if (nativeData != data) {
                MemoryUtil.memFree(nativeData);
            }
        }
    }

    @Nullable
    GlProgram program(RenderPipeline pipeline) {
        this.checkOpen();
        return this.programs.get(pipeline);
    }

    @Override
    public boolean preparePipeline(RenderPipeline pipeline) {
        this.checkOpen();
        return this.programs.get(pipeline) != null;
    }

    @Override
    public void discardPipeline(RenderPipeline pipeline) {
        this.checkOpen();
        this.programs.discard(pipeline);
    }

    @Nullable
    GlComputeProgram computeProgram(ComputePipeline pipeline) {
        this.checkOpen();
        return this.computePrograms.get(pipeline);
    }

    @Override
    public boolean prepareComputePipeline(ComputePipeline pipeline) {
        return this.computeProgram(pipeline) != null;
    }

    @Override
    public void discardComputePipeline(ComputePipeline pipeline) {
        this.checkOpen();
        this.computePrograms.discard(pipeline);
    }

    @Override
    public void reloadShaders(ResourceProvider resources) {
        this.checkOpen();
        this.programs.reload(resources);
        this.computePrograms.reload(resources);
    }

    @Override
    public void close() {
        if (this.closed) {
            return;
        }
        if (this.fallbackTexture != null) {
            this.fallbackTexture.close();
            this.fallbackTexture = null;
        }
        this.closed = true;
        if (this.listenerRegistered) {
            MinecraftForge.EVENT_BUS.unregister(this.frameListener);
            this.listenerRegistered = false;
        }
        this.programs.close();
        this.computePrograms.close();
        RuntimeException callbackFailure = null;
        for (Readback readback : this.readbacks) {
            if (this.isContextCurrent()) {
                GL32.glDeleteSync(readback.sync());
            }
            try {
                readback.onCancel().run();
            } catch (RuntimeException failure) {
                if (callbackFailure == null) {
                    callbackFailure = failure;
                } else {
                    callbackFailure.addSuppressed(failure);
                }
            }
        }
        this.readbacks.clear();
        if (this.isContextCurrent()) {
            this.framebuffers.values().forEach(GlStateManager::_glDeleteFramebuffers);
            if (GL.getCapabilities().OpenGL33) {
                this.samplers.values().forEach(org.lwjgl.opengl.GL33::glDeleteSamplers);
            }
            this.vertexArrays.values().forEach(GlStateManager::_glDeleteVertexArrays);
        }
        this.framebuffers.clear();
        this.samplers.clear();
        this.vertexArrays.clear();
        if (callbackFailure != null) {
            throw callbackFailure;
        }
    }

    /** One vertex array object per vertex format; the attribute layout is set up when a buffer is bound to it. */
    int vertexArray(VertexFormat format) {
        this.checkOpen();
        return this.vertexArrays.computeIfAbsent(format, f -> GlStateManager._glGenVertexArrays());
    }

    /** Framebuffer for a colour attachment, a depth attachment, or both. */
    int framebuffer(java.util.List<GpuTextureView> colors, @Nullable GpuTextureView depth) {
        java.util.List<GlTexture> colorTextures = colors.stream().map(view -> (GlTexture) view.texture()).toList();
        int level = colors.isEmpty() ? depth.baseMipLevel() : colors.get(0).baseMipLevel();
        return this.framebuffer(new Attachments(colorTextures,
                depth == null ? null : (GlTexture) depth.texture(), level));
    }

    private int framebuffer(Attachments attachments) {
        this.checkOpen();
        return this.framebuffers.computeIfAbsent(attachments, key -> {
            java.util.List<GlTexture> colors = key.colors();
            GlTexture depth = key.depth();
            int level = key.level();
            int previousRead = GlStateManager._getInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int previousDraw = GlStateManager._getInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            int id = 0;
            boolean success = false;
            try {
                id = GlStateManager.glGenFramebuffers();
                if (id == 0) {
                    throw new IllegalStateException("Could not create an OpenGL framebuffer");
                }
                GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, id);
                if (colors.isEmpty()) {
                    GL11.glDrawBuffer(GL11.GL_NONE);
                    GL11.glReadBuffer(GL11.GL_NONE);
                } else {
                    for (int index = 0; index < colors.size(); index++) {
                        GlTexture color = colors.get(index);
                        GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER,
                                GL30.GL_COLOR_ATTACHMENT0 + index, GL11.GL_TEXTURE_2D, color.id, level);
                    }
                    if (colors.size() > 1) {
                        try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
                            var drawBuffers = stack.mallocInt(colors.size());
                            for (int index = 0; index < colors.size(); index++) {
                                drawBuffers.put(index, GL30.GL_COLOR_ATTACHMENT0 + index);
                            }
                            org.lwjgl.opengl.GL20.glDrawBuffers(drawBuffers);
                        }
                    }
                }
                if (depth != null) {
                    GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER,
                            GlTextureFormat.of(depth.format()).attachmentPoint(), GL11.GL_TEXTURE_2D, depth.id, level);
                }
                int status = GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
                if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
                    GlTexture attachment = !colors.isEmpty() ? colors.get(0) : depth;
                    throw new IllegalStateException("Incomplete framebuffer for " + attachment.label() + ": 0x"
                            + Integer.toHexString(status));
                }
                success = true;
                return id;
            } finally {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
                if (!success && id != 0) {
                    GlStateManager._glDeleteFramebuffers(id);
                }
            }
        });
    }

    void onTextureClosed(GlTexture texture) {
        this.framebuffers.entrySet().removeIf(entry -> {
            Attachments key = entry.getKey();
            boolean uses = key.colors().contains(texture) || key.depth() == texture;
            if (uses) {
                if (!this.closed && this.isContextCurrent()) {
                    GlStateManager._glDeleteFramebuffers(entry.getValue());
                }
            }
            return uses;
        });
    }

    int samplerId(GpuSampler sampler) {
        this.checkOpen();
        if (!this.supportsIndependentSamplers()) {
            return 0;
        }
        SamplerDescription description = sampler.description();
        return this.samplers.computeIfAbsent(description, state -> {
            int id = org.lwjgl.opengl.GL33.glGenSamplers();
            if (id == 0) {
                throw new IllegalStateException("Could not create an OpenGL sampler");
            }
            try {
                int min = state.minFilter() == FilterMode.LINEAR ? GL11.GL_LINEAR : GL11.GL_NEAREST;
                int mag = state.magFilter() == FilterMode.LINEAR ? GL11.GL_LINEAR : GL11.GL_NEAREST;
                if (state.mipmapped()) {
                    min = state.minFilter() == FilterMode.LINEAR ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_NEAREST_MIPMAP_NEAREST;
                }
                org.lwjgl.opengl.GL33.glSamplerParameteri(id, GL11.GL_TEXTURE_MIN_FILTER, min);
                org.lwjgl.opengl.GL33.glSamplerParameteri(id, GL11.GL_TEXTURE_MAG_FILTER, mag);
                org.lwjgl.opengl.GL33.glSamplerParameteri(id, GL11.GL_TEXTURE_WRAP_S,
                        state.addressU() == AddressMode.REPEAT ? GL11.GL_REPEAT : GL12.GL_CLAMP_TO_EDGE);
                org.lwjgl.opengl.GL33.glSamplerParameteri(id, GL11.GL_TEXTURE_WRAP_T,
                        state.addressV() == AddressMode.REPEAT ? GL11.GL_REPEAT : GL12.GL_CLAMP_TO_EDGE);
                if (state.compare()) {
                    org.lwjgl.opengl.GL33.glSamplerParameteri(id, GL14.GL_TEXTURE_COMPARE_MODE, GL30.GL_COMPARE_REF_TO_TEXTURE);
                    org.lwjgl.opengl.GL33.glSamplerParameteri(id, GL14.GL_TEXTURE_COMPARE_FUNC, GL11.GL_LEQUAL);
                }
                return id;
            } catch (RuntimeException | Error failure) {
                org.lwjgl.opengl.GL33.glDeleteSamplers(id);
                throw failure;
            }
        });
    }

    int fallbackTextureId() {
        this.checkOpen();
        if (this.fallbackTexture == null) {
            GlTexture texture = new GlTexture(this, "OpenGL white fallback",
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    TextureFormat.RGBA8, 1, 1, 1);
            ByteBuffer white = MemoryUtil.memCalloc(4);
            try {
                white.putInt(0xFFFFFFFF).flip();
                this.writeToTexture(texture, white, 0, 0, 0, 1, 1, 1);
                this.fallbackTexture = texture;
            } catch (RuntimeException | Error failure) {
                texture.close();
                throw failure;
            } finally {
                MemoryUtil.memFree(white);
            }
        }
        return this.fallbackTexture.id;
    }

    private record Attachments(java.util.List<GlTexture> colors, @Nullable GlTexture depth, int level) {}
}
