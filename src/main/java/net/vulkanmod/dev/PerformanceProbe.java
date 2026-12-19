package net.vulkanmod.dev;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.vulkanmod.Initializer;
import net.vulkanmod.config.SharedRenderSettings;
import net.vulkanmod.render.chunk.graph.GraphInvalidations;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.device.DeviceManager;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;
import static org.lwjgl.vulkan.VK10.*;

/** Opt-in instrumentation. Query results are read only after the existing slot fence. */
public final class PerformanceProbe {
    public static final boolean ENABLED = Boolean.getBoolean("vulkanmod.devMode") && Boolean.getBoolean("vulkanmod.performance");
    public static final boolean OFFSCREEN = ENABLED && Boolean.getBoolean("vulkanmod.performance.offscreen");
    public enum Cpu { PROGRAM, PIPELINE, DESCRIPTORS, DESCRIPTOR_CHECK, UNIFORMS, TEXTURES, SAMPLERS, SECTION_GRAPH, SECTION_GRAPH_NODE,
        TARGETS, FLIPS, ORCHESTRATION, TRANSITIONS, ENTITY_SETUP, TERRAIN_SETUP, CHUNK_CULLING, COPY_SETUP, MATRICES, MATERIALS,
        UNIFORM_EVALUATION, DESCRIPTOR_PREPARE, DESCRIPTOR_UPDATE, DESCRIPTOR_BIND, CUSTOM_EVALUATION, SKY_COLOR, BIOME, UNIFORM_COPY, COMMAND_PIPELINE, COMMAND_PUSH, COMMAND_VIEWPORT, COMMAND_SCISSOR, COMMAND_DRAW, COMMAND_BARRIER, DIMENSION_STATE, ENTITY_ROUTE, ENTITY_MATRIX, ENTITY_OVERLAY, ENTITY_MATERIAL, DESCRIPTOR_WRITES_ALLOC, DESCRIPTOR_BUFFER_INFO, DESCRIPTOR_IMAGE_INFO, ENTITY_PROGRAM, ENTITY_PIPELINE, ENTITY_DRAW, POST_DEBUG_METADATA,
        CULL_PACK, CULL_RECORD, CULL_RETIRE, SECTION_APPLY, STATIC_MESH_BUILD, STATIC_MESH_DRAW,
        FRAME_FENCE_WAIT, FRAME_ACQUIRE, FRAME_SUBMIT, FRAME_PRESENT }
    public enum Count { DRAWS, PIPELINE_BINDS, DESCRIPTOR_BINDS, DESCRIPTOR_WRITES, UNIFORM_UPLOADS,
        UNIFORM_BYTES, PUSH_CONSTANTS, BARRIERS, TRANSITION_REQUESTS, COPIES, BLITS, TARGET_SWITCHES,
        PASS_BEGIN, PASS_END, SAMPLER_CREATE, IMAGE_VIEW_CREATE, FULLSCREEN_DRAWS, FLUSHES, PIPELINE_CREATE, RENDERPASS_CREATE, FRAMEBUFFER_CREATE, DESCRIPTOR_BATCHES, UNIFORM_UPLOADS_SKIPPED, UNIFORM_BYTES_SKIPPED, SKY_QUERIES, POST_METADATA_BUILDS,
        DIRECT_DRAW_CALLS, INDIRECT_DRAW_CALLS, INDIRECT_DRAW_ITEMS, VISIBLE_SECTIONS, SECTION_VISITS, SECTION_EDGES, SECTION_REBUILDS, SECTION_REBUILDS_SCHEDULED, BUFFER_GROWTHS, BUFFER_GROWTH_BYTES, QUEUE_CAPACITY_GROWTH, QUEUE_CAPACITY_REUSE, STAGING_RESERVATIONS, STAGING_RESERVED_BYTES, STAGING_SUBMITS,
        CULL_DISPATCHES, CULL_SECTIONS, CULL_UPLOAD_BYTES, CULL_VISIBLE_SECTIONS, CULL_VISIBLE_COMMANDS, CULL_FALLBACKS,
        CLOUD_VERTICES, PARTICLE_PACKED, PARTICLE_CHAINED, PARTICLE_CUSTOM_CONSUMER,
        PARTICLE_UNSUPPORTED_WRITER, PARTICLE_FORMAT_OR_STATE,
        REBUILD_DEFERRED, REBUILD_WAKEUPS, REBUILD_WAITING_COLUMNS, GRAPH_PARITY_CHECKS,
        INDIRECT_DISABLED, INDIRECT_UNSUPPORTED, INDIRECT_COOLDOWN, INDIRECT_GRAPH, INDIRECT_UPLOAD, INDIRECT_TASKS,
        INDIRECT_BUSY_AREA, INDIRECT_BINDING_CHANGED, INDIRECT_CAPACITY, INDIRECT_VIEW, CPU_INDIRECT_AREAS,
        CPU_COMMAND_BYTES, GPU_COMMAND_BYTES, CPU_COMMAND_CHECKS, COMMAND_MISMATCHES,
        CPU_COMMAND_REUSED_BYTES, CPU_COMMAND_MAPPED_BYTES, CPU_COMMAND_CACHE_HITS,
        BYTE_BUDGET_STOPS, TIME_BUDGET_STOPS, RESULTS_APPLIED, RESULTS_DROPPED, RESULT_BYTES, BACKLOG_BYTES, BACKLOG_SIZE, OLDEST_RESULT_NS,
        FIRST_BUILD_NS, REBUILD_NS, RESORT_NS, FIRST_BUILDS, REBUILDS, RESORTS, TASK_WAIT_NS, OLDEST_TASK_NS,
        PLAYER_UPDATE_NS, PLAYER_UPDATES, QUEUE_THROTTLED, NEAR_UNCOMPILED,
        STATIC_MESH_HITS, STATIC_MESH_MISSES, STATIC_MESH_BYTES, STATIC_MESH_FALLBACKS, STATIC_MESH_EVICTIONS,
        MAIN_CLEAR_COMMANDS, OFFSCREEN_CLEAR_COMMANDS, IMAGE_READBACKS, TARGET_CLEARS_REUSED,
        OPAQUE_INDICES, TRANSLUCENT_INDICES, CPU_VISIBLE_RANGES,
        SIDE_INDEX_BYTES, SIDE_HITS, SIDE_UPDATES, SIDE_SKIPPED_INDICES,
        DESCRIPTOR_BINDS_SKIPPED, ASYNC_SECTION_BATCHES,
        GRAPH_VIEW_CHECKS, GRAPH_REUSED_SECTIONS, GRAPH_REUSED_VIEWS,
        GRAPH_BOUNDARY_HITS, GRAPH_BOUNDARY_SKIPPED }
    private static final int WARMUP = Integer.getInteger("vulkanmod.performance.warmup", 240);
    private static final int SAMPLES = Integer.getInteger("vulkanmod.performance.frames", 720);
    private static final int QUERIES = 256;
    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final long THREAD = Thread.currentThread().getId();
    private static Frame current;
    private static Frame[] frames, slots;
    private static int serial, bits;
    private static long pool, previousStart;
    private static long statisticsPool;
    private static String statisticsCapability = "disabled";
    private static double period;
    private static String name = "";
    private static final List<Object> timeline=new ArrayList<>(),passInfo=new ArrayList<>();
    private static String timestampCapability="not_initialized";
    private static final Map<String,Long> compatibilityFallbacks=new LinkedHashMap<>();
    private static String stage="world";
    private static final String[] previousStages=new String[QUERIES];
    public static boolean tracing(){return DETAIL && active() && current.index==WARMUP-1;}
    public static void clearCommand(boolean main) {
        if (!ENABLED || !DETAIL) return;
        count(main ? Count.MAIN_CLEAR_COMMANDS : Count.OFFSCREEN_CLEAR_COMMANDS);
        if (tracing()) {
            List<String> callers = StackWalker.getInstance().walk(stack ->
                    stack.skip(1).limit(10).map(StackWalker.StackFrame::toString).toList());
            timeline.add(List.of(stage, "clear", callers));
        }
    }
    public static void transition(net.vulkanmod.vulkan.texture.VulkanImage image,int next){if(tracing())timeline.add(List.of(stage,"layout",image.getId(),String.valueOf(image.name),image.getCurrentLayout(),next));}
    public static void copy(net.vulkanmod.vulkan.texture.VulkanImage src,net.vulkanmod.vulkan.texture.VulkanImage dst){if(tracing())timeline.add(List.of(stage,"copy",src.getId(),String.valueOf(src.name),dst.getId(),String.valueOf(dst.name)));}
    private static boolean armed, written;
    private static final int[] cpuStack = new int[128];
    private static final long[] cpuChildren = new long[128];
    private static int cpuDepth;
    private static final String[] cpuPrograms = new String[128];
    private static String bindingProgram;
    private static final Map<String, ProgramCost> programCosts = new LinkedHashMap<>();
    public static final class ProgramCost {
        public long[] exclusiveNs = new long[Cpu.values().length];
        public long[] calls = new long[Cpu.values().length];
        public long[] counts = new long[Count.values().length];
    }
    public static long entityStart(String name, Cpu scope) {
        return DETAIL && active() && name != null && name.contains("entity") ? start(scope) : 0;
    }
    public static Cpu programScope(String name) { return ENABLED && DETAIL && name != null && name.contains("entity") ? Cpu.ENTITY_PROGRAM : Cpu.PROGRAM; }
    public static Cpu drawScope() {
        if (!DETAIL || !active()) return Cpu.COMMAND_DRAW;
        var pipeline = Renderer.getInstance().getBoundPipeline();
        return pipeline != null && pipeline.name != null && pipeline.name.contains("entity")
                ? Cpu.ENTITY_DRAW : Cpu.COMMAND_DRAW;
    }
    public static long entityMatrixStart(String name) { return DETAIL && active() && name.contains("entity") ? start(Cpu.ENTITY_MATRIX) : 0; }
    public static String enterBindingProgram(String name) {
        if (!DETAIL || !active()) return null;
        String previous = bindingProgram; bindingProgram = name;
        programCosts.computeIfAbsent(name, ignored -> new ProgramCost());
        return previous;
    }
    public static void leaveBindingProgram(String previous) { if (DETAIL && active()) bindingProgram = previous; }
    public static boolean settledSample() { return DETAIL && active() && settled(); }
    private static boolean settled() { return current.index >= WARMUP && current.index < WARMUP + SAMPLES; }

