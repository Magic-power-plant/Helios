package net.vulkanmod.integration.runtime;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.Initializer;
import net.vulkanmod.integration.CompatModDetection;
import net.vulkanmod.integration.opengl.GlCompatRuntime;
import net.vulkanmod.integration.opengl.GlRedirectLaunchState;
import net.vulkanmod.render.chunk.WorldRenderer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** GAME owns these adapters for the lifetime of the device. Only registration crosses to builders. */
public final class RenderIntegrations {
    private record Active(AbstractRenderIntegration integration, String id) {}

    private static final Deque<AbstractRenderIntegration> prepared = new ArrayDeque<>();
    private static final List<Active> active = new ArrayList<>();
    private static final List<WorldRenderObserver> observers = new ArrayList<>();
    private static volatile BlockEntityRegistration registration = BlockEntityRegistration.NONE;
    private static boolean pendingFrame;
    private static boolean initialized;

    private RenderIntegrations() {}

    public static void initialize() {
        if (initialized) return;
        RenderSystem.assertOnRenderThread();
        var launch = GlRedirectLaunchState.current();
        if (launch == null || !launch.vulkanBackend()) return;
        var plan = launch.plan();
        var env = CompatModDetection.snapshot();
        Initializer.LOGGER.info("VULKANMOD_COMPAT_ENV createLoaded={} createVersion={} flywheelLoaded={} flywheelVersion={} flywheelPolicy={} flywheelSource={}",
                env.createLoaded(), env.createVersion(), env.flywheelLoaded(), env.flywheelVersion(),
                env.flywheelPolicyCompatibility(), launch.mods().entries().get("flywheel"));
        try {
            GlCompatRuntime.prepareCapabilities();
            GlCompatRuntime.setDiagnostics(RenderIntegrations::diagnostics);
            boolean nativeReady = true;
            for (OptionalIntegrations.Factory factory : OptionalIntegrations.factories()) {
                if (!factory.isAvailable()) continue;
                String id = factory.id();
                try {
                    AbstractRenderIntegration integration = factory.create();
                    if (integration == null) throw new IllegalStateException("Null integration for " + id);
                    prepare(integration);
                    active.add(new Active(integration, id));
                } catch (RuntimeException | LinkageError failure) {
                    if (!factory.nativeBridgeFallback() || !plan.nativeBridge()) throw failure;
                    nativeReady = false;
                    GlCompatRuntime.retainNativeProvider();
                    Initializer.LOGGER.error("{} context failed, retaining native provider. Affected stages: {}",
                            id, plan.owners, failure);
                }
            }
            if (nativeReady) GlCompatRuntime.installAccordingToPolicy();
            for (AbstractRenderIntegration integration : prepared) integration.activate();
            for (Active entry : active) {
                if (entry.integration() instanceof BlockEntityRegistrationProvider provider) {
                    registration = provider.registration();
                }
                if (entry.integration() instanceof WorldRenderObserver observer) {
                    observers.add(observer);
                }
            }
            initialized = true;
            Initializer.LOGGER.info("VULKANMOD_GL_PROVIDER_ACTIVATION mode={} installed={} nativeOpenGl={} flywheelLoaded={} flywheelVersion={}",
                    GlCompatRuntime.activationMode(), GlCompatRuntime.isInstalled(),
                    net.vulkanmod.integration.opengl.GlCapabilityPolicy.nativeOpenGlAvailable(),
                    env.flywheelLoaded(), env.flywheelVersion());
        } catch (RuntimeException | Error failure) {
            shutdown();
            throw failure;
        }
    }

    private static <T extends AbstractRenderIntegration> T prepare(T integration) {
        integration.prepare();
        prepared.addLast(integration);
        return integration;
    }

    public static BlockEntityRegistration registration() { return registration; }

    public static void worldChanged(boolean active) {
        pendingFrame = active;
        notifyObservers(true);
    }

    public static void firstFrame() {
        if (!pendingFrame) return;
        pendingFrame = false;
        notifyObservers(false);
    }

    private static void notifyObservers(boolean changed) {
        observers.removeIf(observer -> {
            try {
                if (changed) observer.onLevelChanged();
                else observer.onFirstFrame();
                return false;
            } catch (RuntimeException | LinkageError failure) {
                Initializer.LOGGER.warn("Disabled world observer {}", observer, failure);
                return true;
            }
        });
    }

    private static String diagnostics() {
        var launch = GlRedirectLaunchState.current();
        if (launch == null) return "";
        var report = new StringBuilder();
        for (OptionalIntegrations.Factory factory : OptionalIntegrations.factories()) {
            if (!factory.isAvailable()) continue;
            try {
                String value = factory.diagnostics();
                if (value != null && !value.isBlank()) {
                    if (!report.isEmpty()) report.append(' ');
                    report.append(value);
                }
            } catch (RuntimeException | LinkageError failure) {
                Initializer.LOGGER.debug("Integration diagnostics failed for {}", factory.id(), failure);
            }
        }
        return report.toString();
    }

    public static void shutdown() {
        RenderSystem.assertOnRenderThread();
        var world = WorldRenderer.getInstance();
        if (world != null) world.getTaskDispatcher().endGeneration();
        registration = BlockEntityRegistration.NONE;
        observers.clear();
        active.clear();
        pendingFrame = false;
        while (!prepared.isEmpty()) {
            try {
                prepared.removeLast().close();
            } catch (RuntimeException | Error failure) {
                Initializer.LOGGER.error("Render integration cleanup failed", failure);
            }
        }
        initialized = false;
        GlCompatRuntime.shutdown();
        GlCompatRuntime.setDiagnostics(() -> "");
    }
}
