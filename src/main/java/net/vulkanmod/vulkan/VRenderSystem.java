package net.vulkanmod.vulkan;

import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.Minecraft;
import net.vulkanmod.integration.opengl.GlCompatState;
import net.vulkanmod.integration.minecraft.client.renderer.fog.FogData;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.shader.PipelineState;
import net.vulkanmod.vulkan.util.ColorUtil;
import net.vulkanmod.vulkan.util.MappedBuffer;
import net.vulkanmod.vulkan.util.VUtil;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.system.MemoryUtil;

import static org.lwjgl.vulkan.VK10.*;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

public abstract class VRenderSystem {
    private static final float DEFAULT_DEPTH_VALUE = 1.0f;

    private static long window;
    private static final GlCompatState COMPAT_STATE = new GlCompatState();

    public static boolean depthTest = true;
    public static boolean depthMask = true;
    public static int depthFun = 515;
    public static int topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
    public static int polygonMode = VK_POLYGON_MODE_FILL;
    public static boolean canSetLineWidth = false;

    public static int colorMask = PipelineState.ColorMask.getColorMask(true, true, true, true);

    public static boolean cull = true;

    public static boolean logicOp = false;
    public static int logicOpFun = GL11.GL_COPY;

    public static float clearDepthValue = DEFAULT_DEPTH_VALUE;
    public static FloatBuffer clearColor = MemoryUtil.memCallocFloat(4);

    public static MappedBuffer modelViewMatrix = new MappedBuffer(16 * 4);
    public static MappedBuffer projectionMatrix = new MappedBuffer(16 * 4);
    public static MappedBuffer TextureMatrix = new MappedBuffer(16 * 4);
    public static MappedBuffer MVP = new MappedBuffer(16 * 4);

    private record MvpScratch(Matrix4f modelView, Matrix4f projection) {}
    private static final ThreadLocal<MvpScratch> MVP_SCRATCH =
            ThreadLocal.withInitial(() -> new MvpScratch(new Matrix4f(), new Matrix4f()));

    public static MappedBuffer modelOffset = new MappedBuffer(3 * 4);
    public static MappedBuffer lightDirection0 = new MappedBuffer(3 * 4);
    public static MappedBuffer lightDirection1 = new MappedBuffer(3 * 4);

    public static MappedBuffer shaderColor = new MappedBuffer(4 * 4);
    public static MappedBuffer shaderFogColor = new MappedBuffer(4 * 4);
    public static FogData fogData;
    public static float worldDarken = 1.0f;
    public static boolean guiRenderPass = false;

    public static MappedBuffer screenSize = new MappedBuffer(2 * 4);

    public static float alphaCutout = 0.0f;

    private static boolean depthBiasEnabled = false;
    private static float depthBiasConstant = 0.0f;
    private static float depthBiasSlope = 0.0f;

