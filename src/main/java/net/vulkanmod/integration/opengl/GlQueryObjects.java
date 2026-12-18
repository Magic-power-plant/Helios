package net.vulkanmod.integration.opengl;

import net.vulkanmod.Initializer;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.device.DeviceManager;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.vulkan.VK10.*;

/**
 * GL 1.5/3.3 query objects on Vulkan query pools.
 * <ul>
 * <li>SAMPLES_PASSED / ANY_SAMPLES_PASSED: occlusion queries; PRIMITIVES_GENERATED: input-assembly primitive
 *     statistics (exact while programs are vertex+fragment only, which is all the linker accepts).
 *     A Vulkan query must begin and end inside one render pass instance, a GL query spans target switches and
 *     mid-frame submits, so each GL query is a list of per-render-pass segments (as in Mesa Zink), opened
 *     and closed by {@link #onPassBegin}/{@link #onPassEnd} on the frame command buffer. Results are summed
 *     (ORed for ANY_SAMPLES_PASSED).</li>
 * <li>TIME_ELAPSED / TIMESTAMP: {@code vkCmdWriteTimestamp} at BOTTOM_OF_PIPE, converted to nanoseconds.</li>
 * <li>TRANSFORM_FEEDBACK_PRIMITIVES_WRITTEN counts complete primitives captured by the recorder.</li>
 * </ul>
 * Slots are reset on the host (Vulkan 1.2 hostQueryReset) right before use and only reused once the GPU is
 * done with them. A segment recorded into a command buffer that never executes stays unavailable; after a
 * full {@link GlFrameSync#finish()} it counts as 0 (nothing it covered was drawn).
 * Known limit: draws the compatibility layer issues internally inside a GL query's render passes are counted.
 */
public final class GlQueryObjects {
    public static final int SAMPLES_PASSED = 0x8914, ANY_SAMPLES_PASSED = 0x8C2F, PRIMITIVES_GENERATED = 0x8C87,
            TF_PRIMITIVES_WRITTEN = 0x8C88, TIME_ELAPSED = 0x88BF, TIMESTAMP = 0x8E28;
    private static final int QUERY_COUNTER_BITS = 0x8864, CURRENT_QUERY = 0x8865,
            QUERY_RESULT = 0x8866, QUERY_RESULT_AVAILABLE = 0x8867;
    private static final int POOL_CAPACITY = 4096;

    private static final Map<Integer, Query> QUERIES = new HashMap<>();
    private static final Map<Integer, Query> ACTIVE = new HashMap<>(); // by target
    private static final List<Segment> OPEN = new ArrayList<>();       // segments open in the current pass
    private static final List<Query> PENDING_STAMPS = new ArrayList<>();
    private static int nextName = 1;
    private static VkCommandBuffer passBuffer;
    private static SlotPool occlusion, statistics, timestamps;

    public static boolean hasPipelineStatisticsQuery() {
        return ACTIVE.containsKey(PRIMITIVES_GENERATED);
    }
    private static boolean impreciseReported, lostReported;

    private GlQueryObjects() {
    }

    private static final class Query {
        final int name;
        int target;              // 0 until first BeginQuery/QueryCounter
        boolean active;
        boolean lost;            // a segment could not get a slot; the result undercounts
        final List<Segment> segments = new ArrayList<>();
        int beginStamp = -1, endStamp = -1;   // timestamp slots; -1 = not written yet
        boolean beginPending, endPending;
        long primitivesWritten;
        Long cached;

        Query(int name) { this.name = name; }
    }

    private record Segment(Query owner, SlotPool pool, int slot) {
    }

    // --- object lifetime -------------------------------------------------------------------------------------------

    private static boolean conditional, skipRendering;

    static void captured(long count) {
        Query query = ACTIVE.get(TF_PRIMITIVES_WRITTEN);
        if (query != null) query.primitivesWritten += count;
    }

