package net.vulkanmod.mixin.render;

import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.backend.RenderBackend;
import net.vulkanmod.backend.VulkanStartFailure;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.integration.runtime.RenderIntegrations;
import net.vulkanmod.render.RenderManager;
import net.vulkanmod.render.texture.ImageUploadHelper;
import com.mojang.blaze3d.pipeline.RenderCall;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.render.engine.VkGpuDevice;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(RenderSystem.class)
public abstract class RenderSystemMixin {
    @Shadow private static Matrix4f textureMatrix;
    @Shadow private static Matrix4f projectionMatrix;
    @Shadow private static Matrix4f modelViewMatrix;
    @Shadow private static Matrix4f savedProjectionMatrix;
    @Shadow private static PoseStack modelViewStack;
    @Shadow private static float[] shaderColor;
    @Shadow private static float[] shaderFogColor;
    @Shadow private static VertexSorting vertexSorting;
    @Shadow private static VertexSorting savedVertexSorting;
    @Shadow private static @Nullable Thread renderThread;
    @Shadow private static String apiDescription;
    @Shadow private static Vector3f[] shaderLightDirections;

    @Shadow
    public static void assertOnRenderThread() {}

    @Shadow
    public static boolean isOnRenderThread() { return false; }

    @Shadow
    public static void recordRenderCall(RenderCall renderCall) {}

    @Unique
    private static final int[] vulkanmod$shaderTextures = new int[12];

