package net.vulkanmod.mixin.fix;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.Mth;
import net.minecraftforge.client.loading.ForgeLoadingOverlay;
import net.minecraftforge.fml.earlydisplay.DisplayWindow;
import net.minecraftforge.fml.loading.progress.ProgressMeter;
import net.vulkanmod.integration.forge.EarlyDisplayBridge;
import net.vulkanmod.integration.forge.EarlyDisplayBridge.SceneSnapshot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Under Vulkan the Minecraft window is created hidden and Forge's early window keeps drawing the loading screen on
 * its own GL context (see {@link EarlyDisplayBridge}), so startup looks the same as with OpenGL.
 * <p>
 * The ending follows {@code ForgeLoadingOverlay}: once loading is done the loading screen stays for one second
 * (the early window keeps showing it live), then its last frame is copied into a regular texture, the Vulkan
 * window is shown drawing that very frame over the title screen, and it fades out over one more second.
 */
@Mixin(value = ForgeLoadingOverlay.class, remap = false)
public abstract class ForgeLoadingOverlayM {
    @Unique private static final ResourceLocation VULKANMOD$SNAPSHOT = ResourceLocation.fromNamespaceAndPath("vulkanmod", "early_display_snapshot");
    /** Frames the Vulkan window draws (hidden, then shown) before the early window goes away, so no blank frame shows. */
    @Unique private static final int VULKANMOD$SHOW_AFTER_FRAMES = 2;
    @Unique private static final int VULKANMOD$RETIRE_AFTER_FRAMES = 4;

    @Shadow(remap = false) @Final private Minecraft minecraft;
    @Shadow(remap = false) @Final private DisplayWindow displayWindow;
    @Shadow(remap = false) @Final private ReloadInstance reload;
    @Shadow(remap = false) @Final private Consumer<Optional<Throwable>> onFinish;
    @Shadow(remap = false) @Final private ProgressMeter progress;
    @Shadow(remap = false) private long fadeOutStart;

    @Unique private boolean vulkanmod$captured;
    @Unique private SceneSnapshot vulkanmod$snapshot;
    @Unique private long vulkanmod$fadeStart = -1L;
    @Unique private int vulkanmod$framesDrawn;
    @Unique private boolean vulkanmod$retired;

    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/fml/earlydisplay/DisplayWindow;addMojangTexture(I)V", remap = false), remap = false)
    private void vulkanmod$addMojangLogoToEarlyContext(DisplayWindow window, int minecraftTextureId) {
        // Minecraft's texture id means nothing in the early window's own GL context under Vulkan.
        EarlyDisplayBridge.addMojangLogo(window, Minecraft.getInstance().getResourceManager());
    }

    @Inject(method = {"render", "m_88315_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void vulkanmod$renderWithoutEarlyDisplayGl(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (this.fadeOutStart == -1L && this.reload.isDone()) {
            // Loading just finished: Forge's own body runs this frame, so onFinish and the screen.init that lays
            // the initial screen out happen at their original call sites, where other mods hook them (FancyMenu
            // applies its menu layouts by wrapping that init). The early-window GL calls it makes are skipped by
            // the wrappers below; with fadeOutStart still -1 it draws nothing else Vulkan cannot.
            return;
        }
        ci.cancel();
        this.vulkanmod$render(guiGraphics, partialTick);
    }

    // The original body only runs on the frame loading finishes (see above). These calls draw Forge's early window
    // with raw GL on the render thread, which has no GL context under Vulkan; the early window keeps showing the
    // loading screen itself (EarlyDisplayBridge) until vulkanmod$render takes over.

