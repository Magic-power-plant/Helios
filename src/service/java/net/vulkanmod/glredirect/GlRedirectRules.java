package net.vulkanmod.glredirect;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The capability contract shared by every redirected class: which GL signatures the compatibility layer implements
 * (mappings) and which code domains must never be rewritten (exclusions). Growing compatibility means growing the
 * mapping table, not adding per-mod code.
 */
public final class GlRedirectRules {
    public static final String DISPATCH = "net/vulkanmod/integration/opengl/GlCallsiteDispatch";
    public static final String GL_PREFIX = "org/lwjgl/opengl/";
    public static final String GL_STATE_MANAGER = "com/mojang/blaze3d/platform/GlStateManager";
    /**
     * Mapping owner meaning "any LWJGL GL version class": a GL function has the same meaning whether it is called
     * through GL11, GL33C or GL45C, so one entry covers every {@code GLxx}/{@code GLxxC} owner. Extension classes
     * (ARB*, EXT*, ...) are not members and need exact entries.
     */
    public static final String GL_FAMILY = "org/lwjgl/opengl/GL*";
    public static final String GL_CAPABILITIES = "org/lwjgl/opengl/GLCapabilities";
    /** Dispatch target of rewritten capability flag reads: {@code capability(String)Z}. */
    public static final String CAPABILITY_METHOD = "capability";
    public static final String CAPABILITY_DESCRIPTOR = "(Ljava/lang/String;)Z";
    private static final Pattern GL_FAMILY_MEMBER = Pattern.compile("org/lwjgl/opengl/GL[1-4][0-9]C?");
    public static final String MAPPINGS_RESOURCE = "/glredirect/vulkanmod_gl_redirect_mappings.json";
    public static final String EXCLUSIONS_RESOURCE = "/glredirect/vulkanmod_gl_redirect_exclusions.json";

    /** Platform, renderer and launcher code. */
    public static final List<String> BUILTIN_EXCLUDED_PREFIXES = List.of("java.", "javax.", "jdk.", "sun.", "com.sun.",
            "org.lwjgl.", "net.minecraft.", "net.minecraftforge.", "net.vulkanmod.", "org.spongepowered.", "cpw.mods.",
            "com.mojang.");
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern PREFIX = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*\\.");

    /**
     * @param mods     mod IDs whose files are never conversion candidates, whatever their packages
     * @param prefixes dotted package prefixes that are never rewritten, wherever the class comes from
     */
    public record Exclusion(String id, String reason, List<String> mods, List<String> prefixes) {
    }

    private static final Exclusion BUILTIN = new Exclusion("builtin", "platform, renderer or launcher code",
            List.of(), BUILTIN_EXCLUDED_PREFIXES);
    private static final Pattern MOD_ID = Pattern.compile("[a-z][a-z0-9_]{1,63}");

    private final Set<String> mappings;
    private final Set<String> glStateManagerNames;
    private final List<Exclusion> exclusions;
    /** owner#name#desc of LWJGL methods VulkanMod already overwrites at the source (resolved through inheritance). */
    private final Set<String> sourceCovered;

    private GlRedirectRules(Set<String> mappings, Set<String> glStateManagerNames, List<Exclusion> exclusions,
                            Set<String> sourceCovered) {
        this.mappings = mappings;
        this.glStateManagerNames = glStateManagerNames;
        this.exclusions = exclusions;
        this.sourceCovered = sourceCovered;
    }

    /**
     * Returns rules that also treat these call sites as covered without rewriting: calls that already land in a
     * VulkanMod implementation because the LWJGL method itself is overwritten. Keys are owner#name#desc.
     */
    public GlRedirectRules withSourceCovered(Set<String> keys) {
        for (String key : keys) {
            if (!key.startsWith(GL_PREFIX) || key.split("#", -1).length != 3) throw new IllegalArgumentException("invalid source-covered key " + key);
        }
        return new GlRedirectRules(mappings, glStateManagerNames, exclusions, Set.copyOf(keys));
    }

    /** True when a GL call already reaches a VulkanMod implementation without any call-site rewrite. */
    public boolean isSourceCovered(String owner, String name, String descriptor) {
        return sourceCovered.contains(key(owner, name, descriptor));
    }

    public int sourceCoveredCount() {
        return sourceCovered.size();
    }

