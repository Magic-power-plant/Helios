package net.vulkanmod.integration.launch;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/** Immutable startup plan shared by the SERVICE and GAME loaders. Optional mod policy lives in fws. */
public final class RenderPlan {
    public enum Stage { TERRAIN, BATCHING, WORLD_SHADING, UI_CONTEXT }
    public enum Mode { ENABLED, SKIPPED, ABSENT, SEMANTIC, NATIVE }
    public enum Rule {
        RENDERER("vulkan.renderer"),
        MODERN("modernui.context");

        public final String id;

        Rule(String id) {
            this.id = id;
        }

        public static Rule byId(String id) {
            for (Rule rule : values()) if (rule.id.equals(id)) return rule;
            throw new IllegalArgumentException("Unknown render rule " + id);
        }
    }

    public record Decision(Mode mode, String reason) {
        public Decision {
            if (reason.isBlank()) throw new IllegalArgumentException("Missing render decision reason");
        }

        public boolean active() {
            return mode != Mode.SKIPPED && mode != Mode.ABSENT;
        }
    }

    public static final String ARC_TARGET = "icyllis.arc3d.opengl.GLCaps_GL";
    public final Map<Rule, Decision> decisions;
    public final Map<Stage, Rule> owners;
    public final Map<String, String> excludedPrefixes;
    public final Map<String, String> protectedTargets;

    public RenderPlan(Map<Rule, Decision> decisions) {
        this.decisions = Map.copyOf(decisions);
        var stages = new EnumMap<Stage, Rule>(Stage.class);
        decisions.forEach((rule, decision) -> {
            boolean context = decision.mode == Mode.ABSENT || decision.mode == Mode.SEMANTIC || decision.mode == Mode.NATIVE;
            if (context != (rule == Rule.MODERN)) throw new IllegalArgumentException("Invalid mode for " + rule.id);
            if (!decision.active()) return;
            switch (rule) {
                case RENDERER -> {
                    claim(stages, Stage.TERRAIN, rule);
                    claim(stages, Stage.BATCHING, rule);
                    claim(stages, Stage.WORLD_SHADING, rule);
                }
                case MODERN -> claim(stages, Stage.UI_CONTEXT, rule);
            }
        });
        if (!decisions.isEmpty() && (!enabled(Rule.RENDERER) || !decisions.containsKey(Rule.MODERN))) {
            throw new IllegalArgumentException("Incomplete Vulkan plan");
        }
        owners = Map.copyOf(stages);
        excludedPrefixes = nativeBridge() ? Map.of("icyllis.modernui.", Rule.MODERN.id, "icyllis.arc3d.", Rule.MODERN.id) : Map.of();
        protectedTargets = decisions.get(Rule.MODERN) != null
                && decisions.get(Rule.MODERN).mode() == Mode.SEMANTIC
                ? Map.of(ARC_TARGET, Rule.MODERN.id) : Map.of();
    }

    static void claim(Map<Stage, Rule> stages, Stage stage, Rule rule) {
        Rule previous = stages.putIfAbsent(stage, rule);
        if (previous != null) throw new IllegalStateException("Conflicting " + stage + ": " + previous.id + " / " + rule.id);
    }

    public boolean enabled(Rule rule) {
        var decision = decisions.get(rule);
        return decision != null && decision.active();
    }

    public boolean nativeBridge() {
        return enabled(Rule.MODERN) && decisions.get(Rule.MODERN).mode() == Mode.NATIVE;
    }

    @Override
    public String toString() {
        var summary = new java.util.TreeMap<String, Decision>();
        decisions.forEach((rule, decision) -> summary.put(rule.id, decision));
        return summary + " owners=" + owners;
    }
}
