package net.vulkanmod.baseline;

import net.minecraft.client.Minecraft;
import net.vulkanmod.api.VulkanModAPI;
import net.vulkanmod.api.events.EventSubscription;
import net.vulkanmod.api.extension.ExtensionMetadata;
import net.vulkanmod.api.gpu.GpuImageDescriptor;
import net.vulkanmod.api.gpu.GpuImageUsage;
import net.vulkanmod.api.gpu.GpuResourceException;
import net.vulkanmod.api.gpu.GpuResourceFailure;
import net.vulkanmod.api.gpu.ManagedGpuImage;
import net.vulkanmod.api.overlay.OverlayBatch;
import net.vulkanmod.api.overlay.OverlayBatchDescriptor;
import net.vulkanmod.api.overlay.OverlayDrawList;
import net.vulkanmod.api.overlay.OverlayInstanceLayout;
import net.vulkanmod.api.overlay.OverlayRenderAccess;
import net.vulkanmod.api.overlay.OverlayStage;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.util.ScreenshotUtil;
import org.lwjgl.glfw.GLFW;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Runs after sampling. Two intentional addon failures must not leak into the next callback. */
final class OverlayLifecycle implements AutoCloseable {
    private final List<EventSubscription> layers = new ArrayList<>();
    private OverlayRenderAccess access;
    private OverlayRenderAccess failed;
    private ManagedGpuImage texture;
    private OverlayBatch batch;
    private OverlayDrawList expired;
    private boolean rejectedOwner;
    private boolean rejectedWorker;
    private boolean leaked;
    private boolean throwOnce = true;
    private CompletableFuture<Void> reload;
    private int frames;

    OverlayLifecycle() {
        VulkanModAPI.register(ExtensionMetadata.of("trial_failed", "Trial failed", "1", "1.9.0"), context -> {
            failed = context.overlays();
            failed.registerLayer(OverlayStage.HUD, (frame, draws) -> leaked = true);
            throw new IllegalStateException("Expected initialization failure in overlay lifecycle test");
        });
        VulkanModAPI.register(ExtensionMetadata.of("trial_hud", "Trial HUD", "1", "1.9.0"), context -> {
            access = context.overlays();
            texture = context.gpuResources().createImage(GpuImageDescriptor.rgba8(1, 1, GpuImageUsage.SAMPLED));
            texture.upload(ByteBuffer.allocateDirect(4).putInt(-1).flip());
            batch = access.createBatch(new OverlayBatchDescriptor(texture, 1, "trial"));
            ByteBuffer data = ByteBuffer.allocateDirect(OverlayInstanceLayout.STRIDE_BYTES).order(ByteOrder.nativeOrder());
            data.putFloat(16).putFloat(16).putFloat(52).putFloat(32);
            data.putFloat(0).putFloat(0).putFloat(1).putFloat(1);
            data.putFloat(1).putFloat(0).putFloat(1).putFloat(1);
            data.putFloat(0).putFloat(0).putFloat(0).putFloat(0).flip();
            CompletableFuture.runAsync(() -> batch.updateInstances(data, 1)).join();
            layers.add(access.registerLayer(OverlayStage.HUD, (frame, draws) -> {
                if (throwOnce && access.metrics().drawCalls() > 0) {
                    throwOnce = false;
                    draws.draw(batch, 1);
                    throw new IllegalStateException("Expected callback failure in overlay lifecycle test");
                }
            }));
            layers.add(access.registerLayer(OverlayStage.HUD, (frame, draws) -> {
                if (expired == null) {
                    rejectedWorker = CompletableFuture.supplyAsync(() -> rejectsDraw(draws)).join();
                    expired = draws;
                }
                draws.draw(batch, 1);
            }));
        });
        VulkanModAPI.register(ExtensionMetadata.of("trial_peer", "Trial peer", "1", "1.9.0"), context ->
                layers.add(context.overlays().registerLayer(OverlayStage.HUD, (frame, draws) -> {
                    if (rejectedOwner) return;
                    try {
                        draws.draw(batch, 1);
                    } catch (IllegalArgumentException expected) {
                        rejectedOwner = true;
                    }
                })));
        if (batch == null || failed.isAvailable() || !access.isAvailable()) throw new IllegalStateException("Invalid owner lifecycle");
        try {
            failed.registerLayer(OverlayStage.HUD, (frame, draws) -> leaked = true);
            throw new IllegalStateException("Failed extension retained access");
        } catch (GpuResourceException expected) {
            if (expected.failure() != GpuResourceFailure.SHUTDOWN) throw expected;
        }
    }

    private boolean rejectsDraw(OverlayDrawList list) {
        try {
            list.draw(batch, 1);
            return false;
        } catch (IllegalStateException expected) {
            return true;
        }
    }

    boolean tick(Minecraft mc, Path root) throws Exception {
        if (reload != null) {
            if (!reload.isDone()) return false;
            reload.join();
            reload = null;
        }
        long window = mc.getWindow().getWindow();
        if (leaked || access.metrics().drawCalls() > 1) throw new IllegalStateException("Failed layer leaked commands");
        switch (++frames) {
            case 60 -> {
                checkpoint(mc, root, "hud", 960, 540);
                GLFW.glfwSetWindowSize(window, 1040, 600);
            }
            case 120 -> {
                checkpoint(mc, root, "resized", 1040, 600);
                GLFW.glfwSetWindowSize(window, 960, 540);
            }
            case 180 -> reload = mc.reloadResourcePacks();
            case 240 -> {
                checkpoint(mc, root, "reloaded", 960, 540);
                return true;
            }
        }
        return false;
    }

    private void checkpoint(Minecraft mc, Path root, String name, int width, int height) throws Exception {
        if (throwOnce || !rejectedWorker || !rejectedOwner || !rejectsDraw(expired) || access.metrics().drawCalls() != 1
                || mc.getWindow().getWidth() != width || mc.getWindow().getHeight() != height) {
            throw new IllegalStateException("Overlay checkpoint failed at " + name + ": " + access.metrics());
        }
        try (var image = ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())) {
            image.writeToFile(root.resolve(name + ".png"));
            if ((image.getPixelRGBA(48, 48) & 0xffffff) != 0xff00ff) {
                throw new IllegalStateException("Missing overlay pixels at " + name);
            }
        }
    }

    @Override public void close() {
        layers.forEach(EventSubscription::close);
        CompletableFuture.runAsync(batch::close).join();
        texture.close();
    }
}
