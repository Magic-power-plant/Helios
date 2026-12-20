package net.vulkanmod.shaderpack.gui;

import net.vulkanmod.shaderpack.ShaderPackConfig;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShaderPackUiModelTest {
    private static final Map<String, String> DEFAULTS = Map.of(
            "SHADOWS", "true", "QUALITY", "1", "LABEL", "Standard");
    private static final Map<String, String> PROPERTIES = Map.of(
            "profile.HIGH", "SHADOWS=false QUALITY=2",
            "profile.LOW", "QUALITY=0",
            "screen.settings.QUALITY", "[1 2 4] 2",
            "screen.settings.columns", "2",
            "screen.performance.SHADOWS", "[true false] false");

    @Test
    void discoversProfilesScreensAndSensibleControlTypes() {
        ShaderPackUiModel model = ShaderPackUiModel.create(DEFAULTS, PROPERTIES, "high", "SETTINGS",
                Map.of("QUALITY", "3", "SHADOWS", "invalid", "UNLISTED_MACRO", "7"));

        assertEquals(List.of("HIGH", "LOW"), model.profiles());
        assertEquals(List.of("performance", "settings"), model.screens());
        assertEquals("HIGH", model.profile());
        assertEquals("settings", model.screen());
        assertEquals("3", model.value("QUALITY"), "Explicit saved values should take precedence on load");
        assertEquals("false", model.value("SHADOWS"), "Selected profile assignments should override stored values");
        assertEquals(ShaderPackUiModel.OptionType.BOOLEAN, definition(model, "SHADOWS").type());
        assertEquals(ShaderPackUiModel.OptionType.NUMBER, definition(model, "QUALITY").type());
        assertEquals(ShaderPackUiModel.OptionType.TEXT, definition(model, "LABEL").type());
        assertEquals(List.of("QUALITY"), model.visibleOptions().stream().map(ShaderPackUiModel.Option::name).toList());
        assertEquals(List.of("SHADOWS"), model.withScreen("performance").visibleOptions().stream()
                .map(ShaderPackUiModel.Option::name).toList());

        ShaderPackUiModel withoutOverride = ShaderPackUiModel.create(DEFAULTS, PROPERTIES, "HIGH", "", Map.of());
        assertEquals("2", withoutOverride.value("QUALITY"));
        assertEquals("false", withoutOverride.value("SHADOWS"));
    }

    @Test
    void cyclesProfilesAndRestoresDefaultsForProfileControlledOptions() {
        ShaderPackUiModel model = ShaderPackUiModel.create(DEFAULTS, PROPERTIES, "", "", Map.of());

        ShaderPackUiModel high = model.cycleProfile();
        assertEquals("HIGH", high.profile());
        assertEquals("false", high.value("SHADOWS"));
        assertEquals("2", high.value("QUALITY"));

        ShaderPackUiModel low = high.cycleProfile();
        assertEquals("LOW", low.profile());
        assertEquals("true", low.value("SHADOWS"));
        assertEquals("0", low.value("QUALITY"));

        ShaderPackUiModel restored = low.cycleProfile();
        assertEquals("", restored.profile());
        assertEquals("true", restored.value("SHADOWS"));
        assertEquals("1", restored.value("QUALITY"));
    }

    @Test
    void cyclesScreensAndRejectsUnknownSelections() {
        ShaderPackUiModel model = ShaderPackUiModel.create(DEFAULTS, PROPERTIES, "missing", "missing", Map.of());

        assertEquals("", model.profile());
        assertEquals("", model.screen());
        assertEquals("performance", model.cycleScreen().screen());
        assertEquals("settings", model.cycleScreen().cycleScreen().screen());
        assertEquals("", model.withScreen("unknown").screen());
    }

    @Test
    void validatesEditsAndPreservesUnlistedMacroOverrides() {
        ShaderPackUiModel model = ShaderPackUiModel.create(DEFAULTS, PROPERTIES, "", "",
                Map.of("UNLISTED_MACRO", "7"));

        assertEquals("false", model.cycleBoolean("SHADOWS").value("SHADOWS"));
        ShaderPackUiModel invalidStored = ShaderPackUiModel.create(DEFAULTS, PROPERTIES, "", "",
                Map.of("SHADOWS", "invalid"));
        assertEquals("true", invalidStored.value("SHADOWS"));
        assertSame(model, model.withOption("QUALITY", "not-a-number"));
        assertSame(model, model.withOption("SHADOWS", "maybe"));
        assertSame(model, model.withOption("LABEL", " "));
        assertEquals("0.5", model.withOption("QUALITY", "0.5").value("QUALITY"));
        assertEquals("Custom text", model.withOption("LABEL", "Custom text").value("LABEL"));

        ShaderPackConfig config = model.toConfig(false, "Pack.zip");
        assertFalse(config.enabled());
        assertEquals("Pack.zip", config.pack());
        assertEquals("7", config.options().get("UNLISTED_MACRO"));
        assertEquals("1", config.options().get("QUALITY"));
    }

    @Test
    void emptyPackMetadataProducesSafeDefaults() {
        ShaderPackUiModel model = ShaderPackUiModel.create(Map.of(), Map.of(), null, null, Map.of());

        assertTrue(model.profiles().isEmpty());
        assertTrue(model.screens().isEmpty());
        assertTrue(model.options().isEmpty());
        assertEquals("", model.profile());
        assertEquals("", model.screen());
        assertTrue(model.toConfig(true, "Pack").options().isEmpty());
    }

    private static ShaderPackUiModel.Option definition(ShaderPackUiModel model, String name) {
        return model.options().stream().filter(option -> option.name().equals(name)).findFirst().orElseThrow();
    }
}