    public static GlRedirectRules loadBundled() throws IOException {
        return load(resource(MAPPINGS_RESOURCE), resource(EXCLUSIONS_RESOURCE));
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = GlRedirectRules.class.getResourceAsStream(name)) {
            if (in == null) throw new IOException("Missing bundled resource " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public static GlRedirectRules load(String mappingsJson, String exclusionsJson) {
        Map<?, ?> mappingDocument = object(MiniJson.parse(mappingsJson), "mappings document");
        exactKeys(mappingDocument, Set.of("schema_version", "mappings"), "mappings document");
        if (!Long.valueOf(1).equals(mappingDocument.get("schema_version"))) throw new IllegalArgumentException("unsupported mappings schema");
        Set<String> mappings = new LinkedHashSet<>();
        Set<String> gsmNames = new HashSet<>();
        for (Object raw : list(mappingDocument.get("mappings"), "mappings")) {
            Map<?, ?> entry = object(raw, "mapping");
            exactKeys(entry, Set.of("source_owner", "name", "descriptor", "target_owner", "target_name"), "mapping");
            String owner = string(entry, "source_owner");
            String name = string(entry, "name");
            String descriptor = string(entry, "descriptor");
            if (!(owner.startsWith(GL_PREFIX) || owner.equals(GL_STATE_MANAGER))) {
                throw new IllegalArgumentException("mapping source is not a GL owner: " + owner);
            }
            if (!DISPATCH.equals(string(entry, "target_owner")) || !name.equals(string(entry, "target_name"))) {
                throw new IllegalArgumentException("mapping must target the same-named static dispatch method: " + name);
            }
            if (!descriptor.startsWith("(")) throw new IllegalArgumentException("invalid descriptor " + descriptor);
            if (!mappings.add(key(owner, name, descriptor))) throw new IllegalArgumentException("duplicate mapping " + name);
            if (owner.equals(GL_STATE_MANAGER)) gsmNames.add(name);
        }
        if (mappings.isEmpty()) throw new IllegalArgumentException("empty mappings");

        Map<?, ?> exclusionDocument = object(MiniJson.parse(exclusionsJson), "exclusions document");
        exactKeys(exclusionDocument, Set.of("schema_version", "exclusions"), "exclusions document");
        if (!Long.valueOf(1).equals(exclusionDocument.get("schema_version"))) throw new IllegalArgumentException("unsupported exclusions schema");
        List<Exclusion> exclusions = new ArrayList<>();
        exclusions.add(BUILTIN);
        Set<String> ids = new HashSet<>(Set.of(BUILTIN.id()));
        Set<String> excludedMods = new HashSet<>();
        for (Object raw : list(exclusionDocument.get("exclusions"), "exclusions")) {
            Map<?, ?> entry = object(raw, "exclusion");
            exactKeys(entry, Set.of("id", "reason", "mods", "prefixes"), "exclusion");
            String id = string(entry, "id");
            if (!ID.matcher(id).matches() || !ids.add(id)) throw new IllegalArgumentException("invalid or duplicate exclusion id " + id);
            List<String> prefixes = new ArrayList<>();
            for (Object prefix : list(entry.get("prefixes"), "prefixes")) {
                if (!(prefix instanceof String value) || !PREFIX.matcher(value).matches()) {
                    throw new IllegalArgumentException("exclusion prefix must be a dotted package prefix ending in '.': " + prefix);
                }
                prefixes.add(value);
            }
            if (prefixes.isEmpty()) throw new IllegalArgumentException("exclusion without prefixes: " + id);
            List<String> mods = new ArrayList<>();
            for (Object mod : list(entry.get("mods"), "mods")) {
                if (!(mod instanceof String value) || !MOD_ID.matcher(value).matches()) {
                    throw new IllegalArgumentException("invalid excluded mod id: " + mod);
                }
                if (!excludedMods.add(value)) throw new IllegalArgumentException("mod excluded twice: " + value);
                mods.add(value);
            }
            exclusions.add(new Exclusion(id, string(entry, "reason"), List.copyOf(mods), List.copyOf(prefixes)));
        }
        return new GlRedirectRules(Collections.unmodifiableSet(mappings), Set.copyOf(gsmNames), List.copyOf(exclusions), Set.of());
    }

    static String key(String owner, String name, String descriptor) {
        return owner + '#' + name + '#' + descriptor;
    }

    public static boolean isGlOwner(String owner) {
        return owner.startsWith(GL_PREFIX);
    }

    public boolean isMapped(String owner, String name, String descriptor) {
        if (owner.equals(GL_FAMILY)) return false; // the family token is a table key, never a real call owner
        return mappings.contains(key(owner, name, descriptor))
                || (GL_FAMILY_MEMBER.matcher(owner).matches() && mappings.contains(key(GL_FAMILY, name, descriptor)));
    }

    /**
     * A read of a {@code GLCapabilities} boolean flag. Redirected classes get the compatibility layer's answer instead
     * of the native driver's; function-address ({@code long}) fields and writes are never redirected.
     */
    public static boolean isCapabilityRead(int opcode, String owner, String descriptor) {
        return opcode == org.objectweb.asm.Opcodes.GETFIELD && GL_CAPABILITIES.equals(owner) && "Z".equals(descriptor);
    }

    /** GlStateManager calls are already Vulkan-backed; only the mapped ones are GL redirect sites. */
    public boolean isRedirectSite(String owner, String name, String descriptor) {
        return isGlOwner(owner) || (owner.equals(GL_STATE_MANAGER) && isMapped(owner, name, descriptor));
    }

    public Set<String> glStateManagerNames() {
        return glStateManagerNames;
    }

    public int mappingCount() {
        return mappings.size();
    }

    public List<Exclusion> exclusions() {
        return exclusions;
    }

    /** Returns the exclusion blacklisting any of a mod file's mod IDs, or null. */
    public Exclusion exclusionForMods(java.util.Collection<String> modIds) {
        for (Exclusion exclusion : exclusions) {
            for (String mod : exclusion.mods()) {
                if (modIds.contains(mod)) return exclusion;
            }
        }
        return null;
    }

    /** Returns the exclusion covering a binary (dotted) class name, or null. */
    public Exclusion exclusionFor(String dottedName) {
        for (Exclusion exclusion : exclusions) {
            for (String prefix : exclusion.prefixes()) {
                if (dottedName.startsWith(prefix)) return exclusion;
            }
        }
        return null;
    }

    private static Map<?, ?> object(Object value, String what) {
        if (!(value instanceof Map<?, ?> map)) throw new IllegalArgumentException(what + " must be an object");
        return map;
    }

    private static List<?> list(Object value, String what) {
        if (!(value instanceof List<?> items)) throw new IllegalArgumentException(what + " must be an array");
        return items;
    }

    private static String string(Map<?, ?> map, String key) {
        if (!(map.get(key) instanceof String value)) throw new IllegalArgumentException(key + " must be a string");
        return value;
    }

    private static void exactKeys(Map<?, ?> map, Set<String> keys, String what) {
        if (!map.keySet().equals(keys)) throw new IllegalArgumentException(what + " must have exactly " + keys);
    }
}
