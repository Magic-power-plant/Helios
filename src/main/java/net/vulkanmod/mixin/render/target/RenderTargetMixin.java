package net.vulkanmod.mixin.render.target;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.render.TargetGpuRouting;
import net.vulkanmod.render.engine.VkGpuTexture;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.pass.MainPass;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.util.DrawUtil;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static org.lwjgl.vulkan.VK10.VK_IMAGE_USAGE_TRANSFER_DST_BIT;
import static org.lwjgl.vulkan.VK10.VK_IMAGE_USAGE_TRANSFER_SRC_BIT;

@Mixin(RenderTarget.class)
public abstract class RenderTargetMixin implements net.vulkanmod.interfaces.RenderTargetClearAccess,
        net.vulkanmod.interfaces.PrimaryMainTarget {
    @Shadow public int width;
    @Shadow public int height;
    @Shadow public int viewWidth;
    @Shadow public int viewHeight;
    @Shadow public int frameBufferId;
    @Shadow public int colorTextureId;
    @Shadow public int depthBufferId;
    @Shadow public int filterMode;
    @Shadow @Final public boolean useDepth;
    @Shadow @Final private float[] clearChannels;
    @Shadow public abstract void setFilterMode(int mode);
    @Unique private TargetGpuRouting.Storage vulkanmod$storage;
    /** Set only on the MainTarget Minecraft owns (see MainTargetMixin); mod-made MainTargets stay offscreen. */
    @Unique private boolean vulkanmod$primaryMain;

    @Override
    public boolean vulkanmod$isPrimaryMain() {
        return this.vulkanmod$primaryMain;
    }

    @Override
    public void vulkanmod$markPrimaryMain() {
        this.vulkanmod$primaryMain = true;
    }

    @Override
    public int vulkanmod$getClearArgb() {
        return net.vulkanmod.render.TargetGpuRouting.argb(this.clearChannels);
    }

    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "createBuffers(IIZ)V")
    private void vulkanmod$scopeTargetAllocation(int width, int height, boolean onMac,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        if (this.vulkanmod$primaryMain) {
            original.call(width, height, onMac);
            return;
        }
        net.vulkanmod.integration.render.RenderTargetAllocationScope.enter();
        try {
            original.call(width, height, onMac);
            // A private MainTarget is sampled using vanilla GL UVs (v=0 at the bottom).
            if ((Object) this instanceof com.mojang.blaze3d.pipeline.MainTarget) {
                VkGlFramebuffer target = VkGlFramebuffer.getFramebuffer(this.frameBufferId);
                if (target != null) target.useGlRows();
            }
        } finally {
            net.vulkanmod.integration.render.RenderTargetAllocationScope.exit();
        }
    }

    @Inject(method = "createBuffers", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$createBuffers(int width, int height, boolean onMac, CallbackInfo ci) {
        if (!this.vulkanmod$primaryMain) {
            if (this.vulkanmod$storage != null) this.vulkanmod$destroyStorage();
            if (TargetGpuRouting.ENABLED && !((RenderTarget) (Object) this).isStencilEnabled()) {
                TargetGpuRouting.Storage storage = TargetGpuRouting.createStorage(width, height, this.useDepth);
                if (storage != null) {
                    this.vulkanmod$storage = storage;
                    this.width = this.viewWidth = width;
                    this.height = this.viewHeight = height;
                    this.frameBufferId = storage.framebufferId();
                    this.colorTextureId = storage.colorId();
                    this.depthBufferId = storage.depthId();
                    boolean complete = false;
                    try {
                        this.setFilterMode(GL11.GL_NEAREST);
                        this.clear(onMac);
                        this.unbindRead();
                        complete = true;
                    } finally {
                        if (!complete) this.vulkanmod$destroyStorage();
                    }
                    ci.cancel();
                }
            }
            return;
        }

        RenderSystem.assertOnRenderThreadOrInit();
        this.width = width;
        this.height = height;
        this.viewWidth = width;
        this.viewHeight = height;
        this.filterMode = GL11.GL_NEAREST;
        // The swapchain target is the GL default framebuffer: mods that bind its frameBufferId
        // (glBindFramebuffer(GL_FRAMEBUFFER, main.frameBufferId)) land on the main pass.
        this.frameBufferId = 0;
        this.colorTextureId = -1;
        this.depthBufferId = -1;
        ci.cancel();
    }

    @Inject(method = "destroyBuffers", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$destroyBuffers(CallbackInfo ci) {
        if (this.vulkanmod$storage != null) {
            this.vulkanmod$destroyStorage();
            ci.cancel();
            return;
        }
        if (!this.vulkanmod$primaryMain) {
            return;
        }

        RenderSystem.assertOnRenderThreadOrInit();
        this.frameBufferId = -1;
        this.colorTextureId = -1;
        this.depthBufferId = -1;
        ci.cancel();
    }

    @Unique
    private void vulkanmod$destroyStorage() {
        TargetGpuRouting.Storage storage = this.vulkanmod$storage;
        this.vulkanmod$storage = null;
        this.frameBufferId = this.colorTextureId = this.depthBufferId = -1;
        storage.close();
    }

    /**
     * @author
     * @reason Transition offscreen targets into a shader-readable layout before post/gui sampling.
     */
    @Overwrite
    public void bindRead() {
        RenderSystem.assertOnRenderThread();

        if (this.vulkanmod$primaryMain) {
            Renderer.getInstance().getMainPass().bindAsTexture();
            return;
        }

        VkGlTexture.bindTexture(this.colorTextureId);
        VkGlTexture texture = VkGlTexture.getTexture(this.colorTextureId);
        if (texture != null && texture.getVulkanImage() != null) {
            texture.getVulkanImage().readOnlyLayout();
        }
    }

    /**
     * @author
     * @reason Clear the sampled texture binding after post/gui reads.
     */
    @Overwrite
    public void unbindRead() {
        RenderSystem.assertOnRenderThreadOrInit();
        VkGlTexture.bindTexture(0);
    }

    /**
     * @author
     * @reason 1.20.1 copies depth from MainTarget into transparency/post targets through GL framebuffer ids.
     * The Vulkan MainTarget has no stable GL framebuffer id, so copy the backing Vulkan depth images directly.
     */
    @Overwrite
    public void copyDepthFrom(RenderTarget renderTarget) {
        RenderSystem.assertOnRenderThreadOrInit();

        if (net.vulkanmod.render.TargetGpuRouting.copyDepth(renderTarget.getDepthTextureId(), this.depthBufferId,
                renderTarget.width, renderTarget.height, net.vulkanmod.interfaces.PrimaryMainTarget.isPrimary(renderTarget))) {
            return;
        }

        VkGlTexture srcTexture = VkGlTexture.getTexture(renderTarget.getDepthTextureId());
        VkGlTexture dstTexture = VkGlTexture.getTexture(this.depthBufferId);
        if (srcTexture == null || dstTexture == null ||
            srcTexture.getVulkanImage() == null || dstTexture.getVulkanImage() == null) {
            return;
        }

        var source = srcTexture.getVulkanImage();
        var destination = dstTexture.getVulkanImage();
        if (TargetGpuRouting.ENABLED && (source == destination || source.format != destination.format
                || (source.usage & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) == 0
                || (destination.usage & VK_IMAGE_USAGE_TRANSFER_DST_BIT) == 0)) {
            return;
        }

        int width = Math.min(Math.min(renderTarget.width, this.width), Math.min(source.width, destination.width));
        int height = Math.min(Math.min(renderTarget.height, this.height), Math.min(source.height, destination.height));
        if (source == destination || width <= 0 || height <= 0) return;
        if (!ImageUtil.tryCopyDepthInFrame(source, destination, width, height)) {
            ImageUtil.copyImage(source, destination, 0, 0, 0, 0, 0, width, height);
        }
    }

    /**
     * @author
     * @reason Route default-framebuffer writes back into the Vulkan main pass and let offscreen targets bind their
     * own Vulkan-backed framebuffers normally so vanilla GUI/post-processing passes keep their expected render target.
     */
    @Overwrite
    public void bindWrite(boolean setViewport) {
        RenderSystem.assertOnRenderThreadOrInit();

        if (this.vulkanmod$primaryMain) {
            if (Renderer.getInstance().isRecreatingSwapChain()) {
                if (setViewport) {
                    GlStateManager._viewport(0, 0, this.viewWidth, this.viewHeight);
                }
                return;
            }

            if (!Renderer.isRecording()) {
                Renderer.getInstance().beginFrameOnDemand();
            }
            Renderer.getInstance().getMainPass().rebindMainTarget();
            Renderer.resetViewport();
            Renderer.resetScissor();
        } else {
            // beginFrame may recreate the swapchain and resize this post target recursively.
            // Resolve frameBufferId only after that lifecycle work has finished.
            if (!Renderer.isRecording() && !Renderer.getInstance().isRecreatingSwapChain()) {
                Renderer.getInstance().beginFrameOnDemand();
            }
            VkGlFramebuffer.bindFramebuffer(GL30.GL_FRAMEBUFFER, this.frameBufferId);
        }

        if (setViewport) {
            GlStateManager._viewport(0, 0, this.viewWidth, this.viewHeight);
        }
    }

    /**
     * @author
     * @reason Unbinding an offscreen target should restore the Vulkan main pass rather than relying on GL default framebuffer semantics.
     */
    @Overwrite
    public void unbindWrite() {
        RenderSystem.assertOnRenderThreadOrInit();

        if (this.vulkanmod$primaryMain) {
            return;
        }

        VkGlFramebuffer.bindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
    }

    /**
     * @author
     * @reason Preserve vanilla RenderTarget clearing semantics for offscreen GUI/post targets while still avoiding
     * the main-target clear path that conflicts with the swapchain load-op handling.
     */
    @Overwrite
    public void clear(boolean getError) {
        RenderSystem.assertOnRenderThreadOrInit();

        if (this.vulkanmod$primaryMain) {
            // The swapchain main pass already starts with clear load ops. Letting vanilla's
            // MainTarget.clear() run through bindWrite() rebinds the auxiliary LOAD render pass
            // too early, which leaves startup GUI rendering on the wrong path.
            return;
        }

        if (net.vulkanmod.render.TargetGpuRouting.clear(this.colorTextureId, this.useDepth ? this.depthBufferId : 0,
                this.clearChannels)) {
            // Same leftovers as the GL route. The viewport must be set while this target is bound: Vulkan picks
            // its Y orientation from the bound framebuffer, and later bindWrite(false) calls keep it.
            this.bindWrite(true);
            this.unbindWrite();
            return;
        }

        // An untouched outline target is often cleared to the same value every frame. Keep the
        // clear state and final viewport, but avoid interrupting the swapchain pass in that case.
        VkGlFramebuffer target = this.useDepth && !TargetGpuRouting.ENABLED
                ? VkGlFramebuffer.getFramebuffer(this.frameBufferId) : null;
        boolean reuse = target != null && target.canReuseTargetClear(this.clearChannels);
        if (!reuse) this.bindWrite(true);
        GlStateManager._clearColor(this.clearChannels[0], this.clearChannels[1], this.clearChannels[2], this.clearChannels[3]);

        int mask = GL11.GL_COLOR_BUFFER_BIT;
        if (this.useDepth) {
            GlStateManager._clearDepth(1.0D);
            mask |= GL11.GL_DEPTH_BUFFER_BIT;
        }

        if (reuse) {
            Renderer.resetViewport();
            Renderer.getInstance().getMainPass().rebindMainTarget();
            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.TARGET_CLEARS_REUSED);
            return;
        }

        long previousSerial = target == null ? 0 : target.fullClearSerial();
        GlStateManager._clear(mask, getError);
        this.unbindWrite();
        if (target != null) target.rememberTargetClear(previousSerial, this.clearChannels);
    }

    /**
     * @author
     * @reason Backport RenderTarget blitting to Vulkan by sampling the target texture into the main pass.
     */
    @Overwrite
    public void blitToScreen(int width, int height) {
        this.blitToScreen(width, height, true);
    }

    /**
     * @author
     * @reason Backport RenderTarget blitting to Vulkan by sampling the target texture into the main pass.
     */
    @Overwrite
    public void blitToScreen(int width, int height, boolean disableBlend) {
        RenderSystem.assertOnRenderThread();

        if (this.vulkanmod$primaryMain || this.colorTextureId == 0) {
            return;
        }

        if (TargetGpuRouting.blitToScreen(this.colorTextureId, width, height, disableBlend)) {
            return;
        }

        Renderer.getInstance().getMainPass().rebindMainTarget();
        Renderer.resetViewport();
        Renderer.resetScissor();

        GlStateManager._viewport(0, 0, width, height);
        GlStateManager._colorMask(true, true, true, false);
        GlStateManager._disableDepthTest();
        GlStateManager._depthMask(false);

        if (disableBlend) {
            GlStateManager._disableBlend();
        } else {
            GlStateManager._enableBlend();
            GlStateManager._blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }

        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(this.colorTextureId);
        DrawUtil.blitTargetToScreen();

        GlStateManager._colorMask(true, true, true, true);
        GlStateManager._depthMask(true);
        GlStateManager._enableDepthTest();
        GlStateManager._disableBlend();
    }

    /**
     * @author
     * @reason MainTarget color attachment ids must follow the active Vulkan swapchain image on 1.20.1 as well.
     */
    @Overwrite
    public int getColorTextureId() {
        if (this.vulkanmod$primaryMain) {
            MainPass mainPass = Renderer.getInstance().getMainPass();
            int stable = mainPass.stableColorTextureId();
            if (stable > 0) return stable;
            var attachment = mainPass.getColorAttachment();
            if (attachment instanceof VkGpuTexture vkGpuTexture) {
                return vkGpuTexture.glId();
            }
        }

        return this.colorTextureId;
    }

    /**
     * @author
     * @reason MainTarget depth attachment ids must follow the Vulkan main pass instead of stale GL-created textures.
     */
    @Overwrite
    public int getDepthTextureId() {
        if (this.vulkanmod$primaryMain) {
            MainPass mainPass = Renderer.getInstance().getMainPass();
            var attachment = mainPass.getDepthAttachment();
            if (attachment instanceof VkGpuTexture vkGpuTexture) {
                return vkGpuTexture.glId();
            }
        }

        return this.depthBufferId;
    }
}
