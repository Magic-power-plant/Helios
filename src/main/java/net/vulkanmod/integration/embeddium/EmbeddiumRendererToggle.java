package net.vulkanmod.integration.embeddium;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns Embeddium's renderer off while the Vulkan backend is selected, through Embeddium's own mixin settings file:
 * both replace the same vanilla rendering code, so only one of them may run. Its settings screen hook stays on.
 * Embeddium reads the file once, early in each launch, so the file always describes the selection of the
 * <em>next</em> launch. Helios owns only the lines between its markers; the rest of the file is left alone.
 * <p>
 * Plain Java on purpose: called from {@code BackendSelection}, before game classes are transformed.
 */
public final class EmbeddiumRendererToggle {
    public static final String FILE_NAME = "embeddium-mixins.properties";
    private static final String BEGIN = "# >>> Helios: managed automatically, Embeddium's renderer is off while the Vulkan backend is selected";
    private static final String END = "# <<< Helios";
    // Recognize blocks written before the Helios rename so existing configs are migrated cleanly.
    private static final String LEGACY_BEGIN = "# >>> VulkanMod: managed automatically, Embeddium's renderer is off while the Vulkan backend is selected";
    private static final String LEGACY_END = "# <<< VulkanMod";
    /**
     * Embeddium mixin rules that conflict with VulkanMod's renderer. Disabling a rule force-disables its children,
     * so {@code features} is split around {@code features.gui.hooks.settings}, which opens Embeddium's video settings.
     */
    private static final List<String> DISABLED_RULES = List.of(
            "core",
            "workarounds",
            "features.gui.hooks.console",
            "features.gui.hooks.debug",
            "features.gui.screen",
            "features.model",
            "features.options",
            "features.render",
            "features.shader",
            "features.textures",
            "features.world");
    private static final Logger LOGGER = LogManager.getLogger("Helios");

    private EmbeddiumRendererToggle() {
    }

    /** Whether the file currently turns Embeddium's renderer off (as Embeddium read it at this launch's start). */
    public static boolean isRendererDisabled(Path configDir) {
        Path file = configDir.resolve(FILE_NAME);
        try {
            return Files.isRegularFile(file) && Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                    .anyMatch(line -> line.equals(BEGIN) || line.equals(LEGACY_BEGIN));
        } catch (IOException e) {
            LOGGER.warn("Could not read {}", file, e);
            return false;
        }
    }

    /** Writes or removes Helios's block so the next launch matches {@code vulkanSelected}. */
    public static void sync(Path configDir, boolean vulkanSelected) {
        Path file = configDir.resolve(FILE_NAME);
        try {
            List<String> lines = Files.isRegularFile(file) ? Files.readAllLines(file, StandardCharsets.UTF_8) : List.of();
            List<String> kept = new ArrayList<>(lines.size() + DISABLED_RULES.size() + 2);
            boolean inBlock = false;
            for (String line : lines) {
                if (line.equals(BEGIN) || line.equals(LEGACY_BEGIN)) {
                    inBlock = true;
                } else if (inBlock) {
                    if (line.equals(END) || line.equals(LEGACY_END)) {
                        inBlock = false;
                    }
                } else {
                    kept.add(line);
                }
            }
            if (vulkanSelected) {
                // Last in the file: java.util.Properties keeps the last value of a repeated key.
                kept.add(BEGIN);
                for (String rule : DISABLED_RULES) {
                    kept.add("mixin." + rule + "=false");
                }
                kept.add(END);
            }
            if (kept.equals(lines)) {
                return;
            }
            Files.createDirectories(configDir);
            Files.write(file, kept, StandardCharsets.UTF_8);
            LOGGER.info("{} Embeddium's renderer for the next launch ({})", vulkanSelected ? "Turned off" : "Restored", file);
        } catch (IOException e) {
            LOGGER.warn("Could not update {}; Embeddium and the Vulkan backend may conflict", file, e);
        }
    }
}
