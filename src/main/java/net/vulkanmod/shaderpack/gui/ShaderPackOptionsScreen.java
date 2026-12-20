package net.vulkanmod.shaderpack.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.vulkanmod.shaderpack.ShaderPackConfig;
import net.vulkanmod.shaderpack.ShaderPackEntry;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class ShaderPackOptionsScreen extends Screen {
    private final Screen parent;
    private final ShaderPackEntry pack;
    private final ShaderPackConfig original;
    private final Consumer<ShaderPackConfig> onConfigure;
    private ShaderPackUiModel model;

    private OptionList optionList;
    private Button profileButton;
    private Button screenButton;

    public ShaderPackOptionsScreen(Screen parent, ShaderPackEntry pack, ShaderPackConfig original,
                                   Map<String, String> defaults, Map<String, String> properties,
                                   Consumer<ShaderPackConfig> onConfigure) {
        super(Component.translatable("vulkanmod.shaderpacks.configure_title", pack.name()));
        this.parent = parent;
        this.pack = pack;
        this.original = original;
        this.onConfigure = onConfigure;
        this.model = ShaderPackUiModel.create(defaults, properties, original.profile(), original.screen(),
                original.options());
    }

    @Override
    protected void init() {
        buildWidgets();
    }

    private void buildWidgets() {
        this.clearWidgets();
        int y = 30;
        if (!model.profiles().isEmpty()) {
            this.profileButton = this.addRenderableWidget(Button.builder(
                    profileMessage(), button -> {
                        model = model.cycleProfile();
                        buildWidgets();
                    }).bounds(10, y, this.width - 20, 20).build());
            y += 22;
        } else {
            this.profileButton = null;
        }
        if (!model.screens().isEmpty()) {
            this.screenButton = this.addRenderableWidget(Button.builder(
                    screenMessage(), button -> {
                        model = model.cycleScreen();
                        buildWidgets();
                    }).bounds(10, y, this.width - 20, 20).build());
            y += 22;
        } else {
            this.screenButton = null;
        }

        this.optionList = new OptionList(y);
        this.addRenderableWidget(this.optionList);

        int buttonY = this.height - 29;
        int doneWidth = this.font.width(CommonComponents.GUI_DONE) + 20;
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> finish(true))
                .bounds(this.width - 10 - doneWidth, buttonY, doneWidth, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("vulkanmod.gui.cancel"), button -> finish(false))
                .bounds(this.width - 10 - doneWidth - 80, buttonY, 75, 20).build());
    }

    private Component profileMessage() {
        return Component.translatable("vulkanmod.shaderpacks.profile",
                model.profile().isEmpty() ? Component.translatable("vulkanmod.shaderpacks.default")
                        : Component.literal(model.profile()));
    }

    private Component screenMessage() {
        return Component.translatable("vulkanmod.shaderpacks.screen",
                model.screen().isEmpty() ? Component.translatable("vulkanmod.shaderpacks.default")
                        : Component.literal(model.screen()));
    }

    private void finish(boolean accept) {
        if (this.minecraft != null) {
            if (accept) {
                onConfigure.accept(model.toConfig(original.enabled(), pack.name()));
            }
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics);
        guiGraphics.drawCenteredString(this.font,
                this.font.plainSubstrByWidth(this.title.getString(), this.width - 20),
                this.width / 2, 10, 0xFFFFFF);
        super.render(guiGraphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        finish(true);
    }

    @Override
    public void removed() {
        this.setFocused(null);
    }

    private final class OptionList extends ObjectSelectionList<OptionList.OptionRow> {
        private OptionList(int top) {
            super(ShaderPackOptionsScreen.this.minecraft, ShaderPackOptionsScreen.this.width - 20,
                    ShaderPackOptionsScreen.this.height, top,
                    ShaderPackOptionsScreen.this.height - 34, 40);
            this.setLeftPos(10);
            for (ShaderPackUiModel.Option option : model.visibleOptions()) {
                this.addEntry(new OptionRow(option));
            }
        }

        @Override
        public int getRowWidth() {
            return this.width - 12;
        }

        @Override
        protected int getScrollbarPosition() {
            return this.x1 - 6;
        }

        private final class OptionRow extends Entry<OptionRow> {
            private final ShaderPackUiModel.Option option;
            private EditBox editor;
            private Button booleanButton;

            private OptionRow(ShaderPackUiModel.Option option) {
                this.option = option;
                if (option.type() == ShaderPackUiModel.OptionType.BOOLEAN) {
                    this.booleanButton = Button.builder(booleanMessage(), button -> {
                        model = model.cycleBoolean(option.name());
                        button.setMessage(booleanMessage());
                    }).bounds(0, 0, 80, 20).build();
                } else {
                    this.editor = new EditBox(font, 0, 0, 100, 18, Component.literal(option.name()));
                    this.editor.setMaxLength(256);
                    this.editor.setValue(model.value(option.name()));
                    this.editor.setResponder(value -> {
                        boolean valid = option.accepts(value);
                        editor.setTextColor(valid ? 0xE0E0E0 : 0xFF7070);
                        model = model.withOption(option.name(), value);
                    });
                }
            }

            @Override
            public Component getNarration() {
                return Component.literal(option.name());
            }

            private Component booleanMessage() {
                return Component.translatable(Boolean.parseBoolean(model.value(option.name()))
                        ? "vulkanmod.shaderpacks.boolean_on" : "vulkanmod.shaderpacks.boolean_off");
            }

            @Override
            public void render(GuiGraphics guiGraphics, int index, int y, int x, int entryWidth,
                               int entryHeight, int mouseX, int mouseY, boolean hovered, float partialTick) {
                guiGraphics.drawString(font, font.plainSubstrByWidth(option.name(), entryWidth - 8),
                        x + 4, y + 4, 0xFFFFFF, false);
                if (booleanButton != null) {
                    booleanButton.setX(x + entryWidth - 84);
                    booleanButton.setY(y + 10);
                    booleanButton.render(guiGraphics, mouseX, mouseY, partialTick);
                } else {
                    editor.setX(x + 4);
                    editor.setY(y + 16);
                    editor.setWidth(entryWidth - 8);
                    editor.render(guiGraphics, mouseX, mouseY, partialTick);
                }
            }

            @Override
            public boolean mouseClicked(double mouseX, double mouseY, int button) {
                if (booleanButton != null && booleanButton.mouseClicked(mouseX, mouseY, button)) {
                    return true;
                }
                return editor != null && editor.mouseClicked(mouseX, mouseY, button);
            }

            @Override
            public boolean mouseReleased(double mouseX, double mouseY, int button) {
                return booleanButton != null && booleanButton.mouseReleased(mouseX, mouseY, button);
            }

            @Override
            public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
                return editor != null && editor.keyPressed(keyCode, scanCode, modifiers);
            }

            @Override
            public boolean charTyped(char character, int modifiers) {
                return editor != null && editor.charTyped(character, modifiers);
            }
        }
    }
}
