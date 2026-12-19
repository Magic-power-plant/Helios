package net.vulkanmod.shaderpack;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Client-side owner of the selected shaderpack. The loaded pack is independent of Minecraft's resource-pack
 * stack and is overlaid only while shader sources are read, so a broken pack can fall back without replacing
 * the user's ordinary resource packs.
 */
public final class ShaderPackManager {
    private static final Logger LOGGER = LogManager.getLogger("HeliosShaderPacks");
    private static volatile ShaderPackManager instance;

    private final Path gameDirectory;
    private final Path configDirectory;
    private volatile ShaderPackConfig config;
    private volatile ShaderPack activePack;

    private ShaderPackManager(Path gameDirectory, Path configDirectory) {
        this.gameDirectory = Objects.requireNonNull(gameDirectory, "gameDirectory").toAbsolutePath().normalize();
        this.configDirectory = Objects.requireNonNull(configDirectory, "configDirectory").toAbsolutePath().normalize();
    }

    public static synchronized void initialize(Path gameDirectory, Path configDirectory) {
        if (instance != null && instance.gameDirectory.equals(gameDirectory.toAbsolutePath().normalize())
                && instance.configDirectory.equals(configDirectory.toAbsolutePath().normalize())) {
            return;
        }
        shutdown();
        ShaderPackManager manager = new ShaderPackManager(gameDirectory, configDirectory);
        instance = manager;
        manager.reload();
    }

    public static void registerReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) resources -> reload());
    }

    public static synchronized void reload() {
        ShaderPackManager manager = instance;
        if (manager == null) {
            return;
        }
        Path configFile = manager.configDirectory.resolve(ShaderPackConfig.FILE_NAME);
        try {
            manager.config = ShaderPackConfig.load(configFile);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Failed to read shaderpack configuration {}; keeping the previous pack", configFile, failure);
            return;
        }

        ShaderPackConfig next = manager.config;
        if (!next.enabled() || next.pack().isBlank()) {
            manager.replacePack(null);
            return;
        }

        ShaderPack candidate = null;
        try {
            ShaderPackRepository repository = new ShaderPackRepository(manager.gameDirectory.resolve("shaderpacks"));
            ShaderPackEntry entry = repository.resolve(next.pack());
            if (entry == null) {
                throw new IOException("Shaderpack '" + next.pack() + "' was not found in " + repository.directory());
            }
            candidate = ShaderPack.load(entry, next.options());
            manager.replacePack(candidate);
            candidate = null;
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Failed to load shaderpack '{}'; keeping the previous pack", next.pack(), failure);
        } finally {
            if (candidate != null) {
                try {
                    candidate.close();
                } catch (IOException closeFailure) {
                    failure(closeFailure);
                }
            }
        }
    }

    public static synchronized void shutdown() {
        ShaderPackManager manager = instance;
        if (manager == null) {
            return;
        }
        instance = null;
        manager.replacePack(null);
    }

    public static ShaderPackManager getInstance() {
        return instance;
    }

    public static ShaderPack getActivePack() {
        ShaderPackManager manager = instance;
        return manager == null ? null : manager.activePack;
    }

    public ShaderPackConfig config() {
        return config;
    }

    public Path gameDirectory() {
        return gameDirectory;
    }

    public Path configDirectory() {
        return configDirectory;
    }

    /**
     * Reads a shader resource from the selected pack first, then from Minecraft's active resource packs.
     * Shaderpack sources are preprocessed before they reach the backend-specific GLSL converter.
     */
    public static synchronized String loadSource(ResourceProvider resources, ResourceLocation location) throws IOException {
        Objects.requireNonNull(resources, "resources");
        Objects.requireNonNull(location, "location");
        String packSource = readActiveSource(location);
        if (packSource != null) {
            return packSource;
        }

        String source;
        try (Reader reader = resources.openAsReader(location)) {
            source = readFully(reader);
        }
        ShaderPack pack = getActivePack();
        return pack == null ? source : pack.preprocessSource(source, location.toString());
    }

    /** Returns selected-pack source for an enabled resource, or {@code null} to use the normal resource stack. */
    public static synchronized String readActiveSource(ResourceLocation location) throws IOException {
        Objects.requireNonNull(location, "location");
        ShaderPack pack = getActivePack();
        String path = packPath(location);
        if (pack == null || path.isEmpty() || !pack.contains(path) || !pack.isPathEnabled(path)) {
            return null;
        }
        return pack.read(path);
    }

    /** Returns a stable diagnostic name without retaining a pack across reloads. */
    public static String describeActivePack() {
        ShaderPack pack = getActivePack();
        return pack == null ? "none" : pack.name();
    }

    public static String packPath(ResourceLocation location) {
        return "minecraft".equals(location.getNamespace()) ? location.getPath() : "";
    }

    private static String readFully(Reader reader) throws IOException {
        StringBuilder result = new StringBuilder();
        char[] buffer = new char[8192];
        int read;
        while ((read = reader.read(buffer)) >= 0) {
            result.append(buffer, 0, read);
        }
        return result.toString();
    }

    private void replacePack(ShaderPack replacement) {
        ShaderPack previous = activePack;
        activePack = replacement;
        if (previous != null) {
            try {
                previous.close();
            } catch (IOException failure) {
                LOGGER.warn("Failed to close shaderpack '{}'", previous.name(), failure);
            }
        }
        if (replacement == null) {
            LOGGER.info("Shaderpack disabled");
        } else {
            LOGGER.info("Loaded shaderpack '{}' ({} programs)", replacement.name(), replacement.programs().size());
        }
    }

    private static void failure(IOException exception) {
        LOGGER.warn("Failed to close a shaderpack", exception);
    }
}
