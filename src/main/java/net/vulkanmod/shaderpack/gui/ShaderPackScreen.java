package net.vulkanmod.shaderpack.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.vulkanmod.shaderpack.ShaderPack;
import net.vulkanmod.shaderpack.ShaderPackConfig;
import net.vulkanmod.shaderpack.ShaderPackEntry;
import net.vulkanmod.shaderpack.ShaderPackManager;
import net.vulkanmod.shaderpack.ShaderPackRepository;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public final class ShaderPackScreen extends Screen {
    private final Screen parent;
    private final ShaderPackManager manager;
    private ShaderPackConfig draft;
    private List<ShaderPackEntry> entries = List.of();
    private ShaderPackEntry selected;
    private Component status = Component.translatable("vulkanmod.shaderpacks.status.ready");
    private boolean initialized;
    private boolean dirty;

    private PackList packList;
    private Button enabledButton;
    private Button configureButton;
    private Button applyButton;

    public ShaderPackScreen(Screen parent, ShaderPackManager manager) {
        super(Component.translatable("vulkanmod.shaderpacks.title"));
        this.parent = parent;
        this.manager = manager;
        this.draft = new ShaderPackConfig();
    }

    @Override
    protected void init() {
        if (!initialized) {
            loadState();
            initialized = true;
        }

        int listTop = 46;
        boolean compact = this.width < 430;
        int listBottom = compact ? 56 : 34;
        this.packList = new PackList();
        this.packList.updateEntries(entries);
        this.addRenderableWidget(this.packList);

        int y = this.height - (compact ? 51 : 29);
        int x = 10;
        this.enabledButton = this.addRenderableWidget(Button.builder(
                Component.translatable("vulkanmod.shaderpacks.enabled"), button -> toggleEnabled())
                .bounds(x, y, 100, 20).build());
        x += 106;
        this.configureButton = this.addRenderableWidget(Button.builder(
                Component.translatable("vulkanmod.shaderpacks.configure"), button -> configureSelected())
                .bounds(x, y, 100, 20).build());
        this.configureButton.active = selected != null;
        x += 106;
        this.addRenderableWidget(Button.builder(
                Component.translatable("vulkanmod.shaderpacks.refresh"), button -> refresh())
                .bounds(x, y, 80, 20).build());
        x += 86;

        int doneWidth = this.font.width(CommonComponents.GUI_DONE) + 20;
        int right = this.width - 10;
        if (compact) {
            y = this.height - 27;
        }
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(right - doneWidth, y, doneWidth, 20).build());
        right -= doneWidth + 5;
        this.applyButton = this.addRenderableWidget(Button.builder(
                Component.translatable("vulkanmod.options.buttons.apply"), button -> apply())
                .bounds(right - 70, y, 70, 20).build());
        updateButtons();
    }

    private void loadState() {
        if (manager == null) {
            status = Component.translatable("vulkanmod.shaderpacks.status.manager_unavailable");
            return;
        }
        try {
            ShaderPackConfig current = manager.config();
            draft = current != null ? current : ShaderPackConfig.load(manager.configFile());
        } catch (IOException | RuntimeException failure) {
            draft = new ShaderPackConfig();
            status = Component.translatable("vulkanmod.shaderpacks.status.config_error");
        }
        refreshEntries(false);
        ShaderPackEntry match = findEntry(draft.pack());
        if (match != null) {
            selected = match;
        }
    }

    private void refreshEntries(boolean reportErrors) {
        if (manager == null) {
            entries = List.of();
            selected = null;
            return;
        }
        try {
            ShaderPackRepository repository = manager.repository();
            entries = repository.entries();
            selected = findEntry(selected == null ? draft.pack() : selected.name());
            if (selected == null && draft.pack().isEmpty() && !entries.isEmpty()) {
                selected = entries.get(0);
            }
            if (reportErrors) {
                status = Component.translatable("vulkanmod.shaderpacks.status.refreshed");
            }
        } catch (IOException | RuntimeException failure) {
            entries = List.of();
            selected = null;
            status = Component.translatable("vulkanmod.shaderpacks.status.repository_error");
        }
    }

    private ShaderPackEntry findEntry(String name) {
        for (ShaderPackEntry entry : entries) {
            if (entry.name().equals(name)) {
                return entry;
            }
        }
        return null;
    }

    private void refresh() {
        refreshEntries(true);
        if (packList != null) {
            packList.updateEntries(entries);
        }
        updateButtons();
    }

    private void select(ShaderPackEntry entry) {
        if (selected != null && selected.name().equals(entry.name())) {
            return;
        }
        selected = entry;
        draft = new ShaderPackConfig(draft.enabled(), entry.name(), Map.of(), "", "");
        dirty = true;
        status = Component.translatable("vulkanmod.shaderpacks.status.selected", entry.name());
        updateButtons();
    }

    private void toggleEnabled() {
        draft = new ShaderPackConfig(!draft.enabled(), draft.pack(), draft.options(),
                draft.profile(), draft.screen());
        dirty = true;
        updateButtons();
    }

    private void configureSelected() {
        if (selected == null) {
            return;
        }
        try (ShaderPack pack = ShaderPack.load(selected, Map.of())) {
            ShaderPackOptionsScreen screen = new ShaderPackOptionsScreen(this, selected, draft,
                    pack.options(), pack.properties().raw(), this::acceptConfigured);
            this.minecraft.setScreen(screen);
        } catch (IOException | RuntimeException failure) {
            status = Component.translatable("vulkanmod.shaderpacks.status.load_error", selected.name());
        }
    }

    private void acceptConfigured(ShaderPackConfig configured) {
        draft = configured;
        dirty = true;
        status = Component.translatable("vulkanmod.shaderpacks.status.configured");
        updateButtons();
    }

    private void apply() {
        if (manager == null || (draft.enabled() && selected == null)) {
            return;
        }
        ShaderPackConfig configured = new ShaderPackConfig(draft.enabled(),
                selected == null ? "" : selected.name(), draft.options(), draft.profile(), draft.screen());
        try {
            manager.saveConfig(configured);
            ShaderPackManager.reload();
            draft = configured;
            dirty = false;
            status = Component.translatable(ShaderPackManager.lastReloadSucceeded()
                    ? "vulkanmod.shaderpacks.status.applied"
                    : "vulkanmod.shaderpacks.status.load_error", configured.pack());
        } catch (IOException | RuntimeException failure) {
            status = Component.translatable("vulkanmod.shaderpacks.status.save_error");
        }
        updateButtons();
    }

    private void updateButtons() {
        if (enabledButton != null) {
            enabledButton.setMessage(Component.translatable(draft.enabled()
                    ? "vulkanmod.shaderpacks.enabled_on" : "vulkanmod.shaderpacks.enabled_off"));
        }
        if (configureButton != null) {
            configureButton.active = selected != null;
        }
        if (applyButton != null) {
            applyButton.active = manager != null && (!draft.enabled() || selected != null);
        }
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics);
        guiGraphics.drawCenteredString(this.font, this.title, this.width / 2, 10, 0xFFFFFF);
        guiGraphics.drawCenteredString(this.font, this.font.plainSubstrByWidth(this.status.getString(), this.width - 20),
                this.width / 2, 26, dirty ? 0xFFFFAA : 0xCCCCCC);
        super.render(guiGraphics, mouseX, mouseY, partialTick);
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

    private final class PackList extends ObjectSelectionList<PackList.PackRow> {
        private PackList() {
            super(ShaderPackScreen.this.minecraft, ShaderPackScreen.this.width - 20,
                    ShaderPackScreen.this.height, 46,
                    ShaderPackScreen.this.height - (ShaderPackScreen.this.width < 430 ? 56 : 34), 28);
            this.setLeftPos(10);
        }

        private void updateEntries(List<ShaderPackEntry> newEntries) {
            this.clearEntries();
            for (ShaderPackEntry entry : newEntries) {
                this.addEntry(new PackRow(entry));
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

        private final class PackRow extends Entry<PackRow> {
            private final ShaderPackEntry entry;

            private PackRow(ShaderPackEntry entry) {
                this.entry = entry;
            }

            @Override
            public Component getNarration() {
                return Component.literal(entry.name());
            }

            @Override
            public void render(GuiGraphics guiGraphics, int index, int y, int x, int entryWidth,
                               int entryHeight, int mouseX, int mouseY, boolean hovered, float partialTick) {
                boolean active = selected != null && selected.name().equals(entry.name());
                if (active || hovered) {
                    guiGraphics.fill(x - 2, y, x + entryWidth + 2, y + entryHeight, active ? 0x90505050 : 0x70505050);
                }
                String label = entry.name();
                if (active) {
                    label = "> " + label;
                }
                guiGraphics.drawString(font, font.plainSubstrByWidth(label, entryWidth - 8),
                        x + 4, y + 9, 0xFFFFFF, false);
            }

            @Override
            public boolean mouseClicked(double mouseX, double mouseY, int button) {
                if (button == 0) {
                    ShaderPackScreen.this.select(entry);
                    return true;
                }
                return false;
            }
        }
    }
}
