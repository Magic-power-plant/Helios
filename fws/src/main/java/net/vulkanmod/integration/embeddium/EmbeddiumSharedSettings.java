package net.vulkanmod.integration.embeddium;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.client.gui.SodiumGameOptions;
import net.minecraftforge.fml.loading.FMLPaths;
import net.vulkanmod.Initializer;
import net.vulkanmod.config.Config;
import net.vulkanmod.config.SharedRenderSettings;
import org.jetbrains.annotations.Nullable;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads and seeds the settings VulkanMod shares with Embeddium (see {@code SharedRenderSettings}). Touches Embeddium
 * classes; only reached through {@link EmbeddiumCompat} when Embeddium is installed.
 */
final class EmbeddiumSharedSettings {
    /** Embeddium's settings before it has loaded them (Helios's renderer starts first), read once from its file. */
    private static JsonObject earlySnapshot;
    private static boolean earlySnapshotRead;

    private EmbeddiumSharedSettings() {
    }

    @Nullable
    private static SodiumGameOptions live() {
        try {
            return SodiumClientMod.options();
        } catch (IllegalStateException notYetLoaded) {
            return null;
        }
    }

    @Nullable
    private static JsonObject early(String section) {
        if (!earlySnapshotRead) {
            earlySnapshotRead = true;
            Path file = FMLPaths.CONFIGDIR.get().resolve("embeddium-options.json");
            if (Files.isRegularFile(file)) {
                try (Reader reader = Files.newBufferedReader(file)) {
                    earlySnapshot = JsonParser.parseReader(reader).getAsJsonObject();
                } catch (Exception e) {
                    Initializer.LOGGER.warn("Could not read {} before Embeddium loaded it", file, e);
                }
            }
        }
        return earlySnapshot != null && earlySnapshot.has(section) ? earlySnapshot.getAsJsonObject(section) : null;
    }

    private static int earlyInt(String section, String key, int fallback) {
        JsonObject object = early(section);
        return object != null && object.has(key) ? object.get(key).getAsInt() : fallback;
    }

    private static boolean earlyBoolean(String section, String key, boolean fallback) {
        JsonObject object = early(section);
        return object != null && object.has(key) ? object.get(key).getAsBoolean() : fallback;
    }

    static int builderThreads(int fallback) {
        SodiumGameOptions options = live();
        return options != null ? options.performance.chunkBuilderThreads
                : earlyInt("performance", "chunk_builder_threads", fallback);
    }

    static boolean backFaceCulling(boolean fallback) {
        SodiumGameOptions options = live();
        return options != null ? options.performance.useBlockFaceCulling
                : earlyBoolean("performance", "use_block_face_culling", fallback);
    }

    static boolean entityCulling(boolean fallback) {
        SodiumGameOptions options = live();
        return options != null ? options.performance.useEntityCulling
                : earlyBoolean("performance", "use_entity_culling", fallback);
    }

    static int frameQueue(int fallback) {
        SodiumGameOptions options = live();
        return options != null ? options.advanced.cpuRenderAheadLimit
                : earlyInt("advanced", "cpu_render_ahead_limit", fallback);
    }

    /**
     * The first time Embeddium is seen, carries Helios's values for the shared settings over to Embeddium's
     * file, which is their only home from then on.
     */
    static void importOnce() {
        Config config = Initializer.CONFIG;
        SodiumGameOptions options = live();
        if (config == null || config.embeddiumSettingsImported || options == null || options.isReadOnly()) {
            return;
        }
        options.performance.chunkBuilderThreads = config.builderThreads;
        options.performance.useBlockFaceCulling = config.backFaceCulling;
        options.performance.useEntityCulling = config.entityCulling;
        options.advanced.cpuRenderAheadLimit = SharedRenderSettings.frameQueueSize();
        try {
            options.writeChanges();
        } catch (Exception e) {
            Initializer.LOGGER.warn("Could not write Helios's shared settings into Embeddium's settings", e);
            return;
        }
        config.embeddiumSettingsImported = true;
        config.write();
        Initializer.LOGGER.info("Imported Helios's chunk builder threads, culling and render queue settings into Embeddium's");
    }
}
