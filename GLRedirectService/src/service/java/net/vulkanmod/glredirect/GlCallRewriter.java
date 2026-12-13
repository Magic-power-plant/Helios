package net.vulkanmod.glredirect;

import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Rewrites a class's GL call sites to the static dispatch only when the compatibility layer covers every one of
 * them. A partially rewritten class would send its remaining calls to a native GL context that does not exist under
 * the Vulkan backend, so an incomplete class is left untouched and its missing signatures are reported instead.
 */
public final class GlCallRewriter {
    public static final int MISSING_LIMIT = 32;

    public enum Outcome {
        /** No GL redirect sites; nothing to do. */
        NO_GL,
        /** At least one GL site is not covered; the class is unchanged. */
        INCOMPLETE,
        /** Every GL site was rewritten. */
        REWRITTEN
    }

    /**
     * @param direct     rewritten INVOKESTATIC sites
     * @param ldc        rewritten LDC method handles
     * @param indy       rewritten invokedynamic bootstrap-argument handles
     * @param unmapped   GL sites with no matching mapping (or an unsupported call shape)
     * @param unsupported opaque constants (ConstantDynamic) that could hide GL handles
     * @param missing    distinct missing signatures, at most {@link #MISSING_LIMIT}
     * @param capabilities rewritten {@code GLCapabilities} boolean flag reads
     */
    public record Result(Outcome outcome, int direct, int ldc, int indy, int unmapped, int unsupported, List<String> missing,
                         int capabilities) {
    }

    private final GlRedirectRules rules;

    public GlCallRewriter(GlRedirectRules rules) {
        this.rules = rules;
    }

    public Result rewrite(ClassNode node) {
        List<Runnable> edits = new ArrayList<>();
        Set<String> missing = new LinkedHashSet<>();
        int[] counts = new int[6]; // direct, ldc, indy, unmapped, unsupported, capabilities
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call) {
                    if (!rules.isRedirectSite(call.owner, call.name, call.desc)) continue;
                    if (call.getOpcode() == Opcodes.INVOKESTATIC && !call.itf && rules.isMapped(call.owner, call.name, call.desc)) {
                        counts[0]++;
                        edits.add(() -> call.owner = GlRedirectRules.DISPATCH);
                    } else if (call.getOpcode() == Opcodes.INVOKESTATIC && !call.itf
                            && rules.isSourceCovered(call.owner, call.name, call.desc)) {
                        // Already lands in VulkanMod's overwrite of the LWJGL method: covered, nothing to rewrite.
                    } else {
                        miss(counts, missing, call.owner + '.' + call.name + call.desc);
                    }
                } else if (insn instanceof FieldInsnNode field) {
                    if (GlRedirectRules.isCapabilityRead(field.getOpcode(), field.owner, field.desc)) {
                        // caps.FLAG -> pop caps, ask the compatibility layer: the flag must describe what will run.
                        counts[5]++;
                        InsnList instructions = method.instructions;
                        edits.add(() -> {
                            instructions.insertBefore(field, new InsnNode(Opcodes.POP));
                            instructions.insertBefore(field, new LdcInsnNode(field.name));
                            instructions.set(field, new MethodInsnNode(Opcodes.INVOKESTATIC, GlRedirectRules.DISPATCH,
                                    GlRedirectRules.CAPABILITY_METHOD, GlRedirectRules.CAPABILITY_DESCRIPTOR, false));
                        });
                    } else if (GlRedirectRules.isGlOwner(field.owner)) {
                        // function addresses, writes, other GL fields: never assumed.
                        miss(counts, missing, field.owner + '.' + field.name + ':' + field.desc);
                    }
                } else if (insn instanceof LdcInsnNode ldc) {
                    Object constant = ldc.cst;
                    if (constant instanceof Handle handle) {
                        Handle replacement = handle(handle, counts, missing);
                        if (replacement != null) {
                            counts[1]++;
                            edits.add(() -> ldc.cst = replacement);
                        }
                    } else if (constant instanceof ConstantDynamic) {
                        unsupported(counts, missing);
                    }
                } else if (insn instanceof InvokeDynamicInsnNode indy) {
                    // The bootstrap method is not a user GL invocation; only its arguments can carry GL handles.
                    for (int i = 0; i < indy.bsmArgs.length; i++) {
                        Object argument = indy.bsmArgs[i];
                        if (argument instanceof Handle handle) {
                            Handle replacement = handle(handle, counts, missing);
                            if (replacement != null) {
                                counts[2]++;
                                int index = i;
                                edits.add(() -> indy.bsmArgs[index] = replacement);
                            }
                        } else if (argument instanceof ConstantDynamic) {
                            unsupported(counts, missing);
                        }
                    }
                }
            }
        }
        List<String> missingList = List.copyOf(missing);
        if (counts[3] > 0 || counts[4] > 0) {
            return new Result(Outcome.INCOMPLETE, 0, 0, 0, counts[3], counts[4], missingList, 0);
        }
        if (edits.isEmpty()) return new Result(Outcome.NO_GL, 0, 0, 0, 0, 0, missingList, 0);
        edits.forEach(Runnable::run);
        legacy:
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(GlRedirectRules.DISPATCH)
                        && (call.name.equals("glBegin") || call.name.equals("glNewList")
                        || call.name.equals("glMatrixMode") || call.name.equals("glCallList"))) {
                    node.visitAnnotation("Lnet/vulkanmod/integration/opengl/GlLegacyEntry;", true).visitEnd();
                    break legacy;
                }
            }
        }
        return new Result(Outcome.REWRITTEN, counts[0], counts[1], counts[2], 0, 0, missingList, counts[5]);
    }

    /** Returns the redirected handle, or null when the handle is not a GL site or is a missed one. */
    private Handle handle(Handle handle, int[] counts, Set<String> missing) {
        String owner = handle.getOwner();
        if (!rules.isRedirectSite(owner, handle.getName(), handle.getDesc())) return null;
        if (handle.getTag() == Opcodes.H_INVOKESTATIC && !handle.isInterface()
                && rules.isMapped(owner, handle.getName(), handle.getDesc())) {
            return new Handle(Opcodes.H_INVOKESTATIC, GlRedirectRules.DISPATCH, handle.getName(), handle.getDesc(), false);
        }
        if (handle.getTag() == Opcodes.H_INVOKESTATIC && !handle.isInterface()
                && rules.isSourceCovered(owner, handle.getName(), handle.getDesc())) {
            return null; // covered at the source; the handle already resolves to the overwritten method
        }
        miss(counts, missing, owner + '.' + handle.getName() + handle.getDesc());
        return null;
    }

    private static void miss(int[] counts, Set<String> missing, String signature) {
        counts[3]++;
        if (missing.size() < MISSING_LIMIT) missing.add(signature);
    }

    private static void unsupported(int[] counts, Set<String> missing) {
        counts[4]++;
        if (missing.size() < MISSING_LIMIT) missing.add("[ConstantDynamic]");
    }
}
