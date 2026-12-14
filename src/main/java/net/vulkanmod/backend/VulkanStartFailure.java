package net.vulkanmod.backend;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraftforge.fml.loading.FMLPaths;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Tells the player that Vulkan failed to start and that the next launch will use OpenGL.
 * <p>
 * The init marker left behind by the failed start (see {@link BackendSelection}) makes the next launch fall back;
 * this only explains it, before the usual crash report. Minecraft's translations are not loaded this early, so
 * the message comes straight from this mod's language file for the language in {@code options.txt}.
 */
public final class VulkanStartFailure {
    private static final Logger LOGGER = LogManager.getLogger("Helios");
    private static final int MAX_REASON_LENGTH = 400;
    private static boolean reported;

    private VulkanStartFailure() {
    }

    public static synchronized void report(Throwable failure) {
        if (reported) {
            return;
        }
        reported = true;
        LOGGER.error("Vulkan failed to start; the next launch will use OpenGL", failure);
        try {
            JsonObject lang = loadLanguage();
            String title = lang.has("vulkanmod.backend.fallback.dialog.title")
                    ? lang.get("vulkanmod.backend.fallback.dialog.title").getAsString() : "Helios";
            String message = lang.has("vulkanmod.backend.fallback.dialog")
                    ? lang.get("vulkanmod.backend.fallback.dialog").getAsString() : "%s";
            TinyFileDialogs.tinyfd_messageBox(sanitize(title), sanitize(String.format(message, reason(failure))),
                    "ok", "error", false);
        } catch (Throwable t) {
            LOGGER.warn("Unable to show the Vulkan start failure dialog", t);
        }
    }

    private static String reason(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String text = root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
        return text.length() > MAX_REASON_LENGTH ? text.substring(0, MAX_REASON_LENGTH) + "..." : text;
    }

    /** tinyfd refuses quotes in its text arguments. */
    private static String sanitize(String text) {
        return text.replace('"', '”').replace('\'', '’');
    }

    private static JsonObject loadLanguage() {
        JsonObject lang = readLanguage(selectedLanguage());
        if (lang == null) {
            lang = readLanguage("en_us");
        }
        return lang != null ? lang : new JsonObject();
    }

    private static String selectedLanguage() {
        try {
            Path options = FMLPaths.GAMEDIR.get().resolve("options.txt");
            if (Files.isRegularFile(options)) {
                for (String line : Files.readAllLines(options, StandardCharsets.UTF_8)) {
                    if (line.startsWith("lang:")) {
                        return line.substring("lang:".length()).trim().toLowerCase(Locale.ROOT);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "en_us";
    }

    private static JsonObject readLanguage(String code) {
        String path = "/assets/vulkanmod/lang/" + code + ".json";
        try (InputStream in = VulkanStartFailure.class.getResourceAsStream(path)) {
            return in == null ? null : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Throwable t) {
            return null;
        }
    }
}
