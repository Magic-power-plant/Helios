package net.vulkanmod.config.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.vulkanmod.Initializer;

public class WidgetValidationScreen extends Screen {
    private static final Component TITLE = Component.literal("Helios Widget Validation");
    private static final Component HELP_TEXT = Component.literal("Validates sliders, cycling buttons, and scrollable list rendering.");
    private static final Component DONE_TEXT = Component.literal("Done");
    private static final Component SLIDER_LABEL = Component.literal("Slider");
    private static final Component MODE_LABEL = Component.literal("Mode");
    private static final Component LIST_LABEL = Component.literal("Scrollable Entries");

    private final Screen parent;
    private int validationTicks;
    private boolean sliderValidated;
    private boolean cycleValidated;
    private boolean scrollValidated;
    private ValidationSlider slider;
    private CycleButton<String> modeButton;
    private ValidationList list;

    public WidgetValidationScreen(Screen parent) {
        super(TITLE);
        this.parent = parent;
    }

    @Override
    protected void init() {
        int contentWidth = Math.min(320, this.width - 40);
        int left = (this.width - contentWidth) / 2;
        int top = this.height / 2 - 70;

        this.slider = this.addRenderableWidget(new ValidationSlider(left, top, contentWidth, 20, 0.35));

        this.modeButton = this.addRenderableWidget(CycleButton.<String>builder(Component::literal)
                .withValues("Alpha", "Beta", "Gamma")
                .withInitialValue("Beta")
                .create(left, top + 28, contentWidth, 20, MODE_LABEL, (button, value) -> {}));

        this.list = this.addRenderableWidget(new ValidationList(this.minecraft, contentWidth, 88, top + 56, top + 144, left));
        this.list.setLeftPos(left);

        for (int index = 1; index <= 24; index++) {
            this.list.addValidationEntry(Component.literal("Validation entry " + index));
        }

        this.addRenderableWidget(Button.builder(DONE_TEXT, button -> this.minecraft.setScreen(this.parent))
                .bounds(left, top + 152, contentWidth, 20)
                .build());
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics);
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        int centerX = this.width / 2;
        guiGraphics.drawCenteredString(this.font, this.title, centerX, this.height / 2 - 102, 0xFFFFFF);
        guiGraphics.drawCenteredString(this.font, HELP_TEXT, centerX, this.height / 2 - 88, 0xA0A0A0);
        guiGraphics.drawString(this.font, SLIDER_LABEL, this.slider.getX(), this.slider.getY() - 10, 0xFFFFFF);
        guiGraphics.drawString(this.font, LIST_LABEL, this.list.getRowLeft(), this.list.getTopPosition() - 10, 0xFFFFFF);
    }

    @Override
    public void tick() {
        super.tick();
        this.validationTicks++;

        if (!this.sliderValidated && this.validationTicks >= 10) {
            this.slider.setValidationValue(0.82);
            this.sliderValidated = true;
            Initializer.LOGGER.info("Widget validation advanced slider to {}", this.slider.getValidationPercent());
        }

        if (!this.cycleValidated && this.validationTicks >= 20) {
            this.modeButton.onPress();
            this.cycleValidated = true;
            Initializer.LOGGER.info("Widget validation cycled mode button");
        }

        if (!this.scrollValidated && this.validationTicks >= 30) {
            this.list.setValidationScroll(72.0);
            this.scrollValidated = true;
            Initializer.LOGGER.info("Widget validation scrolled list to {}", this.list.getScrollAmount());
        }
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    private static class ValidationSlider extends AbstractSliderButton {
        ValidationSlider(int x, int y, int width, int height, double value) {
            super(x, y, width, height, Component.empty(), value);
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            int percent = Mth.floor(this.value * 100.0);
            this.setMessage(Component.literal("Value: " + percent + "%"));
        }

        @Override
        protected void applyValue() {}

        void setValidationValue(double value) {
            this.value = Mth.clamp(value, 0.0, 1.0);
            this.applyValue();
            this.updateMessage();
        }

        int getValidationPercent() {
            return Mth.floor(this.value * 100.0);
        }
    }

    private static class ValidationList extends ObjectSelectionList<ValidationList.Entry> {
        private final int leftPos;
        private final int topPos;

        ValidationList(Minecraft minecraft, int width, int height, int y0, int y1, int x) {
            super(minecraft, width, height, y0, y1, 18);
            this.leftPos = x;
            this.topPos = y0;
        }

        void addValidationEntry(Component label) {
            this.addEntry(new Entry(label));
        }

        int getTopPosition() {
            return this.topPos;
        }

        void setValidationScroll(double scrollAmount) {
            this.setScrollAmount(scrollAmount);
        }

        @Override
        public int getRowWidth() {
            return this.width - 12;
        }

        @Override
        protected int getScrollbarPosition() {
            return this.leftPos + this.width - 6;
        }

        static class Entry extends ObjectSelectionList.Entry<Entry> {
            private final Component label;

            Entry(Component label) {
                this.label = label;
            }

            @Override
            public void render(GuiGraphics guiGraphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovering, float partialTick) {
                guiGraphics.drawString(Minecraft.getInstance().font, this.label, left + 4, top + 5, 0xFFFFFF);
            }

            @Override
            public Component getNarration() {
                return this.label;
            }
        }
    }
}
