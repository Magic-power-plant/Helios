package net.vulkanmod.internal.extension;

import net.vulkanmod.api.events.ClientEvents;
import net.vulkanmod.api.events.ClientReadyEvent;
import net.vulkanmod.api.events.EventSubscription;
import net.vulkanmod.api.events.ResourceReloadEvent;
import net.vulkanmod.api.events.ResourceReloadEvents;
import net.vulkanmod.api.events.VulkanModEvents;
import net.vulkanmod.api.events.WorldRenderEvents;
import net.vulkanmod.api.extension.ExtensionLogger;
import net.vulkanmod.api.nativebackend.NativeBackendAccess;
import net.vulkanmod.api.render.RenderEvent;
import net.vulkanmod.api.rendering.WorldRenderContext;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

final class VulkanModEventsImpl implements VulkanModEvents {
    private final ExtensionLogger logger;
    private final Runnable installWorldRenderHook;
    private final ClientEventsImpl clientEvents;
    private final WorldRenderEventsImpl worldRenderEvents;
    private final RenderHooksImpl renderHooks;
    private final ResourceReloadEventsImpl resourceReloadEvents;
    private final NativeBackendAccessImpl nativeBackendAccess;

    VulkanModEventsImpl(ExtensionLogger logger, Runnable installWorldRenderHook) {
        this(logger, installWorldRenderHook, () -> { });
    }

    VulkanModEventsImpl(ExtensionLogger logger, Runnable installWorldRenderHook, Runnable installRenderHook) {
        this.logger = logger;
        this.installWorldRenderHook = installWorldRenderHook;
        this.clientEvents = new ClientEventsImpl();
        this.worldRenderEvents = new WorldRenderEventsImpl();
        this.renderHooks = new RenderHooksImpl(logger, installRenderHook);
        this.resourceReloadEvents = new ResourceReloadEventsImpl(logger);
        this.nativeBackendAccess = new NativeBackendAccessImpl(logger);
    }

    @Override
    public ClientEvents client() {
        return clientEvents;
    }

    @Override
    public WorldRenderEvents worldRender() {
        return worldRenderEvents;
    }

    @Override
    public ResourceReloadEvents resourceReload() {
        return resourceReloadEvents;
    }

    NativeBackendAccess nativeBackend() {
        return nativeBackendAccess;
    }

    RenderHooksImpl renderHooks() {
        return renderHooks;
    }

    void fireClientReady(ClientReadyEvent event) {
        clientEvents.fire(event);
    }

    void fireWorldRender(WorldRenderContext context) {
        worldRenderEvents.fire(context);
    }

    void fireRender(RenderEvent event) {
        renderHooks.fire(event);
    }

    boolean hasRenderListeners() {
        return renderHooks.hasListeners();
    }

    void fireResourceReload(ResourceReloadEvent event) {
        resourceReloadEvents.fire(event);
    }

    boolean hasResourceReloadListeners() {
        return resourceReloadEvents.hasListeners();
    }

    void reset() {
        clientEvents.reset();
        worldRenderEvents.reset();
        renderHooks.reset();
        resourceReloadEvents.reset();
    }

    void activate() {
        renderHooks.activate();
        resourceReloadEvents.activate();
        nativeBackendAccess.activate();
    }

    void deactivate() {
        renderHooks.deactivate();
        resourceReloadEvents.deactivate();
        nativeBackendAccess.deactivate();
    }

    private void reportListenerFailure(String eventName, RuntimeException exception) {
        logger.error("Helios extension listener failed during {}", exception, eventName);
    }

    private final class ClientEventsImpl implements ClientEvents {
        private final List<Consumer<ClientReadyEvent>> listeners = new CopyOnWriteArrayList<>();
        private volatile ClientReadyEvent readyEvent;

        @Override
        public EventSubscription onReady(Consumer<ClientReadyEvent> listener) {
            if (listener == null) {
                throw new NullPointerException("listener cannot be null");
            }
            listeners.add(listener);
            ClientReadyEvent current = readyEvent;
            if (current != null) {
                invoke(listener, current);
            }
            return () -> listeners.remove(listener);
        }

        private void fire(ClientReadyEvent event) {
            readyEvent = event;
            for (Consumer<ClientReadyEvent> listener : listeners) {
                invoke(listener, event);
            }
        }

        private void reset() {
            readyEvent = null;
            listeners.clear();
        }

        private void invoke(Consumer<ClientReadyEvent> listener, ClientReadyEvent event) {
            try {
                listener.accept(event);
            } catch (RuntimeException exception) {
                reportListenerFailure("client-ready", exception);
            }
        }
    }

    private final class WorldRenderEventsImpl implements WorldRenderEvents {
        private final List<Consumer<WorldRenderContext>> listeners = new CopyOnWriteArrayList<>();
        private boolean hookInstalled;

        @Override
        public synchronized EventSubscription register(Consumer<WorldRenderContext> listener) {
            if (listener == null) {
                throw new NullPointerException("listener cannot be null");
            }
            listeners.add(listener);
            if (!hookInstalled) {
                hookInstalled = true;
                installWorldRenderHook.run();
            }
            return () -> listeners.remove(listener);
        }

        private void fire(WorldRenderContext context) {
            if (listeners.isEmpty()) {
                return;
            }
            for (Consumer<WorldRenderContext> listener : listeners) {
                try {
                    listener.accept(context);
                } catch (RuntimeException exception) {
                    reportListenerFailure("world-render", exception);
                }
            }
        }

        private void reset() {
            listeners.clear();
        }
    }
}
