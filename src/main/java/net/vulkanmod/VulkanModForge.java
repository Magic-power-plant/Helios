package net.vulkanmod;

import net.vulkanmod.backend.BackendFallbackNotice;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.gpu.GpuDevice;
import org.apache.logging.log4j.LogManager;

import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.vulkanmod.client.gui.ExampleContainerScreen;
import net.vulkanmod.internal.extension.ExtensionBootstrap;
import net.vulkanmod.registry.VulkanModMenus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod(VulkanModForge.MOD_ID)
public class VulkanModForge {
    public static final String MOD_ID = "vulkanmod";

    @SuppressWarnings("removal")
    public VulkanModForge() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        // Registered in both backends so registry contents stay identical regardless of the selection.
        VulkanModMenus.REGISTRY.register(modEventBus);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            modEventBus.addListener(GpuDevice::registerShaderReloadListener);
            // Either backend: with Embeddium installed, its video settings screen carries VulkanMod's pages.
            net.vulkanmod.integration.embeddium.EmbeddiumCompat.registerOptionPages();
            modEventBus.addListener((net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) ->
                    event.enqueueWork(net.vulkanmod.integration.embeddium.EmbeddiumCompat::onClientSetup));
        });
        if (BackendSelection.isOpenGl()) {
            LogManager.getLogger("Helios").info("OpenGL backend selected: Helios renderer is disabled for this session");
            // The VulkanMod settings screen stays available (common mixin config) so the backend can be switched
            // back; it reads and writes the shared settings file.
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                Initializer.ensureEarlyConfig(FMLPaths.CONFIGDIR.get(), modVersion());
                BackendFallbackNotice.register();
            });
            return;
        }
        ExtensionBootstrap.registerModBusListeners(modEventBus);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            Initializer.ensureEarlyConfig(
                    FMLPaths.CONFIGDIR.get(),
                    modVersion()
            );
            modEventBus.addListener(this::onClientSetup);
            net.vulkanmod.integration.opengl.GlRedirectSummary.register();
        });
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            Initializer.initClient(
                    FMLPaths.CONFIGDIR.get(),
                    modVersion()
            );
            ExtensionBootstrap.initialize(FMLPaths.CONFIGDIR.get());
            MenuScreens.register(VulkanModMenus.EXAMPLE_MENU.get(), new MenuScreens.ScreenConstructor<net.vulkanmod.inventory.ExampleMenu, ExampleContainerScreen>() {
                @Override
                public ExampleContainerScreen create(net.vulkanmod.inventory.ExampleMenu menu, Inventory inventory, Component title) {
                    return new ExampleContainerScreen(menu, inventory, title);
                }
            });
        });
    }

    private static String modVersion() {
        return ModList.get().getModContainerById(MOD_ID)
                .map(container -> container.getModInfo().getVersion().toString())
                .orElse("unknown");
    }
}
