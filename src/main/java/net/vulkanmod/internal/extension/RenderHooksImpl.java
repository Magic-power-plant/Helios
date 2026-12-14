package net.vulkanmod.internal.extension;

import net.vulkanmod.api.events.EventSubscription;
import net.vulkanmod.api.extension.ExtensionLogger;
import net.vulkanmod.api.render.RenderEvent;
import net.vulkanmod.api.render.RenderHooks;
import net.vulkanmod.api.render.RenderStage;

import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

final class RenderHooksImpl implements RenderHooks {
    private final ExtensionLogger logger;
    private final Runnable installHook;
    private final EnumMap<RenderStage, CopyOnWriteArrayList<Consumer<RenderEvent>>> listeners =
            new EnumMap<>(RenderStage.class);
    private boolean hookInstalled;
    private volatile boolean active = true;

    RenderHooksImpl(ExtensionLogger logger, Runnable installHook) {
        this.logger = Objects.requireNonNull(logger, "logger");
        this.installHook = Objects.requireNonNull(installHook, "installHook");
        for (RenderStage stage : RenderStage.values()) {
            listeners.put(stage, new CopyOnWriteArrayList<>());
        }
    }

    @Override
    public synchronized EventSubscription registerStage(RenderStage stage, Consumer<RenderEvent> callback) {
        Objects.requireNonNull(stage, "stage cannot be null");
        Objects.requireNonNull(callback, "callback cannot be null");
        if (!active || !isStageSupported(stage)) {
            return () -> { };
        }
        listeners.get(stage).add(callback);
        if (!hookInstalled) {
            hookInstalled = true;
            installHook.run();
        }
        return () -> listeners.get(stage).remove(callback);
    }

    @Override
    public boolean isStageSupported(RenderStage stage) {
        return active && stage != null && ForgeRenderEventFactory.supportsStage(stage);
    }

    boolean hasListeners() {
        for (List<Consumer<RenderEvent>> stageListeners : listeners.values()) {
            if (!stageListeners.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    void fire(RenderEvent event) {
        if (!active) {
            return;
        }
        for (Consumer<RenderEvent> listener : listeners.get(event.stage())) {
            try {
                listener.accept(event);
            } catch (RuntimeException exception) {
                logger.error("Helios extension listener failed during render stage {}", exception,
                        event.stage());
            }
        }
    }

    void reset() {
        for (CopyOnWriteArrayList<Consumer<RenderEvent>> stageListeners : listeners.values()) {
            stageListeners.clear();
        }
    }

    void activate() {
        active = true;
    }

    void deactivate() {
        active = false;
        reset();
    }
}