    public static void beginConditional(int id, int mode) {
        if (mode < 0x8E13 || mode > 0x8E16) {
            error(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        Query query = QUERIES.get(id);
        if (conditional || query == null || query.active || !isOcclusion(query.target)) {
            error(GlCompatErrors.GL_INVALID_OPERATION);
            return;
        }
        // A pending NO_WAIT query permits unconditional execution. BY_REGION may use the whole target.
        Long samples = result(query, mode == 0x8E13 || mode == 0x8E15);
        skipRendering = samples != null && samples == 0;
        conditional = true;
    }

    public static void endConditional() {
        if (!conditional) error(GlCompatErrors.GL_INVALID_OPERATION);
        conditional = skipRendering = false;
    }

    public static boolean skipRendering() {
        return skipRendering;
    }

    public static int gen() {
        while (QUERIES.containsKey(nextName) || nextName == 0) nextName++;
        int name = nextName++;
        QUERIES.put(name, new Query(name));
        return name;
    }

    public static void gen(int count, long out) {
        if (count < 0) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = 0; i < count; i++) MemoryUtil.memPutInt(out + 4L * i, gen());
    }

    public static void gen(IntBuffer out) {
        if (out == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = out.position(); i < out.limit(); i++) out.put(i, gen());
    }

    public static void gen(int[] out) {
        if (out == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = 0; i < out.length; i++) out[i] = gen();
    }

    /** Deleting an active query ends it first, as the GL name becomes unused immediately. */
    public static void delete(int name) {
        Query query = QUERIES.remove(name);
        if (query == null) return; // 0 and unused names are silently ignored
        if (query.active) {
            ACTIVE.remove(query.target);
            stop(query);
        }
        discard(query);
    }

    public static void delete(int count, long names) {
        if (count < 0) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = 0; i < count; i++) delete(MemoryUtil.memGetInt(names + 4L * i));
    }

    public static void delete(IntBuffer names) {
        if (names == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int i = names.position(); i < names.limit(); i++) delete(names.get(i));
    }

    public static void delete(int[] names) {
        if (names == null) { error(GlCompatErrors.GL_INVALID_VALUE); return; }
        for (int name : names) delete(name);
    }

    /** A generated name only becomes a query object at its first BeginQuery/QueryCounter. */
    public static boolean isQuery(int name) {
        Query query = QUERIES.get(name);
        return query != null && query.target != 0;
    }

    // --- begin / end / counter -------------------------------------------------------------------------------------

    public static void begin(int target, int name) {
        if (!validTarget(target)) { error(GlCompatErrors.GL_INVALID_ENUM); return; }
        Query query = QUERIES.get(name);
        if (name == 0 || query == null || query.active || ACTIVE.containsKey(target)
                || query.target != 0 && query.target != target) {
            error(GlCompatErrors.GL_INVALID_OPERATION);
            return;
        }
        // Vulkan allows one active query per query type in a command buffer: the two occlusion targets exclude each other.
        if (isOcclusion(target) && (ACTIVE.containsKey(SAMPLES_PASSED) || ACTIVE.containsKey(ANY_SAMPLES_PASSED))) {
            error(GlCompatErrors.GL_INVALID_OPERATION);
            return;
        }
        requireSupport(target);
        discard(query);
        // Make room before the query is active: a submit here restarts the pass without this query in it.
        if (usesSegments(target)) poolFor(target).reserve();
        else if (target == TIME_ELAPSED) timestamps().reserve();
        query.target = target;
        query.active = true;
        query.lost = false;
        query.primitivesWritten = 0;
        ACTIVE.put(target, query);
        if (target == TIME_ELAPSED) {
            query.beginPending = true;
            stamp(query);
        } else if (usesSegments(target) && passBuffer != null) {
            open(query, passBuffer);
        }
    }

    public static void end(int target) {
        if (!validTarget(target)) { error(GlCompatErrors.GL_INVALID_ENUM); return; }
        Query query = ACTIVE.remove(target);
        if (query == null) { error(GlCompatErrors.GL_INVALID_OPERATION); return; }
        stop(query);
    }

    public static void counter(int name, int target) {
        if (target != TIMESTAMP) { error(GlCompatErrors.GL_INVALID_ENUM); return; }
        Query query = QUERIES.get(name);
        if (query == null || query.active || query.target != 0 && query.target != TIMESTAMP) {
            error(GlCompatErrors.GL_INVALID_OPERATION);
            return;
        }
        requireSupport(TIMESTAMP);
        discard(query);
        timestamps().reserve();
        query.target = TIMESTAMP;
        query.endPending = true;
        stamp(query);
    }

    private static void stop(Query query) {
        query.active = false;
        if (query.target == TIME_ELAPSED) {
            query.endPending = true;
            stamp(query);
            return;
        }
        for (int i = OPEN.size() - 1; i >= 0; i--) {
            Segment segment = OPEN.get(i);
            if (segment.owner() != query) continue;
            if (passBuffer != null) vkCmdEndQuery(passBuffer, segment.pool().handle, segment.slot());
            OPEN.remove(i);
        }
    }

    // --- render pass hooks (frame command buffer only) ------------------------------------------------------------

