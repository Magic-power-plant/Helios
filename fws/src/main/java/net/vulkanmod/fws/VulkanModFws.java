package net.vulkanmod.fws;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.vulkanmod.config.SharedRenderSettings;
import net.vulkanmod.integration.CompatModDetection;
import net.vulkanmod.integration.embeddium.EmbeddiumCompat;
import net.vulkanmod.integration.avaritia.AvaritiaModelCache;
import net.vulkanmod.integration.flywheel.FlywheelIntegration;
import net.vulkanmod.integration.modernui.ModernUiIntegration;
import net.vulkanmod.integration.oculus.OculusDisabledScreen;
import net.vulkanmod.integration.runtime.CompatibilityScreens;
import net.vulkanmod.integration.runtime.OptionalIntegrations;
import net.vulkanmod.integration.sdmcore.SdmIntegration;

@Mod(VulkanModFws.MOD_ID)
public final class VulkanModFws {
    public static final String MOD_ID = "vulkanmod_fws";

    public VulkanModFws() {
        var modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            if (CompatModDetection.isModLoaded("embeddium")) {
                SharedRenderSettings.registerProvider(new EmbeddiumSettingsProvider());
                EmbeddiumCompat.registerOptionPages();
                modEventBus.addListener(EventPriority.NORMAL, false, FMLClientSetupEvent.class,
                        event -> event.enqueueWork(EmbeddiumCompat::onClientSetup));
            }
            if (CompatModDetection.isModLoaded("oculus")) {
                CompatibilityScreens.register("oculus", OculusDisabledScreen::new);
            }
            if (CompatModDetection.isModLoaded("modernui")) {
                OptionalIntegrations.register(new ModernUiIntegration.Factory());
            }
            if (CompatModDetection.isModLoaded("sdmcore")) {
                OptionalIntegrations.register(new SdmIntegration.Factory());
            }
            if (CompatModDetection.isModLoaded("flywheel")) {
                OptionalIntegrations.register(new FlywheelIntegration.Factory());
            }
            if (CompatModDetection.isModLoaded("avaritia")) {
                modEventBus.addListener(EventPriority.NORMAL, false, RegisterClientReloadListenersEvent.class,
                        event -> event.registerReloadListener((ResourceManagerReloadListener) resourceManager ->
                                AvaritiaModelCache.clear()));
            }
        });
    }

    private static final class EmbeddiumSettingsProvider implements SharedRenderSettings.Provider {
        @Override
        public boolean active() {
            return CompatModDetection.isModLoaded("embeddium");
        }

        @Override
        public int builderThreads(int fallback) {
            return EmbeddiumCompat.sharedBuilderThreads(fallback);
        }

        @Override
        public boolean backFaceCulling(boolean fallback) {
            return EmbeddiumCompat.sharedBackFaceCulling(fallback);
        }

        @Override
        public boolean entityCulling(boolean fallback) {
            return EmbeddiumCompat.sharedEntityCulling(fallback);
        }

        @Override
        public int frameQueue(int fallback) {
            return EmbeddiumCompat.sharedFrameQueue(fallback);
        }
    }
}
