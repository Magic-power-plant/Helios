package net.vulkanmod.integration.launch;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Immutable indexes derived from stable decisions in each loader. All project mixins use relative names. */
public final class RenderPlan {
    public enum Stage { TERRAIN, BATCHING, WORLD_SHADING, BLOCK_ENTITY, IMGUI, UI_CONTEXT }
    public enum Mode { ENABLED, SKIPPED, ABSENT, SEMANTIC, NATIVE }

    public enum Rule {
        RENDERER("vulkan.renderer"),
        EMBEDDIUM("embeddium.options", "EmbeddiumVideoOptionsMixin", "EmbeddiumAddonOptionsMixin"),
        IMMEDIATE("immediatelyfast.batch", "ImmediatelyFastForgeMixin"),
        OCULUS("oculus.shaders", "oculus.OculusMixin"),
        IRIS_FLW("irisflw.shaders", "oculus.OculusFlywheelMixin"),
        CHLORIDE("chloride.events", "ChlorideEventsMixin"),
        ACCELERATED("acceleratedrendering.buffers", "acceleratedrendering.AcceleratedRenderingAvailabilityMixin",
                "acceleratedrendering.AcceleratedRenderingLoginNoticeMixin"),
        PARTICLES("asyncparticles.gpu", "asyncparticles.AsyncParticlesGpuAccelerationMixin"),
        FABRIC("fabric.renderer", "fabricrenderer.FabricBakedModelDefaultsMixin", "fabricrenderer.FabricModelBlockRendererMixin"),
        ITEM("fabric.item"),
        ALIAS("connector.alias", "sinytra.ResourceKeyLocationAliasMixin"),
        SDM("sdmcore.imgui", "sdmcore.SdmImGuiHandlerMixin", "sdmcore.SdmLegacyGlGuardMixin"),
        FLYWHEEL("flywheel.registration"),
        LAYOUT("flywheel.layout", "FlywheelLevelUniformsMixin"),
        CREATION("flywheel.creation", "FlywheelBufferMixin"),
        MODERN("modernui.context", "modernui.ModernUiManagerMixin", "modernui.ModernUiViewRootAccessor");

        public final String id;
        final Set<String> mixins;

        Rule(String id, String... names) {
            this.id = id;
            this.mixins = Set.of(names);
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

    private static final Set<String> NATIVE = Set.of("modernui.ModernUiCoreMixin", "modernui.ModernUiGlyphManagerMixin",
            "modernui.ModernUiFontAtlasMixin", "modernui.ModernUiBitmapFontMixin", "modernui.ModernUiTextRenderMixin",
            "modernui.ModernUiTextEffectMixin");
    private static final String ARC = "modernui.Arc3dCapsMixin";
    public static final String ARC_TARGET = "icyllis.arc3d.opengl.GLCaps_GL";
    public final Map<Rule, Decision> decisions;
    public final Map<Stage, Rule> owners;
    public final Set<Rule> worldObservers;
    public final Set<String> mixins;
    public final Map<String, String> excludedPrefixes;
    public final Map<String, String> protectedTargets;
    public final MixinCancellations cancellations;

    public RenderPlan(Map<Rule, Decision> decisions) {
        this.decisions = Map.copyOf(decisions);
        var stages = new EnumMap<Stage, Rule>(Stage.class);
        var allowed = new HashSet<String>();
        decisions.forEach((rule, decision) -> {
            boolean context = decision.mode == Mode.ABSENT || decision.mode == Mode.SEMANTIC || decision.mode == Mode.NATIVE;
            if (context != (rule == Rule.MODERN)) throw new IllegalArgumentException("Invalid mode for " + rule.id);
            if (!decision.active()) return;
            rule.mixins.forEach(name -> allowed.add("compatibility." + name));
            switch (rule) {
                case RENDERER -> {
                    claim(stages, Stage.TERRAIN, rule);
                    claim(stages, Stage.BATCHING, rule);
                    claim(stages, Stage.WORLD_SHADING, rule);
                }
                case MODERN -> {
                    claim(stages, Stage.UI_CONTEXT, rule);
                    var extra = decision.mode == Mode.NATIVE ? NATIVE : Set.of(ARC);
                    extra.forEach(name -> allowed.add("compatibility." + name));
                }
                case FLYWHEEL -> claim(stages, Stage.BLOCK_ENTITY, rule);
                case SDM -> claim(stages, Stage.IMGUI, rule);
                case ITEM -> allowed.add("render.frapi.ItemRendererM");
            }
        });
        if (!decisions.isEmpty() && (!enabled(Rule.RENDERER) || !decisions.containsKey(Rule.MODERN)))
            throw new IllegalArgumentException("Incomplete Vulkan plan");
        owners = Map.copyOf(stages);
        mixins = Set.copyOf(allowed);
        worldObservers = enabled(Rule.FLYWHEEL) ? Set.of(Rule.FLYWHEEL) : Set.of();
        excludedPrefixes = nativeBridge() ? Map.of("icyllis.modernui.", Rule.MODERN.id, "icyllis.arc3d.", Rule.MODERN.id) : Map.of();
        protectedTargets = allowed.contains("compatibility." + ARC) ? Map.of(ARC_TARGET, Rule.MODERN.id) : Map.of();
        cancellations = new MixinCancellations(enabled(Rule.RENDERER), enabled(Rule.FABRIC));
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
        return enabled(Rule.MODERN) && decisions.get(Rule.MODERN).mode == Mode.NATIVE;
    }

    public static Set<String> optionalMixins() {
        var names = new HashSet<String>();
        for (Rule rule : Rule.values()) names.addAll(rule.mixins);
        names.addAll(NATIVE);
        names.add(ARC);
        return Set.copyOf(names);
    }

    @Override
    public String toString() {
        var summary = new java.util.TreeMap<String, Decision>();
        decisions.forEach((rule, decision) -> summary.put(rule.id, decision));
        return summary + " owners=" + owners + " observers=" + worldObservers;
    }
}
