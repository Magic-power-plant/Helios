package net.vulkanmod.integration.launch;

import java.util.EnumMap;
import java.util.Map;

import static net.vulkanmod.integration.launch.RenderPlan.*;

/** Startup-only policy. Third-party compatibility rules are resolved by fws after the launch snapshot is published. */
public final class RenderRules {
    private RenderRules() {}

    public static RenderPlan resolve(ModSnapshot mods, String bridgeOverride) {
        var rules = new EnumMap<Rule, Decision>(Rule.class);
        rules.put(Rule.RENDERER, new Decision(Mode.ENABLED, "client-vulkan"));
        rules.put(Rule.MODERN, modernUi(mods, bridgeOverride));
        return new RenderPlan(rules);
    }

    static Decision modernUi(ModSnapshot mods, String override) {
        if (!mods.has("modernui")) return new Decision(Mode.ABSENT, mods.status("modernui").name());
        if ("true".equalsIgnoreCase(override)) return new Decision(Mode.NATIVE, "explicit");
        if ("false".equalsIgnoreCase(override)) return new Decision(Mode.SEMANTIC, "explicit");
        return "3.12.0.1".equals(mods.version("modernui"))
                ? new Decision(Mode.SEMANTIC, "tested-arc3d") : new Decision(Mode.NATIVE, "unverified-version");
    }
}
