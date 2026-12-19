package net.vulkanmod.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.vulkanmod.config.video.VideoModeManager;
import net.vulkanmod.config.video.VideoModeSet;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

public class Config {
    public VideoModeSet.VideoMode videoMode = VideoModeManager.getFirstAvailable().getVideoMode();
    public int windowMode = 0;

    public int advCulling = 2;
    public boolean indirectDraw = true;

    public boolean uniqueOpaqueLayer = true;
    public boolean entityCulling = true;
    public int device = -1;

    public int ambientOcclusion = 1;
    /** Zero lets the renderer choose the number of frames in flight for the selected device. */
    public int frameQueueSize = 0;
    /** Zero selects the surface default. Positive choices request a minimum where supported. */
    private static final List<Integer> SWAPCHAIN_IMAGE_COUNTS = List.of(0, 4, 6);
    public int swapchainImages = 0;
    public int builderThreads = 0;

    public boolean backFaceCulling = true;
    public boolean textureAnimations = true;
    public boolean particlePacked = false;
    /** VulkanMod's shared settings have been copied into Embeddium's once (see SharedRenderSettings). */
    public boolean embeddiumSettingsImported = false;

    private static final String PARTICLE_OVERRIDE = System.getProperty("vulkanmod.particlePacked");
    private static final boolean PACKED_OVERRIDE = Boolean.parseBoolean(PARTICLE_OVERRIDE);

    public boolean usePackedParticles() {
        return particlePackingOverridden() ? PACKED_OVERRIDE : particlePacked;
    }

    public static boolean particlePackingOverridden() {
        return PARTICLE_OVERRIDE != null;
    }

    public void write() {

        if(!Files.exists(CONFIG_PATH.getParent())) {
            try {
                Files.createDirectories(CONFIG_PATH.getParent());
            } catch (IOException e) {
                e.printStackTrace();
            }
        }

        try {
            Files.write(CONFIG_PATH, Collections.singleton(GSON.toJson(this)));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static Path CONFIG_PATH;

    public static Integer[] swapchainImageChoices() {
        return SWAPCHAIN_IMAGE_COUNTS.toArray(Integer[]::new);
    }

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .excludeFieldsWithModifiers(Modifier.PRIVATE)
            .create();

    public static Config load(Path path) {
        Config config;
        Config.CONFIG_PATH = path;

        if (Files.exists(path)) {
            try {
                JsonElement root = JsonParser.parseString(Files.readString(path));
                if (root != null && root.isJsonPrimitive() && root.getAsJsonPrimitive().isString()) {
                    root = JsonParser.parseString(root.getAsString());
                }
                config = GSON.fromJson(root, Config.class);
                if (config != null && config.frameQueueSize != 0) {
                    config.frameQueueSize = Math.max(SharedRenderSettings.MIN_FRAME_QUEUE,
                            Math.min(SharedRenderSettings.MAX_FRAME_QUEUE, config.frameQueueSize));
                }
                if (config != null && !SWAPCHAIN_IMAGE_COUNTS.contains(config.swapchainImages)) {
                    config.swapchainImages = 0;
                }
            }
            catch (IOException | JsonParseException exception) {
                throw new RuntimeException(exception.getMessage());
            }
        }
        else {
            config = null;
        }

        return config;
    }

    public boolean hasDummyVideoMode() {
        return this.videoMode == null
                || this.videoMode.width <= 0
                || this.videoMode.height <= 0
                || this.videoMode.refreshRate <= 0;
    }

    public void refreshDefaultVideoModeIfNeeded() {
        if (hasDummyVideoMode()) {
            this.videoMode = VideoModeManager.getFirstAvailable().getVideoMode();
        }
    }
}
