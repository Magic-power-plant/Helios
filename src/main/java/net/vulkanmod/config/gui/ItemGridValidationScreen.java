package net.vulkanmod.config.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.vulkanmod.Initializer;

public class ItemGridValidationScreen extends Screen {
    private static final Component TITLE = Component.literal("Helios Item Grid Validation");
    private static final Component HELP_TEXT = Component.literal("Validates slot UI, item rendering, overlays, and tooltips.");
    private static final Component DONE_TEXT = Component.literal("Done");

    private static final int SLOT_SIZE = 18;
    private static final int GRID_COLUMNS = 5;

    private final Screen parent;
    private final ItemStack[] items = new ItemStack[] {
            this.createDamagedSword(),
            new ItemStack(Items.GOLDEN_APPLE, 3),
            new ItemStack(Items.ENDER_PEARL, 16),
            new ItemStack(Items.CLOCK),
            new ItemStack(Items.COMPASS),
            new ItemStack(Items.DIAMOND_PICKAXE),
            new ItemStack(Items.GRASS_BLOCK),
            new ItemStack(Items.OAK_LOG),
            new ItemStack(Items.GLASS),
            new ItemStack(Items.WATER_BUCKET),
            this.createCustomNamedBook(),
            new ItemStack(Items.COOKED_BEEF, 32),
            new ItemStack(Items.TORCH, 64)
    };
    private int validationTicks;
    private boolean tooltipLogged;

    public ItemGridValidationScreen(Screen parent) {
        super(TITLE);
        this.parent = parent;
    }

    @Override
    protected void init() {
        int gridWidth = GRID_COLUMNS * SLOT_SIZE;
        int left = (this.width - gridWidth) / 2;
        int top = this.height / 2 - 36;

        this.addRenderableWidget(Button.builder(DONE_TEXT, button -> this.minecraft.setScreen(this.parent))
                .bounds(left, top + 56, gridWidth, 20)
                .build());
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics);
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        int gridWidth = GRID_COLUMNS * SLOT_SIZE;
        int left = (this.width - gridWidth) / 2;
        int top = this.height / 2 - 36;

        guiGraphics.drawCenteredString(this.font, this.title, this.width / 2, top - 30, 0xFFFFFF);
        guiGraphics.drawCenteredString(this.font, HELP_TEXT, this.width / 2, top - 18, 0xA0A0A0);

        for (int index = 0; index < this.items.length; index++) {
            int column = index % GRID_COLUMNS;
            int row = index / GRID_COLUMNS;
            int slotX = left + column * SLOT_SIZE;
            int slotY = top + row * SLOT_SIZE;

            guiGraphics.fill(slotX, slotY, slotX + 16, slotY + 16, 0xFF8B8B8B);
            guiGraphics.fill(slotX + 1, slotY + 1, slotX + 15, slotY + 15, 0xFF373737);

            ItemStack stack = this.items[index];
            guiGraphics.renderItem(stack, slotX, slotY);
            guiGraphics.renderItemDecorations(this.font, stack, slotX, slotY);
        }

        ItemStack tooltipStack = this.items[0];
        int tooltipX = left + gridWidth + 12;
        int tooltipY = top + 8;
        guiGraphics.renderTooltip(this.font, tooltipStack, tooltipX, tooltipY);
        guiGraphics.renderItemDecorations(this.font, this.items[9], left + 4 * SLOT_SIZE, top + SLOT_SIZE, "VM");
    }

    @Override
    public void tick() {
        super.tick();
        this.validationTicks++;

        if (!this.tooltipLogged && this.validationTicks >= 10) {
            this.tooltipLogged = true;
            Initializer.LOGGER.info("Item grid validation rendered tooltip and custom item overlays");
        }
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    private ItemStack createDamagedSword() {
        ItemStack stack = new ItemStack(Items.DIAMOND_SWORD);
        stack.setDamageValue(stack.getMaxDamage() / 2);
        stack.enchant(Enchantments.SHARPNESS, 4);
        return stack;
    }

    private ItemStack createCustomNamedBook() {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        stack.setHoverName(Component.literal("Validation Notes"));

        CompoundTag tag = stack.getOrCreateTag();
        tag.putString("author", "Helios");
        tag.putString("title", "Validation Notes");

        ListTag pages = new ListTag();
        pages.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal("Tooltip and overlay validation"))));
        pages.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal("Checks item text rendering"))));
        tag.put("pages", pages);

        return stack;
    }
}
