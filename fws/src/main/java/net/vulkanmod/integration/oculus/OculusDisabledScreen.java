package net.vulkanmod.integration.oculus;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public final class OculusDisabledScreen extends Screen {
    public static final String TITLE_KEY = "vulkanmod.oculus.title";
    private static final String DISABLED_KEY = "vulkanmod.oculus.disabled";

    private final Screen parent;

    public OculusDisabledScreen(Screen parent) {
        super(Component.translatable(TITLE_KEY));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> this.onClose())
                .bounds(this.width / 2 - 75, this.height - 34, 150, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 25, 0xFFFFFF);
        var message = this.font.split(Component.translatable(DISABLED_KEY), Math.min(320, this.width - 24));
        for (int line = 0; line < message.size(); line++) {
            graphics.drawCenteredString(this.font, message.get(line), this.width / 2,
                    this.height / 2 + line * this.font.lineHeight, 0xFFFFFF);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }
}
