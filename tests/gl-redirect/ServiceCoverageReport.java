package net.vulkanmod.glredirect;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * Offline what-if report: runs the real service scanner and all-or-nothing rewriter over local mod jars (and their
 * META-INF/jarjar nested jars) without loading any mod class. Shows which classes would convert today and which GL
 * signatures block the rest, i.e. what to implement next. Not part of any distributable.
 */
public final class ServiceCoverageReport {
    /** -Dglredirect.detail=prefix1,prefix2 selects classes; '*' includes every candidate. */
    private static final List<String> DETAIL = Arrays.stream(System.getProperty("glredirect.detail", "").split(","))
            .filter(p -> !p.isBlank()).toList();

    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[]{
                System.getProperty("vulkanmod.test.mappings"),
                System.getProperty("vulkanmod.test.exclusions"),
                System.getProperty("vulkanmod.test.lwjglOpenglJar")
        });
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) throw new IllegalArgumentException("mappings exclusions jar...");
        GlRedirectRules rules = GlRedirectRules.load(Files.readString(Path.of(args[0])), Files.readString(Path.of(args[1])));
        String sourceCovered = System.getProperty("glredirect.sourceCovered", "");
        if (!sourceCovered.isBlank()) {
            // <compiled VulkanMod classes dir>;<lwjgl-opengl jar>
            String[] parts = sourceCovered.split(";");
            GlSourceCoverage coverage = new GlSourceCoverage();
            try (Stream<Path> walk = Files.walk(Path.of(parts[0], "net/vulkanmod/mixin"))) {
                for (Path file : walk.filter(f -> f.toString().endsWith(".class")).toList()) coverage.addOwnMixin(Files.readAllBytes(file));
            }
            try (FileSystem lwjgl = FileSystems.newFileSystem(Path.of(parts[1]));
                 Stream<Path> walk = Files.walk(lwjgl.getPath("/org/lwjgl/opengl"))) {
                for (Path file : walk.filter(f -> f.toString().endsWith(".class")).toList()) coverage.addLwjglClass(Files.readAllBytes(file));
            }
            rules = rules.withSourceCovered(coverage.coveredCallSites());
            System.out.printf("source-covered: %d overwritten LWJGL methods -> %d call-site signatures%n%n",
                    coverage.overwritten().size(), rules.sourceCoveredCount());
        }
        RULES = rules;
        GlCandidateScanner scanner = new GlCandidateScanner(rules);
        GlCallRewriter rewriter = new GlCallRewriter(rules);
        Map<String, Integer> blockers = new HashMap<>();
        Map<String, Integer> mixinExcluded = new TreeMap<>();
        int totalCandidates = 0, totalConverted = 0, totalIncomplete = 0;
        System.out.printf("%-48s %8s %10s %9s %10s %8s%n", "jar", "classes", "candidates", "convert", "incomplete", "excluded");
        for (int i = 2; i < args.length; i++) {
            Path jar = Path.of(args[i]);
            List<Stats> all = new ArrayList<>();
            scanJar(jar, jar.getFileName().toString(), scanner, rewriter, blockers, mixinExcluded, all);
            for (Stats stats : all) {
                System.out.printf("%-48s %8d %10d %9d %10d %8d%s%n", trim(stats.name), stats.classes, stats.candidates,
                        stats.converted, stats.incomplete, stats.excluded, stats.blacklisted == null ? "" : "  BLACKLIST:" + stats.blacklisted);
                totalCandidates += stats.candidates;
                totalConverted += stats.converted;
                totalIncomplete += stats.incomplete;
            }
        }
        System.out.printf("%nTOTAL candidates=%d convert=%d incomplete=%d mappings=%d%n", totalCandidates, totalConverted,
                totalIncomplete, rules.mappingCount());
        System.out.println("\nMixin-protected targets (GL injection points), sample:");
        mixinExcluded.entrySet().stream().limit(15).forEach(e -> System.out.println("  " + e.getKey() + " <- " + e.getValue() + " mixin(s)"));
        System.out.println("\nTop blocking signatures (classes blocked by each):");
        blockers.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(40)
                .forEach(e -> System.out.printf("  %4d  %s%n", e.getValue(), e.getKey()));
    }

    private static GlRedirectRules RULES;

    /** Mod IDs declared in [[mods]] sections of META-INF/mods.toml (dependency modIds are ignored). */
    private static Set<String> modIds(Path root) throws java.io.IOException {
        Path toml = root.resolve("META-INF/mods.toml");
        Set<String> ids = new LinkedHashSet<>();
        if (!Files.isRegularFile(toml)) return ids;
        boolean inMods = false;
        for (String line : Files.readAllLines(toml)) {
            String trimmed = line.strip();
            if (trimmed.startsWith("[")) inMods = trimmed.startsWith("[[mods]]");
            var match = java.util.regex.Pattern.compile("^modId\\s*=\\s*\"([^\"]+)\"").matcher(trimmed);
            if (inMods && match.find()) ids.add(match.group(1));
        }
        return ids;
    }

    private static final class Stats {
        final String name;
        int classes, candidates, converted, incomplete, excluded;
        String blacklisted;
        Stats(String name) { this.name = name; }
    }

    private static void scanJar(Path jar, String name, GlCandidateScanner scanner, GlCallRewriter rewriter,
                                Map<String, Integer> blockers, Map<String, Integer> mixinExcluded, List<Stats> out) throws Exception {
        try (FileSystem fs = FileSystems.newFileSystem(jar)) {
            Path root = fs.getPath("/");
            GlCandidateScanner.Result result = scanner.scan(root);
            Stats stats = new Stats(name);
            GlRedirectRules.Exclusion blacklisted = RULES.exclusionForMods(modIds(root));
            if (blacklisted != null) stats.blacklisted = blacklisted.id();
            stats.classes = result.classes();
            stats.excluded = result.excluded().size();
            result.mixinExcluded().keySet().forEach(t -> mixinExcluded.merge(t, 1, Integer::sum));
            for (String candidate : blacklisted != null ? Set.<String>of() : result.candidates()) {
                if (result.mixinExcluded().containsKey(candidate)) continue;
                stats.candidates++;
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(root.resolve(candidate.replace('.', '/') + ".class"))).accept(node, 0);
                GlCallRewriter.Result rewrite = rewriter.rewrite(node);
                if (DETAIL.contains("*") || DETAIL.stream().anyMatch(candidate::startsWith)) {
                    System.out.println("  [" + rewrite.outcome() + "] " + candidate + (rewrite.missing().isEmpty() ? "" : " missing=" + rewrite.missing()));
                }
                switch (rewrite.outcome()) {
                    case REWRITTEN -> stats.converted++;
                    case INCOMPLETE -> {
                        stats.incomplete++;
                        new HashSet<>(rewrite.missing()).forEach(s -> blockers.merge(s, 1, Integer::sum));
                    }
                    case NO_GL -> stats.converted++; // every GL site already lands in VulkanMod; nothing to rewrite
                }
            }
            out.add(stats);
            Path jarjar = root.resolve("META-INF/jarjar");
            if (Files.isDirectory(jarjar)) {
                List<Path> nested;
                try (Stream<Path> list = Files.list(jarjar)) {
                    nested = list.filter(p -> p.toString().endsWith(".jar")).toList();
                }
                for (Path inner : nested) {
                    scanJar(inner, name + "!/" + inner.getFileName(), scanner, rewriter, blockers, mixinExcluded, out);
                }
            }
        }
    }

    private static String trim(String name) {
        return name.length() <= 48 ? name : "..." + name.substring(name.length() - 45);
    }
}
