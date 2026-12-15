package net.vulkanmod.integration.runtime;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Registration boundary for optional integrations shipped in the fws side jar. */
public final class OptionalIntegrations {
    public interface Factory {
        String id();

        default boolean isAvailable() {
            return true;
        }

        default boolean nativeBridgeFallback() {
            return false;
        }

        AbstractRenderIntegration create();

        default String diagnostics() {
            return "";
        }
    }

    private static final List<Factory> FACTORIES = new CopyOnWriteArrayList<>();

    private OptionalIntegrations() {
    }

    public static void register(Factory factory) {
        if (factory == null) throw new IllegalArgumentException("Null integration factory");
        FACTORIES.add(factory);
    }

    public static List<Factory> factories() {
        return List.copyOf(FACTORIES);
    }
}
