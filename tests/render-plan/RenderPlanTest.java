package net.vulkanmod.integration.opengl;

import net.vulkanmod.fws.compat.CompatibilityRules;
import net.vulkanmod.integration.launch.*;
import net.vulkanmod.integration.runtime.AbstractRenderIntegration;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static net.vulkanmod.integration.launch.RenderPlan.*;

public final class RenderPlanTest {
    private static final ModSnapshot EMPTY = new ModSnapshot(Map.of(), false);
    private static final FlywheelRules.Match SKIP = new FlywheelRules.Match(false, "absent");

    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        var arguments = new java.util.ArrayList<String>();
        arguments.add(System.getProperty("vulkanmod.test.glRedirectServiceJar"));
        String optional = System.getProperty("vulkanmod.test.optionalMixins", "");
        if (!optional.isBlank()) java.util.Collections.addAll(arguments, optional.split(","));
        main(arguments.toArray(String[]::new));
    }

    public static void main(String[] args) throws Exception {
        var configured = new TreeSet<>(Arrays.asList(args).subList(1, args.length));
        check(configured.equals(CompatibilityRules.optionalMixins()),
                "Mixin configuration " + configured + " vs " + CompatibilityRules.optionalMixins());
        var unknown = mod("modernui", null);
        check(EMPTY.status("modernui") == ModSnapshot.Status.ABSENT, "absent");
        check(unknown.status("modernui") == ModSnapshot.Status.UNKNOWN_VERSION, "unknown");
        check(new ModSnapshot(Map.of(), true).status("modernui") == ModSnapshot.Status.FAILED, "failed");
        check(!plan(EMPTY, "true").enabled(Rule.MODERN), "absent override");
        check(plan(unknown, null).nativeBridge(), "unknown version");
        check(!plan(unknown, "false").nativeBridge(), "force semantic");
        var modern = mod("modernui", "3.12.0.1");
        var semantic = plan(modern, null);
        check(semantic.protectedTargets.containsKey(ARC_TARGET) && semantic.excludedPrefixes.isEmpty(), "semantic");
        var bridge = plan(modern, "true");
        check(bridge.nativeBridge() && bridge.excludedPrefixes.size() == 2 && bridge.protectedTargets.isEmpty(), "force native");
        check(plan(mod("immediatelyfast", "1"), null).decisions.size() == 2, "optional policy excluded from core plan");
        check(compat(mod("immediatelyfast", "1"), plan(mod("immediatelyfast", "1"), null), SKIP, SKIP)
                .mixins().contains("compatibility.ImmediatelyFastForgeMixin"), "optional batching");
        check(compat(EMPTY, plan(EMPTY, null), SKIP, SKIP).mixins().isEmpty(), "empty compatibility plan");
        check(compat(modern, semantic, SKIP, SKIP).mixins().contains("compatibility.modernui.Arc3dCapsMixin"),
                "semantic Modern UI mixin");
        check(compat(modern, bridge, SKIP, SKIP).mixins().contains("compatibility.modernui.ModernUiCoreMixin"),
                "native Modern UI mixin");
        var pack = new ModSnapshot(Map.of(
                "littletiles", new ModSnapshot.Entry("1.6.0-pre161", "jij:/littletiles.jar"),
                "radium", new ModSnapshot.Entry("0.12.4", "jij:/radium.jar"),
                "betterp2p", new ModSnapshot.Entry("1.5.0", "jij:/betterp2p.jar"),
                "yungscavebiomes", new ModSnapshot.Entry("1.20.1-Forge-2.0.5", "jij:/yungs.jar"),
                "avaritia", new ModSnapshot.Entry("1.3.9.8", "jij:/avaritia.jar")), false);
        var packPlan = compat(pack, plan(pack, null), SKIP, SKIP);
        check(packPlan.mixins().contains("compatibility.LittleTilesWorldRendererMixin"), "LittleTiles callbacks");
        check(packPlan.mixins().contains("compatibility.BetterP2PInitMixin"), "BetterP2P initialization");
        check(packPlan.mixins().contains("compatibility.FogStateSyncMixin"), "Yung's fog synchronization");
        check(packPlan.mixins().contains("compatibility.avaritia.GapingVoidRenderMixin"), "Avaritia model cache");
        check("radium.littletiles.collision".equals(packPlan.cancellations().source(
                "me.jellysquid.mods.lithium.mixin.entity.collisions.intersection.WorldMixin")),
                "LittleTiles collision precedence");
        check(compat(mod("radium", "1"), plan(mod("radium", "1"), null), SKIP, SKIP)
                .cancellations().source("me.jellysquid.mods.lithium.mixin.entity.collisions.intersection.WorldMixin") == null,
                "Radium collision mixin remains without LittleTiles");
        var unverified = new ModSnapshot(Map.of(
                "avaritia", new ModSnapshot.Entry("9.9", "jij:/avaritia.jar")), false);
        check(!compat(unverified, plan(unverified, null), SKIP, SKIP).mixins()
                .contains("compatibility.avaritia.GapingVoidRenderMixin"), "unverified Avaritia version");
        for (var entry : Map.of(
                "littletiles", "LittleTilesLevelRendererMixin",
                "betterp2p", "BetterP2PInitMixin",
                "yungscavebiomes", "FogStateSyncMixin").entrySet()) {
            var wrong = new ModSnapshot(Map.of(entry.getKey(), new ModSnapshot.Entry("0", "jij:/wrong.jar")), false);
            check(!compat(wrong, plan(wrong, null), SKIP, SKIP).mixins()
                    .contains("compatibility." + entry.getValue()), "unverified " + entry.getKey());
        }
        var unverifiedTiles = new ModSnapshot(Map.of(
                "littletiles", new ModSnapshot.Entry("0", "jij:/tiles.jar"),
                "radium", new ModSnapshot.Entry("1", "jij:/radium.jar")), false);
        check(compat(unverifiedTiles, plan(unverifiedTiles, null), SKIP, SKIP).cancellations()
                .source("me.jellysquid.mods.lithium.mixin.entity.collisions.intersection.WorldMixin") == null,
                "unverified LittleTiles does not cancel Radium collisions");
        var disabled = new RenderPlan(Map.of());
        check(disabled.decisions.isEmpty() && disabled.owners.isEmpty(), "OpenGL/server");
        roundTrip(new GlRedirectLaunchState(false, false, false, false, false, false, EMPTY, disabled));
        roundTrip(new GlRedirectLaunchState(true, false, false, true, false, true, mod("embeddium", "1"), disabled));
        roundTrip(new GlRedirectLaunchState(true, false, false, false, true, false, EMPTY, disabled));
        var launch = new GlRedirectLaunchState(true, true, true, false, false, false, modern, bridge);
        roundTrip(launch);
        var bytes = Base64.getDecoder().decode(launch.encode());
        bytes[7]++;
        reject(Base64.getEncoder().encodeToString(bytes));
        reject("true,false");
        String wire = new String(Base64.getDecoder().decode(launch.encode()), java.nio.charset.StandardCharsets.ISO_8859_1);
        reject(Base64.getEncoder().encodeToString(wire.replace("modernui.context", "unknownx.context")
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)));
        System.setProperty("vulkanmod.glRedirect.launch", launch.encode());
        try (var loader = new URLClassLoader(new URL[]{Path.of(args[0]).toUri().toURL()}, RenderPlanTest.class.getClassLoader())) {
            var service = loader.loadClass("net.vulkanmod.glredirect.bootstrap.integration.opengl.GlRedirectLaunchState");
            Object state = service.getMethod("current").invoke(null);
            check((boolean) service.getMethod("nativeBridge").invoke(state), "SERVICE decode");
            check(service.getMethod("current").invoke(null) == state, "single publication");
            check(GlRedirectLaunchState.current().plan().decisions.equals(bridge.decisions), "GAME decode");
        }
        lifecycle();
        fixtures();
        System.out.println("PASS core render plan, fws compatibility policy, loader isolation and integration rollback");
    }

    private static ModSnapshot mod(String id, String version) {
        return new ModSnapshot(Map.of(id, new ModSnapshot.Entry(version, "jij:/nested.jar")), false);
    }

    private static RenderPlan plan(ModSnapshot mods, String override) {
        return RenderRules.resolve(mods, override);
    }

    private static CompatibilityRules.Plan compat(ModSnapshot mods, RenderPlan core,
                                                   FlywheelRules.Match layout, FlywheelRules.Match creation) {
        return CompatibilityRules.resolve(mods, core, layout, creation);
    }

    private static void roundTrip(GlRedirectLaunchState state) {
        check(GlRedirectLaunchState.decode(state.encode()).encode().equals(state.encode()), "wire round trip");
    }

    private static void reject(String encoded) {
        try {
            GlRedirectLaunchState.decode(encoded);
            throw new AssertionError("accepted invalid plan");
        } catch (IllegalStateException expected) {
            check(expected.getCause() != null, "diagnostic");
        }
    }

    private static void lifecycle() {
        var closed = new ArrayList<Integer>();
        var adapter = new AbstractRenderIntegration() {
            protected void onPrepare() {
                onClose(() -> closed.add(1));
                onClose(() -> closed.add(2));
                throw new IllegalArgumentException("preparation");
            }
        };
        try {
            adapter.prepare();
            throw new AssertionError("preparation failure lost");
        } catch (IllegalArgumentException expected) {
            adapter.close();
            check(closed.equals(List.of(2, 1)), "reverse rollback once");
        }
    }

    private static void fixtures() throws Exception {
        Path standalone = Path.of("libs/flywheel-forge-1.20.1-1.0.6.jar");
        Path create = Path.of("libs/create-1.20.1-6.0.8.jar");
        Path modern = Path.of("libs/ModernUI-Forge-1.20.1-3.12.0.1-universal.jar");
        if (Files.exists(standalone)) try (var jar = FileSystems.newFileSystem(standalone)) {
            flywheel(jar.getPath("/"), "1.0.6");
        }
        if (Files.exists(create)) try (var jar = FileSystems.newFileSystem(create);
                var nested = FileSystems.newFileSystem(jar.getPath("/META-INF/jarjar/flywheel-forge-1.20.1-1.0.5.jar"))) {
            flywheel(nested.getPath("/"), "1.0.5");
        }
        if (Files.exists(modern)) try (var jar = FileSystems.newFileSystem(modern)) {
            var node = new ClassNode();
            new ClassReader(Files.readAllBytes(jar.getPath("/" + ARC_TARGET.replace('.', '/') + ".class")))
                    .accept(node, ClassReader.SKIP_DEBUG);
            int sites = 0;
            for (var method : node.methods) {
                if (!method.name.equals("<init>")) continue;
                for (var insn : method.instructions) {
                    if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETFIELD
                            && field.owner.equals("org/lwjgl/opengl/GLCapabilities") && field.name.equals("OpenGL33")) sites++;
                }
            }
            check(sites == 1, "Arc3D version probe count " + sites);
        }
    }

    private static void flywheel(Path root, String version) throws Exception {
        check(FlywheelRules.layout(version, root).enabled(), "layout " + version);
        check(FlywheelRules.creation(version, root).enabled(), "creation " + version);
        check(!FlywheelRules.layout("2", root).enabled() && !FlywheelRules.creation(null, root).enabled(), "unknown");
        var sample = Files.createTempDirectory("flywheel-fixed");
        var uniform = sample.resolve("dev/engine_room/flywheel/backend/engine/uniform/LevelUniforms.class");
        var core = sample.resolve("dev/engine_room/flywheel/backend/gl/buffer/Buffer$Core.class");
        for (var file : List.of(uniform, core)) {
            Files.createDirectories(file.getParent());
            var node = new ClassNode();
            new ClassReader(Files.readAllBytes(root.resolve(sample.relativize(file).toString().replace('\\', '/'))))
                    .accept(node, 0);
            for (var method : node.methods) {
                for (var insn : method.instructions) {
                    if (method.name.equals("<clinit>") && insn instanceof IntInsnNode size && size.operand == 112)
                        method.instructions.set(size, new IntInsnNode(Opcodes.SIPUSH, 128));
                    if (insn instanceof MethodInsnNode call && call.name.equals("glGenBuffers")) {
                        call.owner = "org/lwjgl/opengl/GL45";
                        call.name = "glCreateBuffers";
                    }
                }
            }
            var writer = new ClassWriter(0);
            node.accept(writer);
            Files.write(file, writer.toByteArray());
        }
        check(FlywheelRules.layout(version, sample).reason().equals("changed-binding-or-size"), "128-byte layout");
        check(!FlywheelRules.creation(version, sample).enabled(), "direct creation");
        try (var paths = Files.walk(sample)) {
            for (var file : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
