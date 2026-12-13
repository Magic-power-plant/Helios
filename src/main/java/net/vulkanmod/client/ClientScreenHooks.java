package net.vulkanmod.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.vulkanmod.VulkanModForge;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.integration.oculus.OculusDisabledScreen;

@Mod.EventBusSubscriber(modid = VulkanModForge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientScreenHooks {
    private ClientScreenHooks() {
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Screen screen = event.getNewScreen();
        if (screen != null && screen.getClass().getName().equals("net.irisshaders.iris.gui.screen.ShaderPackScreen")
                && BackendSelection.isVulkan()) {
            event.setNewScreen(new OculusDisabledScreen(event.getCurrentScreen()));
        }
    }
}