    public static void onPassBegin(VkCommandBuffer commandBuffer) {
        if (commandBuffer != Renderer.getCommandBuffer()) return; // internal one-shot passes are not GL draws
        // A previous pass whose end was never recorded (abandoned frame) leaves stale segments: drop them.
        OPEN.clear();
        passBuffer = commandBuffer;
        if (ACTIVE.isEmpty() && PENDING_STAMPS.isEmpty()) return;
        for (Query query : new ArrayList<>(PENDING_STAMPS)) stamp(query);
        for (Query query : ACTIVE.values()) {
            if (usesSegments(query.target)) open(query, commandBuffer);
        }
    }

    public static void onPassEnd(VkCommandBuffer commandBuffer) {
        if (commandBuffer != passBuffer) return;
        for (Segment segment : OPEN) vkCmdEndQuery(commandBuffer, segment.pool().handle, segment.slot());
        OPEN.clear();
        passBuffer = null;
    }

    /** Inside a render pass: never submits, so pool exhaustion here undercounts (reported once). */
    private static void open(Query query, VkCommandBuffer commandBuffer) {
        SlotPool pool = poolFor(query.target);
        int slot = pool.acquire();
        if (slot < 0) {
            query.lost = true;
            if (!lostReported) {
                lostReported = true;
                Initializer.LOGGER.warn("GL query slot pool exhausted inside a render pass; a query result will undercount");
            }
            return;
        }
        int flags = query.target == SAMPLES_PASSED && DeviceManager.occlusionQueryPreciseEnabled ? VK_QUERY_CONTROL_PRECISE_BIT : 0;
        if (query.target == SAMPLES_PASSED && flags == 0 && !impreciseReported) {
            impreciseReported = true;
            Initializer.LOGGER.warn("Device lacks occlusionQueryPrecise: GL_SAMPLES_PASSED counts are approximate (non-zero exactly when samples passed)");
        }
        vkCmdBeginQuery(commandBuffer, pool.handle, slot, flags);
        Segment segment = new Segment(query, pool, slot);
        query.segments.add(segment);
        OPEN.add(segment);
    }

    /** Writes the pending begin/end timestamps now if a frame is recording, else at the next frame pass. */
    private static void stamp(Query query) {
        VkCommandBuffer commandBuffer = Renderer.isRecording() ? Renderer.getCommandBuffer() : null;
        if (commandBuffer == null) {
            if (!PENDING_STAMPS.contains(query)) PENDING_STAMPS.add(query);
            return;
        }
        if (query.beginPending) {
            query.beginStamp = writeStamp(commandBuffer);
            query.beginPending = false;
        }
        if (query.endPending) {
            query.endStamp = writeStamp(commandBuffer);
            query.endPending = false;
        }
        PENDING_STAMPS.remove(query);
    }

    private static int writeStamp(VkCommandBuffer commandBuffer) {
        SlotPool pool = timestamps();
        int slot = pool.acquire();
        if (slot >= 0) vkCmdWriteTimestamp(commandBuffer, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, pool.handle, slot);
        return slot;
    }

    // --- queries ---------------------------------------------------------------------------------------------------

    /** glGetQueryiv; returns null (error recorded) for an invalid target/pname pair. */
    public static Long queryTarget(int target, int pname) {
        if (!validTarget(target) && target != TIMESTAMP) { error(GlCompatErrors.GL_INVALID_ENUM); return null; }
        if (pname == CURRENT_QUERY && target != TIMESTAMP) {
            Query query = ACTIVE.get(target);
            return query == null ? 0L : query.name;
        }
        if (pname == QUERY_COUNTER_BITS) return (long) counterBits(target);
        error(GlCompatErrors.GL_INVALID_ENUM);
        return null;
    }

    /** glGetQueryObject*; returns null (error recorded) when nothing may be written. */
    public static Long queryObject(int name, int pname) {
        if (pname != QUERY_RESULT && pname != QUERY_RESULT_AVAILABLE) { error(GlCompatErrors.GL_INVALID_ENUM); return null; }
        Query query = QUERIES.get(name);
        if (query == null || query.target == 0 || query.active) { error(GlCompatErrors.GL_INVALID_OPERATION); return null; }
        if (pname == QUERY_RESULT_AVAILABLE) return result(query, false) != null ? 1L : 0L;
        return result(query, true);
    }

