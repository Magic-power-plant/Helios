package net.vulkanmod.internal.extension;

import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraft.util.profiling.ProfilerFiller;
import net.vulkanmod.render.RenderManager;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

/** Forge-only bridge kept outside the public API namespace. */
public final class ExtensionBootstrap {
    private static boolean worldRenderHookInstalled;
    private static boolean guiRenderHookInstalled;
    private static boolean modBusListenersInstalled;
    private static final AtomicLong frameNumber = new AtomicLong();
    private static final AtomicLong reloadGeneration = new AtomicLong();

    private ExtensionBootstrap() {
    }

    public static void initialize(Path configDirectory) {
        ExtensionManagerImpl.INSTANCE.initialize(configDirectory);
    }

    public static synchronized void registerModBusListeners(IEventBus modEventBus) {
        if (modBusListenersInstalled) {
            return;
        }
        modBusListenersInstalled = true;
        RenderManager.getInstance().addShutdownCallback(ExtensionBootstrap::shutdown);
        modEventBus.addListener(ExtensionBootstrap::onRegisterClientReloadListeners);
    }

    public static void shutdown() {
        ExtensionManagerImpl.INSTANCE.shutdown();
    }

    static synchronized void installWorldRenderHook() {
        if (worldRenderHookInstalled) {
            return;
        }
        worldRenderHookInstalled = true;
        MinecraftForge.EVENT_BUS.addListener(ExtensionBootstrap::onWorldRenderStage);
    }

    static synchronized void installRenderHooks() {
        installWorldRenderHook();
        if (guiRenderHookInstalled) {
            return;
        }
        guiRenderHookInstalled = true;
        MinecraftForge.EVENT_BUS.addListener(ExtensionBootstrap::onRenderGuiPre);
        MinecraftForge.EVENT_BUS.addListener(ExtensionBootstrap::onRenderGuiPost);
    }

    /** Fires the real VulkanMod world-image composition observation boundary. */
    public static void fireFinalComposite(long rendererFrame, float partialTick) {
        if (ExtensionManagerImpl.INSTANCE.hasRenderListeners()) {
            long currentFrame = frameNumber.get() == 0L ? frameNumber.incrementAndGet() : frameNumber.get();
            ExtensionManagerImpl.INSTANCE.fireRender(
                    ForgeRenderEventFactory.fromFinalComposite(currentFrame, partialTick));
        }
    }

    /** Invokes the safe addon overlay queue at a real GUI root boundary. */
    public static void fireOverlay(net.vulkanmod.api.overlay.OverlayStage stage,
                                   float partialTick, int mouseX, int mouseY) {
        net.vulkanmod.internal.overlay.OverlayManager.INSTANCE.fire(
                stage, partialTick, frameNumberForOverlay(), mouseX, mouseY);
    }

    private static void onWorldRenderStage(RenderLevelStageEvent event) {
        ExtensionManagerImpl.INSTANCE.fireWorldRender(ForgeWorldRenderContext.from(event));
        if (ExtensionManagerImpl.INSTANCE.hasRenderListeners()) {
            net.vulkanmod.api.render.RenderEvent renderEvent = ForgeRenderEventFactory.fromLevel(
                    event, frameNumberForLevel(event));
            if (renderEvent != null) {
                ExtensionManagerImpl.INSTANCE.fireRender(renderEvent);
            }
        }
    }

    private static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        if (ExtensionManagerImpl.INSTANCE.hasRenderListeners()) {
            ExtensionManagerImpl.INSTANCE.fireRender(ForgeRenderEventFactory.fromGui(
                    event, net.vulkanmod.api.render.RenderStage.BEFORE_UI, frameNumberForGui()));
        }
    }

    private static void onRenderGuiPost(RenderGuiEvent.Post event) {
        if (ExtensionManagerImpl.INSTANCE.hasRenderListeners()) {
            long currentFrame = frameNumber.get();
            ExtensionManagerImpl.INSTANCE.fireRender(ForgeRenderEventFactory.fromGui(
                    event, net.vulkanmod.api.render.RenderStage.AFTER_UI, currentFrame));
        }
    }

    private static long frameNumberForLevel(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            return frameNumber.incrementAndGet();
        }
        return frameNumber.get();
    }

    private static long frameNumberForGui() {
        long current = frameNumber.get();
        return current == 0L ? frameNumber.incrementAndGet() : current;
    }

    private static long frameNumberForOverlay() {
        net.vulkanmod.vulkan.Renderer renderer = net.vulkanmod.vulkan.Renderer.getInstance();
        if (renderer != null && renderer.getFrameSerial() > 0L) {
            return renderer.getFrameSerial();
        }
        return frameNumberForGui();
    }

    private static void onRegisterClientReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
                return null;
            }

            @Override
            protected void apply(Void ignored, ResourceManager resourceManager, ProfilerFiller profiler) {
                long generation = reloadGeneration.incrementAndGet();
                ExtensionManagerImpl.INSTANCE.fireResourceReload(
                        new net.vulkanmod.api.events.ResourceReloadEvent(generation));
            }

            @Override
            public String getName() {
                return "vulkanmod_extension_api";
            }
        });
    }
}
