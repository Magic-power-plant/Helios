package net.vulkanmod.integration.opengl;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Process-wide GL identity. Resources may reload without replacing this decision or cached addresses. */
public final class GlCompatCapabilities {
    private static final List<Integer> VERSIONS = List.of(11, 12, 13, 14, 15, 20, 21, 30, 31, 32, 33);
    private static final List<String> EXTENSIONS = List.of("GL_ARB_shader_bit_encoding");
    private static final Snapshot BASELINE = snapshot(21, Set.of(), Map.of(), Map.of());
    private static volatile Snapshot active = BASELINE;

    private GlCompatCapabilities() {}

    private record Snapshot(int major, int minor, List<String> extensions, Set<String> flags,
                            Set<String> functions, Map<Integer, Integer> limits,
                            Map<String, String> exclusions) implements GlCapabilitySource {}

    private static Snapshot snapshot(int version, Set<String> functions, Map<Integer, Integer> limits,
                                     Map<String, String> exclusions) {
        var flags = new HashSet<>(EXTENSIONS);
        for (int candidate : VERSIONS) {
            if (candidate > version) break;
            flags.add("OpenGL" + candidate);
        }
        return new Snapshot(version / 10, version % 10, EXTENSIONS, Set.copyOf(flags),
                Set.copyOf(functions), Map.copyOf(limits), Map.copyOf(exclusions));
    }

    static synchronized void freeze(Set<String> functions, Map<Integer, Integer> limits,
                                    Map<Integer, Set<String>> required) {
        int version = 0;
        var exclusions = new java.util.LinkedHashMap<String, String>();
        for (int candidate : VERSIONS) {
            var missing = new java.util.TreeSet<>(required.get(candidate));
            missing.removeAll(functions);
            if (!missing.isEmpty()) {
                exclusions.put("OpenGL" + candidate, "missing " + missing);
            } else if (!exclusions.isEmpty()) {
                exclusions.put("OpenGL" + candidate, "incomplete earlier version");
            } else if (candidate > 21) {
                exclusions.put("OpenGL" + candidate, "pending semantic review");
            } else {
                version = candidate;
            }
        }
        if (version < 11) throw new IllegalStateException("Incomplete GL bootstrap " + exclusions);
        Snapshot result = snapshot(version, functions, limits, exclusions);
        if (active != BASELINE && !active.equals(result)) throw new IllegalStateException("GL capabilities changed");
        active = result;
    }

    static boolean frozen() {
        return active != BASELINE;
    }

    public static GlCapabilitySource current() {
        return active;
    }

    public static boolean isSupported(String name) {
        return active.flags().contains(name);
    }

    public static Set<String> supported() {
        return active.flags();
    }
}