    public static void queryTarget(int target, int pname, long out) { Long v = queryTarget(target, pname); if (v != null) MemoryUtil.memPutInt(out, clampInt(v)); }
    public static void queryTarget(int target, int pname, IntBuffer out) { Long v = queryTarget(target, pname); if (v != null) out.put(out.position(), clampInt(v)); }
    public static void queryTarget(int target, int pname, int[] out) { Long v = queryTarget(target, pname); if (v != null) out[0] = clampInt(v); }
    public static int queryTargetInt(int target, int pname) { Long v = queryTarget(target, pname); return v == null ? 0 : clampInt(v); }

    /** 32-bit forms clamp to the largest representable value, as GL specifies. */
    public static int asInt(Long v, boolean unsigned) {
        if (v == null) return 0;
        return unsigned ? (int) Math.min(v, 0xFFFFFFFFL) : clampInt(v);
    }

    private static int clampInt(long v) {
        return (int) Math.min(v, Integer.MAX_VALUE);
    }

    private static Long result(Query query, boolean wait) {
        if (query.cached != null) return query.cached;
        Long value = read(query, false);
        if (value == null && wait) {
            GlFrameSync.finish();
            value = read(query, true);
        }
        if (value != null) {
            query.cached = value;
            discardSlots(query, true);
        }
        return value;
    }

    /** null while any part is still pending; with {@code settled}, unavailable parts never executed and read as 0. */
    private static Long read(Query query, boolean settled) {
        if (query.target == TF_PRIMITIVES_WRITTEN) return query.primitivesWritten;
        if (query.target == TIMESTAMP || query.target == TIME_ELAPSED) {
            // A stamp that was never written or never executed: pending until settled, then the result is 0.
            Long end = query.endPending ? null : stampValue(query.endStamp);
            Long begin = query.target == TIMESTAMP ? Long.valueOf(0L)
                    : query.beginPending ? null : stampValue(query.beginStamp);
            if (end == null || begin == null) return settled ? 0L : null;
            if (query.target == TIMESTAMP) return nanos(end & counterMask());
            return nanos((end - begin) & counterMask());
        }
        long total = 0;
        for (Segment segment : query.segments) {
            long[] value = segment.pool().read(segment.slot());
            if (value == null) {
                if (!settled) return null;
                continue;
            }
            total += value[0];
        }
        return query.target == ANY_SAMPLES_PASSED ? (total != 0 ? 1L : 0L) : total;
    }

    private static Long stampValue(int slot) {
        if (slot < 0) return null;
        long[] value = timestamps().read(slot);
        return value == null ? null : value[0];
    }

    private static long nanos(long ticks) {
        double period = DeviceManager.deviceProperties.limits().timestampPeriod();
        return Math.round(ticks * period);
    }

    private static long counterMask() {
        int bits = DeviceManager.graphicsTimestampValidBits;
        return bits >= 64 ? -1L : (1L << bits) - 1L;
    }

    private static int counterBits(int target) {
        return switch (target) {
            case TIME_ELAPSED, TIMESTAMP -> DeviceManager.graphicsTimestampValidBits;
            case ANY_SAMPLES_PASSED -> 1;
            default -> 64;
        };
    }

    // --- slot ownership --------------------------------------------------------------------------------------------

    /** Drops every Vulkan slot and result of a query object (before reuse or deletion). */
    private static void discard(Query query) {
        query.cached = null;
        PENDING_STAMPS.remove(query);
        query.beginPending = query.endPending = false;
        discardSlots(query, false);
    }

    /** {@code complete}: the GPU is known to be done with the slots, so they are free immediately. */
    private static void discardSlots(Query query, boolean complete) {
        for (Segment segment : query.segments) segment.pool().release(segment.slot(), complete);
        query.segments.clear();
        if (query.beginStamp >= 0) timestamps().release(query.beginStamp, complete);
        if (query.endStamp >= 0) timestamps().release(query.endStamp, complete);
        query.beginStamp = query.endStamp = -1;
    }

    private static final class SlotPool {
        final long handle;
        final ArrayDeque<Integer> free = new ArrayDeque<>();
        final List<Integer> retired = new ArrayList<>();

