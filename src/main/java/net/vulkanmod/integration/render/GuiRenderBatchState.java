package net.vulkanmod.integration.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.RenderType;
import net.vulkanmod.dev.RenderStateValidation;

import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Render-thread state owned by ONE BufferSource and its currently building RenderType batches. */
public final class GuiRenderBatchState {
    private final GuiBufferSourceAccess source;
    private final Map<RenderType, Batch> batches = new IdentityHashMap<>();
    private int flushDepth;
    private int restoringFlushDepth;
    private Lookup internalLookup;
    private Flush available;
    private static int itemBatches;
    private static int entityBatches;
    private static int totalFlushDepth;

    public GuiRenderBatchState(GuiBufferSourceAccess source) {
        this.source = source;
    }

    void record(RenderType type, BufferBuilder builder, GuiRenderScope scope) {
        RenderSystem.assertOnRenderThread();
        Batch batch = batches.get(type);
        // Ownership cannot migrate to a different or finished builder.
        if (batch != null && (batch.builder != builder || !source.vulkanmod$isBatchLive(type, builder))) {
            remove(type);
            batch = null;
        }
        if (batch == null) {
            batch = new Batch(builder);
            batches.put(type, batch);
        }
        Prepared previous = batch.states.get(scope.kind());
        RenderStateSnapshot prepared = scope.preparedForBuffer();
        if (previous == null) {
            batch.states.put(scope.kind(), new Prepared(scope.rootId(), prepared));
            count(scope.kind(), 1);
        } else {
            previous.prepared = scope.kind() == GuiRenderScope.Kind.ITEM
                    ? GuiItemRenderState.mergePrepared(previous.prepared, prepared) : prepared;
        }
        RenderStateValidation.traceBatch("record", source, type, batches.size(), flushDepth);
    }

    void finishScope(GuiRenderScope scope, boolean failed) {
        for (RenderType type : scope.touchedTypes(this)) {
            Batch batch = batches.get(type);
            if (batch == null) continue; // Already consumed inside the boundary: never recreate pending.
            if (failed) {
                remove(type);
                source.vulkanmod$discardBatch(type, batch.builder);
            } else if (!hasVertices(type, batch)) {
                remove(type);
            } else if (scope.kind() == GuiRenderScope.Kind.ITEM) {
                Prepared item = batch.states.get(GuiRenderScope.Kind.ITEM);
                if (item != null && item.root == scope.rootId()) {
                    // Preserve the existing conservative merge rule, including outer-boundary preparation.
                    item.prepared = GuiItemRenderState.mergePrepared(item.prepared, scope.preparedForBuffer());
                }
            }
        }
    }

    /** Marks only the first getBuffer of vanilla full flush's Optional callback as a lookup. */
    public Lookup beginInternalLookup() {
        RenderSystem.assertOnRenderThread();
        Lookup token = new Lookup(internalLookup);
        internalLookup = token;
        return token;
    }

    public boolean claimInternalLookup() {
        if (internalLookup == null || internalLookup.claimed) return false;
        internalLookup.claimed = true;
        return true;
    }

    public final class Lookup implements AutoCloseable {
        private final Lookup previous;
        private boolean claimed;
        private boolean closed;
        private Lookup(Lookup previous) { this.previous = previous; }
        @Override public void close() {
            if (closed) return;
            closed = true;
            internalLookup = previous;
        }
    }

    /** Only scoped tokens can be recycled. A caller holding a public token may close it again. */
    public void flush(RenderType type, Runnable draw) {
        Flush token = available;
        if (token == null) {
            token = new Flush();
        } else {
            available = token.next;
            token.next = null;
        }
        try (Flush active = beginFlush(type, token)) {
            try {
                draw.run();
            } catch (RuntimeException | Error failure) {
                active.failed();
                throw failure;
            }
        } finally {
            // Restore and tracing can themselves reenter. Publish only after close has returned.
            token.type = null;
            token.caller = null;
            token.consumed = null;
            token.next = available;
            available = token;
        }
    }

    public Flush beginFlush(RenderType type) {
        return beginFlush(type, new Flush());
    }