    private static final Map<String, Integer> uniformIds = new LinkedHashMap<>();
    public static void uniform(String name, boolean evaluated) {
        if (!DETAIL || !active()) return;
        int id = uniformIds.computeIfAbsent(name, key -> uniformIds.size());
        if (id >= 256) throw new IllegalStateException("Uniform probe capacity");
        current.uniformRequests[id]++;
        if (evaluated) current.uniformEvaluations[id]++;
    }
    public static void descriptorState(long set) {
        if (!DETAIL || !active()) return;
        current.descriptorSelections++;
        for (int i = 0; i < current.uniqueDescriptorStates; i++) if (current.descriptorStates[i] == set) return;
        if (current.uniqueDescriptorStates == current.descriptorStates.length) throw new IllegalStateException("Descriptor probe capacity");
        current.descriptorStates[current.uniqueDescriptorStates++] = set;
    }
    public static void descriptorCensus(net.vulkanmod.vulkan.shader.Pipeline pipeline) {
        if (!DescriptorCensus.ENABLED || !active() || current.index < WARMUP || current.index >= WARMUP+SAMPLES) return;
        if (DescriptorCensus.observe(pipeline, Renderer.getCurrentFrame(), current.index-WARMUP, stage))
            current.descriptorSemanticStates++;
    }
    private static long gcCount, gcTime;
    private static jdk.jfr.Recording recording;
    @jdk.jfr.Name("vulkanmod.RenderInterval")
    @jdk.jfr.StackTrace(false)
    public static final class RenderInterval extends jdk.jfr.Event { public int frameIndex; }
    public static final boolean DETAIL=Boolean.parseBoolean(System.getProperty("vulkanmod.performance.detail","true"));
    public static void beginRecording(String scene) {
        if(!ENABLED)return;
        if(recording!=null){recording.close();recording=null;}
        if(!Boolean.getBoolean("vulkanmod.performance.jfr"))return;
        recording=new jdk.jfr.Recording();
        recording.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(10));
        recording.enable("jdk.ObjectAllocationSample").withStackTrace().with("throttle","1000/s");
        recording.enable("jdk.GarbageCollection");recording.enable("jdk.GCPhasePause");
        recording.enable("vulkanmod.RenderInterval");
        recording.start();
    }
    private PerformanceProbe() {}
    public static boolean measuring() { return ENABLED && armed && !written; }
    public static boolean active() { return ENABLED && armed && current != null && !written && Thread.currentThread().getId() == THREAD; }
    public static long start(Cpu section) {
        return DETAIL ? startFrameSection(section) : 0;
    }
    /** The four frame boundaries are also sampled without per-draw instrumentation. */
    public static long startFrameSection(Cpu section) {
        if (!active()) return 0;
        cpuPrograms[cpuDepth] = bindingProgram; cpuStack[cpuDepth] = section.ordinal(); cpuChildren[cpuDepth++] = 0;
        return System.nanoTime();
    }
    public static void stop(Cpu section, long start) {
        if (start == 0) return;
        long end = System.nanoTime();
        long elapsed = end - start;
        if (section == Cpu.FRAME_SUBMIT) {
            current.submitStartNs = start;
            current.submitEndNs = end;
        } else if (section == Cpu.FRAME_PRESENT) {
            current.presentStartNs = start;
            current.presentEndNs = end;
        }
        int depth = --cpuDepth;
        if (cpuStack[depth] != section.ordinal()) throw new IllegalStateException("Unbalanced performance scope");
        current.cpuNs[section.ordinal()] += elapsed;
        current.cpuExclusiveNs[section.ordinal()] += elapsed - cpuChildren[depth];
        current.cpuCalls[section.ordinal()]++;
        if (settled() && cpuPrograms[depth] != null) {
            ProgramCost cost = programCosts.get(cpuPrograms[depth]);
            cost.exclusiveNs[section.ordinal()] += elapsed - cpuChildren[depth];
            cost.calls[section.ordinal()]++;
        }
        if (depth > 0) cpuChildren[depth - 1] += elapsed;
    }
    public static void count(Count metric) { count(metric,1); }
    public static long frameCount(Count metric) {
        return DETAIL && active() ? current.counts[metric.ordinal()] : 0;
    }
    public static void graphRequests(int events, int traversal, int[] counts) {
        if (!DETAIL || !active()) return;
        current.graphEvents |= events;
        current.graphTraversalReasons |= traversal;
        for (int i = 0; i < counts.length; i++) current.graphRequests[i] += counts[i];
    }

    public static void oldestDirty(long ageNs) {
        if (DETAIL && active()) current.oldestDirtyNs = Math.max(current.oldestDirtyNs, ageNs);
    }

    // Bounded retries happen after consumption and never require traversal.
    public static void neighbourRetries(int checks) {
        if (!DETAIL || !active()) return;
        var retry = GraphInvalidations.Reason.NEIGHBOUR_RETRY;
        current.graphEvents |= retry.bit;
        current.graphRequests[retry.ordinal()] += checks;
    }
    public static void count(Count metric,long value) { if(DETAIL && active()) {
        current.counts[metric.ordinal()]+=value;
        if (settled() && bindingProgram != null) programCosts.get(bindingProgram).counts[metric.ordinal()] += value;
    } }
    public static void compatibilityFallback(String reason) {
        if (!DETAIL || !active()) return;
        compatibilityFallbacks.merge(reason, 1L, Long::sum);
    }
    public static final class Frame {
        public int index, used=2;
        public int frameSlot, imageIndex, waitSemaphoreCount;
        public boolean acquireWait;
        public long submissionSerial, retiredSubmissionSerial;
        public long submitStartNs, submitEndNs, presentStartNs, presentEndNs;
        public long gpuStartTick, gpuEndTick;
        public Double gpuGapMs;
        public List<Flush> flushes;
        public long start, intervalNs, cpuWallNs, threadCpuNs, allocatedBytes;
        private long cpuStart, allocStart;
        private transient RenderInterval event;
        public boolean gpuComplete, segmented;
        private transient long cutoutPixels;
        private transient boolean cutoutActive;
        public CutoutStatistics cutoutMipped;
        public int graphEvents, graphTraversalReasons;
        public int[] graphRequests = new int[GraphInvalidations.Reason.values().length];
        public long oldestDirtyNs;
        public long[] cpuNs=new long[Cpu.values().length],cpuCalls=new long[Cpu.values().length],counts=new long[Count.values().length];
        public long[] cpuExclusiveNs=new long[Cpu.values().length];
        public long[] uniformRequests=new long[256], uniformEvaluations=new long[256];
        private transient long[] descriptorStates = new long[1024];
        public int descriptorSelections, uniqueDescriptorStates, descriptorSemanticStates;
        public String[] labels=new String[QUERIES/2];
        public double[] gpuMs=new double[QUERIES/2];
    }
    // Screen-normalized shading work includes helper invocations and discarded fragments.
    private record CutoutStatistics(long inputAssemblyPrimitives, long vertexShaderInvocations,
                                    long fragmentShaderInvocations, long pixels, double overdraw) {}
    private record Flush(long submissionSerial, long submitStartNs, long submitEndNs,
                         int waitSemaphoreCount, boolean acquireWait) {}

    public static void submitted(long serial, int slot, int imageIndex, int waits, boolean acquireWait, boolean finalSubmit) {
        if (!active()) return;
        if (!finalSubmit) {
            if (current.flushes == null) current.flushes = new ArrayList<>();
            current.flushes.add(new Flush(serial, current.submitStartNs, current.submitEndNs, waits, acquireWait));
            current.segmented = true;
            return;
        }
        current.submissionSerial = serial;
        current.frameSlot = slot;
        current.imageIndex = imageIndex;
        current.waitSemaphoreCount = waits;
        current.acquireWait = acquireWait;
    }

    // On Windows GLFW's raw timer is QPC. Bracket the read to bound CPU time-line alignment error.
    private record ClockAnchor(long nanoBefore, long timerTicks, long nanoAfter) {
        static ClockAnchor capture() {
            return new ClockAnchor(System.nanoTime(), org.lwjgl.glfw.GLFW.glfwGetTimerValue(), System.nanoTime());
        }
    }
    private static ClockAnchor clockStart;

    public static void arm(String step) {
        if(!ENABLED || name.equals(step))return;
        PerformanceScene.settle();
        timeline.clear();passInfo.clear();compatibilityFallbacks.clear();stage="world";DescriptorCensus.clear(); Phase4Commands.clear(); Phase4Uniforms.clear(); programCosts.clear(); bindingProgram = null;
        name=step;serial=0;previousStart=0;written=false;current=null;
        frames=new Frame[WARMUP+SAMPLES];
        for(int i=0;i<frames.length;i++){frames[i]=new Frame();frames[i].index=i;frames[i].labels[0]="full_frame";}
        if(pool==0)initialize();
        if (DETAIL && Boolean.getBoolean("vulkanmod.performance.pipelineStatistics") && statisticsPool == 0) {
            initializeStatistics();
        }
        if(slots!=null)Arrays.fill(slots,null);
        gcCount=gc(false);gcTime=gc(true);armed=true;
        clockStart = ClockAnchor.capture();
        Initializer.LOGGER.info("PERFORMANCE_ARM scene={} warmup={} frames={} device={} periodNs={}",name,WARMUP,SAMPLES,DeviceManager.deviceProperties.deviceNameString(),period);
    }
    private static long gc(boolean time) { long n=0;for(var b:ManagementFactory.getGarbageCollectorMXBeans())n+=time?b.getCollectionTime():b.getCollectionCount();return n; }
    private static void initialize() {
        try(var stack=MemoryStack.stackPush()) {
            bits = DeviceManager.graphicsTimestampValidBits;
            if(bits==0){timestampCapability="unsupported_graphics_queue";return;}
            period = DeviceManager.deviceProperties.limits().timestampPeriod();
            // The queue can grow or shrink while a probe is armed.
            slots = new Frame[SharedRenderSettings.MAX_FRAME_QUEUE];
            var info=VkQueryPoolCreateInfo.calloc(stack).sType$Default().queryType(VK_QUERY_TYPE_TIMESTAMP).queryCount(slots.length*QUERIES);
            var out=stack.mallocLong(1);int result=vkCreateQueryPool(DeviceManager.vkDevice,info,null,out);
            if(result!=VK_SUCCESS){timestampCapability="query_pool_creation_failed_"+result;slots=null;return;}
            pool=out.get(0);timestampCapability="available";
        } catch (RuntimeException | LinkageError failure) {
            pool=0;slots=null;timestampCapability="initialization_failed_"+failure.getClass().getSimpleName();
            Initializer.LOGGER.warn("GPU timestamp queries unavailable for performance probe: {}",failure.toString());
        }
    }
    private static void initializeStatistics() {
        if (pool == 0 || !DeviceManager.pipelineStatisticsQueryEnabled) {
            statisticsCapability = pool == 0 ? "timestamps_unavailable" : "unsupported_device";
            return;
        }
        try (var stack = MemoryStack.stackPush()) {
            var info = VkQueryPoolCreateInfo.calloc(stack).sType$Default()
                    .queryType(VK_QUERY_TYPE_PIPELINE_STATISTICS).queryCount(slots.length)
                    .pipelineStatistics(VK_QUERY_PIPELINE_STATISTIC_INPUT_ASSEMBLY_PRIMITIVES_BIT
                            | VK_QUERY_PIPELINE_STATISTIC_VERTEX_SHADER_INVOCATIONS_BIT
                            | VK_QUERY_PIPELINE_STATISTIC_FRAGMENT_SHADER_INVOCATIONS_BIT);
            var out = stack.mallocLong(1);
            int status = vkCreateQueryPool(DeviceManager.vkDevice, info, null, out);
            statisticsCapability = status == VK_SUCCESS ? "available" : "query_pool_creation_failed_" + status;
            if (status == VK_SUCCESS) statisticsPool = out.get(0);
        }
    }

    public static void beginCutout() {
        if (statisticsPool == 0 || !active() || current.cutoutPixels != 0 || slots[Renderer.getCurrentFrame()] != current
                || !Renderer.getInstance().isSwapchainPassActive()
                || net.vulkanmod.integration.opengl.GlQueryObjects.hasPipelineStatisticsQuery()) return;
        var target = Renderer.getInstance().getBoundFramebuffer();
        current.cutoutPixels = (long) target.getWidth() * target.getHeight();
        vkCmdBeginQuery(Renderer.getCommandBuffer(), statisticsPool, Renderer.getCurrentFrame(), 0);
        current.cutoutActive = true;
    }

    public static void endCutout(boolean interrupted) {
        if (statisticsPool == 0 || !active() || !current.cutoutActive) return;
        vkCmdEndQuery(Renderer.getCommandBuffer(), statisticsPool, Renderer.getCurrentFrame());
        current.cutoutActive = false;
        // A pass change splits the layer. Never publish a partial count as a whole view.
        if (interrupted) current.cutoutPixels = -1;
    }

    public static void cpuBegin() {
        if(!ENABLED || !armed || written){current=null;return;}
        // Drain the last sampled slots without opening queries that complete() could leave half-written.
        if (serial >= WARMUP + SAMPLES) {
            current = null;
            serial++;
            return;
        }
        Phase4Commands.resetFrame(); current=frames[serial++];current.start=System.nanoTime();current.intervalNs=previousStart==0?0:current.start-previousStart;previousStart=current.start;
        if (recording != null && current.index >= WARMUP && current.index < WARMUP + SAMPLES) {
            current.event = new RenderInterval(); current.event.frameIndex = current.index; current.event.begin();
        }
        current.cpuStart=THREADS.getCurrentThreadCpuTime();current.allocStart=THREADS.getThreadAllocatedBytes(THREAD);
    }
    /** An out-of-date acquire never opens a command buffer or produces a GPU sample. */
    public static void cancelAcquire() {
        if (!active()) return;
        previousStart = current.index == 0 ? 0 : frames[current.index - 1].start;
        serial = current.index;
        current = null;
        Frame retry = new Frame();
        retry.index = serial;
        retry.labels[0] = "full_frame";
        frames[serial] = retry;
    }
    public static void cpuEnd() {
        if(!active())return;
        current.cpuWallNs=System.nanoTime()-current.start;current.threadCpuNs=THREADS.getCurrentThreadCpuTime()-current.cpuStart;
        current.allocatedBytes=THREADS.getThreadAllocatedBytes(THREAD)-current.allocStart;
        if (current.event != null) { current.event.end(); current.event.commit(); }
    }
    public static void gpuBegin(VkCommandBuffer cb,int slot) {
        if(!active() || pool==0)return;
        if(slots[slot]==current){current.segmented=true;count(Count.FLUSHES);return;}
        slots[slot]=current;vkCmdResetQueryPool(cb,pool,slot*QUERIES,QUERIES);
        if (statisticsPool != 0) vkCmdResetQueryPool(cb, statisticsPool, slot, 1);
        vkCmdWriteTimestamp(cb,VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,pool,slot*QUERIES);
    }
    public static void gpuEnd(VkCommandBuffer cb,int slot) {
        if(!active() || pool==0 || slots[slot]!=current)return;
        vkCmdWriteTimestamp(cb,VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,pool,slot*QUERIES+1);
    }
    public static int gpuStart(String label) {
        return DETAIL ? beginTimestamp(label) : -1;
    }
    public static int gpuStartMainPass(boolean load) {
        return beginTimestamp(load ? "main_pass_load" : "main_pass");
    }
    private static int beginTimestamp(String label) {
        if(!active() || pool==0 || current.used+2>QUERIES || slots[Renderer.getCurrentFrame()]!=current)return -1;
        int q=current.used;current.used+=2;current.labels[q/2]=label;previousStages[q]=stage;stage=label;
        vkCmdWriteTimestamp(Renderer.getCommandBuffer(),VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,pool,Renderer.getCurrentFrame()*QUERIES+q);return q;
    }
    public static void gpuStop(int q) {
        if(q<0 || !active())return;
        stage=previousStages[q];
        vkCmdWriteTimestamp(Renderer.getCommandBuffer(),VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,pool,Renderer.getCurrentFrame()*QUERIES+q+1);
    }
    public static void retire(int slot, long completedSerial) {
        if (!ENABLED) return;
        if (active()) current.retiredSubmissionSerial = completedSerial;
        readTimestamps(slot, completedSerial);
    }

    private static void readTimestamps(int slot, long completedSerial) {
        if (pool == 0 || slots == null || slots[slot] == null) return;
        Frame f=slots[slot];slots[slot]=null;
        if (f.submissionSerial != completedSerial || f.frameSlot != slot || completedSerial == 0)
            throw new IllegalStateException("Timestamp slot does not match retired submission " + completedSerial);
        try(var stack=MemoryStack.stackPush()) {
            var data=stack.callocLong(f.used*2);
            int status=vkGetQueryPoolResults(DeviceManager.vkDevice,pool,slot*QUERIES,f.used,data,16,VK_QUERY_RESULT_64_BIT|VK_QUERY_RESULT_WITH_AVAILABILITY_BIT);
            if(status!=VK_SUCCESS)throw new IllegalStateException("Retired timestamp unavailable: "+status);
            f.gpuStartTick = data.get(0);
            f.gpuEndTick = data.get(2);
            for (int q = 0; q < f.used; q += 2) {
                if (data.get(q * 2 + 1) == 0 || data.get(q * 2 + 3) == 0)
                    throw new IllegalStateException("Missing timestamp");
                long ticks = data.get(q * 2 + 2) - data.get(q * 2);
                if (bits < 64) ticks &= (1L << bits) - 1;
                f.gpuMs[q / 2] = ticks * period / 1e6;
            }
            if (f.cutoutPixels > 0) {
                // Vulkan packs enabled counters in ascending bit order, then availability.
                var counters = stack.callocLong(4);
                int result = vkGetQueryPoolResults(DeviceManager.vkDevice, statisticsPool, slot, 1, counters,
                        4L * Long.BYTES, VK_QUERY_RESULT_64_BIT | VK_QUERY_RESULT_WITH_AVAILABILITY_BIT);
                if (result != VK_SUCCESS || counters.get(3) == 0) {
                    throw new IllegalStateException("Retired CUTOUT_MIPPED statistics unavailable: " + result);
                }
                f.cutoutMipped = new CutoutStatistics(counters.get(0), counters.get(1), counters.get(2),
                        f.cutoutPixels, (double) counters.get(2) / f.cutoutPixels);
            }
            f.gpuComplete=true;
        }
    }
    /** Called after the existing device idle, before swapchain recreation can remove frame slots. */
    public static void retireAfterIdle(long[] submissions) {
        if (slots == null) return;
        for (int slot = 0; slot < submissions.length; slot++) readTimestamps(slot, submissions[slot]);
    }

    private record GapWindow(int index, int firstIndex, int lastIndex) {}

    /** Work in recording order. Slots may retire out of order at resize. */
    private static List<GapWindow> gapWindows() {
        List<GapWindow> windows = new ArrayList<>();
        for (int i = WARMUP + 1; i < frames.length; i++) {
            Frame frame = frames[i];
            Frame previous = frames[i - 1];
            if (!frame.gpuComplete || !previous.gpuComplete) continue;
            // Sign-extend the modular delta: adjacent submissions can overlap on the GPU.
            int shift = Long.SIZE - bits;
            long ticks = (frame.gpuStartTick - previous.gpuEndTick) << shift >> shift;
            frame.gpuGapMs = ticks * period / 1e6;
            if (frame.gpuGapMs > 0.5)
                windows.add(new GapWindow(i, Math.max(WARMUP, i - 2), Math.min(frames.length - 1, i + 2)));
        }
        return windows;
    }
    public static boolean complete() {
        if(!ENABLED)return true;
        if(written)return true;
        if(!armed || serial<WARMUP+SAMPLES+SharedRenderSettings.MAX_FRAME_QUEUE+1)return false;
        if(!written) {
            if(pool!=0)for(int i=WARMUP;i<WARMUP+SAMPLES;i++)if(!frames[i].gpuComplete)throw new IllegalStateException("Incomplete benchmark GPU sample "+i);
            var mc=Minecraft.getInstance();var result=new LinkedHashMap<String,Object>();
            var swapChain = Renderer.getInstance().getSwapChain();
            result.put("frameQueueSize", Renderer.getFramesNum());
            result.put("presentMode", swapChain.getPresentModeName());
            result.put("requestedSwapchainImages", swapChain.getRequestedImages());
            result.put("swapchainImages", OFFSCREEN ? 0 : swapChain.getImagesNum());
            result.put("colorImages", swapChain.getImagesNum());
            result.put("colorFormat", swapChain.getFormat());
            result.put("depthFormat", swapChain.getDepthFormat());
            result.put("processId", ProcessHandle.current().pid());
            result.put("timerFrequency", org.lwjgl.glfw.GLFW.glfwGetTimerFrequency());
            result.put("clockStart", clockStart);
            result.put("clockEnd", ClockAnchor.capture());
            result.put("gpuGapWindows", gapWindows());
            result.put("timestampValidBits", bits);
            result.put("pipelineStatisticsCapability", statisticsCapability);
            result.put("timestampPeriodNs", period);
            result.put("uniformNames", uniformIds); if (Phase4Uniforms.ENABLED) result.put("uniformCensus", Phase4Uniforms.snapshot()); if (Phase4Chunks.ENABLED) { result.put("chunkScopes", Phase4Chunks.Scope.values()); result.put("chunkDetail", Phase4Chunks.snapshot()); } result.put("bindingProgramCosts", programCosts); if (Phase4Commands.ENABLED) result.put("commandCensus", Phase4Commands.snapshot());
            if (DescriptorCensus.ENABLED) result.put("descriptorCensus", DescriptorCensus.snapshot());
            result.put("name",name);result.put("gpu",DeviceManager.deviceProperties.deviceNameString());result.put("warmupFrames",WARMUP);result.put("timestampCapability",timestampCapability);result.put("compatibilityFallbacks",new LinkedHashMap<>(compatibilityFallbacks));
            result.put("resolution",List.of(mc.getWindow().getWidth(),mc.getWindow().getHeight()));result.put("renderDistance",mc.options.renderDistance().get());result.put("simulationDistance",mc.options.simulationDistance().get());result.put("fov",mc.options.fov().get());result.put("frameLimit",mc.options.framerateLimit().get());
            result.put("shader",false);result.put("pack","");result.put("dimension",mc.level.dimension().location().toString());
            result.put("camera",mc.gameRenderer.getMainCamera().getPosition().toString());result.put("entities",mc.level.getEntityCount());result.put("worldTime",mc.level.getDayTime());result.put("rain",mc.level.getRainLevel(1));
            result.put("graphReasons", GraphInvalidations.Reason.values());
            result.put("timeline",timeline);result.put("fullscreenPasses",passInfo);result.put("detailed",DETAIL);result.put("chunkBuilds",PerformanceChunks.snapshot());result.put("cpuSections",Cpu.values());result.put("metrics",Count.values());result.put("gcEvents",gc(false)-gcCount);result.put("gcPauseMs",gc(true)-gcTime);result.put("frames",Arrays.copyOfRange(frames,WARMUP,WARMUP+SAMPLES));
            try{Path dir=Path.of(System.getProperty("vulkanmod.devPerformanceDir", "run/vulkanmod/performance"));Files.createDirectories(dir);if(recording!=null){recording.stop();Path temporary=Files.createTempFile(dir,".pending-",".jfr");try{recording.dump(temporary);EvidenceFiles.publish(temporary,dir.resolve(name+".jfr"));}finally{Files.deleteIfExists(temporary);recording.close();recording=null;}}EvidenceFiles.writeString(dir.resolve(name+"_performance.json"),new GsonBuilder().create().toJson(result));}catch(Exception e){throw new RuntimeException(e);}
            written=true;armed=false;current=null;Initializer.LOGGER.info("PERFORMANCE_COMPLETE scene={} frames={}",name,SAMPLES);
        }
        return true;
    }
    public static void destroy() {
        if (statisticsPool != 0) vkDestroyQueryPool(DeviceManager.vkDevice, statisticsPool, null);
        if (pool != 0) vkDestroyQueryPool(DeviceManager.vkDevice, pool, null);
        statisticsPool = pool = 0;
        slots = null;
    }
}
