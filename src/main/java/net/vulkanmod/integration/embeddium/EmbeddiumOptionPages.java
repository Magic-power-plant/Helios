package net.vulkanmod.integration.embeddium;

import com.google.common.collect.ImmutableList;
import me.jellysquid.mods.sodium.client.gui.options.OptionGroup;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpl;
import me.jellysquid.mods.sodium.client.gui.options.OptionPage;
import me.jellysquid.mods.sodium.client.gui.options.control.CyclingControl;
import me.jellysquid.mods.sodium.client.gui.options.control.SliderControl;
import me.jellysquid.mods.sodium.client.gui.options.control.TickBoxControl;
import me.jellysquid.mods.sodium.client.gui.options.storage.OptionStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.vulkanmod.Initializer;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.config.gui.OptionBlock;
import net.vulkanmod.config.option.CyclingOption;
import net.vulkanmod.config.option.Option;
import net.vulkanmod.config.option.Options;
import net.vulkanmod.config.option.RangeOption;
import net.vulkanmod.config.option.SwitchOption;
import org.embeddedt.embeddium.api.OptionGUIConstructionEvent;
import org.embeddedt.embeddium.client.gui.options.OptionIdentifier;

import java.util.Arrays;
import java.util.function.Supplier;

/**
 * VulkanMod's settings as pages of Embeddium's video settings screen. An option both screens offer is shown once,
 * on Embeddium's page, whenever it works there: under OpenGL that is every vanilla option; under Vulkan, where
 * Embeddium's renderer does not run, only the plain vanilla ones in {@link #VULKAN_USABLE} plus the settings VulkanMod
 * shares with Embeddium. Embeddium's other options are shown disabled with a note, and VulkanMod's pages keep their
 * own version (window mode, graphics, smooth lighting...). Vulkan-only options are disabled under OpenGL.
 *
 * <p>Embeddium's options are disabled by replacing their availability and tooltip fields when its screen is built,
 * not with a mixin: Embeddium flags any mixin into its internals as an unsupported, "tainted" instance.</p>
 */
final class EmbeddiumOptionPages {
    private static final String NAMESPACE = "vulkanmod";

    private EmbeddiumOptionPages() {
    }

    static void register() {
        OptionGUIConstructionEvent.BUS.addListener(event -> {
            boolean vulkan = BackendSelection.isVulkan();
            if (vulkan) {
                // Only Embeddium's built-in pages are in the list yet; pages of other mods come later.
                for (OptionPage page : event.getPages()) {
                    for (var option : page.getOptions()) {
                        disableUnderVulkan(option);
                    }
                }
            }
            add(event, "video", "vulkanmod.options.pages.video", Options::getVideoOpts, vulkan);
            add(event, "graphics", "vulkanmod.options.pages.graphics", Options::getGraphicsOpts, vulkan);
            add(event, "optimizations", "vulkanmod.options.pages.optimizations", Options::getOptimizationOpts, vulkan);
            add(event, "other", "vulkanmod.options.pages.other", Options::getOtherOpts, vulkan);
        });
    }

