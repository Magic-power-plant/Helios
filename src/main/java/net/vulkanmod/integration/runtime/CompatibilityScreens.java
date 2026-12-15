package net.vulkanmod.integration.runtime;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.client.gui.screens.Screen;

/** Optional screen factories registered by the fws compatibility jar. */
public final class CompatibilityScreens {
    @FunctionalInterface
    public interface Factory {
        Screen create(Screen parent);
    }

    private static final Map<String, Factory> FACTORIES = new ConcurrentHashMap<>();

    private CompatibilityScreens() {
    }

    public static void register(String modId, Factory factory) {
        if (modId == null || modId.isBlank() || factory == null) {
            throw new IllegalArgumentException("Invalid compatibility screen registration");
        }
        FACTORIES.put(modId, factory);
    }

    public static boolean isAvailable(String modId) {
        return FACTORIES.containsKey(modId);
    }

    public static Screen create(String modId, Screen parent) {
        Factory factory = FACTORIES.get(modId);
        if (factory == null) throw new IllegalStateException("No compatibility screen for " + modId);
        return factory.create(parent);
    }
}
