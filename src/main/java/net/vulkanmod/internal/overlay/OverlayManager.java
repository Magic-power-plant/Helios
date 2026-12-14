package net.vulkanmod.internal.overlay;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.Window;
import net.vulkanmod.Initializer;
import net.vulkanmod.api.events.EventSubscription;
import net.vulkanmod.api.gpu.GpuResourceException;
import net.vulkanmod.api.gpu.GpuResourceFailure;
import net.vulkanmod.internal.gpu.ManagedGpuResourceManager;
import net.vulkanmod.render.texture.ImageUploadHelper;
import net.vulkanmod.api.overlay.OverlayBatch;
import net.vulkanmod.api.overlay.OverlayBatchDescriptor;
import net.vulkanmod.api.overlay.OverlayLayer;
import net.vulkanmod.api.overlay.OverlayMetrics;
import net.vulkanmod.api.overlay.OverlayRenderAccess;
import net.vulkanmod.api.overlay.OverlayRenderContext;
import net.vulkanmod.api.overlay.OverlayStage;

import java.util.EnumMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** Core-owned owner registry and dispatch bridge for the public overlay API. */
public final class OverlayManager {
    public static final OverlayManager INSTANCE = new OverlayManager();

    private final Map<String, OwnerState> owners = new HashMap<>();
    private final EnumMap<OverlayStage, CopyOnWriteArrayList<LayerEntry>> orderedLayers =
            new EnumMap<>(OverlayStage.class);
    private final OverlayMetricsCollector metrics = new OverlayMetricsCollector();
    private final AtomicLong pendingPartialUploadBytes = new AtomicLong();
    private final AtomicLong pendingPartialUploadCount = new AtomicLong();
    private volatile long currentPartialUploadBytes;
    private long metricsFrame = Long.MIN_VALUE;
    private volatile boolean runtimeReady;
    private volatile boolean shuttingDown;

    private OverlayManager() {
        for (OverlayStage stage : OverlayStage.values()) {
            orderedLayers.put(stage, new CopyOnWriteArrayList<>());
        }
    }

    public static OverlayRenderAccess productionAccess(String ownerId) {
        return INSTANCE.accessFor(ownerId);
    }

    public static void activateRuntime() {
        INSTANCE.runtimeReady = true;
        INSTANCE.shuttingDown = false;
        OverlayRenderer.INSTANCE.initialize();
    }

    public static void shutdownRuntime() {
        INSTANCE.shutdown();
    }

    private synchronized OverlayRenderAccess accessFor(String ownerId) {
        String normalized = requireOwnerId(ownerId);
        OwnerState owner = owners.computeIfAbsent(normalized, ignored -> new OwnerState());
        return new Access(normalized);
    }

    public synchronized boolean isAvailable() {
        return runtimeReady && !shuttingDown;
    }

    public synchronized EventSubscription register(String ownerId, OverlayStage stage, OverlayLayer layer) {
        Objects.requireNonNull(stage, "stage cannot be null");
        Objects.requireNonNull(layer, "layer cannot be null");
        OwnerState owner = owners.computeIfAbsent(ownerId, ignored -> new OwnerState());
        LayerEntry entry = new LayerEntry(ownerId, stage, layer, owner);
        owner.layers.get(stage).add(entry);
        orderedLayers.get(stage).add(entry);
        return entry;
    }

    public OverlayBatch create(String ownerId, OverlayBatchDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor cannot be null");
        if (!isAvailable()) {
            throw new GpuResourceException(GpuResourceFailure.SERVICE_UNAVAILABLE,
                    "Overlay rendering is unavailable before renderer readiness or after shutdown");
        }
        ManagedGpuResourceManager.validateOverlayTexture(ownerId, descriptor.texture());
        OwnerState owner;
        synchronized (this) {
            owner = owners.computeIfAbsent(ownerId, ignored -> new OwnerState());
        }
        OverlayBatchImpl batch = new OverlayBatchImpl(this, ownerId, descriptor);
        owner.batches.add(batch);
        return batch;
    }

