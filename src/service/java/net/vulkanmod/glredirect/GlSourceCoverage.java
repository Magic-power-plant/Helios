package net.vulkanmod.glredirect;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Derives which GL call sites already reach VulkanMod without rewriting: LWJGL static methods that VulkanMod's own
 * mixins {@code @Overwrite}, expanded to every LWJGL owner through which the JVM would resolve to that declaration
 * (e.g. {@code GL30.glGenBuffers} resolves to the overwritten {@code GL15.glGenBuffers}; {@code GL33C.glBindTexture}
 * resolves to the untouched {@code GL11C} and is therefore not covered).
 */
public final class GlSourceCoverage {
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";

    private final Map<String, String> superNames = new HashMap<>();
    private final Map<String, Set<String>> declaredStatics = new HashMap<>();
    private final Set<String> overwritten = new LinkedHashSet<>();

    /** Records one LWJGL class (its super class and declared static methods). Non-GL classes are ignored. */
    public void addLwjglClass(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!GlRedirectRules.isGlOwner(node.name)) return;
        superNames.put(node.name, node.superName);
        Set<String> statics = new HashSet<>();
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_STATIC) != 0) statics.add(method.name + method.desc);
        }
        declaredStatics.put(node.name, statics);
    }

    /** Records the @Overwrite methods of a VulkanMod mixin whose target is an LWJGL GL class. */
    public void addOwnMixin(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        List<String> targets = new ArrayList<>();
        for (AnnotationNode annotation : annotations(node.invisibleAnnotations, node.visibleAnnotations)) {
            if (!MIXIN.equals(annotation.desc) || annotation.values == null) continue;
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                Object name = annotation.values.get(i);
                if (!(annotation.values.get(i + 1) instanceof List<?> items)) continue;
                for (Object item : items) {
                    if ("value".equals(name) && item instanceof Type type) targets.add(type.getInternalName());
                    if ("targets".equals(name) && item instanceof String target) targets.add(target.replace('.', '/'));
                }
            }
        }
        targets.removeIf(target -> !GlRedirectRules.isGlOwner(target));
        if (targets.isEmpty()) return;
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_STATIC) == 0) continue;
            boolean overwrite = false;
            for (AnnotationNode annotation : annotations(method.invisibleAnnotations, method.visibleAnnotations)) {
                if (OVERWRITE.equals(annotation.desc)) overwrite = true;
            }
            if (!overwrite) continue;
            for (String target : targets) overwritten.add(GlRedirectRules.key(target, method.name, method.desc));
        }
    }

    public Set<String> overwritten() {
        return Set.copyOf(overwritten);
    }

    /** Every owner#name#desc whose static resolution lands on an overwritten declaration. */
    public Set<String> coveredCallSites() {
        Set<String> covered = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> entry : declaredStatics.entrySet()) {
            // For each class, every static method visible through it (declared here or inherited).
            Set<String> seen = new HashSet<>();
            for (String owner = entry.getKey(); owner != null && declaredStatics.containsKey(owner); owner = superNames.get(owner)) {
                for (String method : declaredStatics.get(owner)) {
                    if (!seen.add(method)) continue; // a nearer declaration shadows this one
                    int split = method.indexOf('(');
                    String declaration = GlRedirectRules.key(owner, method.substring(0, split), method.substring(split));
                    if (overwritten.contains(declaration)) {
                        covered.add(GlRedirectRules.key(entry.getKey(), method.substring(0, split), method.substring(split)));
                    }
                }
            }
        }
        return covered;
    }

    private static List<AnnotationNode> annotations(List<AnnotationNode> first, List<AnnotationNode> second) {
        List<AnnotationNode> all = new ArrayList<>();
        if (first != null) all.addAll(first);
        if (second != null) all.addAll(second);
        return all;
    }
}
