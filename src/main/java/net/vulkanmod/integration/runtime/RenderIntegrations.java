package net.vulkanmod.integration.runtime;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.Initializer;
import net.vulkanmod.integration.CompatModDetection;
import net.vulkanmod.integration.flywheel.FlywheelCompatAdapter;
import net.vulkanmod.integration.flywheel.FlywheelIntegration;
import net.vulkanmod.integration.launch.RenderPlan;
import net.vulkanmod.integration.modernui.ModernUiIntegration;
import net.vulkanmod.integration.opengl.GlCompatRuntime;
import net.vulkanmod.integration.opengl.GlRedirectLaunchState;
import net.vulkanmod.integration.sdmcore.SdmIntegration;
import net.vulkanmod.render.chunk.WorldRenderer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static net.vulkanmod.integration.launch.RenderPlan.Stage;

/** GAME owns these adapters for the lifetime of the device. Only registration crosses to builders. */
public final class RenderIntegrations {
    private static final Deque<AbstractRenderIntegration> prepared = new ArrayDeque<>();
    private static final List<WorldRenderObserver> observers = new ArrayList<>();
    private static volatile BlockEntityRegistration registration = BlockEntityRegistration.NONE;
    private static ModernUiIntegration ui;
    private static boolean pendingFrame;
    private static boolean initialized;

    private RenderIntegrations() {}

    public static void initialize() {
        if (initialized) return;
        RenderSystem.assertOnRenderThread();
        var launch = GlRedirectLaunchState.current();
        if (!launch.vulkanBackend()) return;
        var plan = launch.plan();
        var env = CompatModDetection.snapshot();
        Initializer.LOGGER.info("VULKANMOD_COMPAT_ENV createLoaded={} createVersion={} flywheelLoaded={} flywheelVersion={} flywheelPolicy={} connectorLoaded={} connectorVersion={} indigoLoaded={} indigoVersion={} flywheelSource={}",
                env.createLoaded(), env.createVersion(), env.flywheelLoaded(), env.flywheelVersion(),
                env.flywheelPolicyCompatibility(), env.connectorLoaded(), env.connectorVersion(),
                env.indigoLoaded(), env.indigoVersion(), launch.mods().entries().get("flywheel"));
        try {
            GlCompatRuntime.prepareCapabilities();
            GlCompatRuntime.setDiagnostics(RenderIntegrations::diagnostics);
            boolean nativeReady = true;
            if (plan.owners.containsKey(Stage.UI_CONTEXT)) {
                try {
                    ui = prepare(new ModernUiIntegration());
                } catch (RuntimeException | LinkageError failure) {
                    if (!plan.nativeBridge()) throw failure;
                    nativeReady = false;
                    GlCompatRuntime.retainNativeProvider();
                    Initializer.LOGGER.error("Modern UI context failed, retaining native provider. Affected stages: {}",
                            plan.owners, failure);
                }
            }
            if (plan.owners.containsKey(Stage.IMGUI)) prepare(new SdmIntegration());
            FlywheelIntegration flywheel = plan.owners.containsKey(Stage.BLOCK_ENTITY) ? prepare(new FlywheelIntegration()) : null;
            if (nativeReady) GlCompatRuntime.installAccordingToPolicy();
            for (var integration : prepared) integration.activate();
            if (flywheel != null) {
                registration = flywheel.registration();
                if (plan.worldObservers.contains(RenderPlan.Rule.FLYWHEEL)) observers.add(flywheel);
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
        return "flywheelBackend=" + (CompatModDetection.isModLoaded("flywheel")
                ? FlywheelCompatAdapter.lastBackendId() : "[flywheel-absent]");
    }

    public static void closeUi() {
        if (ui != null) ui.close();
    }

    public static void shutdown() {
        RenderSystem.assertOnRenderThread();
        var world = WorldRenderer.getInstance();
        if (world != null) world.getTaskDispatcher().endGeneration();
        registration = BlockEntityRegistration.NONE;
        observers.clear();
        pendingFrame = false;
        while (!prepared.isEmpty()) {
            try {
                prepared.removeLast().close();
            } catch (RuntimeException | Error failure) {
                Initializer.LOGGER.error("Render integration cleanup failed", failure);
            }
        }
        ui = null;
        initialized = false;
        GlCompatRuntime.shutdown();
        GlCompatRuntime.setDiagnostics(() -> "");
    }
}