    public void fire(OverlayStage stage, float partialTick, long frameIndex, int mouseX, int mouseY) {
        if (!isAvailable()) {
            return;
        }
        List<LayerEntry> entries = snapshot(stage);
        if (entries.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Window window = minecraft.getWindow();
        OverlayRenderContext context = new OverlayRenderContext(
                window.getWidth(), window.getHeight(), window.getGuiScaledWidth(), window.getGuiScaledHeight(),
                (float) window.getGuiScale(), partialTick, frameIndex, mouseX, mouseY);
        OverlayDrawListImpl drawList = new OverlayDrawListImpl();
        if (metricsFrame != frameIndex) {
            metricsFrame = frameIndex;
            metrics.beginFrame();
            currentPartialUploadBytes = pendingPartialUploadBytes.getAndSet(0L);
            metrics.partialUploads(currentPartialUploadBytes,
                    pendingPartialUploadCount.getAndSet(0L));
        }
        metrics.queueDepth(ImageUploadHelper.INSTANCE.pendingWorkCount());
        for (LayerEntry entry : entries) {
            if (entry.closed) {
                continue;
            }
            try {
                entry.layer.render(context, drawList);
            } catch (Throwable throwable) {
                Initializer.LOGGER.error("Helios overlay layer failed for owner {} at stage {}",
                        entry.ownerId, stage, throwable);
            }
        }
        if (!drawList.commands().isEmpty()) {
            OverlayRenderer.INSTANCE.render(context, drawList.commands(), metrics);
        }
        metrics.endFrame();
    }

    public OverlayMetrics metrics() {
        return metrics.snapshot();
    }

    int layerCount(OverlayStage stage) {
        return orderedLayers.get(stage).size();
    }

    public static void recordPartialImageUpload(long bytes) {
        if (bytes > 0 && INSTANCE.metrics.enabled()) {
            INSTANCE.pendingPartialUploadBytes.addAndGet(bytes);
            INSTANCE.pendingPartialUploadCount.incrementAndGet();
        }
    }

    static long partialImageUploadBytesForSmoke() {
        return INSTANCE.currentPartialUploadBytes;
    }

    synchronized void closeBatch(OverlayBatchImpl batch) {
        OwnerState owner = owners.get(batch.ownerId());
        if (owner != null) {
            owner.batches.remove(batch);
            if (owner.layers.values().stream().allMatch(List::isEmpty) && owner.batches.isEmpty()) {
                owners.remove(batch.ownerId());
            }
        }
    }

    public synchronized void shutdownOwner(String ownerId) {
        OwnerState owner = owners.remove(ownerId);
        if (owner == null) {
            return;
        }
        owner.layers.values().forEach(entries -> entries.forEach(LayerEntry::close));
        List<OverlayBatchImpl> batches = List.copyOf(owner.batches);
        batches.forEach(OverlayBatchImpl::close);
    }

    public synchronized void shutdown() {
        if (shuttingDown) {
            return;
        }
        shuttingDown = true;
        runtimeReady = false;
        List<OverlayBatchImpl> batches = new ArrayList<>();
        owners.values().forEach(owner -> {
            owner.layers.values().forEach(entries -> entries.forEach(LayerEntry::close));
            batches.addAll(owner.batches);
        });
        owners.clear();
        batches.forEach(OverlayBatchImpl::close);
    }

    private synchronized List<LayerEntry> snapshot(OverlayStage stage) {
        return List.copyOf(orderedLayers.get(stage));
    }

    private static String requireOwnerId(String ownerId) {
        ownerId = Objects.requireNonNull(ownerId, "ownerId cannot be null").trim();
        if (ownerId.isEmpty()) {
            throw new IllegalArgumentException("ownerId cannot be blank");
        }
        return ownerId;
    }

    private static final class OwnerState {
        private final EnumMap<OverlayStage, CopyOnWriteArrayList<LayerEntry>> layers = new EnumMap<>(OverlayStage.class);
        private final CopyOnWriteArrayList<OverlayBatchImpl> batches = new CopyOnWriteArrayList<>();

        private OwnerState() {
            for (OverlayStage stage : OverlayStage.values()) {
                layers.put(stage, new CopyOnWriteArrayList<>());
            }
        }
    }

    private final class LayerEntry implements EventSubscription {
        private final String ownerId;
        private final OverlayStage stage;
        private final OverlayLayer layer;
        private final OwnerState owner;
        private volatile boolean closed;

        private LayerEntry(String ownerId, OverlayStage stage, OverlayLayer layer, OwnerState owner) {
            this.ownerId = ownerId;
            this.stage = stage;
            this.layer = layer;
            this.owner = owner;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                owner.layers.get(stage).remove(this);
                orderedLayers.get(stage).remove(this);
            }
        }
    }

    private final class Access implements OverlayRenderAccess {
        private final String ownerId;

        private Access(String ownerId) {
            this.ownerId = ownerId;
        }

        @Override
        public boolean isAvailable() {
            return OverlayManager.this.isAvailable();
        }

        @Override
        public EventSubscription registerLayer(OverlayStage stage, OverlayLayer layer) {
            return OverlayManager.this.register(ownerId, stage, layer);
        }

        @Override
        public OverlayBatch createBatch(OverlayBatchDescriptor descriptor) {
            return OverlayManager.this.create(ownerId, descriptor);
        }

        @Override
        public OverlayMetrics metrics() {
            return OverlayManager.this.metrics();
        }
    }
}
