package net.vulkanmod.integration.launch;

import java.util.EnumMap;
import java.util.Map;

import static net.vulkanmod.integration.launch.RenderPlan.*;

public final class RenderRules {
    private RenderRules() {}

    public static RenderPlan resolve(ModSnapshot mods, String bridgeOverride,
                                     FlywheelRules.Match layout, FlywheelRules.Match creation) {
        var rules = new EnumMap<Rule, Decision>(Rule.class);
        rules.put(Rule.RENDERER, new Decision(Mode.ENABLED, "client-vulkan"));
        Map.of(Rule.EMBEDDIUM, "embeddium", Rule.IMMEDIATE, "immediatelyfast", Rule.OCULUS, "oculus",
                Rule.IRIS_FLW, "irisflw", Rule.CHLORIDE, "chloride", Rule.ACCELERATED, "acceleratedrendering",
                Rule.PARTICLES, "asyncparticles", Rule.SDM, "sdmcore", Rule.FLYWHEEL, "flywheel")
                .forEach((rule, id) -> {
                    if (mods.has(id)) rules.put(rule, new Decision(Mode.ENABLED, id));
                });
        if (mods.has("flywheel")) {
            rules.put(Rule.LAYOUT, patch(layout));
            rules.put(Rule.CREATION, patch(creation));
        }
        rules.put(Rule.MODERN, modernUi(mods, bridgeOverride));
        return new RenderPlan(rules);
    }

    private static Decision patch(FlywheelRules.Match result) {
        return new Decision(result.enabled() ? Mode.ENABLED : Mode.SKIPPED, result.reason());
    }

    static Decision modernUi(ModSnapshot mods, String override) {
        if (!mods.has("modernui")) return new Decision(Mode.ABSENT, mods.status("modernui").name());
        if ("true".equalsIgnoreCase(override)) return new Decision(Mode.NATIVE, "explicit");
        if ("false".equalsIgnoreCase(override)) return new Decision(Mode.SEMANTIC, "explicit");
        return "3.12.0.1".equals(mods.version("modernui"))
                ? new Decision(Mode.SEMANTIC, "tested-arc3d") : new Decision(Mode.NATIVE, "unverified-version");
    }
}
