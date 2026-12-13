package net.vulkanmod.glredirect;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import com.google.gson.GsonBuilder;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

/** Offline inventory. No mod or LWJGL class is defined by this process. */
public final class BaselineScanner {
    private record Archive(String path, String sha256, Map<String, String> mods, int classes) {}
    private record Site(String method, int line, int instruction, int block, String kind, String signature,
                        String mapping, boolean sourceOverwrite) {}
    private record Target(String jar, String owner, String gate, GlCallRewriter.Outcome dryRun, List<Site> sites) {}
    private final GlRedirectRules rules;
    private final GlCandidateScanner scanner;
    private final GlCallRewriter rewriter;
    private final List<Archive> archives = new ArrayList<>();
    private final List<Target> targets = new ArrayList<>();
    private final Map<String, String> protectedTargets = new TreeMap<>();
    private final Map<String, Boolean> core = new TreeMap<>();
    private final GlSourceCoverage coverage = new GlSourceCoverage();
    private Set<String> overwrites;

    private BaselineScanner() throws IOException {
        rules = GlRedirectRules.loadBundled();
        scanner = new GlCandidateScanner(rules);
        rewriter = new GlCallRewriter(rules);
    }

    public static void main(String[] args) throws Exception {
        var scan = new BaselineScanner();
        Path output = Path.of(args[0]);
        Path mods = Path.of(args[1]);
        Path lwjgl = Path.of(args[2]);
        scan.scanCore(lwjgl, Path.of(args[3]));
        try (var files = Files.list(mods)) {
            for (Path jar : files.filter(BaselineScanner::isJar).sorted().toList()) {
                scan.scanJar(jar, jar.getFileName().toString());
            }
        }
        if (scan.archives.isEmpty()) throw new IOException("No mod jars in " + mods);
        scan.writeReport(output, lwjgl);
    }

    private void scanCore(Path lwjgl, Path classes) throws IOException {
        try (var files = Files.walk(classes.resolve("net/vulkanmod/mixin"))) {
            for (var file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                byte[] bytes = Files.readAllBytes(file);
                coverage.addOwnMixin(bytes);
                scanner.scanClass(bytes, new HashSet<>(), protectedTargets, new HashMap<>());
            }
        }
        try (var fs = FileSystems.newFileSystem(lwjgl);
             var files = Files.list(fs.getPath("/org/lwjgl/opengl"))) {
            for (var file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                byte[] bytes = Files.readAllBytes(file);
                coverage.addLwjglClass(bytes);
                if (!file.getFileName().toString().matches("GL(1[1-5]|2[01]|3[0-3])C[.]class")) continue;
                var node = new ClassNode();
                new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
                int flags = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
                for (var method : node.methods) {
                    if ((method.access & flags) == flags) {
                        core.put(node.name + "." + method.name + method.desc, rules.isMapped(node.name, method.name, method.desc));
                    }
                }
            }
        }
        if (core.size() != 904) throw new IOException("Unexpected GL11C..GL33C sample size " + core.size());
        overwrites = coverage.coveredCallSites();
    }