    /**
     * @author
     * @reason Port Vulkan renderer bootstrap to 1.20.1's real RenderSystem.initRenderer(int, boolean) entrypoint.
     */
    @Overwrite(remap = false)
    @SuppressWarnings("resource")
    public static void initRenderer(int debugVerbosity, boolean debugSync) {
        renderThread.setPriority(Thread.NORM_PRIORITY + 2);

        try {
            if (Boolean.getBoolean("vulkanmod.devFailVulkanStart")) {
                // Dev switch for testing the automatic OpenGL fallback.
                throw new IllegalStateException("Simulated Vulkan start failure (-Dvulkanmod.devFailVulkanStart)");
            }
            net.vulkanmod.Initializer.ensureRenderConfig(net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get());
            RenderManager.getInstance().initialize(RenderBackend.VULKAN, () -> {
                VRenderSystem.initRenderer();
                new VkGpuDevice(debugVerbosity, debugSync);
                apiDescription = GpuDevice.getDeviceInfo().implementationInformation();
                Renderer.initRenderer();
                RenderIntegrations.initialize();
            }, new RenderManager.FrameHooks(() -> {
                Renderer.getInstance().beginFrame();
                ImageUploadHelper.INSTANCE.submitCommands();
            }, () -> Renderer.getInstance().endFrame()));
        } catch (RuntimeException | Error e) {
            try {
                Vulkan.cleanUp();
            } catch (RuntimeException | Error cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            VulkanStartFailure.report(e);
            throw e;
        }
        BackendSelection.markVulkanInitFinished();
    }

    /**
     * @author
     * @reason Keep Vulkan texture-transform state aligned with vanilla RenderSystem updates.
     */
    @Overwrite(remap = false)
    public static void setTextureMatrix(Matrix4f matrix4f) {
        assertOnRenderThread();
        textureMatrix.set(matrix4f);
        VRenderSystem.setTextureMatrix(matrix4f);
    }

    /**
     * @author
     * @reason Reset Vulkan texture-transform state when vanilla clears the RenderSystem texture matrix.
     */
    @Overwrite(remap = false)
    public static void resetTextureMatrix() {
        assertOnRenderThread();
        textureMatrix.identity();
        VRenderSystem.setTextureMatrix(textureMatrix);
    }

    /**
     * @author
     * @reason Keep Vulkan's uniform state in sync with 1.20.1 projection updates used by GUI/immediate rendering.
     */
    @Overwrite(remap = false)
    public static void setProjectionMatrix(Matrix4f matrix4f, VertexSorting sorting) {
        assertOnRenderThread();
        // Vanilla replaces the field rather than mutating it: mods keep the getProjectionMatrix() reference as
        // their backup (Xaero's minimap FBO pass), and an in-place set would overwrite that backup too.
        projectionMatrix = new Matrix4f(matrix4f);
        vertexSorting = sorting;
        VRenderSystem.applyProjectionMatrix(projectionMatrix);
        VRenderSystem.calculateMVP();
    }

    /**
     * @author
     * @reason Keep Vulkan's saved projection state aligned with vanilla's backup/restore title-screen flow.
     */
    @Overwrite(remap = false)
    public static void backupProjectionMatrix() {
        assertOnRenderThread();
        savedProjectionMatrix = projectionMatrix;
        savedVertexSorting = vertexSorting;
    }

    /**
     * @author
     * @reason Vanilla restores the GUI projection via this helper; Vulkan must mirror that restore or menus render with the wrong matrix.
     */
    @Overwrite(remap = false)
    public static void restoreProjectionMatrix() {
        assertOnRenderThread();
        projectionMatrix = savedProjectionMatrix;
        vertexSorting = savedVertexSorting;
        VRenderSystem.applyProjectionMatrix(projectionMatrix);
        VRenderSystem.calculateMVP();
    }

    /**
     * @author
     * @reason Keep Vulkan's model-view state aligned with vanilla RenderSystem so GUI immediate draws use the right transform.
     */
    @Overwrite(remap = false)
    public static void applyModelViewMatrix() {
        Matrix4f matrix4f = new Matrix4f(modelViewStack.last().pose());
        if (!isOnRenderThread()) {
            recordRenderCall(() -> {
                modelViewMatrix = matrix4f;
                VRenderSystem.applyModelViewMatrix(matrix4f);
                VRenderSystem.calculateMVP();
            });
        } else {
            modelViewMatrix = matrix4f;
            VRenderSystem.applyModelViewMatrix(matrix4f);
            VRenderSystem.calculateMVP();
        }
    }

    /**
     * @author
     * @reason Keep Vulkan's ColorModulator uniform aligned with vanilla RenderSystem for GUI/textured immediate draws.
     */
    @Overwrite(remap = false)
    public static void setShaderColor(float red, float green, float blue, float alpha) {
        if (!isOnRenderThread()) {
            recordRenderCall(() -> vulkanmod$setShaderColor(red, green, blue, alpha));
        } else {
            vulkanmod$setShaderColor(red, green, blue, alpha);
        }
    }

    /**
     * @author
     * @reason Keep entity/model diffuse-light uniforms synchronized with Minecraft 1.20.1's RenderSystem light state.
     */
    @Overwrite(remap = false)
    public static void setShaderLights(Vector3f light0, Vector3f light1) {
        assertOnRenderThread();
        vulkanmod$setShaderLights(light0, light1);
    }

    /**
     * @author
     * @reason Keep the non-thread-checking light update path synchronized with Vulkan uniforms.
     */
    @Overwrite(remap = false)
    public static void _setShaderLights(Vector3f light0, Vector3f light1) {
        vulkanmod$setShaderLights(light0, light1);
    }

    /**
     * @author
     * @reason Minecraft 1.20.1 GUI item lighting reaches this method through Lighting.setupForFlatItems().
     * The vanilla method updates GL light state; the Vulkan path must mirror the transformed vectors into
     * shaderLightDirections and the Vulkan UBO state used by bundled entity/item shaders.
     */
    @Overwrite(remap = false)
    public static void setupGuiFlatDiffuseLighting(Vector3f light0, Vector3f light1) {
        assertOnRenderThread();
        Matrix4f matrix = new Matrix4f()
                .scaling(1.0F, -1.0F, 1.0F)
                .rotateY(-0.3926991F)
                .rotateX(2.3561945F);
        vulkanmod$setupLevelDiffuseLighting(light0, light1, matrix);
    }

    /**
     * @author
     * @reason Mirror Minecraft 1.20.1's 3D GUI item diffuse-light transform into Vulkan shader state.
     */
    @Overwrite(remap = false)
    public static void setupGui3DDiffuseLighting(Vector3f light0, Vector3f light1) {
        assertOnRenderThread();
        Matrix4f matrix = new Matrix4f()
                .rotationYXZ(1.0821041F, 3.2375858F, 0.0F)
                .rotateYXZ(-0.3926991F, 2.3561945F, 0.0F);
        vulkanmod$setupLevelDiffuseLighting(light0, light1, matrix);
    }

    /**
     * @author
     * @reason Mirror Minecraft 1.20.1 level diffuse-light transforms into Vulkan shader state.
     */
    @Overwrite(remap = false)
    public static void setupLevelDiffuseLighting(Vector3f light0, Vector3f light1, Matrix4f matrix) {
        assertOnRenderThread();
        vulkanmod$setupLevelDiffuseLighting(light0, light1, matrix);
    }

    /**
     * @author
     * @reason Expose the synchronized shader color array expected by vanilla callers.
     */
    @Overwrite(remap = false)
    public static float[] getShaderColor() {
        assertOnRenderThread();
        return shaderColor;
    }

    /**
     * @author
     * @reason Keep bundled Vulkan shader FogColor uniforms synchronized with Minecraft 1.20.1 RenderSystem fog state.
     */
    @Overwrite(remap = false)
    public static void setShaderFogColor(float red, float green, float blue, float alpha) {
        assertOnRenderThread();
        vulkanmod$setShaderFogColor(red, green, blue, alpha);
    }

    /**
     * @author
     * @reason Keep the three-component fog color helper routed through the synchronized Vulkan path.
     */
    @Overwrite(remap = false)
    public static void setShaderFogColor(float red, float green, float blue) {
        setShaderFogColor(red, green, blue, 1.0F);
    }

    /**
     * @author
     * @reason Query Vulkan device limits directly instead of probing OpenGL state on a GLFW_NO_API window.
     */
    @Overwrite(remap = false)
    public static int maxSupportedTextureSize() {
        return VRenderSystem.maxSupportedTextureSize();
    }

    /**
     * @author
     * @reason Track shader texture slots explicitly on the Vulkan path instead of relying on GL-backed state.
     */
    @Overwrite(remap = false)
    public static void setShaderTexture(int slot, ResourceLocation location) {
        if (!isOnRenderThread()) {
            recordRenderCall(() -> vulkanmod$setShaderTexture(slot, location));
        } else {
            vulkanmod$setShaderTexture(slot, location);
        }
    }

    /**
     * @author
     * @reason Track shader texture slots explicitly on the Vulkan path instead of relying on GL-backed state.
     */
    @Overwrite(remap = false)
    public static void setShaderTexture(int slot, int textureId) {
        if (!isOnRenderThread()) {
            recordRenderCall(() -> vulkanmod$setShaderTexture(slot, textureId));
        } else {
            vulkanmod$setShaderTexture(slot, textureId);
        }
    }

    /**
     * @author
     * @reason Mirror Minecraft 1.20.1's direct shader-texture helper for vanilla callers that bypass the queued public method.
     */
    @Overwrite(remap = false)
    public static void _setShaderTexture(int slot, ResourceLocation location) {
        vulkanmod$setShaderTexture(slot, location);
    }

    /**
     * @author
     * @reason Mirror Minecraft 1.20.1's direct shader-texture helper for vanilla callers that bypass the queued public method.
     */
    @Overwrite(remap = false)
    public static void _setShaderTexture(int slot, int textureId) {
        vulkanmod$setShaderTexture(slot, textureId);
    }

    /**
     * @author
     * @reason Expose the Vulkan-tracked shader texture binding state.
     */
    @Overwrite(remap = false)
    public static int getShaderTexture(int slot) {
        assertOnRenderThread();
        return slot >= 0 && slot < vulkanmod$shaderTextures.length ? vulkanmod$shaderTextures[slot] : 0;
    }

    /**
     * @author
     * @reason Keep RenderSystem clear operations synchronized with Vulkan state tracking.
     */
    @Overwrite(remap = false)
    public static void clear(int mask, boolean getError) {
        assertOnRenderThread();
        VRenderSystem.clear(mask);
    }

    /**
     * @author
     * @reason Mirror RenderSystem clear-color updates into Vulkan so the active render pass does not inherit stale clear values.
     */
    @Overwrite(remap = false)
    public static void clearColor(float red, float green, float blue, float alpha) {
        assertOnRenderThread();
        VRenderSystem.setClearColor(red, green, blue, alpha);
    }

    /**
     * @author
     * @reason Mirror RenderSystem clear-depth updates into Vulkan.
     */
    @Overwrite(remap = false)
    public static void clearDepth(double depth) {
        assertOnRenderThread();
        VRenderSystem.clearDepth(depth);
    }

    /**
     * @author
     * @reason Keep RenderSystem color-mask state mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void colorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        assertOnRenderThread();
        VRenderSystem.colorMask(red, green, blue, alpha);
    }

    /**
     * @author
     * @reason Keep RenderSystem blend state mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void enableBlend() {
        assertOnRenderThread();
        VRenderSystem.enableBlend();
    }

    /**
     * @author
     * @reason Keep RenderSystem blend state mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void disableBlend() {
        assertOnRenderThread();
        VRenderSystem.disableBlend();
    }

    /**
     * @author
     * @reason Keep RenderSystem blend factors mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void blendFunc(int srcFactor, int dstFactor) {
        assertOnRenderThread();
        VRenderSystem.blendFunc(srcFactor, dstFactor);
    }

    /**
     * @author
     * @reason Keep RenderSystem blend factors mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void blendFuncSeparate(int srcFactorRGB, int dstFactorRGB, int srcFactorAlpha, int dstFactorAlpha) {
        assertOnRenderThread();
        VRenderSystem.blendFuncSeparate(srcFactorRGB, dstFactorRGB, srcFactorAlpha, dstFactorAlpha);
    }

    /**
     * @author
     * @reason Keep RenderSystem depth-test toggles mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void enableDepthTest() {
        assertOnRenderThread();
        VRenderSystem.enableDepthTest();
    }

    /**
     * @author
     * @reason Keep RenderSystem depth-test toggles mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void disableDepthTest() {
        assertOnRenderThread();
        VRenderSystem.disableDepthTest();
    }

    /**
     * @author
     * @reason Keep RenderSystem depth-mask state mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void depthMask(boolean mask) {
        assertOnRenderThread();
        VRenderSystem.depthMask(mask);
    }

    /**
     * @author
     * @reason Keep RenderSystem cull toggles mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void enableCull() {
        assertOnRenderThread();
        VRenderSystem.enableCull();
    }

    /**
     * @author
     * @reason Keep RenderSystem cull toggles mirrored into Vulkan.
     */
    @Overwrite(remap = false)
    public static void disableCull() {
        assertOnRenderThread();
        VRenderSystem.disableCull();
    }

    @Unique
    private static void vulkanmod$setShaderColor(float red, float green, float blue, float alpha) {
        shaderColor[0] = red;
        shaderColor[1] = green;
        shaderColor[2] = blue;
        shaderColor[3] = alpha;
        VRenderSystem.setShaderColor(red, green, blue, alpha);
    }

    @Unique
    private static void vulkanmod$setShaderLights(Vector3f light0, Vector3f light1) {
        shaderLightDirections[0] = light0;
        shaderLightDirections[1] = light1;
        VRenderSystem.setShaderLights(light0, light1);
    }

    @Unique
    private static void vulkanmod$setupLevelDiffuseLighting(Vector3f light0, Vector3f light1, Matrix4f matrix) {
        Vector4f transformed0 = matrix.transform(new Vector4f(light0, 1.0F));
        Vector4f transformed1 = matrix.transform(new Vector4f(light1, 1.0F));
        vulkanmod$setShaderLights(
                new Vector3f(transformed0.x(), transformed0.y(), transformed0.z()),
                new Vector3f(transformed1.x(), transformed1.y(), transformed1.z())
        );
    }

    @Unique
    private static void vulkanmod$setShaderFogColor(float red, float green, float blue, float alpha) {
        shaderFogColor[0] = red;
        shaderFogColor[1] = green;
        shaderFogColor[2] = blue;
        shaderFogColor[3] = alpha;
        VRenderSystem.setShaderFogColor(red, green, blue, alpha);
    }

    @Unique
    private static void vulkanmod$setShaderTexture(int slot, int textureId) {
        if (slot >= 0 && slot < vulkanmod$shaderTextures.length) {
            vulkanmod$shaderTextures[slot] = textureId;
            if (textureId == 0) {
                VTextureSelector.bindTexture(slot, null);
                return;
            }

            VkGlTexture texture = VkGlTexture.getTexture(textureId);
            VTextureSelector.bindTexture(slot, texture != null ? texture.getVulkanImage() : null);
        }
    }

    @Unique
    private static void vulkanmod$setShaderTexture(int slot, ResourceLocation location) {
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(location);
        vulkanmod$setShaderTexture(slot, texture.getId());
    }

}
