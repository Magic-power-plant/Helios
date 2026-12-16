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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        Map<String, Long> renderNativeApis = new LinkedHashMap<>();
        Map<String, Long> renderPackages = new LinkedHashMap<>();
        Map<String, Long> allocationClasses = new LinkedHashMap<>();
        Map<String, Long> allocationSites = new LinkedHashMap<>();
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
                if (threadName.equals("Render thread") && (state == null || state.equals("STATE_RUNNABLE"))) {
                    renderCpuSamples++;
                    RecordedFrame frame = topFrame(event.getStackTrace());
                    if (frame != null) {
                        String method = method(frame);
                        renderMethods.merge(method, 1L, Long::sum);
                        renderPackages.merge(packageCategory(method), 1L, Long::sum);
                    }
                    String nativeApi = nativeApi(event.getStackTrace());
                    if (nativeApi != null) renderNativeApis.merge(nativeApi, 1L, Long::sum);
                }
            } else if (type.equals("jdk.ObjectAllocationSample")) {
                RecordedThread thread = event.getThread("eventThread");
                if (thread != null && thread.getJavaName().equals("Render thread")) {
                    long weight = event.getLong("weight");
                    RecordedClass objectClass = event.getClass("objectClass");
                    String className = objectClass == null ? "<unknown>" : objectClass.getName().replace('/', '.');
                    RecordedFrame frame = topFrame(event.getStackTrace());
                    String site = className + " @ " + (frame == null ? "<unknown>" : method(frame));
                    renderAllocationSamples++;
                    renderAllocationWeight += weight;
                    allocationClasses.merge(className, weight, Long::sum);
                    allocationSites.merge(site, weight, Long::sum);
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
        cpu.put("renderTopMethods", ranked(renderMethods, renderCpuSamples, "method", "samples"));
        cpu.put("renderTopNativeApis", ranked(renderNativeApis, renderCpuSamples, "method", "samples"));
        cpu.put("renderTopPackages", ranked(renderPackages, renderCpuSamples, "category", "samples"));

        Map<String, Object> allocation = new LinkedHashMap<>();
        allocation.put("renderSamples", renderAllocationSamples);
        allocation.put("renderWeightBytes", renderAllocationWeight);
        allocation.put("topClasses", ranked(allocationClasses, renderAllocationWeight, "class", "weightBytes"));
        allocation.put("topSites", ranked(allocationSites, renderAllocationWeight, "site", "weightBytes"));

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
        String type = recorded.getType().getName().replace('/', '.');
        return type + "." + recorded.getName();
    }

    private static String nativeApi(RecordedStackTrace stackTrace) {
        if (stackTrace == null) return null;
        for (RecordedFrame frame : stackTrace.getFrames()) {
            String method = method(frame);
            if (method.startsWith("org.lwjgl.vulkan.") && method.contains(".vk") ||
                    method.startsWith("org.lwjgl.opengl.") ||
                    method.startsWith("org.lwjgl.glfw.") && method.contains(".glfw")) {
                return method;
            }
        }
        return null;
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
