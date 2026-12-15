package net.vulkanmod.glredirect;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Finds every class in a mod file that references GL, without loading or executing anything. Mixin classes whose
 * bytes reference GL mark their targets as excluded: Mixin applies after ModLauncher transformers, so rewriting a
 * GL call that a mixin uses as an injection point would make that mixin fail to apply.
 */
public final class GlCandidateScanner {
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String MIXIN_PSEUDO_TARGETS = "targets";

    /**
     * @param candidates    dotted class names worth transforming (not excluded, not mixins)
     * @param mixinExcluded dotted target class name -> mixin class that references GL
     * @param excluded      dotted class names that reference GL but fall under an exclusion -> exclusion id
     */
    public record Result(Set<String> candidates, Map<String, String> mixinExcluded, Map<String, String> excluded, int classes) {
    }

    private final GlRedirectRules rules;
    private final List<String> gsmSelectors;

    private final Map<String, String> prefixes;
    private final Map<String, String> protectedTargets;

    public GlCandidateScanner(GlRedirectRules rules) {
        this(rules, Map.of(), Map.of());
    }

    public GlCandidateScanner(GlRedirectRules rules, Map<String, String> prefixes, Map<String, String> protectedTargets) {
        this.prefixes = Map.copyOf(prefixes);
        this.protectedTargets = Map.copyOf(protectedTargets);
        this.rules = rules;
        this.gsmSelectors = List.copyOf(rules.glStateManagerNames());
    }

    public Result scan(Path root) throws IOException {
        Set<String> candidates = new LinkedHashSet<>();
        Map<String, String> mixinExcluded = new LinkedHashMap<>();
        Map<String, String> excluded = new LinkedHashMap<>();
        int classes = 0;
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(path -> path.toString().endsWith(".class")).toList();
        }
        for (Path file : files) {
            String relative = root.relativize(file).toString().replace('\\', '/');
            // Multi-release overlays and module descriptors are not ordinary loadable classes for this purpose.
            if (relative.startsWith("META-INF/") || relative.endsWith("module-info.class")) continue;
            classes++;
            scanClass(Files.readAllBytes(file), candidates, mixinExcluded, excluded);
        }
        return new Result(candidates, mixinExcluded, excluded, classes);
    }

    /** Classifies one class file; public for isolated tests. */
    public void scanClass(byte[] bytes, Set<String> candidates, Map<String, String> mixinExcluded, Map<String, String> excluded) {
        if (!referencesGl(bytes)) return;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        String dotted = node.name.replace('/', '.');
        AnnotationNode mixin = mixinAnnotation(node);
        if (mixin != null) {
            for (String target : mixinTargets(mixin)) mixinExcluded.merge(target, dotted, GlCandidateScanner::combine);
            return;
        }
        String exclusion = exclusionFor(dotted);
        if (exclusion != null) {
            excluded.put(dotted, exclusion);
            return;
        }
        candidates.add(dotted);
    }

    static String combine(String first, String second) {
        return first.equals(second) ? first : first + "," + second;
    }

    String exclusionFor(String name) {
        var reasons = new LinkedHashSet<String>();
        if (protectedTargets.containsKey(name)) reasons.add(protectedTargets.get(name));
        prefixes.forEach((prefix, id) -> {
            if (name.startsWith(prefix)) reasons.add(id);
        });
        for (var rule : rules.exclusions()) {
            if (rule.prefixes().stream().anyMatch(name::startsWith)) reasons.add(rule.id());
        }
        return reasons.isEmpty() ? null : String.join(",", reasons);
    }

    /** Constant-pool text prefilter: GL owners, or GlStateManager together with a mapped method name. */
    boolean referencesGl(byte[] bytes) {
        // Class/UTF8 constants for ASCII names are byte-identical in modified UTF-8, so ISO-8859-1 is lossless here.
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        if (text.contains(GlRedirectRules.GL_PREFIX)) return true;
        if (!text.contains(GlRedirectRules.GL_STATE_MANAGER)) return false;
        for (String name : gsmSelectors) {
            if (text.contains(name)) return true;
        }
        return false;
    }

    private static AnnotationNode mixinAnnotation(ClassNode node) {
        for (List<AnnotationNode> annotations : List.of(
                node.invisibleAnnotations == null ? List.<AnnotationNode>of() : node.invisibleAnnotations,
                node.visibleAnnotations == null ? List.<AnnotationNode>of() : node.visibleAnnotations)) {
            for (AnnotationNode annotation : annotations) {
                if (MIXIN.equals(annotation.desc)) return annotation;
            }
        }
        return null;
    }

    private static List<String> mixinTargets(AnnotationNode mixin) {
        List<String> targets = new ArrayList<>();
        if (mixin.values == null) return targets;
        for (int i = 0; i + 1 < mixin.values.size(); i += 2) {
            Object name = mixin.values.get(i);
            Object value = mixin.values.get(i + 1);
            if (!(value instanceof List<?> items)) continue;
            for (Object item : items) {
                if ("value".equals(name) && item instanceof Type type) {
                    targets.add(type.getClassName());
                } else if (MIXIN_PSEUDO_TARGETS.equals(name) && item instanceof String target) {
                    targets.add(target.replace('/', '.'));
                }
            }
        }
        return targets;
    }
}
