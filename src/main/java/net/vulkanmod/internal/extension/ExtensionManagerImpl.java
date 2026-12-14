package net.vulkanmod.internal.extension;

import net.vulkanmod.Initializer;
import net.vulkanmod.api.VulkanModAPI;
import net.vulkanmod.api.events.ClientReadyEvent;
import net.vulkanmod.api.device.DeviceRequirementAccess;
import net.vulkanmod.api.extension.ExtensionContext;
import net.vulkanmod.api.extension.ExtensionManager;
import net.vulkanmod.api.extension.ExtensionMetadata;
import net.vulkanmod.api.extension.VulkanExtension;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import net.vulkanmod.internal.device.DeviceRequirementAccessImpl;
import net.vulkanmod.internal.device.DeviceRequirementRegistry;
import net.vulkanmod.internal.scene.SceneManager;
import net.vulkanmod.internal.terrain.TerrainSurfaceManager;

/** Internal lifecycle implementation; addon authors must use VulkanModAPI. */
public final class ExtensionManagerImpl implements ExtensionManager {
    public static final ExtensionManagerImpl INSTANCE = new ExtensionManagerImpl(
            new DefaultExtensionContextFactory(),
            new Log4jExtensionLogger(Initializer.LOGGER),
            ExtensionBootstrap::installWorldRenderHook,
            ExtensionBootstrap::installRenderHooks,
            DeviceRequirementRegistry.INSTANCE);

    private final ExtensionContextFactory contextFactory;
    private final net.vulkanmod.api.extension.ExtensionLogger logger;
    private final VulkanModEventsImpl events;
    private final Map<String, Registration> registrations = new LinkedHashMap<>();
    private boolean initialized;
    private boolean shutdownHookInstalled;
    private Path configDirectory;

    ExtensionManagerImpl(ExtensionContextFactory contextFactory) {
        this(contextFactory, new Log4jExtensionLogger(Initializer.LOGGER), () -> { }, () -> { },
                DeviceRequirementRegistry.INSTANCE);
    }

    ExtensionManagerImpl(ExtensionContextFactory contextFactory,
                         net.vulkanmod.api.extension.ExtensionLogger logger,
                         Runnable installWorldRenderHook,
                         Runnable installRenderHook,
                         DeviceRequirementRegistry deviceRequirementRegistry) {
        this.contextFactory = Objects.requireNonNull(contextFactory, "contextFactory");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.events = new VulkanModEventsImpl(logger, installWorldRenderHook, installRenderHook);
        this.deviceRequirementRegistry = Objects.requireNonNull(
                deviceRequirementRegistry, "deviceRequirementRegistry");
    }

    private final DeviceRequirementRegistry deviceRequirementRegistry;

    public synchronized boolean register(ExtensionMetadata metadata, VulkanExtension extension) {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(extension, "extension");
        validateMetadata(metadata);

        if (!ApiVersion.isCompatible(metadata.apiVersion(), VulkanModAPI.API_VERSION)) {
            logger.warn("Skipping extension '{}' because it requires API {} but installed API is {}",
                    metadata.id(), metadata.apiVersion(), VulkanModAPI.API_VERSION);
            return false;
        }
        if (registrations.containsKey(metadata.id())) {
            throw new IllegalArgumentException("Duplicate Helios extension id: " + metadata.id());
        }

        Registration registration = new Registration(metadata, extension);
        registrations.put(metadata.id(), registration);
        try {
            extension.onRegisterDeviceRequirements(
                    new DeviceRequirementAccessImpl(metadata.id(), deviceRequirementRegistry));
        } catch (RuntimeException exception) {
            logger.error("Extension '{}' failed during pre-device requirement registration",
                    exception, metadata.id());
        }
        if (initialized) {
            initialize(registration);
        }
        if (this == INSTANCE && !shutdownHookInstalled) {
            shutdownHookInstalled = true;
            Runtime.getRuntime().addShutdownHook(new Thread(ExtensionManagerImpl.INSTANCE::shutdown,
                    "Helios-extension-shutdown"));
        }
        return true;
    }

