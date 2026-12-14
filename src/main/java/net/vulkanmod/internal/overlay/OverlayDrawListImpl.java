package net.vulkanmod.internal.overlay;

import net.vulkanmod.api.overlay.OverlayBatch;
import net.vulkanmod.api.overlay.OverlayDrawList;
import net.vulkanmod.api.overlay.OverlayScissor;

import java.util.ArrayList;
import java.util.List;

final class OverlayDrawListImpl implements OverlayDrawList {
    private final List<Command> commands = new ArrayList<>();

    @Override
    public void draw(OverlayBatch batch, int instanceCount, OverlayScissor scissor) {
        if (!(batch instanceof OverlayBatchImpl managedBatch) || managedBatch.isClosed()) {
            throw new IllegalArgumentException("Batch was not created by this Helios overlay access");
        }
        if (instanceCount <= 0 || instanceCount > managedBatch.maxInstances()) {
            throw new IllegalArgumentException("Overlay draw instance count is outside batch capacity");
        }
        commands.add(new Command(managedBatch, instanceCount, scissor));
    }

    List<Command> commands() {
        return commands;
    }

    record Command(OverlayBatchImpl batch, int instanceCount, OverlayScissor scissor) {
    }
}
