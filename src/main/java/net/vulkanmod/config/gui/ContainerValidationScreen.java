package net.vulkanmod.config.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.vulkanmod.Initializer;

public class ContainerValidationScreen extends ContainerScreen {
    private boolean tooltipLogged;
    private final ItemStack tooltipPreviewStack;
    private int interactionStep;
    private int interactionTicks;

    private ContainerValidationScreen(ChestMenu menu, Inventory inventory, Component title, ItemStack tooltipPreviewStack) {
        super(menu, inventory, title);
        this.tooltipPreviewStack = tooltipPreviewStack;
    }

    public static ContainerValidationScreen create(Player player) {
        SimpleContainer container = new SimpleContainer(27);
        ItemStack tooltipPreviewStack = new ItemStack(Items.DIAMOND, 32);
        container.setItem(0, tooltipPreviewStack.copy());
        container.setItem(1, new ItemStack(Items.COMPASS));
        container.setItem(2, new ItemStack(Items.COOKED_BEEF, 16));
        container.setItem(3, new ItemStack(Items.GOLDEN_APPLE, 3));
        container.setItem(4, new ItemStack(Items.WRITTEN_BOOK));
        container.setItem(9, new ItemStack(Items.REDSTONE, 48));
        container.setItem(10, new ItemStack(Items.ENDER_PEARL, 12));
        container.setItem(11, new ItemStack(Items.ARROW, 64));
        container.setItem(18, new ItemStack(Items.IRON_INGOT, 20));
        container.setItem(19, new ItemStack(Items.EMERALD, 14));
        container.setItem(20, new ItemStack(Items.LAPIS_LAZULI, 21));

        ChestMenu menu = ChestMenu.threeRows(0, player.getInventory(), container);
        return new ContainerValidationScreen(menu, player.getInventory(), Component.literal("Helios Container Validation"), tooltipPreviewStack);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        if (!this.tooltipLogged && !this.tooltipPreviewStack.isEmpty()) {
            Slot slot = this.menu.slots.get(0);
            int tooltipX = this.leftPos + slot.x + 10;
            int tooltipY = this.topPos + slot.y + 10;
            guiGraphics.renderTooltip(this.font, this.tooltipPreviewStack, tooltipX, tooltipY);
            Initializer.LOGGER.info("Container validation rendered chest menu tooltip");
            this.tooltipLogged = true;
        }

        if (!this.tooltipLogged) {
            return;
        }

        this.interactionTicks++;

        switch (this.interactionStep) {
            case 0 -> this.vulkanmod$pickupSlotZero();
            case 1 -> this.vulkanmod$dragCarriedStackAcrossSlots();
            case 2 -> this.vulkanmod$quickMoveSlotNine();
            default -> {
            }
        }
    }

    private void vulkanmod$pickupSlotZero() {
        if (this.interactionTicks < 1) {
            return;
        }

        Slot slot = this.menu.slots.get(0);
        this.vulkanmod$clickSlot(slot, 0, ClickType.PICKUP);
        Initializer.LOGGER.info(
                "Container validation picked up slot 0, slot0={}, carried={}",
                slot.getItem().getCount(),
                this.menu.getCarried().getCount()
        );
        this.interactionStep = 1;
        this.interactionTicks = 0;
    }

    private void vulkanmod$dragCarriedStackAcrossSlots() {
        if (this.interactionTicks == 1) {
            this.vulkanmod$quickCraft(this.menu.slots.get(1), 0);
            return;
        }

        if (this.interactionTicks == 2) {
            this.vulkanmod$quickCraft(this.menu.slots.get(2), 1);
            return;
        }

        if (this.interactionTicks < 3) {
            return;
        }

        this.vulkanmod$quickCraft(this.menu.slots.get(2), 2);
        Initializer.LOGGER.info(
                "Container validation dragged carried stack, carried={}, slot1={}, slot2={}",
                this.menu.getCarried().getCount(),
                this.menu.slots.get(1).getItem().getCount(),
                this.menu.slots.get(2).getItem().getCount()
        );
        this.interactionStep = 2;
        this.interactionTicks = 0;
    }

    private void vulkanmod$quickMoveSlotNine() {
        if (this.interactionTicks < 1) {
            return;
        }

        Slot slot = this.menu.slots.get(9);
        this.vulkanmod$clickSlot(slot, 0, ClickType.QUICK_MOVE);
        Initializer.LOGGER.info(
                "Container validation quick-moved slot 9, slot9Empty={}, playerSlot0={}, carried={}",
                slot.getItem().isEmpty(),
                this.menu.slots.get(27).getItem().getCount(),
                this.menu.getCarried().getCount()
        );
        this.interactionStep = 3;
        this.interactionTicks = 0;
    }

    private void vulkanmod$clickSlot(Slot slot, int button, ClickType clickType) {
        Player player = this.minecraft != null ? this.minecraft.player : null;
        if (player == null) {
            throw new IllegalStateException("Container validation screen requires a client player");
        }

        this.slotClicked(slot, slot.index, button, clickType);
        this.menu.broadcastChanges();
    }

    private void vulkanmod$quickCraft(Slot slot, int stage) {
        int quickCraftMask = AbstractContainerMenu.getQuickcraftMask(stage, 0);
        this.vulkanmod$clickSlot(slot, quickCraftMask, ClickType.QUICK_CRAFT);
    }
}
