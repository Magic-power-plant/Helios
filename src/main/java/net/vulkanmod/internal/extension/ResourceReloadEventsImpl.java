package net.vulkanmod.internal.extension;

import net.vulkanmod.api.events.EventSubscription;
import net.vulkanmod.api.events.ResourceReloadEvent;
import net.vulkanmod.api.events.ResourceReloadEvents;
import net.vulkanmod.api.extension.ExtensionLogger;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

final class ResourceReloadEventsImpl implements ResourceReloadEvents {
    private final ExtensionLogger logger;
    private final List<Consumer<ResourceReloadEvent>> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean active = true;

    ResourceReloadEventsImpl(ExtensionLogger logger) {
        this.logger = logger;
    }

    @Override
    public EventSubscription register(Consumer<ResourceReloadEvent> listener) {
        if (listener == null) {
            throw new NullPointerException("listener cannot be null");
        }
        if (!active) {
            return () -> { };
        }
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    boolean hasListeners() {
        return !listeners.isEmpty();
    }

    void fire(ResourceReloadEvent event) {
        if (!active) {
            return;
        }
        for (Consumer<ResourceReloadEvent> listener : listeners) {
            try {
                listener.accept(event);
            } catch (RuntimeException exception) {
                logger.error("Helios extension listener failed during resource reload", exception);
            }
        }
    }

    void reset() {
        listeners.clear();
    }

    void activate() {
        active = true;
    }

    void deactivate() {
        active = false;
        reset();
    }
}