    private static void add(OptionGUIConstructionEvent event, String id, String nameKey, Supplier<OptionBlock[]> blocks,
                            boolean vulkan) {
        ImmutableList.Builder<OptionGroup> groups = ImmutableList.builder();
        boolean any = false;
        OptionBlock[] optionBlocks = blocks.get();
        for (int b = 0; b < optionBlocks.length; b++) {
            OptionGroup.Builder group = OptionGroup.createBuilder()
                    .setId(OptionIdentifier.create(NAMESPACE, id + "/" + b));
            boolean groupHasOptions = false;
            Option<?>[] options = optionBlocks[b].options();
            for (int i = 0; i < options.length; i++) {
                Option<?> option = options[i];
                if (shownByEmbeddium(option, vulkan)) {
                    continue;
                }
                var converted = convert(option, id + "/" + b + "/" + i);
                if (converted != null) {
                    group.add(converted);
                    groupHasOptions = true;
                }
            }
            if (groupHasOptions) {
                groups.add(group.build());
                any = true;
            }
        }
        if (any) {
            // Embeddium lists the pages under VulkanMod's name already (from the page ids' namespace).
            event.addPage(new OptionPage(OptionIdentifier.create(NAMESPACE, id), Component.translatable(nameKey),
                    groups.build()));
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static me.jellysquid.mods.sodium.client.gui.options.Option<?> convert(Option<?> option, String path) {
        if (option instanceof SwitchOption toggle) {
            return builder(Boolean.class, option, path)
                    .setBinding((storage, value) -> toggle.applyValue(value), storage -> toggle.currentValue())
                    .setControl(TickBoxControl::new)
                    .build();
        }
        if (option instanceof RangeOption range) {
            return builder(Integer.class, option, path)
                    .setBinding((storage, value) -> range.applyValue(value), storage -> range.currentValue())
                    .setControl(o -> new SliderControl(o, range.getMin(), range.getMax(), range.getStep(), range::display))
                    .build();
        }
        if (option instanceof CyclingOption<?> cycling) {
            Object[] values = cycling.getValues();
            Class<?> type = values.length > 0 ? values[0].getClass() : null;
            if (type != null && type.isEnum() && Arrays.equals(values, type.getEnumConstants())) {
                // Every constant is offered: Embeddium's cycling button, labelled with our translations.
                Component[] names = Arrays.stream(values).map(value -> ((CyclingOption) cycling).display(value))
                        .toArray(Component[]::new);
                Class enumType = type;
                return builder(enumType, option, path)
                        .setBinding((storage, value) -> ((CyclingOption) cycling).applyValue(value),
                                storage -> cycling.currentValue())
                        .setControl(o -> new CyclingControl((OptionImpl) o, enumType, names))
                        .build();
            }
            // Other value lists (numbers, a subset of an enum, resolutions): a slider over the list's indices.
            int last = Math.max(values.length - 1, 0);
            return builder(Integer.class, option, path)
                    .setBinding((storage, index) -> {
                                if (values.length > 0) {
                                    ((CyclingOption) cycling).applyValue(values[Math.max(0, Math.min(index, last))]);
                                }
                            },
                            storage -> Math.max(0, Arrays.asList(values).indexOf(cycling.currentValue())))
                    .setControl(o -> new SliderControl(o, 0, Math.max(last, 1), 1,
                            index -> values.length == 0 ? Component.empty()
                                    : ((CyclingOption) cycling).display(values[Math.max(0, Math.min(index, last))])))
                    .setEnabledPredicate(() -> option.isAvailable() && option.isActivatable() && values.length > 1)
                    .build();
        }
        Initializer.LOGGER.warn("No Embeddium control for Helios option {}", option.getName().getString());
        return null;
    }

    /**
     * Vanilla options on Embeddium's screen that keep working under Vulkan: they only set vanilla options, which
     * VulkanMod honours. The others (fullscreen and its resolution, graphics, smooth lighting, weather, leaves,
     * vignette) depend on Embeddium's renderer or clash with VulkanMod's window handling.
     */
    private static final java.util.Set<String> VULKAN_USABLE = java.util.Set.of(
            "render_distance", "simulation_distance", "brightness", "gui_scale", "vsync", "max_frame_rate",
            "view_bobbing", "attack_indicator", "autosave_indicator", "clouds", "particles", "biome_blend",
            "entity_distance", "entity_shadows", "mipmap_levels");

    /** Whether Embeddium's own page shows a working copy of {@code option}, so VulkanMod's pages leave it out. */
    private static boolean shownByEmbeddium(Option<?> option, boolean vulkan) {
        if (option.isSharedWithEmbeddium()) {
            return true; // Embeddium's copy drives VulkanMod too (SharedRenderSettings)
        }
        String id = option.getEmbeddiumId();
        return id != null && (!vulkan || VULKAN_USABLE.contains(id));
    }

    /** Embeddium option ids whose values VulkanMod also reads, see SharedRenderSettings. */
    private static final java.util.Set<String> SHARED_WITH_VULKANMOD = java.util.Set.of(
            "chunk_update_threads", "block_face_culling", "entity_culling", "cpu_render_ahead_limit");

    private static final java.lang.reflect.Field ENABLED;
    private static final java.lang.reflect.Field TOOLTIP;

    static {
        java.lang.reflect.Field enabled = null;
        java.lang.reflect.Field tooltip = null;
        try {
            enabled = OptionImpl.class.getDeclaredField("enabled");
            tooltip = OptionImpl.class.getDeclaredField("tooltip");
            enabled.setAccessible(true);
            tooltip.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Initializer.LOGGER.warn("Cannot disable Embeddium's options under Vulkan; this Embeddium version differs", e);
            enabled = null;
            tooltip = null;
        }
        ENABLED = enabled;
        TOOLTIP = tooltip;
    }

    /** Mods whose rendering mixins OpenGlOnlyMixinGate cancels under Vulkan, so their Embeddium options do nothing. */
    private static final java.util.Set<String> OPENGL_ONLY_ADDONS = java.util.Set.of(
            "chloride", "flerovium", "acceleratedrendering");

    static void disableAddonOptions(OptionPage page) {
        if (!BackendSelection.isVulkan()) return;
        String pageMod = page.getId().getModId();
        for (var option : page.getOptions()) {
            String optionMod = option.getId() == null ? "" : option.getId().getModId();
            String storage = option.getStorage().getClass().getName();
            if (OPENGL_ONLY_ADDONS.contains(pageMod) || OPENGL_ONLY_ADDONS.contains(optionMod)
                    || storage.startsWith("me.srrapero720.chloride.")) {
                markUnavailable(option);
            }
        }
    }

    private static void markUnavailable(me.jellysquid.mods.sodium.client.gui.options.Option<?> option) {
        if (ENABLED == null || !(option instanceof OptionImpl<?, ?> impl)) return;
        try {
            ENABLED.set(impl, (java.util.function.BooleanSupplier) () -> false);
            Component note = Component.translatable("vulkanmod.options.unavailable.vulkan");
            Component tooltip = impl.getTooltip();
            if (tooltip == null || !tooltip.getString().contains(note.getString())) {
                TOOLTIP.set(impl, tooltip == null ? note : Component.empty().append(tooltip).append("\n").append(note));
            }
        } catch (IllegalAccessException e) {
            Initializer.LOGGER.warn("Cannot disable Embeddium option {}", impl.getId(), e);
        }
    }

    /** Embeddium's own options (vanilla and Embeddium ids) do nothing under Vulkan: grey them out with a note. */
    private static void disableUnderVulkan(me.jellysquid.mods.sodium.client.gui.options.Option<?> option) {
        if (ENABLED == null || !(option instanceof OptionImpl<?, ?> impl)) {
            return;
        }
        String modId = impl.getId() == null ? null : impl.getId().getModId();
        if (!"minecraft".equals(modId) && !"embeddium".equals(modId) && !"sodium".equals(modId)) {
            return;
        }
        String path = impl.getId().getPath();
        if (("embeddium".equals(modId) && SHARED_WITH_VULKANMOD.contains(path))
                || ("minecraft".equals(modId) && VULKAN_USABLE.contains(path))) {
            return; // works under Vulkan too (a plain vanilla option, or one VulkanMod reads), so it stays usable
        }
        markUnavailable(option);
    }

    private static <T> OptionImpl.Builder<Object, T> builder(Class<T> type, Option<?> option, String path) {
        Component tooltip = option.getTooltip();
        return OptionImpl.<Object, T>createBuilder(type, Storage.INSTANCE)
                .setId(OptionIdentifier.create(NAMESPACE, path, type))
                .setName(option.getName())
                .setTooltip(tooltip != null ? tooltip : Component.empty())
                .setEnabledPredicate(() -> option.isAvailable() && option.isActivatable());
    }

    /** VulkanMod options store through their own setters; saving writes VulkanMod's and vanilla's settings files. */
    private enum Storage implements OptionStorage<Object> {
        INSTANCE;

        @Override
        public Object getData() {
            return this;
        }

        @Override
        public void save() {
            Initializer.CONFIG.write();
            Minecraft.getInstance().options.save();
        }
    }
}
