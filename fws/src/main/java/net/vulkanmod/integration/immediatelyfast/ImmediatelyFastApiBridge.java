package net.vulkanmod.integration.immediatelyfast;

import net.raphimc.immediatelyfastapi.ApiAccess;
import net.raphimc.immediatelyfastapi.BatchingAccess;
import net.raphimc.immediatelyfastapi.ConfigAccess;
import net.raphimc.immediatelyfastapi.ImmediatelyFastApi;
import org.apache.logging.log4j.LogManager;

import java.lang.reflect.Field;

/** Loaded only by the optional Vulkan-only Forge entrypoint mixin, never when ImmediatelyFast is absent. */
public final class ImmediatelyFastApiBridge {
    private ImmediatelyFastApiBridge() {
    }

    public static synchronized void install() {
        ApiAccess original = ImmediatelyFastApi.getApiImpl();
        if (original instanceof DisabledApiAccess) {
            return;
        }
        try {
            // 1.5.5 initializes this registry in its mixin plugin, before mod construction. Its public setter
            // deliberately rejects a second registration; retain that initialization and only wrap its result.
            Field registry = ImmediatelyFastApi.class.getDeclaredField("API_IMPL");
            registry.setAccessible(true);
            registry.set(null, new DisabledApiAccess(original));
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Could not install ImmediatelyFast's Vulkan API bridge", e);
        }
        LogManager.getLogger("Helios").info(
                "ImmediatelyFast remains loaded; its rendering optimizations and batching API are disabled for the Vulkan backend");
    }

    private record DisabledApiAccess(ConfigAccess config, ConfigAccess runtimeConfig) implements ApiAccess {
        private DisabledApiAccess(ApiAccess original) {
            this(new DisabledConfigAccess(original.getConfig()), new DisabledConfigAccess(original.getRuntimeConfig()));
        }

        @Override
        public BatchingAccess getBatching() {
            return DisabledBatchingAccess.INSTANCE;
        }

        @Override
        public ConfigAccess getConfig() {
            return config;
        }

        @Override
        public ConfigAccess getRuntimeConfig() {
            return runtimeConfig;
        }
    }

    private enum DisabledBatchingAccess implements BatchingAccess {
        INSTANCE;

        @Override
        public void beginHudBatching() {
        }

        @Override
        public void endHudBatching() {
        }

        @Override
        public boolean isHudBatching() {
            return false;
        }

        @Override
        public boolean hasDataToDraw() {
            return false;
        }

        @Override
        public void forceDrawBuffers() {
        }
    }

    private record DisabledConfigAccess(ConfigAccess original) implements ConfigAccess {
        @Override
        public boolean getBoolean(String key, boolean fallback) {
            return switch (key) {
                case "font_atlas_resizing", "map_atlas_generation", "hud_batching", "fast_text_lookup",
                     "fast_buffer_upload", "experimental_disable_error_checking", "experimental_sign_text_buffering",
                     "experimental_screen_batching" -> false;
                case "debug_only_and_not_recommended_disable_universal_batching" -> true;
                default -> original.getBoolean(key, fallback);
            };
        }

        @Override
        public int getInt(String key, int fallback) {
            return original.getInt(key, fallback);
        }

        @Override
        public long getLong(String key, long fallback) {
            return original.getLong(key, fallback);
        }

        @Override
        public String getString(String key, String fallback) {
            return original.getString(key, fallback);
        }
    }
}
