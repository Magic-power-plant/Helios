package net.vulkanmod.integration.opengl;

import net.minecraftforge.fml.loading.LoadingModList;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.backend.RenderBackend;
import net.vulkanmod.integration.launch.*;

import java.io.*;
import java.util.*;

/** SERVICE and GAME share only this versioned value, never classes or live Forge objects. */
public record GlRedirectLaunchState(boolean client, boolean vulkanBackend, boolean nativeBridge,
                                    boolean nextVulkan, boolean fallback, boolean embeddiumRestart,
                                    ModSnapshot mods, RenderPlan plan) {
    private static final String KEY = "vulkanmod.glRedirect.launch";
    private static final int FORMAT = 2;
    private static final int RULE_VERSION = 1;
    private static volatile GlRedirectLaunchState decision;

    public GlRedirectLaunchState {
        if (vulkanBackend != plan.enabled(RenderPlan.Rule.RENDERER) || nativeBridge != plan.nativeBridge()
                || (!client && (vulkanBackend || nextVulkan || fallback || embeddiumRestart))
                || (vulkanBackend && (fallback || embeddiumRestart)))
            throw new IllegalArgumentException("Inconsistent render launch flags");
    }

    public static GlRedirectLaunchState current() {
        var result = decision;
        if (result != null) return result;
        String encoded = System.getProperty(KEY);
        if (encoded == null) return null;
        return decision = decode(encoded);
    }

    public static GlRedirectLaunchState freeze(boolean client, LoadingModList list) {
        synchronized (System.getProperties()) {
            var frozen = current();
            if (frozen != null) return frozen;
            boolean vulkan = client && BackendSelection.isVulkan();
            var mods = ModSnapshot.discover(list);
            RenderPlan plan = vulkan ? resolve(mods, list) : new RenderPlan(Map.of());
            var result = new GlRedirectLaunchState(client, vulkan, plan.nativeBridge(),
                    client && BackendSelection.next() == RenderBackend.VULKAN,
                    client && BackendSelection.fellBackToOpenGl(), client && BackendSelection.embeddiumNeedsRestart(),
                    mods, plan);
            System.setProperty(KEY, result.encode());
            return decision = result;
        }
    }

    private static RenderPlan resolve(ModSnapshot mods, LoadingModList list) {
        var layout = new FlywheelRules.Match(false, "absent");
        var creation = layout;
        if (mods.has("flywheel")) {
            var root = list.getModFileById("flywheel").getFile().getSecureJar().getRootPath();
            layout = FlywheelRules.layout(mods.version("flywheel"), root);
            if (layout.unsafe()) throw new IllegalStateException("Flywheel uniform write exceeds allocation: "
                    + layout.reason() + " " + mods.entries().get("flywheel"));
            creation = FlywheelRules.creation(mods.version("flywheel"), root);
        }
        return RenderRules.resolve(mods, System.getProperty("vulkanmod.modernUiBridge"),
                Boolean.getBoolean("vulkanmod.devMode") && Boolean.getBoolean("vulkanmod.devIndigoPresent"),
                layout, creation);
    }

    String encode() {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(FORMAT);
            out.writeInt(RULE_VERSION);
            for (boolean flag : new boolean[]{client, vulkanBackend, nativeBridge, nextVulkan, fallback, embeddiumRestart, mods.failed()})
                out.writeBoolean(flag);
            out.writeInt(mods.entries().size());
            for (var entry : new TreeMap<>(mods.entries()).entrySet()) {
                out.writeUTF(entry.getKey());
                out.writeUTF(Objects.requireNonNullElse(entry.getValue().version(), ""));
                out.writeUTF(entry.getValue().source());
            }
            out.writeInt(plan.decisions.size());
            for (var entry : new TreeMap<>(plan.decisions).entrySet()) {
                out.writeUTF(entry.getKey().id);
                out.writeUTF(entry.getValue().mode().name());
                out.writeUTF(entry.getValue().reason());
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    static GlRedirectLaunchState decode(String encoded) {
        try (var in = new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(encoded)))) {
            if (in.readInt() != FORMAT || in.readInt() != RULE_VERSION)
                throw new IOException("Incompatible launch format or rule version");
            boolean[] flags = new boolean[7];
            for (int index = 0; index < flags.length; index++) {
                int flag = in.readUnsignedByte();
                if (flag > 1) throw new IOException("Invalid launch flag");
                flags[index] = flag == 1;
            }
            var mods = new HashMap<String, ModSnapshot.Entry>();
            int count = in.readInt();
            if (count < 0) throw new IOException("Invalid mod count");
            for (int index = 0; index < count; index++) {
                String id = in.readUTF();
                if (id.isBlank() || mods.put(id, new ModSnapshot.Entry(in.readUTF(), in.readUTF())) != null)
                    throw new IOException("Invalid mod entry " + id);
            }
            var rules = new EnumMap<RenderPlan.Rule, RenderPlan.Decision>(RenderPlan.Rule.class);
            count = in.readInt();
            if (count < 0) throw new IOException("Invalid rule count");
            for (int index = 0; index < count; index++) {
                var rule = RenderPlan.Rule.byId(in.readUTF());
                var value = new RenderPlan.Decision(RenderPlan.Mode.valueOf(in.readUTF()), in.readUTF());
                if (rules.put(rule, value) != null) throw new IOException("Duplicate rule " + rule.id);
            }
            if (in.read() != -1) throw new IOException("Trailing launch data");
            return new GlRedirectLaunchState(flags[0], flags[1], flags[2], flags[3], flags[4], flags[5],
                    new ModSnapshot(mods, flags[6]), new RenderPlan(rules));
        } catch (IOException | IllegalArgumentException failure) {
            throw new IllegalStateException("Invalid GL launch decision", failure);
        }
    }

    @Override
    public String toString() {
        return "client=" + client + " vulkanBackend=" + vulkanBackend + " nativeBridge=" + nativeBridge
                + " nextVulkan=" + nextVulkan + " fallback=" + fallback + " embeddiumRestart=" + embeddiumRestart
                + " detectionFailed=" + mods.failed() + " plan=" + plan;
    }
}