    private static boolean isJar(Path file) {
        return Files.isRegularFile(file) && file.toString().toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    private static String hash(Path path) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var in = new java.security.DigestInputStream(Files.newInputStream(path), digest)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static Map<String, String> modVersions(Path root) throws IOException {
        var mods = new TreeMap<String, String>();
        Path toml = root.resolve("META-INF/mods.toml");
        if (!Files.exists(toml)) return mods;
        List<Config> entries = new TomlParser().parse(Files.readString(toml)).get("mods");
        for (var entry : entries) {
            String version = entry.getOrElse("version", "");
            Path manifest = root.resolve("META-INF/MANIFEST.MF");
            if (version.equals("${file.jarVersion}") && Files.exists(manifest)) {
                try (var in = Files.newInputStream(manifest)) {
                    version = new java.util.jar.Manifest(in).getMainAttributes().getValue("Implementation-Version");
                }
            }
            mods.put(entry.get("modId"), Objects.toString(version, ""));
        }
        return mods;
    }

    private void scanJar(Path jar, String name) throws Exception {
        try (var fs = FileSystems.newFileSystem(jar); var files = Files.walk(fs.getPath("/"))) {
            var mods = modVersions(fs.getPath("/"));
            var blacklist = rules.exclusionForMods(mods.keySet());
            int classes = 0;
            for (var file : files.sorted().toList()) {
                String entry = file.toString();
                if (isJar(file)) {
                    scanJar(file, name + "!" + entry);
                    continue;
                }
                if (!entry.endsWith(".class") || entry.startsWith("/META-INF/") || entry.endsWith("module-info.class")) continue;
                classes++;
                byte[] bytes = Files.readAllBytes(file);
                if (!scanner.referencesGl(bytes)) continue;
                var candidates = new HashSet<String>();
                var excluded = new HashMap<String, String>();
                scanner.scanClass(bytes, candidates, protectedTargets, excluded);
                var node = new ClassNode();
                new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
                String owner = node.name.replace('/', '.');
                String gate = "candidate";
                if (blacklist != null) gate = "mod:" + blacklist.id();
                else if (excluded.containsKey(owner)) gate = "prefix:" + excluded.get(owner);
                else if (!candidates.contains(owner)) gate = "mixin";
                else if (owner.startsWith("icyllis.modernui.") || owner.startsWith("icyllis.arc3d.")) gate = "conditional:nativeBridge";
                var sites = new ArrayList<Site>();
                for (var method : node.methods) collect(method, sites);
                var result = rewriter.rewrite(node);
                long misses = sites.stream().filter(site -> site.mapping.equals("missing")).count();
                if (misses != result.unmapped() + result.unsupported()) {
                    throw new IllegalStateException("Site inventory disagrees with service for " + owner);
                }
                targets.add(new Target(name, owner, gate, result.outcome(), sites));
            }
            archives.add(new Archive(name, hash(jar), mods, classes));
        }
    }

    private void collect(MethodNode method, List<Site> sites) {
        // Number only executable instructions. Split at branch targets and fall-throughs, ignoring line labels.
        Set<LabelNode> starts = new HashSet<>();
        method.tryCatchBlocks.forEach(handler -> starts.add(handler.handler));
        for (var insn : method.instructions) {
            if (insn instanceof JumpInsnNode jump) starts.add(jump.label);
            if (insn instanceof LookupSwitchInsnNode lookup) {
                starts.add(lookup.dflt);
                starts.addAll(lookup.labels);
            }
            if (insn instanceof TableSwitchInsnNode table) {
                starts.add(table.dflt);
                starts.addAll(table.labels);
            }
        }
        int line = -1, index = 0, block = 0;
        String caller = method.name + method.desc;
        for (var insn : method.instructions) {
            if (insn instanceof LineNumberNode number) line = number.line;
            if (insn instanceof LabelNode label && starts.contains(label)) block = index;
            int opcode = insn.getOpcode();
            if (opcode < 0) continue;
            if (insn instanceof MethodInsnNode call) {
                addCall(sites, caller, line, index, block, "call", call.owner, call.name, call.desc,
                        opcode == Opcodes.INVOKESTATIC && !call.itf);
            } else if (insn instanceof FieldInsnNode field && GlRedirectRules.isGlOwner(field.owner)) {
                boolean flag = GlRedirectRules.isCapabilityRead(opcode, field.owner, field.desc);
                sites.add(new Site(caller, line, index, block, "field", field.owner + "." + field.name + ":" + field.desc,
                        flag ? "capability" : "missing", false));
            } else if (insn instanceof LdcInsnNode ldc) {
                constant(sites, caller, line, index, block, "ldc", ldc.cst);
            } else if (insn instanceof InvokeDynamicInsnNode indy) {
                for (int i = 0; i < indy.bsmArgs.length; i++) {
                    constant(sites, caller, line, index, block, "indy:" + i, indy.bsmArgs[i]);
                }
            }
            index++;
            if (insn instanceof JumpInsnNode || insn instanceof LookupSwitchInsnNode || insn instanceof TableSwitchInsnNode
                    || opcode == Opcodes.ATHROW || (opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN)) block = index;
        }
    }

    private void constant(List<Site> sites, String caller, int line, int index, int block, String kind, Object value) {
        if (value instanceof Handle handle) {
            addCall(sites, caller, line, index, block, kind, handle.getOwner(), handle.getName(), handle.getDesc(),
                    handle.getTag() == Opcodes.H_INVOKESTATIC && !handle.isInterface());
        } else if (value instanceof ConstantDynamic dynamic) {
            sites.add(new Site(caller, line, index, block, kind + ":condy", dynamic.toString(), "missing", false));
        }
    }

    private void addCall(List<Site> sites, String caller, int line, int index, int block, String kind,
                         String owner, String name, String desc, boolean valid) {
        if (!rules.isRedirectSite(owner, name, desc)) return;
        boolean mapped = valid && rules.isMapped(owner, name, desc);
        boolean source = valid && overwrites.contains(GlRedirectRules.key(owner, name, desc));
        sites.add(new Site(caller, line, index, block, kind, owner + "." + name + desc, mapped ? "mapped" : "missing", source));
    }

    private void writeReport(Path output, Path lwjgl) throws Exception {
        targets.replaceAll(target -> protectedTargets.containsKey(target.owner) && target.gate.equals("candidate")
                ? new Target(target.jar, target.owner, "protected:" + protectedTargets.get(target.owner), target.dryRun, target.sites)
                : target);
        var summary = new LinkedHashMap<String, Object>();
        summary.put("lwjgl", lwjgl.getFileName().toString());
        summary.put("lwjglSha256", hash(lwjgl));
        summary.put("rules", rules.mappingCount());
        summary.put("coreSignatures", core.size());
        summary.put("mapped", Collections.frequency(core.values(), true));
        summary.put("missing", core.keySet().stream().filter(key -> !core.get(key)).toList());
        summary.put("archives", archives);
        summary.put("sites", targets.stream().mapToInt(t -> t.sites.size()).sum());
        summary.put("missingSites", targets.stream().flatMap(t -> t.sites.stream()).filter(s -> s.mapping.equals("missing")).count());
        Files.createDirectories(output);
        var gson = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
        Files.writeString(output.resolve("calls.json"), gson.toJson(targets));
        Files.writeString(output.resolve("scan.json"), gson.toJson(summary));
        System.out.printf("Baseline: %s/%s core signatures, %d archives, %s sites, %s missing%n",
                summary.get("mapped"), core.size(), archives.size(), summary.get("sites"), summary.get("missingSites"));
    }
}
