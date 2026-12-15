package net.vulkanmod.mixin.screen;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.vulkanmod.config.SharedRenderSettings;
import net.vulkanmod.config.gui.VOptionScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Supplier;

@Mixin(OptionsScreen.class)
public class OptionsScreenM extends Screen {

    @Shadow @Final private static Component VIDEO;

    protected OptionsScreenM(Component title) {
        super(title);
    }

    @Inject(method = "openScreenButton", at = @At("HEAD"), cancellable = true)
    private void injectVideoOptionScreen(Component message, Supplier<Screen> supplier, CallbackInfoReturnable<Button> cir) {
        // The fws jar replaces this entry only after its Embeddium option pages have been registered.
        if (VIDEO.equals(message) && !SharedRenderSettings.hasProvider()) {
            cir.setReturnValue(Button.builder(message, button -> this.minecraft.setScreen(new VOptionScreen(VIDEO, this)))
                    .width(150)
                    .build());
        }
    }
}