    @WrapOperation(method = {"render", "m_88315_"}, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;_clear(IZ)V"))
    private void vulkanmod$skipEarlyClear(int mask, boolean checkError, Operation<Void> original) {
    }

    @WrapOperation(method = {"render", "m_88315_"}, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraftforge/fml/earlydisplay/DisplayWindow;render(I)V"))
    private void vulkanmod$skipEarlyWindowRender(DisplayWindow window, int alpha, Operation<Void> original) {
    }

    @WrapOperation(method = {"render", "m_88315_"}, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;glActiveTexture(I)V"))
    private void vulkanmod$skipEarlyActiveTexture(int texture, Operation<Void> original) {
        // Unlike the underscore GlStateManager calls, this one goes straight to GL13 and is not routed to Vulkan.
    }

    @WrapOperation(method = {"render", "m_88315_"}, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lorg/lwjgl/opengl/GL30C;glViewport(IIII)V"))
    private void vulkanmod$skipEarlyViewport(int x, int y, int width, int height, Operation<Void> original) {
    }

    @WrapOperation(method = {"render", "m_88315_"}, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lorg/lwjgl/opengl/GL30C;glTexParameterIi(III)V"))
    private void vulkanmod$skipEarlyTexParameter(int target, int pname, int param, Operation<Void> original) {
    }

    @WrapOperation(method = {"render", "m_88315_"}, remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lcom/mojang/blaze3d/vertex/BufferUploader;drawWithShader(Lcom/mojang/blaze3d/vertex/BufferBuilder$RenderedBuffer;)V"))
    private void vulkanmod$skipEarlyFramebufferDraw(BufferBuilder.RenderedBuffer buffer, Operation<Void> original) {
        buffer.release();
    }

    @Unique
    private void vulkanmod$render(GuiGraphics guiGraphics, float partialTick) {
        // Feeds the "Minecraft Progress" bar drawn by the early window.
        this.progress.setAbsolute(Mth.clamp((int)(this.reload.getActualProgress() * 100.0F), 0, 100));

        if (this.fadeOutStart == -1L) {
            return;
        }

        float timer = (Util.getMillis() - this.fadeOutStart) / 1000.0F;
        if (timer < 1.0F) {
            return; // Forge's hold: the early window still shows the finished loading screen.
        }

        if (!this.vulkanmod$captured) {
            this.vulkanmod$captured = true;
            this.vulkanmod$captureSnapshot();
            this.vulkanmod$fadeStart = Util.getMillis();
        }

        // Fade measured from the first Vulkan frame, so the whole second of fading is actually seen.
        float fade = 1.0F - Mth.clamp((Util.getMillis() - this.vulkanmod$fadeStart) / 1000.0F, 0.0F, 1.0F);
        if (this.minecraft.screen != null) {
            this.minecraft.screen.render(guiGraphics, 0, 0, partialTick);
        }
        if (this.vulkanmod$snapshot != null) {
            this.vulkanmod$drawSnapshot(guiGraphics, fade);
        }

        this.vulkanmod$framesDrawn++;
        if (this.vulkanmod$framesDrawn == VULKANMOD$SHOW_AFTER_FRAMES) {
            EarlyDisplayBridge.showMinecraftWindow(this.minecraft.getWindow().getWindow(), this.displayWindow);
        }
        if (this.vulkanmod$framesDrawn >= VULKANMOD$RETIRE_AFTER_FRAMES && !this.vulkanmod$retired) {
            this.vulkanmod$retired = true;
            EarlyDisplayBridge.retire(this.displayWindow);
        }

        if (fade <= 0.0F && this.vulkanmod$retired) {
            this.minecraft.setOverlay(null);
            if (this.vulkanmod$snapshot != null) {
                this.minecraft.getTextureManager().release(VULKANMOD$SNAPSHOT);
                this.vulkanmod$snapshot = null;
            }
        }
    }

    @Unique
    private void vulkanmod$captureSnapshot() {
        SceneSnapshot snapshot = EarlyDisplayBridge.captureScene(this.displayWindow);
        if (snapshot == null) {
            return;
        }
        this.minecraft.getTextureManager().register(VULKANMOD$SNAPSHOT, new DynamicTexture(snapshot.image()));
        this.vulkanmod$snapshot = snapshot;
    }

    /** Same placement as Forge's {@code EarlyFramebuffer.draw}, in framebuffer pixels; background around it. */
    @Unique
    private void vulkanmod$drawSnapshot(GuiGraphics guiGraphics, float fade) {
        if (fade <= 0.0F) {
            return;
        }
        SceneSnapshot s = this.vulkanmod$snapshot;
        int fbWidth = this.minecraft.getWindow().getWidth();
        int fbHeight = this.minecraft.getWindow().getHeight();
        float scale = s.sceneScale() * Math.min((float)fbWidth / s.sceneWidth(), (float)fbHeight / s.sceneHeight()) / 2.0F;
        int left = Mth.clamp((int)(fbWidth * 0.5F - scale * s.sceneWidth()), 0, fbWidth);
        int top = Mth.clamp((int)(fbHeight * 0.5F - scale * s.sceneHeight()), 0, fbHeight);
        int right = Mth.clamp((int)(fbWidth * 0.5F + scale * s.sceneWidth()), 0, fbWidth);
        int bottom = Mth.clamp((int)(fbHeight * 0.5F + scale * s.sceneHeight()), 0, fbHeight);
        int texWidth = s.sceneWidth() * s.sceneScale();
        int texHeight = s.sceneHeight() * s.sceneScale();
        int background = ((int)(fade * 255.0F) << 24) | (s.backgroundArgb() & 0xFFFFFF);

        float guiScale = (float)this.minecraft.getWindow().getGuiScale();
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0.0F, 0.0F, 1000.0F);
        guiGraphics.pose().scale(1.0F / guiScale, 1.0F / guiScale, 1.0F);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        guiGraphics.fill(0, 0, fbWidth, top, background);
        guiGraphics.fill(0, bottom, fbWidth, fbHeight, background);
        guiGraphics.fill(0, top, left, bottom, background);
        guiGraphics.fill(right, top, fbWidth, bottom, background);
        guiGraphics.setColor(1.0F, 1.0F, 1.0F, fade);
        guiGraphics.blit(VULKANMOD$SNAPSHOT, left, top, right - left, bottom - top, 0.0F, 0.0F, texWidth, texHeight, texWidth, texHeight);
        guiGraphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        guiGraphics.flush();
        guiGraphics.pose().popPose();
    }
}