    private Flush beginFlush(RenderType type, Flush token) {
        RenderSystem.assertOnRenderThread();
        // Snapshot only when this flush can consume managed GUI state. A nested flush
        // still saves the outer draw state even when its RenderType has no pending batch.
        boolean consumesManagedState = type == null ? !batches.isEmpty() : batches.containsKey(type);
        RenderStateSnapshot caller = consumesManagedState || restoringFlushDepth > 0
                ? RenderStateSnapshot.capture() : null;
        token.type = type;
        token.caller = caller;
        token.closed = false;
        token.failed = false;
        flushDepth++;
        totalFlushDepth++;
        if (caller != null) restoringFlushDepth++;
        try {
            if (type != null) {
                Batch batch = remove(type); // Only this RenderType's actual batch may consume pending.
                token.consumed = batch;
                if (batch != null && hasVertices(type, batch)) {
                    Prepared entity = batch.states.get(GuiRenderScope.Kind.ENTITY);
                    Prepared item = batch.states.get(GuiRenderScope.Kind.ITEM);
                    if (entity != null) entity.prepared.restore();
                    if (item != null) item.prepared.restore();
                }
            }
            RenderStateValidation.traceBatch("flush_begin", source, type, batches.size(), flushDepth);
            return token;
        } catch (RuntimeException | Error failure) {
            token.failed();
            try { token.close(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    public void discardAll() {
        if (batches.isEmpty()) return;
        for (RenderType type : batches.keySet().toArray(RenderType[]::new)) {
            Batch batch = remove(type);
            source.vulkanmod$discardBatch(type, batch.builder);
        }
    }

    private boolean hasVertices(RenderType type, Batch batch) {
        return source.vulkanmod$isBatchLive(type, batch.builder) && !batch.builder.isCurrentBatchEmpty();
    }

    private Batch remove(RenderType type) {
        Batch batch = batches.remove(type);
        if (batch != null) batch.states.keySet().forEach(kind -> count(kind, -1));
        return batch;
    }

    private static void count(GuiRenderScope.Kind kind, int delta) {
        if (kind == GuiRenderScope.Kind.ITEM) itemBatches += delta;
        if (kind == GuiRenderScope.Kind.ENTITY) entityBatches += delta;
    }

    public int pendingBatchCount() { return batches.size(); }
    public int flushDepth() { return flushDepth; }
    public static int pendingItems() { return itemBatches; }
    public static int pendingEntities() { return entityBatches; }
    public static int totalFlushDepth() { return totalFlushDepth; }

    public final class Flush implements AutoCloseable {
        private Flush next;
        private RenderType type;
        private RenderStateSnapshot caller;
        private Batch consumed;
        private boolean failed;
        private boolean closed;

        private Flush() {}

        public void failed() { failed = true; }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            try {
                if (failed) {
                    try {
                        if (consumed != null) source.vulkanmod$discardBatch(type, consumed.builder);
                    } finally {
                        discardAll();
                    }
                }
                // Empty/finished batches must not survive a full flush (or an automatic type switch).
                if (!batches.isEmpty()) {
                    for (RenderType pending : batches.keySet().toArray(RenderType[]::new)) {
                        if (!hasVertices(pending, batches.get(pending))) remove(pending);
                    }
                }
            } finally {
                flushDepth--;
                totalFlushDepth--;
                if (caller != null) restoringFlushDepth--;
                try {
                    if (caller != null) caller.restore();
                } finally {
                    RenderStateValidation.traceBatch(failed ? "flush_failed" : "flush_end", source, type,
                            batches.size(), flushDepth);
                }
            }
        }
    }

    private static final class Batch {
        final BufferBuilder builder;
        final EnumMap<GuiRenderScope.Kind, Prepared> states = new EnumMap<>(GuiRenderScope.Kind.class);
        Batch(BufferBuilder builder) { this.builder = builder; }
    }

    private static final class Prepared {
        final Object root;
        RenderStateSnapshot prepared;
        Prepared(Object root, RenderStateSnapshot prepared) {
            this.root = root;
            this.prepared = prepared;
        }
    }
}
