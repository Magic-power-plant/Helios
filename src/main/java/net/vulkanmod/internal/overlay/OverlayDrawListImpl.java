package net.vulkanmod.internal.overlay;

import net.vulkanmod.api.overlay.OverlayBatch;
import net.vulkanmod.api.overlay.OverlayDrawList;
import net.vulkanmod.api.overlay.OverlayScissor;

import java.util.List;

final class OverlayDrawListImpl implements OverlayDrawList {
    private final Thread thread = Thread.currentThread();
    private final String ownerId;
    private List<Command> commands;

    OverlayDrawListImpl(String ownerId, List<Command> commands) {
        this.ownerId = ownerId;
        this.commands = commands;
    }

    void finish() {
        commands = null;
    }

    @Override
    public void draw(OverlayBatch batch, int instanceCount, OverlayScissor scissor) {
        if (Thread.currentThread() != thread || commands == null) {
            throw new IllegalStateException("Draw list is only valid on the render thread during its layer callback");
        }
        if (!(batch instanceof OverlayBatchImpl managedBatch) || !ownerId.equals(managedBatch.ownerId())
                || managedBatch.isClosed()) {
            throw new IllegalArgumentException("Batch was not created by this Helios overlay access");
        }
        if (instanceCount <= 0 || instanceCount > managedBatch.maxInstances()) {
            throw new IllegalArgumentException("Overlay draw instance count is outside batch capacity");
        }
        commands.add(new Command(managedBatch, instanceCount, scissor));
    }

    record Command(OverlayBatchImpl batch, int instanceCount, OverlayScissor scissor) {
    }
}
