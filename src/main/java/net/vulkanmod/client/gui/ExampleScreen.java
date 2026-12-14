package net.vulkanmod.client.gui;

import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.VulkanModForge;
import net.vulkanmod.inventory.ExampleMenu;

public final class ExampleScreen extends Screen {
    private static final ResourceLocation BACKGROUND_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(VulkanModForge.MOD_ID, "textures/gui/example_screen.png");

    private static final int IMAGE_WIDTH = 256;
    private static final int IMAGE_HEIGHT = 166;

    private final @Nullable Screen parent;
    private EditBox worldNameBox;
    private Button openWorldCreationButton;
    private Button openContainerButton;

    public ExampleScreen(@Nullable Screen parent) {
        super(Component.literal("Helios Example Screen"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = (this.width - IMAGE_WIDTH) / 2;
        int top = (this.height - IMAGE_HEIGHT) / 2;

        this.worldNameBox = this.addRenderableWidget(new EditBox(
                this.font,
                left + 20,
                top + 40,
                216,
                20,
                Component.literal("World Name")
        ));
        this.worldNameBox.setMaxLength(32);
        this.worldNameBox.setValue("Vulkan Example World");

        this.openWorldCreationButton = this.addRenderableWidget(Button.builder(
                Component.literal("Open Create World"),
                clicked -> openVanillaCreateWorld()
        ).bounds(left + 20, top + 120, 110, 20).build());

        this.openContainerButton = this.addRenderableWidget(Button.builder(
                Component.literal("Open Container"),
                clicked -> openContainerDemo()
        ).bounds(left + 136, top + 120, 100, 20).build());

        this.addRenderableWidget(Button.builder(
                Component.literal("Done"),
                clicked -> onClose()
        ).bounds(left + 166, top + 146, 70, 20).build());
    }

    @Override
    public void tick() {
        this.worldNameBox.tick();
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics);

        int left = (this.width - IMAGE_WIDTH) / 2;
        int top = (this.height - IMAGE_HEIGHT) / 2;

        guiGraphics.blit(
                BACKGROUND_TEXTURE,
                left,
                top,
                0.0F,
                0.0F,
                IMAGE_WIDTH,
                IMAGE_HEIGHT,
                IMAGE_WIDTH,
                IMAGE_HEIGHT
        );

        guiGraphics.drawString(this.font, this.title, left + 20, top + 16, 0x404040, false);
        guiGraphics.drawString(this.font, Component.literal("World name"), left + 20, top + 28, 0x404040, false);

        super.render(guiGraphics, mouseX, mouseY, partialTick);

        if (this.openWorldCreationButton.isHoveredOrFocused()) {
            guiGraphics.renderTooltip(
                    this.font,
                    Component.literal("Opens the normal vanilla Create World screen"),
                    mouseX,
                    mouseY
            );
        } else if (this.openContainerButton.isHoveredOrFocused()) {
            guiGraphics.renderTooltip(
                    this.font,
                    Component.literal("Opens a registered AbstractContainerScreen demo"),
                    mouseX,
                    mouseY
            );
        }
    }

    private void openVanillaCreateWorld() {
        Minecraft minecraft = this.minecraft;
        if (minecraft != null) {
            CreateWorldScreen.openFresh(minecraft, this);
        }
    }

    private void openContainerDemo() {
        Minecraft minecraft = this.minecraft;
        if (minecraft != null && minecraft.player != null) {
            minecraft.setScreen(new ExampleContainerScreen(
                    new ExampleMenu(0, minecraft.player.getInventory()),
                    minecraft.player.getInventory(),
                    Component.literal("Helios Example Container"),
                    this
            ));
        }
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void removed() {
        this.setFocused(null);
    }
}