    public static void initRenderer() {
        Vulkan.initVulkan(window);

        setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    public static MappedBuffer getScreenSize() {
        updateScreenSize();
        return screenSize;
    }

    public static void updateScreenSize() {
        Window window = Minecraft.getInstance().getWindow();

        screenSize.putFloat(0, (float) window.getWidth());
        screenSize.putFloat(4, (float) window.getHeight());
    }

    public static void setWindow(long window) {
        VRenderSystem.window = window;
    }

    public static long windowHandle() {
        return window;
    }

    public static ByteBuffer getModelOffset() {
        return modelOffset.buffer;
    }

    public static int maxSupportedTextureSize() {
        return DeviceManager.deviceProperties.limits().maxImageDimension2D();
    }

    public static void applyMVP(Matrix4f MV, Matrix4f P) {
        applyModelViewMatrix(MV);
        applyProjectionMatrix(P);
        calculateMVP();
    }

    public static void applyModelViewMatrix(Matrix4f mat) {
        mat.get(modelViewMatrix.buffer);
    }

    public static void applyProjectionMatrix(Matrix4f mat) {
        mat.get(projectionMatrix.buffer);
    }

    public static void calculateMVP() {
        MvpScratch scratch = MVP_SCRATCH.get();
        scratch.modelView.set(modelViewMatrix.buffer);
        scratch.projection.set(projectionMatrix.buffer).mul(scratch.modelView).get(MVP.buffer);
    }

    public static void setTextureMatrix(Matrix4f mat) {
        mat.get(TextureMatrix.buffer.asFloatBuffer());
    }

    public static MappedBuffer getTextureMatrix() {
        return TextureMatrix;
    }

    public static MappedBuffer getModelViewMatrix() {
        return modelViewMatrix;
    }

    public static MappedBuffer getProjectionMatrix() {
        return projectionMatrix;
    }

    public static MappedBuffer getMVP() {
        return MVP;
    }

    public static void setModelOffset(float x, float y, float z) {
        long ptr = modelOffset.ptr;
        VUtil.UNSAFE.putFloat(ptr, x);
        VUtil.UNSAFE.putFloat(ptr + 4, y);
        VUtil.UNSAFE.putFloat(ptr + 8, z);
    }

    public static void setShaderLights(Vector3f light0, Vector3f light1) {
        setVec3(lightDirection0, light0);
        setVec3(lightDirection1, light1);
    }

    private static void setVec3(MappedBuffer buffer, Vector3f value) {
        long ptr = buffer.ptr;
        VUtil.UNSAFE.putFloat(ptr, value.x());
        VUtil.UNSAFE.putFloat(ptr + 4, value.y());
        VUtil.UNSAFE.putFloat(ptr + 8, value.z());
    }

    public static void setShaderColor(float f1, float f2, float f3, float f4) {
        ColorUtil.setRGBA_Buffer(shaderColor, f1, f2, f3, f4);
    }

    public static void setShaderFogColor(float f1, float f2, float f3, float f4) {
        ColorUtil.setRGBA_Buffer(shaderFogColor, f1, f2, f3, f4);
    }

    public static MappedBuffer getShaderColor() {
        return shaderColor;
    }

    public static MappedBuffer getShaderFogColor() {
        return shaderFogColor;
    }

    public static FogData getFogData() {
        return fogData;
    }

    public static float getWorldDarken() {
        return worldDarken;
    }

    public static void setWorldDarken(float value) {
        worldDarken = value;
    }

    public static boolean isGuiRenderPass() {
        return guiRenderPass;
    }

    public static void setGuiRenderPass(boolean value) {
        guiRenderPass = value;
    }

    public static void prepareGuiPipelineState() {
        prepareGuiDrawPipelineState();
        setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    public static void prepareGuiDrawPipelineState() {
        disableDepthTest();
        depthMask(false);
        depthFunc(GL11.GL_LEQUAL);
        colorMask(true, true, true, true);
        enableBlend();
        blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        blendOp(GL14.GL_FUNC_ADD);
        disableCull();
        disableColorLogicOp();

        Renderer.resetViewport();
        Renderer.resetScissor();
    }

    public static void setClearColor(float f1, float f2, float f3, float f4) {
        ColorUtil.setRGBA_Buffer(clearColor, f1, f2, f3, f4);
        COMPAT_STATE.setClearColor(f1, f2, f3, f4);
    }

    public static void clear(int mask) {
        int supportedMask = GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT;
        if ((mask & ~supportedMask) != 0) {
            COMPAT_STATE.errors().record(net.vulkanmod.integration.opengl.GlCompatErrors.GL_INVALID_VALUE);
            return;
        }
        Renderer renderer = Renderer.getInstance();
        if (mask == 0 || renderer == null || Renderer.skipRendering || !Renderer.isRecording()) {
            return;
        }

        // The frame-opening clear is a load op. Subsequent Blaze3D clears use
        // the same scissor, write masks and attachment selection as glClear.
        var pass = renderer.getBoundRenderPass();
        if (pass != null && pass.isActive()) {
            net.vulkanmod.gl.VkGlFramebuffer.clear(mask);
        }
    }

    public static void clearDepth(double depth) {
        if (COMPAT_STATE.setClearDepth(depth)) {
            clearDepthValue = (float) depth;
        }
    }

    public static GlCompatState getCompatState() {
        return COMPAT_STATE;
    }

    public static boolean enableCapability(int cap) {
        if (!COMPAT_STATE.enable(cap)) {
            return false;
        }
        switch (cap) {
            case GL11.GL_BLEND -> enableBlendBackend();
            case GL11.GL_DEPTH_TEST -> enableDepthBackend();
            case GL11.GL_STENCIL_TEST -> { }
            case GL11.GL_CULL_FACE -> enableCullBackend();
            case GL11.GL_SCISSOR_TEST -> applyScissorBox();
            case 0x884F, 0x80A0, 0x8E51, 0x809D, 0x8F9D -> { } // sampler-dependent cube seamless state
            case GL11.GL_POLYGON_OFFSET_FILL -> enablePolygonOffsetBackend();
            case GL11.GL_COLOR_LOGIC_OP -> enableColorLogicOpBackend();
            default -> { return false; }
        }
        return true;
    }

    public static boolean disableCapability(int cap) {
        if (!COMPAT_STATE.disable(cap)) {
            return false;
        }
        switch (cap) {
            case GL11.GL_BLEND -> disableBlendBackend();
            case GL11.GL_DEPTH_TEST -> disableDepthBackend();
            case GL11.GL_STENCIL_TEST -> { }
            case GL11.GL_CULL_FACE -> disableCullBackend();
            case GL11.GL_SCISSOR_TEST -> Renderer.resetScissor();
            case 0x884F, 0x80A0, 0x8E51, 0x809D, 0x8F9D -> { } // sampler-dependent cube seamless state
            case GL11.GL_POLYGON_OFFSET_FILL -> disablePolygonOffsetBackend();
            case GL11.GL_COLOR_LOGIC_OP -> disableColorLogicOpBackend();
            default -> { return false; }
        }
        return true;
    }

    // Pipeline state

    public static void disableDepthTest() {
        COMPAT_STATE.disable(GL11.GL_DEPTH_TEST);
        disableDepthBackend();
    }

    public static void depthMask(boolean b) {
        depthMask = b;
        COMPAT_STATE.setDepthMask(b);
    }

    public static void setPrimitiveTopologyGL(final int mode) {
        VRenderSystem.topology = switch (mode) {
            case GL11.GL_LINES, GL11.GL_LINE_STRIP  -> VK_PRIMITIVE_TOPOLOGY_LINE_LIST;
            case GL11.GL_TRIANGLE_FAN, GL11.GL_TRIANGLES, GL11.GL_TRIANGLE_STRIP -> VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
            default -> throw new RuntimeException(String.format("Unknown GL primitive topology: %s", mode));
        };
    }

    /** Restore a previously captured backend topology without pretending it is a GL enum. */
    public static void restorePrimitiveTopology(final int topology) {
        VRenderSystem.topology = topology;
    }

    public static void setPolygonModeGL(final int mode) {
        int error=net.vulkanmod.integration.opengl.GlSmallStateDescription.polygonError(GL11.GL_FRONT_AND_BACK,mode,DeviceManager.fillModeNonSolidEnabled());
        if (error != 0) { COMPAT_STATE.errors().record(error); return; }
        if (!COMPAT_STATE.setPolygonMode(mode)) {
            return;
        }
        VRenderSystem.polygonMode = switch (mode) {
            case GL11.GL_POINT -> VK_POLYGON_MODE_POINT;
            case GL11.GL_LINE -> VK_POLYGON_MODE_LINE;
            case GL11.GL_FILL -> VK_POLYGON_MODE_FILL;
            default -> throw new RuntimeException(String.format("Unknown GL polygon mode: %s", mode));
        };
    }

    public static net.vulkanmod.integration.opengl.GlSmallState.Snapshot captureSmallState() {
        return COMPAT_STATE.smallState().capture();
    }
    /** Scope restoration replays dynamic blend/depth state; static sample state is captured on the next real pipeline bind. */
    public static void restoreSmallState(net.vulkanmod.integration.opengl.GlSmallState.Snapshot snapshot) {
        COMPAT_STATE.smallState().restore(snapshot);
        Renderer.refreshSmallStateDynamic();
    }

    public static void blendColor(float r,float g,float b,float a) {
        if (COMPAT_STATE.smallState().setBlendColor(r,g,b,a)) Renderer.refreshSmallStateDynamic();
    }
    public static void depthRange(double near,double far) {
        if (COMPAT_STATE.smallState().setDepthRange(near,far)) Renderer.refreshSmallStateDynamic();
    }
    public static void polygonMode(int face,int mode) {
        if (face != GL11.GL_FRONT_AND_BACK) { COMPAT_STATE.errors().record(0x500); return; }
        setPolygonModeGL(mode);
    }
    public static void pointSize(float size) { COMPAT_STATE.smallState().setPointSize(size); }
    public static void sampleCoverage(float value,boolean invert) { COMPAT_STATE.smallState().setSampleCoverage(value,invert); }
    public static void sampleMaski(int word,int mask) { COMPAT_STATE.smallState().setSampleMask(word,mask); }
    public static void provokingVertex(int mode) { COMPAT_STATE.smallState().setProvokingVertex(mode); }
    public static void primitiveRestartIndex(int index) { COMPAT_STATE.smallState().setPrimitiveRestartIndex(index); }
    public static void clampColor(int target,int clamp) { COMPAT_STATE.smallState().setClampColor(target,clamp); }

    public static void setLineWidth(final float width) {
        if (canSetLineWidth) {
            Renderer.setLineWidth(width);
        }
    }

    public static void colorMask(boolean b, boolean b1, boolean b2, boolean b3) {
        colorMask = PipelineState.ColorMask.getColorMask(b, b1, b2, b3);
        COMPAT_STATE.setColorMask(b, b1, b2, b3);
    }

    public static boolean colorMaskIndexed(int index, boolean red, boolean green, boolean blue, boolean alpha) {
        if (!COMPAT_STATE.setIndexedColorMask(index, red, green, blue, alpha)) return false;
        if (index == 0) colorMask = COMPAT_STATE.indexedColorMask(0);
        return true;
    }

    public static boolean enableCapabilityIndexed(int cap, int index) {
        return setCapabilityIndexed(cap, index, true);
    }

    public static boolean disableCapabilityIndexed(int cap, int index) {
        return setCapabilityIndexed(cap, index, false);
    }

    private static boolean setCapabilityIndexed(int cap, int index, boolean enabled) {
        if (!COMPAT_STATE.setIndexedCapability(cap, index, enabled)) return false;
        if (index == 0) PipelineState.blendInfo.enabled = enabled;
        return true;
    }

    public static void restoreIndexedColorState(GlCompatState.IndexedColorState saved) {
        COMPAT_STATE.restoreIndexedColorState(saved);
        PipelineState.blendInfo.enabled = COMPAT_STATE.blendEnabled();
        colorMask = COMPAT_STATE.indexedColorMask(0);
    }

    public static int getColorMask() {
        return PipelineState.ColorMask.getColorMask(
                COMPAT_STATE.colorMaskRed(), COMPAT_STATE.colorMaskGreen(),
                COMPAT_STATE.colorMaskBlue(), COMPAT_STATE.colorMaskAlpha());
    }

    public static void enableDepthTest() {
        COMPAT_STATE.enable(GL11.GL_DEPTH_TEST);
        enableDepthBackend();
    }

    public static void enableCull() {
        COMPAT_STATE.enable(GL11.GL_CULL_FACE);
        enableCullBackend();
    }

    public static void disableCull() {
        COMPAT_STATE.disable(GL11.GL_CULL_FACE);
        disableCullBackend();
    }

    public static void depthFunc(int depthFun) {
        if (COMPAT_STATE.setDepthFunc(depthFun)) {
            VRenderSystem.depthFun = depthFun;
        }
    }

    public static void enableBlend() {
        COMPAT_STATE.enable(GL11.GL_BLEND);
        enableBlendBackend();
    }

    public static void disableBlend() {
        COMPAT_STATE.disable(GL11.GL_BLEND);
        disableBlendBackend();
    }

    public static void blendFunc(int srcFactor, int dstFactor) {
        if (COMPAT_STATE.setBlendFunc(srcFactor, dstFactor)) {
            PipelineState.blendInfo.setBlendFunction(srcFactor, dstFactor);
        }
    }

    public static void blendFuncSeparate(int srcFactorRGB, int dstFactorRGB, int srcFactorAlpha, int dstFactorAlpha) {
        if (COMPAT_STATE.setBlendFuncSeparate(srcFactorRGB, dstFactorRGB, srcFactorAlpha, dstFactorAlpha)) {
            PipelineState.blendInfo.setBlendFuncSeparate(srcFactorRGB, dstFactorRGB, srcFactorAlpha, dstFactorAlpha);
        }
    }

    public static void blendOp(int op) {
        if (COMPAT_STATE.setBlendEquation(op, op)) {
            PipelineState.blendInfo.setBlendOp(op);
        }
    }

    public static void blendOpSeparate(int rgb, int alpha) {
        if (COMPAT_STATE.setBlendEquation(rgb, alpha)) {
            PipelineState.blendInfo.setBlendOpSeparate(rgb, alpha);
        }
    }

    public static void setCullFace(int face) {
        COMPAT_STATE.setCullFace(face);
    }

    public static void setFrontFace(int face) {
        COMPAT_STATE.setFrontFace(face);
    }

    public static void setViewport(int x, int y, int width, int height) {
        COMPAT_STATE.setViewport(x, y, width, height);
        Renderer.setViewport(x, y, width, height);
    }

    /** GL semantics: the box is state; it clips only while GL_SCISSOR_TEST is enabled. */
    public static void setScissorBox(int x, int y, int width, int height) {
        COMPAT_STATE.setScissorBox(x, y, width, height);
        if (COMPAT_STATE.scissorEnabled()) applyScissorBox();
    }

    private static void applyScissorBox() {
        Renderer.setScissor(COMPAT_STATE.scissorX(), COMPAT_STATE.scissorY(),
                COMPAT_STATE.scissorWidth(), COMPAT_STATE.scissorHeight());
    }

    public static void enableScissor() {
        enableCapability(GL11.GL_SCISSOR_TEST);
    }

    /** Disabling the test restores the full-framebuffer scissor (see {@link #disableCapability}). */
    public static void disableScissor() {
        disableCapability(GL11.GL_SCISSOR_TEST);
    }

    public static void enableColorLogicOp() {
        logicOp = true;
        COMPAT_STATE.enable(GL11.GL_COLOR_LOGIC_OP);
    }

    public static void disableColorLogicOp() {
        logicOp = false;
        COMPAT_STATE.disable(GL11.GL_COLOR_LOGIC_OP);
    }

    public static void logicOp(int glLogicOp) {
        if (COMPAT_STATE.setLogicOp(glLogicOp)) {
            logicOpFun = glLogicOp;
        }
    }

    public static void stencilFunc(int function, int reference, int mask) {
        COMPAT_STATE.setStencilFunc(function, reference, mask);
    }

    public static void stencilFuncSeparate(int face, int function, int reference, int mask) {
        COMPAT_STATE.setStencilFuncSeparate(face, function, reference, mask);
    }

    public static void stencilMask(int mask) {
        COMPAT_STATE.setStencilMask(mask);
    }

    public static void stencilMaskSeparate(int face, int mask) {
        COMPAT_STATE.setStencilMaskSeparate(face, mask);
    }

    public static void stencilOp(int fail, int depthFail, int pass) {
        COMPAT_STATE.setStencilOp(fail, depthFail, pass);
    }

    public static void stencilOpSeparate(int face, int fail, int depthFail, int pass) {
        COMPAT_STATE.setStencilOpSeparate(face, fail, depthFail, pass);
    }

    public static void clearStencil(int value) {
        COMPAT_STATE.setClearStencil(value);
    }

    public static void polygonOffset(float slope, float biasConstant) {
        if (depthBiasConstant != biasConstant || depthBiasSlope != slope) {
            depthBiasConstant = biasConstant;
            depthBiasSlope = slope;

            Renderer.setDepthBias(depthBiasConstant, depthBiasSlope);
        }
    }

    public static void enablePolygonOffset() {
        if (!depthBiasEnabled) {
            Renderer.setDepthBias(depthBiasConstant, depthBiasSlope);
            depthBiasEnabled = true;
        }
        COMPAT_STATE.enable(GL11.GL_POLYGON_OFFSET_FILL);
    }

    public static void disablePolygonOffset() {
        if (depthBiasEnabled) {
            Renderer.setDepthBias(0.0F, 0.0F);
            depthBiasEnabled = false;
        }
        COMPAT_STATE.disable(GL11.GL_POLYGON_OFFSET_FILL);
    }

    public static float polygonOffsetSlope() {
        return depthBiasSlope;
    }

    public static float polygonOffsetConstant() {
        return depthBiasConstant;
    }

    private static void enableBlendBackend() {
        PipelineState.blendInfo.enabled = true;
    }

    private static void disableBlendBackend() {
        PipelineState.blendInfo.enabled = false;
    }

    private static void enableDepthBackend() {
        depthTest = true;
    }

    private static void disableDepthBackend() {
        depthTest = false;
    }

    private static void enableCullBackend() {
        cull = true;
    }

    private static void disableCullBackend() {
        cull = false;
    }

    private static void enablePolygonOffsetBackend() {
        if (!depthBiasEnabled) {
            Renderer.setDepthBias(depthBiasConstant, depthBiasSlope);
            depthBiasEnabled = true;
        }
    }

    private static void disablePolygonOffsetBackend() {
        if (depthBiasEnabled) {
            Renderer.setDepthBias(0.0F, 0.0F);
            depthBiasEnabled = false;
        }
    }

    private static void enableColorLogicOpBackend() {
        logicOp = true;
    }

    private static void disableColorLogicOpBackend() {
        logicOp = false;
    }

}

