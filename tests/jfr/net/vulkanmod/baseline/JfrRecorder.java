package net.vulkanmod.baseline;

import jdk.jfr.Configuration;
import jdk.jfr.Description;
import jdk.jfr.Event;
import jdk.jfr.EventSettings;
import jdk.jfr.FlightRecorder;
import jdk.jfr.Label;
import jdk.jfr.Name;
import jdk.jfr.Recording;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class JfrRecorder {
    private static final String CONFIGURATION = "baseline-profile-v1";
    private static Recording recording;
    private static Path destination;
    private static Instant startedAt;
    private static long startedNanos;
    private static int warmupFrames;
    private static int sampleFrames;

    private JfrRecorder() {}

    @Name("net.vulkanmod.baseline.Phase")
    @Label("Baseline Phase")
    @Description("Marks the warmup and measured portions of a benchmark recording")
    public static final class BenchmarkPhaseEvent extends Event {
        @Label("Phase")
        public String phase;
    }

    public static void start(Path root, String enabledProperty, String renderer, int warmup, int samples) {
        if (!Boolean.getBoolean(enabledProperty)) return;
        if (!FlightRecorder.isAvailable()) throw new IllegalStateException("JFR is not available in this JVM");

        try {
            FlightRecorder.register(BenchmarkPhaseEvent.class);
            recording = new Recording(Configuration.getConfiguration("profile"));
            recording.setName("Helios vs Embeddium baseline");
            Map<String, String> settings = new HashMap<>(recording.getSettings());
            settings.put("jdk.ExecutionSample#period", "5 ms");
            settings.put("jdk.NativeMethodSample#period", "5 ms");
            settings.put("jdk.ObjectAllocationSample#throttle", "100/s");
            settings.put("jdk.ThreadCPULoad#period", "100 ms");
            recording.setSettings(settings);
            EventSettings phaseEvents = recording.enable(BenchmarkPhaseEvent.class);
            phaseEvents.withThreshold(Duration.ZERO);
            phaseEvents.withStackTrace();
            destination = root.resolve("benchmark.jfr");
            Files.deleteIfExists(destination);
            startedAt = Instant.now();
            startedNanos = System.nanoTime();
            warmupFrames = warmup;
            sampleFrames = samples;
            recording.start();
            mark("WARMUP_START");
        } catch (Exception exception) {
            if (recording != null) recording.close();
            recording = null;
            throw new IllegalStateException("Unable to start baseline JFR recording", exception);
        }
    }

    public static void mark(String phase) {
        if (recording == null) return;
        BenchmarkPhaseEvent event = new BenchmarkPhaseEvent();
        event.phase = phase;
        event.commit();
    }

    public static Map<String, Object> stop() throws Exception {
        if (recording == null) return null;
        mark("SAMPLE_STOP");
        Instant stoppedAt = Instant.now();
        long durationMs = (System.nanoTime() - startedNanos) / 1_000_000;
        try {
            recording.stop();
            recording.dump(destination);
        } finally {
            recording.close();
            recording = null;
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("file", destination.getFileName().toString());
        metadata.put("sha256", sha256(destination));
        metadata.put("configuration", CONFIGURATION);
        metadata.put("startedAt", startedAt.toString());
        metadata.put("stoppedAt", stoppedAt.toString());
        metadata.put("durationMs", durationMs);
        metadata.put("warmupFrames", warmupFrames);
        metadata.put("sampleFrames", sampleFrames);
        metadata.put("executionSamplePeriod", "5 ms");
        metadata.put("nativeMethodSamplePeriod", "5 ms");
        metadata.put("objectAllocationThrottle", "100/s");
        return metadata;
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(file)) {
            byte[] buffer = new byte[1024 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder result = new StringBuilder();
        for (byte value : digest.digest()) result.append(String.format("%02x", value));
        return result.toString();
    }
}
