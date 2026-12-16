package net.vulkanmod.integration.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.RenderType;
import net.vulkanmod.dev.RenderStateValidation;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** Only active call scopes are thread-local. Deferred draws belong exclusively to their BufferSource. */
public final class GuiRenderScope implements AutoCloseable {
    public enum Kind { ITEM, ENTITY, TOOLTIP }
    private static final ThreadLocal<Deque<GuiRenderScope>> ACTIVE = new ThreadLocal<>();
    private final Kind kind;
    private final RenderStateSnapshot caller;
    private final RenderStateSnapshot prepared;
    private final Object root;
    private final Map<GuiRenderBatchState, Set<RenderType>> touched = new IdentityHashMap<>();
    private boolean failed;
    private boolean closed;

    private GuiRenderScope(Kind kind, RenderStateSnapshot caller, RenderStateSnapshot prepared, GuiRenderScope outer) {
        this.kind = kind;
        this.caller = caller;
        this.prepared = prepared;
        this.root = outer == null ? new Object() : outer.root;
    }

    static GuiRenderScope begin(Kind kind, Runnable prepare) {
        RenderSystem.assertOnRenderThread();
        RenderStateSnapshot caller = RenderStateSnapshot.capture();
        Deque<GuiRenderScope> active = ACTIVE.get();
        if (active == null) {
            active = new ArrayDeque<>();
            ACTIVE.set(active);
        }
        try {
            prepare.run();
            GuiRenderScope scope = new GuiRenderScope(kind, caller, RenderStateSnapshot.capture(), active.peekLast());
            active.push(scope);
            ACTIVE.set(active);
            return scope;
        } catch (RuntimeException | Error failure) {
            try { caller.restore(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            if (active.isEmpty()) ACTIVE.remove();
            throw failure;
        }
    }

    public static void onBuffer(GuiRenderBatchState batches, RenderType type, BufferBuilder builder) {
        Deque<GuiRenderScope> active = ACTIVE.get();
        if (active == null) return;
        GuiRenderScope owner = null;
        for (GuiRenderScope scope : active) {
            if (scope.kind != Kind.TOOLTIP) { owner = scope; break; }
        }
        if (owner == null) return;
        // Every enclosing scope can clean up batches left by a failed descendant.
        for (GuiRenderScope scope : active) {
            scope.touched.computeIfAbsent(batches, ignored -> Collections.newSetFromMap(new IdentityHashMap<>())).add(type);
        }
        batches.record(type, builder, owner);
    }

    public static boolean active() {
        return ACTIVE.get() != null;
    }

    Kind kind() { return kind; }
    Object rootId() { return root; }
    RenderStateSnapshot preparedForBuffer() {
        // Entity-specific Lighting.setupForEntityInInventory has executed by getBuffer time.
        return kind == Kind.ENTITY ? RenderStateSnapshot.capture() : prepared;
    }
    Set<RenderType> touchedTypes(GuiRenderBatchState batches) {
        return touched.getOrDefault(batches, Collections.emptySet());
    }
    public static int depth(Kind kind) {
        Deque<GuiRenderScope> active = ACTIVE.get();
        if (active == null) return 0;
        int count = 0;
        for (GuiRenderScope scope : active) if (scope.kind == kind) count++;
        return count;
    }

    /** Mark first, let try-with-resources restore without replacing the original renderer exception. */
    public void failed() { failed = true; }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Deque<GuiRenderScope> active = ACTIVE.get();
        try {
            if (active.peek() != this) throw new IllegalStateException("GUI boundary nesting violation");
            for (GuiRenderBatchState batches : touched.keySet()) batches.finishScope(this, failed);
        } finally {
            active.remove(this);
            if (active.isEmpty()) ACTIVE.remove();
            try { caller.restore(); }
            finally { touched.clear(); }
        }
        RenderStateValidation.checkBoundary(kind.name(), caller.state());
    }
}
