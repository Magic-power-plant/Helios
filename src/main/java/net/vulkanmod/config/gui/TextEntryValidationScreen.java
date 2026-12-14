package net.vulkanmod.config.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class TextEntryValidationScreen extends Screen {
    private static final Component TITLE = Component.literal("Helios Text Entry Validation");
    private static final Component PREVIEW_LABEL = Component.literal("Preview");
    private static final Component HELP_TEXT = Component.literal("Type here to validate EditBox focus, caret, selection, and text rendering.");
    private static final Component DONE_TEXT = Component.literal("Done");

    private final Screen parent;
    private EditBox input;

    public TextEntryValidationScreen(Screen parent) {
        super(TITLE);
        this.parent = parent;
    }

    @Override
    protected void init() {
        int boxWidth = Math.min(280, this.width - 40);
        int left = (this.width - boxWidth) / 2;
        int top = this.height / 2 - 10;

        this.input = new EditBox(this.font, left, top, boxWidth, 20, Component.literal("Validation input"));
        this.input.setMaxLength(128);
        this.input.setBordered(true);
        this.input.setCanLoseFocus(false);
        this.input.setValue("vulkanmod validation");
        this.addRenderableWidget(this.input);
        this.setInitialFocus(this.input);

        this.addRenderableWidget(Button.builder(DONE_TEXT, button -> this.minecraft.setScreen(this.parent))
                .bounds(left, top + 32, boxWidth, 20)
                .build());
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics);
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        guiGraphics.drawCenteredString(this.font, this.title, this.width / 2, this.height / 2 - 42, 0xFFFFFF);
        guiGraphics.drawCenteredString(this.font, HELP_TEXT, this.width / 2, this.height / 2 - 28, 0xA0A0A0);
        guiGraphics.drawString(this.font, PREVIEW_LABEL, this.input.getX(), this.input.getY() + 28, 0xFFFFFF);
        guiGraphics.drawString(this.font, this.input.getValue(), this.input.getX(), this.input.getY() + 40, 0xFFFF55);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }
}
