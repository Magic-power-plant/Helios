import jdk.jfr.consumer.RecordedClass;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedMethod;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordedThread;
import jdk.jfr.consumer.RecordingFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class JfrAnalyzer {
    private static final int TOP_N = 20;

    private JfrAnalyzer() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Expected label=path arguments");
        List<Object> recordings = new ArrayList<>();
        for (String argument : args) {
            int separator = argument.indexOf('=');
            if (separator <= 0 || separator == argument.length() - 1) {
                throw new IllegalArgumentException("Expected label=path, got " + argument);
            }
            recordings.add(analyze(argument.substring(0, separator), Path.of(argument.substring(separator + 1))));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("recordings", recordings);
        System.out.println(json(result));
    }

    private static Map<String, Object> analyze(String label, Path path) throws Exception {
        List<RecordedEvent> events = RecordingFile.readAllEvents(path);

        Instant sampleStart = null;
        Instant sampleStop = null;
        List<String> phases = new ArrayList<>();
        for (RecordedEvent event : events) {
            if (!event.getEventType().getName().equals("net.vulkanmod.baseline.Phase")) continue;
            String phase = event.getString("phase");
            phases.add(phase);
            if (phase.equals("SAMPLE_START")) sampleStart = event.getStartTime();
            if (phase.equals("SAMPLE_STOP")) sampleStop = event.getStartTime();
        }
        if (sampleStart == null || sampleStop == null || !sampleStop.isAfter(sampleStart)) {
            throw new IllegalStateException("Missing valid sample phase markers in " + path);
        }

        Map<String, Long> eventCounts = new TreeMap<>();
        Map<String, Long> threadSamples = new LinkedHashMap<>();
        Map<String, Long> renderMethods = new LinkedHashMap<>();
        Map<String, Long> renderExecutionInclusive = new LinkedHashMap<>();
        Map<String, Long> renderExecutionStacks = new LinkedHashMap<>();
        Map<String, Long> renderExecutionStates = new LinkedHashMap<>();
        Map<String, Long> renderNativeApis = new LinkedHashMap<>();
        Map<String, Long> renderNativeCallers = new LinkedHashMap<>();
        Map<String, Long> renderNativeProjectCallers = new LinkedHashMap<>();
        Map<String, Long> renderNativeStacks = new LinkedHashMap<>();
        Map<String, Long> renderNativeStates = new LinkedHashMap<>();
        Map<String, Long> renderPackages = new LinkedHashMap<>();
        Map<String, Long> allocationClasses = new LinkedHashMap<>();
        Map<String, Long> allocationSites = new LinkedHashMap<>();
        Map<String, Long> allocationInclusive = new LinkedHashMap<>();
        Map<String, Long> allocationStacks = new LinkedHashMap<>();
        long renderExecutionSamples = 0;
        long renderExecutionRunnableSamples = 0;
        long renderNativeSamples = 0;
        long renderNativeRunnableSamples = 0;
        long renderCpuSamples = 0;
        long renderAllocationSamples = 0;
        long renderAllocationWeight = 0;
        long gcPauseEvents = 0;
        double gcPauseMs = 0;

        for (RecordedEvent event : events) {
            Instant time = event.getStartTime();
            if (time.isBefore(sampleStart) || time.isAfter(sampleStop)) continue;
            String type = event.getEventType().getName();
            eventCounts.merge(type, 1L, Long::sum);

            if (type.equals("jdk.ExecutionSample") || type.equals("jdk.NativeMethodSample")) {
                RecordedThread thread = event.getThread("sampledThread");
                String threadName = thread == null ? "<unknown>" : thread.getJavaName();
                threadSamples.merge(threadName, 1L, Long::sum);
                String state = event.getString("state");
                if (threadName.equals("Render thread")) {
                    List<String> stack = stackMethods(event.getStackTrace());
                    String sampleState = state == null ? "<unknown>" : state;
                    boolean runnable = isRunnable(state);
                    if (type.equals("jdk.ExecutionSample")) {
                        renderExecutionSamples++;
                        renderExecutionStates.merge(sampleState, 1L, Long::sum);
                        if (runnable) {
                            renderExecutionRunnableSamples++;
                            RecordedFrame frame = topFrame(event.getStackTrace());
                            if (frame != null) {
                                String method = method(frame);
                                renderMethods.merge(method, 1L, Long::sum);
                                renderPackages.merge(packageCategory(method), 1L, Long::sum);
                            }
                            addInclusive(renderExecutionInclusive, stack, 1L);
                            renderExecutionStacks.merge(stackKey(stack), 1L, Long::sum);
                        }
                    } else {
                        renderNativeSamples++;
                        renderNativeStates.merge(sampleState, 1L, Long::sum);
                        if (runnable) renderNativeRunnableSamples++;
                        String api = nativeApi(stack);
                        if (api != null) {
                            renderNativeApis.merge(api, 1L, Long::sum);
                            renderNativeCallers.merge(api + " @ " + callerAfter(stack, api), 1L, Long::sum);
                            renderNativeProjectCallers.merge(api + " @ " + firstProjectCaller(stack), 1L, Long::sum);
                        }
                        renderNativeStacks.merge(stackKey(stack), 1L, Long::sum);
                    }
                }
                renderCpuSamples = renderExecutionRunnableSamples + renderNativeRunnableSamples;
            } else if (type.equals("jdk.ObjectAllocationSample")) {
                RecordedThread thread = event.getThread("eventThread");
                if (thread != null && thread.getJavaName().equals("Render thread")) {
                    long weight = event.getLong("weight");
                    RecordedClass objectClass = event.getClass("objectClass");
                    String className = objectClass == null ? "<unknown>" : objectClass.getName().replace('/', '.');
                    RecordedFrame frame = topFrame(event.getStackTrace());
                    String site = className + " @ " + (frame == null ? "<unknown>" : method(frame));
                    List<String> stack = stackMethods(event.getStackTrace());
                    renderAllocationSamples++;
                    renderAllocationWeight += weight;
                    allocationClasses.merge(className, weight, Long::sum);
                    allocationSites.merge(site, weight, Long::sum);
                    addInclusive(allocationInclusive, stack, weight);
                    allocationStacks.merge(stackKey(stack), weight, Long::sum);
                }
            } else if (type.equals("jdk.GCPhasePause")) {
                gcPauseEvents++;
                gcPauseMs += event.getDuration().toNanos() / 1_000_000.0;
            }
        }

        Map<String, Object> cpu = new LinkedHashMap<>();
        cpu.put("totalSamples", threadSamples.values().stream().mapToLong(Long::longValue).sum());
        cpu.put("renderThreadSamples", renderCpuSamples);
        cpu.put("topThreads", ranked(threadSamples, threadSamples.values().stream().mapToLong(Long::longValue).sum(),
                "thread", "samples"));
        cpu.put("renderTopMethods", ranked(renderMethods, renderExecutionRunnableSamples, "method", "samples"));
        cpu.put("renderTopNativeApis", ranked(renderNativeApis, renderNativeSamples, "method", "samples"));
        cpu.put("renderTopPackages", ranked(renderPackages, renderExecutionRunnableSamples, "category", "samples"));

        Map<String, Object> renderThread = new LinkedHashMap<>();
        Map<String, Object> execution = new LinkedHashMap<>();
        execution.put("samples", renderExecutionSamples);
        execution.put("runnableSamples", renderExecutionRunnableSamples);
        execution.put("states", ranked(renderExecutionStates, renderExecutionSamples, "state", "samples"));
        execution.put("topMethods", ranked(renderMethods, renderExecutionRunnableSamples, "method", "samples"));
        execution.put("topPackages", ranked(renderPackages, renderExecutionRunnableSamples, "category", "samples"));
        execution.put("topInclusiveMethods", ranked(renderExecutionInclusive, renderExecutionRunnableSamples,
                "method", "samples"));
        execution.put("topStacks", ranked(renderExecutionStacks, renderExecutionRunnableSamples, "stack", "samples"));
        renderThread.put("execution", execution);

        Map<String, Object> nativeBoundary = new LinkedHashMap<>();
        nativeBoundary.put("samples", renderNativeSamples);
        nativeBoundary.put("runnableSamples", renderNativeRunnableSamples);
        nativeBoundary.put("states", ranked(renderNativeStates, renderNativeSamples, "state", "samples"));
        nativeBoundary.put("topApis", ranked(renderNativeApis, renderNativeSamples, "method", "samples"));
        nativeBoundary.put("topCallers", ranked(renderNativeCallers, renderNativeSamples, "call", "samples"));
        nativeBoundary.put("topProjectCallers", ranked(renderNativeProjectCallers, renderNativeSamples, "call", "samples"));
        nativeBoundary.put("topStacks", ranked(renderNativeStacks, renderNativeSamples, "stack", "samples"));
        renderThread.put("nativeBoundary", nativeBoundary);
        renderThread.put("sampleSemantics", List.of(
                "ExecutionSample counts are statistical Java execution samples, not exact CPU time.",
                "NativeMethodSample counts show residence at a native API boundary; STATE_RUNNABLE does not prove CPU execution.",
                "Native boundary samples do not measure GPU time or driver/GPU wait attribution."));
        cpu.put("renderThread", renderThread);

        Map<String, Object> allocation = new LinkedHashMap<>();
        allocation.put("renderSamples", renderAllocationSamples);
        allocation.put("renderWeightBytes", renderAllocationWeight);
        allocation.put("topClasses", ranked(allocationClasses, renderAllocationWeight, "class", "weightBytes"));
        allocation.put("topSites", ranked(allocationSites, renderAllocationWeight, "site", "weightBytes"));
        allocation.put("topInclusiveMethods", ranked(allocationInclusive, renderAllocationWeight,
                "method", "weightBytes"));
        allocation.put("topStacks", ranked(allocationStacks, renderAllocationWeight, "stack", "weightBytes"));

        Map<String, Object> gc = new LinkedHashMap<>();
        gc.put("pauseEvents", gcPauseEvents);
        gc.put("pauseMs", gcPauseMs);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("label", label);
        result.put("file", path.toString());
        result.put("fileSizeBytes", Files.size(path));
        result.put("sha256", sha256(path));
        result.put("sampleStart", sampleStart.toString());
        result.put("sampleStop", sampleStop.toString());
        result.put("sampleDurationMs", Duration.between(sampleStart, sampleStop).toNanos() / 1_000_000.0);
        result.put("phases", phases);
        result.put("eventCounts", eventCounts);
        result.put("cpu", cpu);
        result.put("allocation", allocation);
        result.put("gc", gc);
        return result;
    }

    private static RecordedFrame topFrame(RecordedStackTrace stackTrace) {
        if (stackTrace == null || stackTrace.getFrames().isEmpty()) return null;
        return stackTrace.getFrames().get(0);
    }

    private static String method(RecordedFrame frame) {
        RecordedMethod recorded = frame.getMethod();
        if (recorded == null) return "<unknown>";
        String type = recorded.getType().getName().replace('/', '.');
        return type + "." + recorded.getName();
    }

    static List<String> stackMethods(RecordedStackTrace stackTrace) {
        if (stackTrace == null) return List.of();
        List<String> methods = new ArrayList<>();
        for (RecordedFrame frame : stackTrace.getFrames()) methods.add(method(frame));
        return methods;
    }

    static String stackKey(List<String> stack) {
        List<String> rootFirst = new ArrayList<>(stack);
        Collections.reverse(rootFirst);
        return String.join(" -> ", rootFirst);
    }

    static void addInclusive(Map<String, Long> counts, List<String> stack, long weight) {
        Set<String> seen = new HashSet<>();
        for (String method : stack) {
            if (seen.add(method)) counts.merge(method, weight, Long::sum);
        }
    }

    static boolean isRunnable(String state) {
        return state == null || state.equals("STATE_RUNNABLE");
    }

    private static String nativeApi(List<String> stack) {
        for (String method : stack) {
            if (method.startsWith("org.lwjgl.vulkan.") && method.contains(".vk") ||
                    method.startsWith("org.lwjgl.opengl.") ||
                    method.startsWith("org.lwjgl.glfw.") && method.contains(".glfw")) {
                return method;
            }
        }
        return null;
    }

    static String callerAfter(List<String> stack, String api) {
        for (int index = 0; index < stack.size(); index++) {
            if (stack.get(index).equals(api)) {
                return index + 1 < stack.size() ? stack.get(index + 1) : "<native>";
            }
        }
        return "<unknown>";
    }

    static String firstProjectCaller(List<String> stack) {
        for (String method : stack) {
            if (method.startsWith("net.vulkanmod.") || method.startsWith("me.jellysquid.") ||
                    method.startsWith("net.caffeinemc.")) {
                return method;
            }
        }
        return "<none>";
    }

    private static String packageCategory(String method) {
        if (method.startsWith("net.vulkanmod.")) return "Helios";
        if (method.startsWith("me.jellysquid.") || method.startsWith("net.caffeinemc.")) return "Embeddium";
        if (method.startsWith("net.minecraftforge.")) return "Forge";
        if (method.startsWith("net.minecraft.")) return "Minecraft";
        if (method.startsWith("org.lwjgl.")) return "LWJGL";
        if (method.startsWith("com.mojang.")) return "Mojang";
        if (method.startsWith("java.") || method.startsWith("jdk.") || method.startsWith("sun.")) return "JDK";
        return "Other";
    }

    private static List<Map<String, Object>> ranked(Map<String, Long> values, long total, String keyName, String valueName) {
        List<Map.Entry<String, Long>> entries = new ArrayList<>(values.entrySet());
        entries.sort(Comparator.<Map.Entry<String, Long>>comparingLong(Map.Entry::getValue).reversed()
                .thenComparing(Map.Entry::getKey));
        if (entries.size() > TOP_N) entries = new ArrayList<>(entries.subList(0, TOP_N));
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<String, Long> entry : entries) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put(keyName, entry.getKey());
            item.put(valueName, entry.getValue());
            item.put("percent", total == 0 ? 0.0 : entry.getValue() * 100.0 / total);
            result.add(item);
        }
        return result;
    }

    private static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[1024 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder result = new StringBuilder();
        for (byte value : digest.digest()) result.append(String.format("%02x", value));
        return result.toString();
    }

    private static String json(Object value) {
        StringBuilder output = new StringBuilder();
        writeJson(value, output, 0);
        return output.toString();
    }

    private static void writeJson(Object value, StringBuilder output, int indent) {
        if (value == null) {
            output.append("null");
        } else if (value instanceof String string) {
            output.append('"').append(escape(string)).append('"');
        } else if (value instanceof Boolean || value instanceof Number) {
            output.append(value);
        } else if (value instanceof Map<?, ?> map) {
            output.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) output.append(',');
                output.append('\n').append(" ".repeat(indent + 2));
                output.append('"').append(escape(entry.getKey().toString())).append("\": ");
                writeJson(entry.getValue(), output, indent + 2);
                first = false;
            }
            if (!first) output.append('\n').append(" ".repeat(indent));
            output.append('}');
        } else if (value instanceof List<?> list) {
            output.append('[');
            boolean first = true;
            for (Object item : list) {
                if (!first) output.append(',');
                output.append('\n').append(" ".repeat(indent + 2));
                writeJson(item, output, indent + 2);
                first = false;
            }
            if (!first) output.append('\n').append(" ".repeat(indent));
            output.append(']');
        } else {
            throw new IllegalArgumentException("Unsupported JSON value: " + value.getClass());
        }
    }

    private static String escape(String value) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (character < 0x20) result.append(String.format("\\u%04x", (int) character));
                    else result.append(character);
                }
            }
        }
        return result.toString();
    }
}
