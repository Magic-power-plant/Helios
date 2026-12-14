package net.vulkanmod.backend;

import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.loading.LoadingModList;
import net.vulkanmod.integration.opengl.GlRedirectLaunchState;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Cold backend switch.
 * <p>
 * The backend is resolved once per launch, before any mixin is applied, from (highest priority first):
 * the {@code -Dvulkanmod.backend=vulkan|opengl} JVM property, {@code config/vulkanmod_backend.properties},
 * then the default {@link RenderBackend#VULKAN}. Changing the selection only writes the file; the running
 * session keeps its backend until the game is restarted.
 * <p>
 * Automatic fallback: a marker file is written when the Vulkan window starts being created and removed once the
 * renderer is fully initialised. If a launch finds the marker, the previous Vulkan start never completed (an error
 * or a driver crash), so this launch and the following ones use OpenGL until the player switches back. A backend
 * forced with the JVM property is never overridden.
 * <p>
 * This class must stay free of Minecraft client and Vulkan dependencies: the mixin plugin loads it
 * before the game classes are transformed.
 */
public final class BackendSelection {
    public static final String FILE_NAME = "vulkanmod_backend.properties";
    public static final String SYSTEM_PROPERTY = "vulkanmod.backend";
    public static final String VULKAN_INIT_MARKER = "vulkanmod_vulkan_init.marker";
    private static final String KEY = "backend";
    private static final RenderBackend DEFAULT = RenderBackend.VULKAN;
    private static final Logger LOGGER = LogManager.getLogger("VulkanMod");

    private static RenderBackend active;
    private static RenderBackend next;
    private static boolean fellBackToOpenGl;
    private static boolean embeddiumNeedsRestart;

    private BackendSelection() {
    }

    /** The transformation service runs before Embeddium reads its mixin settings. */
    public static synchronized void prepareBeforeScan() {
        if (active == null) resolve(true);
    }

    /** Backend used by this session. Fixed after the first call. */
    public static synchronized RenderBackend active() {
        if (active == null) {
            resolve(false);
        }
        return active;
    }

    public static boolean isVulkan() {
        return active() == RenderBackend.VULKAN;
    }

    public static boolean isOpenGl() {
        return active() == RenderBackend.OPENGL;
    }

    /** Backend the next launch will use. */
    public static synchronized RenderBackend next() {
        if (active == null) {
            resolve(false);
        }
        return next;
    }

    public static synchronized boolean restartRequired() {
        return next() != active();
    }

    /** Whether this session uses OpenGL because the previous Vulkan start did not complete. */
    public static synchronized boolean fellBackToOpenGl() {
        active();
        return fellBackToOpenGl;
    }

    /**
     * Whether this session uses OpenGL because Vulkan was selected while Embeddium's renderer was still on: its
     * settings file has just been adjusted, and the next launch uses Vulkan.
     */
    public static synchronized boolean embeddiumNeedsRestart() {
        active();
        return embeddiumNeedsRestart;
    }

    /** Called when the Vulkan start begins; the marker stays behind if it never completes. */
    public static void markVulkanInitStarted() {
        Path marker = marker();
        try {
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "Vulkan initialisation in progress. If this file remains, the next launch uses OpenGL.\n",
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to write {}; automatic OpenGL fallback is unavailable", marker, e);
        }
    }

    /** Called once the Vulkan renderer is fully initialised. */
    public static void markVulkanInitFinished() {
        deleteMarker();
    }

    /** Persists the backend for the next launch. Does not affect the running session. */
    public static synchronized void setNext(RenderBackend backend) {
        if (backend == null || backend == next()) {
            return;
        }
        if (writeFile(backend)) {
            next = backend;
            LOGGER.info("Rendering backend for next launch set to {} (current session: {})", backend.id(), active.id());
            syncEmbeddium();
        }
    }

    private static void resolve(boolean beforeScan) {
        var frozen = GlRedirectLaunchState.current();
        if (frozen != null) {
            active = frozen.vulkanBackend() ? RenderBackend.VULKAN : RenderBackend.OPENGL;
            next = frozen.nextVulkan() ? RenderBackend.VULKAN : RenderBackend.OPENGL;
            fellBackToOpenGl = frozen.fallback();
            embeddiumNeedsRestart = frozen.embeddiumRestart();
            return;
        }
        RenderBackend fromFile = readFile();
        next = fromFile != null ? fromFile : DEFAULT;

        String property = System.getProperty(SYSTEM_PROPERTY);
        RenderBackend fromProperty = RenderBackend.parse(property);
        if (property != null && fromProperty == null) {
            LOGGER.warn("Ignoring invalid -D{}={}; expected vulkan or opengl", SYSTEM_PROPERTY, property);
        }

        if (fromProperty != null) {
            active = fromProperty;
            LOGGER.info("Rendering backend: {} (from -D{})", active.id(), SYSTEM_PROPERTY);
        } else if (next == RenderBackend.VULKAN && Files.exists(marker())) {
            LOGGER.warn("The previous Vulkan start did not complete ({} found); falling back to OpenGL", VULKAN_INIT_MARKER);
            active = RenderBackend.OPENGL;
            fellBackToOpenGl = true;
            if (writeFile(RenderBackend.OPENGL)) {
                next = RenderBackend.OPENGL;
            }
            deleteMarker();
            LOGGER.info("Rendering backend: {} (automatic fallback)", active.id());
        } else {
            active = next;
            LOGGER.info("Rendering backend: {} (from {})", active.id(), fromFile != null ? FILE_NAME : "default");
        }

        if (hasEmbeddium()) {
            if (beforeScan) {
                // The current override may differ from the saved next launch. Oculus also reads these
                // mixin decisions, so configure this launch before publishing the renderer choice.
                net.vulkanmod.integration.embeddium.EmbeddiumRendererToggle.sync(configDir(), active == RenderBackend.VULKAN);
                if (active == RenderBackend.OPENGL
                        || net.vulkanmod.integration.embeddium.EmbeddiumRendererToggle.isRendererDisabled(configDir())) return;
            }
            // Embeddium read its mixin settings at this launch's start (or is about to): if they still enable its
            // renderer, running Vulkan alongside it would crash. Use OpenGL once; the settings are fixed below.
            if (active == RenderBackend.VULKAN
                    && !net.vulkanmod.integration.embeddium.EmbeddiumRendererToggle.isRendererDisabled(configDir())) {
                LOGGER.warn("Vulkan selected but Embeddium's renderer is still enabled; using OpenGL for this launch, "
                        + "Vulkan from the next one");
                active = RenderBackend.OPENGL;
                embeddiumNeedsRestart = true;
            }
            syncEmbeddium();
        }
    }

    /** Embeddium's mixin settings follow the backend of the next launch. */
    private static void syncEmbeddium() {
        if (hasEmbeddium()) {
            net.vulkanmod.integration.embeddium.EmbeddiumRendererToggle.sync(configDir(), next == RenderBackend.VULKAN);
        }
    }

    private static boolean hasEmbeddium() {
        var launch = GlRedirectLaunchState.current();
        if (launch != null) return launch.mods().has("embeddium");
        var mods = LoadingModList.get();
        return mods != null && mods.getModFileById("embeddium") != null;
    }

    private static RenderBackend readFile() {
        Path file = file();
        if (!Files.isRegularFile(file)) {
            return null;
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("Failed to read {}; using default backend", file, e);
            return null;
        }
        String value = properties.getProperty(KEY);
        RenderBackend backend = RenderBackend.parse(value);
        if (backend == null && value != null) {
            LOGGER.warn("Ignoring invalid {}={} in {}; expected vulkan or opengl", KEY, value, file);
        }
        return backend;
    }

    private static boolean writeFile(RenderBackend backend) {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                writer.write("# VulkanMod rendering backend: vulkan or opengl. Takes effect after a restart.\n");
                writer.write("# opengl disables every VulkanMod renderer hook and runs the vanilla OpenGL renderer.\n");
                writer.write(KEY + "=" + backend.id() + "\n");
            }
            return true;
        } catch (IOException e) {
            LOGGER.error("Failed to write {}", file, e);
            return false;
        }
    }

    private static void deleteMarker() {
        Path marker = marker();
        try {
            Files.deleteIfExists(marker);
        } catch (IOException e) {
            LOGGER.warn("Failed to delete {}", marker, e);
        }
    }

    private static Path file() {
        return configDir().resolve(FILE_NAME);
    }

    private static Path marker() {
        return configDir().resolve(VULKAN_INIT_MARKER);
    }

    private static Path configDir() {
        try {
            return FMLPaths.CONFIGDIR.get();
        } catch (Throwable t) {
            return Path.of("config");
        }
    }
}