        SlotPool(int type, int statistics) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var info = VkQueryPoolCreateInfo.calloc(stack).sType$Default().queryType(type).queryCount(POOL_CAPACITY)
                        .pipelineStatistics(statistics);
                LongBuffer out = stack.mallocLong(1);
                int result = vkCreateQueryPool(DeviceManager.vkDevice, info, null, out);
                if (result != VK_SUCCESS) throw new IllegalStateException("GL query pool creation failed: " + result);
                handle = out.get(0);
            }
            for (int i = 0; i < POOL_CAPACITY; i++) free.add(i);
        }

        /**
         * Outside render-pass hooks only: guarantees a free slot, completing all GPU work if every slot is still
         * retired (after a full finish no retired slot can be in use).
         */
        void reserve() {
            if (!free.isEmpty()) return;
            reclaimAvailable();
            if (!free.isEmpty()) return;
            GlFrameSync.finish();
            free.addAll(retired);
            retired.clear();
        }

        /** A reset, unavailable slot, or -1 when the pool is exhausted (never submits). */
        int acquire() {
            if (free.isEmpty()) reclaimAvailable();
            if (free.isEmpty()) return -1;
            int slot = free.poll();
            org.lwjgl.vulkan.VK12.vkResetQueryPool(DeviceManager.vkDevice, handle, slot, 1);
            return slot;
        }

        void release(int slot, boolean complete) {
            if (complete) free.add(slot);
            else retired.add(slot);
        }

        /** Retired slots whose results are available are no longer in use by the GPU. */
        private void reclaimAvailable() {
            for (int i = retired.size() - 1; i >= 0; i--) {
                if (read(retired.get(i)) != null) free.add(retired.remove(i));
            }
        }

        /** {value} when available, else null. */
        long[] read(int slot) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                LongBuffer data = stack.callocLong(2);
                int result = vkGetQueryPoolResults(DeviceManager.vkDevice, handle, slot, 1, data, 16,
                        VK_QUERY_RESULT_64_BIT | VK_QUERY_RESULT_WITH_AVAILABILITY_BIT);
                if (result != VK_SUCCESS && result != VK_NOT_READY)
                    throw new IllegalStateException("GL query result read failed: " + result);
                return data.get(1) != 0 ? new long[]{data.get(0)} : null;
            }
        }

        void destroy() {
            vkDestroyQueryPool(DeviceManager.vkDevice, handle, null);
        }
    }

    private static SlotPool poolFor(int target) {
        return target == PRIMITIVES_GENERATED ? statistics() : occlusion();
    }

    private static SlotPool occlusion() {
        if (occlusion == null) occlusion = new SlotPool(VK_QUERY_TYPE_OCCLUSION, 0);
        return occlusion;
    }

    private static SlotPool statistics() {
        if (statistics == null) statistics = new SlotPool(VK_QUERY_TYPE_PIPELINE_STATISTICS,
                VK_QUERY_PIPELINE_STATISTIC_INPUT_ASSEMBLY_PRIMITIVES_BIT);
        return statistics;
    }

    private static SlotPool timestamps() {
        if (timestamps == null) timestamps = new SlotPool(VK_QUERY_TYPE_TIMESTAMP, 0);
        return timestamps;
    }

    /** Device teardown: pools die with the device; GL names and results are dropped with them. */
    public static void destroy() {
        for (SlotPool pool : new SlotPool[]{occlusion, statistics, timestamps}) if (pool != null) pool.destroy();
        occlusion = statistics = timestamps = null;
        conditional = skipRendering = false;
        QUERIES.clear();
        ACTIVE.clear();
        OPEN.clear();
        PENDING_STAMPS.clear();
        passBuffer = null;
    }

    // --- policy ----------------------------------------------------------------------------------------------------

    private static boolean validTarget(int target) {
        return target == SAMPLES_PASSED || target == ANY_SAMPLES_PASSED || target == PRIMITIVES_GENERATED
                || target == TF_PRIMITIVES_WRITTEN || target == TIME_ELAPSED;
    }

    private static boolean isOcclusion(int target) {
        return target == SAMPLES_PASSED || target == ANY_SAMPLES_PASSED;
    }

    private static boolean usesSegments(int target) {
        return isOcclusion(target) || target == PRIMITIVES_GENERATED;
    }

    /** Device features a target needs; their absence is surfaced, never answered with invented results. */
    private static void requireSupport(int target) {
        if (target == TF_PRIMITIVES_WRITTEN) return;
        if (!DeviceManager.hostQueryResetEnabled)
            throw new UnsupportedOperationException("GL query objects need Vulkan 1.2 hostQueryReset, which this device lacks");
        if (target == PRIMITIVES_GENERATED && !DeviceManager.pipelineStatisticsQueryEnabled)
            throw new UnsupportedOperationException("GL_PRIMITIVES_GENERATED needs Vulkan pipelineStatisticsQuery, which this device lacks");
        if ((target == TIME_ELAPSED || target == TIMESTAMP) && DeviceManager.graphicsTimestampValidBits == 0)
            throw new UnsupportedOperationException("GL timer queries need graphics-queue timestamps, which this device lacks");
    }

    private static void error(int code) {
        VRenderSystem.getCompatState().errors().record(code);
    }
}
