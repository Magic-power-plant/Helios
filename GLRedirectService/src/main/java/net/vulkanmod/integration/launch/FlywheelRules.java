package net.vulkanmod.integration.launch;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;

/** Fingerprints are scoped to the code that proves the defect, never the containing jar. */
public final class FlywheelRules {
    private static final String ROOT = "dev.engine_room.flywheel.backend.";
    private static final String UNIFORMS = ROOT + "engine.uniform.";
    private static final Set<String> KNOWN = Set.of("1.0.5", "1.0.6");

    private FlywheelRules() {}

    public record Match(boolean enabled, String reason, boolean unsafe) {
        public Match(boolean enabled, String reason) {
            this(enabled, reason, false);
        }
    }

    public static Match layout(String version, Path root) {
        try {
            byte[] writer = bytes(root, UNIFORMS + "LevelUniforms");
            var node = new ClassNode();
            new ClassReader(writer).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            int sites = 0;
            for (var method : node.methods) {
                if (!method.name.equals("<clinit>")) continue;
                for (var instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call && call.name.equals("<init>")
                            && call.owner.equals((UNIFORMS + "UniformBuffer").replace('.', '/'))
                            && call.desc.equals("(II)V")) {
                        sites++;
                        if (!(call.getPrevious() instanceof IntInsnNode size) || size.operand != 112
                                || size.getPrevious().getOpcode() != Opcodes.ICONST_4)
                            return new Match(false, "changed-binding-or-size");
                    }
                }
            }
            if (sites != 1) return new Match(false, "constructor-count-" + sites);
            // Both published builds write a final uint at 112, align16 the allocation and upload it whole.
            if (!matches(writer, "34424788e76d4fa17de3c3c2eb930b492ec0adae2cfd219719fb6ccd5d48b9c2")
                    || !matches(bytes(root, UNIFORMS + "UniformBuffer"),
                    "03ebba41205efd77f303ed191fee14acb89c4289bf7ed7b47619fb76b27734ef"))
                return new Match(false, "unverified-layout");
            // The original writer already overruns this allocation, even if only the shader changed.
            if (!KNOWN.contains(String.valueOf(version))) return new Match(false, "unverified-version", true);
            Path shader = root.resolve("assets/flywheel/flywheel/internal/uniforms/level.glsl");
            if (!Files.isRegularFile(shader) || !matches(Files.readAllBytes(shader),
                    "64b42c7dfc227a104bf3c720232108f52ed0615568593d90d42385461003e5bc"))
                return new Match(false, "unverified-shader", true);
            return new Match(true, "binding-4-dimension-at-112-needs-128");
        } catch (IOException | RuntimeException failure) {
            return new Match(false, "layout-probe-" + failure.getClass().getSimpleName());
        }
    }

    public static Match creation(String version, Path root) {
        if (!KNOWN.contains(String.valueOf(version))) return new Match(false, "unverified-version");
        try {
            // Core.create only generates a name. GlBuffer stores it without binding and InstancedLight
            // hands it to TextureBuffer.bind (glTexBuffer) before the first data upload.
            if (!matches(bytes(root, ROOT + "gl.buffer.Buffer$Core"),
                    "549253388dfaba5ec2ac53883c0de35f53bf278e33d91c5ba33cb3c1bb2eb711")
                    || !matches(bytes(root, ROOT + "gl.buffer.GlBuffer"),
                    "8f9b5c66d8aa25fe3fd048140d3877b99fc068750b074be1266ff3db79981963")
                    || !matches(bytes(root, ROOT + "engine.instancing.InstancedLight"),
                    "4ab182b8a77c057948d49d0a8ec080db0be0a3f26450331a9130fe28bef249cc")
                    || !matches(bytes(root, ROOT + "gl.TextureBuffer"),
                    "c46fd05bd333e4e90c9c9eb24f0750db23b975187f57199ddf0f0dd72ee10495"))
                return new Match(false, "unverified-creation-order");
            return new Match(true, "texture-buffer-before-first-bind");
        } catch (IOException | RuntimeException failure) {
            return new Match(false, "creation-probe-" + failure.getClass().getSimpleName());
        }
    }

    private static byte[] bytes(Path root, String name) throws IOException {
        return Files.readAllBytes(root.resolve(name.replace('.', '/') + ".class"));
    }

    private static boolean matches(byte[] bytes, String hash) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(hash);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