    public synchronized void initialize(Path configDirectory) {
        if (initialized) {
            return;
        }
        this.configDirectory = Objects.requireNonNull(configDirectory, "configDirectory")
                .toAbsolutePath().normalize();
        initialized = true;
        SceneManager.INSTANCE.activate();
        TerrainSurfaceManager.INSTANCE.activate();
        events.activate();
        for (Registration registration : new ArrayList<>(registrations.values())) {
            initialize(registration);
        }
        events.fireClientReady(new ClientReadyEvent(VulkanModAPI.API_VERSION));
        logger.info("Helios Extension API {} initialized with {} extension(s)",
                VulkanModAPI.API_VERSION, registrations.size());
    }

    public synchronized void shutdown() {
        if (!initialized) {
            return;
        }
        SceneManager.INSTANCE.deactivate();
        TerrainSurfaceManager.INSTANCE.deactivate();
        ArrayList<Registration> reverse = new ArrayList<>(registrations.values());
        Collections.reverse(reverse);
        for (Registration registration : reverse) {
            if (!registration.initialized) {
                continue;
            }
            try {
                registration.extension.onShutdown();
            } catch (RuntimeException exception) {
                logger.error("Extension '{}' failed during shutdown", exception, registration.metadata.id());
            }
            net.vulkanmod.internal.overlay.OverlayManager.INSTANCE.shutdownOwner(registration.metadata.id());
            ShaderLoaderManager.shutdownOwner(registration.metadata.id());
            registration.initialized = false;
        }
        events.deactivate();
        events.reset();
        deviceRequirementRegistry.shutdown();
        initialized = false;
    }

    @Override
    public synchronized boolean isInitialized() {
        return initialized;
    }

    @Override
    public synchronized Collection<ExtensionMetadata> registeredExtensions() {
        return Collections.unmodifiableList(registrations.values().stream()
                .map(registration -> registration.metadata).toList());
    }

    void fireWorldRender(net.vulkanmod.api.rendering.WorldRenderContext context) {
        events.fireWorldRender(context);
    }

    void fireRender(net.vulkanmod.api.render.RenderEvent event) {
        if (events.hasRenderListeners()) {
            events.fireRender(event);
        }
    }

    boolean hasRenderListeners() {
        return events.hasRenderListeners();
    }

    void fireResourceReload(net.vulkanmod.api.events.ResourceReloadEvent event) {
        if (events.hasResourceReloadListeners()) {
            events.fireResourceReload(event);
        }
    }

    private void initialize(Registration registration) {
        if (registration.initialized) {
            return;
        }
        try {
            ExtensionContext context = contextFactory.create(registration.metadata, events, configDirectory);
            registration.extension.onInitialize(context);
            registration.initialized = true;
        } catch (RuntimeException exception) {
            // Initialization may have claimed an owner-scoped service before
            // failing. Release the shader-loader claim even though this
            // registration never became initialized; a later extension must
            // not inherit a half-initialized ownership slot.
            ShaderLoaderManager.shutdownOwner(registration.metadata.id());
            logger.error("Extension '{}' failed during initialization", exception, registration.metadata.id());
        }
    }

    private static void validateMetadata(ExtensionMetadata metadata) {
        String id = requireMetadataField(metadata.id(), "id");
        String name = requireMetadataField(metadata.name(), "name");
        String version = requireMetadataField(metadata.version(), "version");
        String apiVersion = requireMetadataField(metadata.apiVersion(), "apiVersion");
        if (id.isBlank() || name.isBlank() || version.isBlank() || apiVersion.isBlank()) {
            throw new IllegalArgumentException("Extension metadata fields cannot be blank");
        }
        if (!id.matches("[a-z0-9][a-z0-9_.-]*")) {
            throw new IllegalArgumentException("Extension id must use lowercase letters, digits, '.', '_' or '-': " + id);
        }
    }

    private static String requireMetadataField(String value, String field) {
        return Objects.requireNonNull(value, "metadata " + field + " cannot be null");
    }

    private static final class Registration {
        private final ExtensionMetadata metadata;
        private final VulkanExtension extension;
        private boolean initialized;

        private Registration(ExtensionMetadata metadata, VulkanExtension extension) {
            this.metadata = metadata;
            this.extension = extension;
        }
    }
}
