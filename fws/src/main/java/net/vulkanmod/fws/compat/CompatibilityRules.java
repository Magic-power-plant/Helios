package net.vulkanmod.fws.compat;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import net.minecraftforge.fml.loading.LoadingModList;
import net.vulkanmod.integration.launch.FlywheelRules;
import net.vulkanmod.integration.launch.MixinCancellations;
import net.vulkanmod.integration.launch.ModSnapshot;
import net.vulkanmod.integration.launch.RenderPlan;
import net.vulkanmod.integration.opengl.GlRedirectLaunchState;

/** Optional third-party policy resolved in the fws GAME-layer jar. */
public final class CompatibilityRules {
    public enum Rule {
        EMBEDDIUM("embeddium.options", "EmbeddiumVideoOptionsMixin", "EmbeddiumAddonOptionsMixin",
                "EmbeddiumWindowMixin", "LittleTilesRubidiumManagerMixin"),
        IMMEDIATE("immediatelyfast.batch", "ImmediatelyFastForgeMixin"),
        OCULUS("oculus.shaders", "oculus.OculusMixin", "oculus.OculusConfigMixin"),
        IRIS_FLW("irisflw.shaders", "oculus.OculusFlywheelMixin"),
        CHLORIDE("chloride.events", "ChlorideEventsMixin"),
        ACCELERATED("acceleratedrendering.buffers", "acceleratedrendering.AcceleratedRenderingAvailabilityMixin",
                "acceleratedrendering.AcceleratedRenderingLoginNoticeMixin"),
        PARTICLES("asyncparticles.gpu", "asyncparticles.AsyncParticlesGpuAccelerationMixin"),
        SDM("sdmcore.imgui", "sdmcore.SdmImGuiHandlerMixin", "sdmcore.SdmLegacyGlGuardMixin"),
        FLYWHEEL("flywheel.registration"),
        LAYOUT("flywheel.layout", "FlywheelLevelUniformsMixin"),
        CREATION("flywheel.creation", "FlywheelBufferMixin"),
        MODERN("modernui.context", "modernui.ModernUiManagerMixin", "modernui.ModernUiViewRootAccessor"),
        LITTLE_TILES("littletiles.animation", "LittleTilesLevelRendererMixin", "LittleTilesWorldRendererMixin"),
        BETTER_P2P("betterp2p.init", "BetterP2PInitMixin"),
        YUNGS_FOG("yungscavebiomes.fog", "FogStateSyncMixin"),
        AVARITIA("avaritia.model_cache", "avaritia.GapingVoidRenderMixin");

        public final String id;
        final Set<String> mixins;

        Rule(String id, String... names) {
            this.id = id;
            this.mixins = Set.of(names);
        }
    }

    public record Decision(boolean enabled, String reason) {}

    public record Plan(Set<String> mixins, MixinCancellations cancellations, Map<Rule, Decision> decisions) {
        public Plan {
            mixins = Set.copyOf(mixins);
            decisions = Map.copyOf(decisions);
        }
    }

    private static final Set<String> NATIVE = Set.of("modernui.ModernUiCoreMixin", "modernui.ModernUiGlyphManagerMixin",
            "modernui.ModernUiFontAtlasMixin", "modernui.ModernUiBitmapFontMixin", "modernui.ModernUiTextRenderMixin",
            "modernui.ModernUiTextEffectMixin");
    private static final String ARC = "modernui.Arc3dCapsMixin";

    private CompatibilityRules() {}

    public static Plan resolve(ModSnapshot mods, RenderPlan core, FlywheelRules.Match layout, FlywheelRules.Match creation) {
        var decisions = new EnumMap<Rule, Decision>(Rule.class);
        var allowed = new HashSet<String>();
        Map.ofEntries(
                Map.entry(Rule.EMBEDDIUM, "embeddium"),
                Map.entry(Rule.IMMEDIATE, "immediatelyfast"),
                Map.entry(Rule.OCULUS, "oculus"),
                Map.entry(Rule.IRIS_FLW, "irisflw"),
                Map.entry(Rule.CHLORIDE, "chloride"),
                Map.entry(Rule.ACCELERATED, "acceleratedrendering"),
                Map.entry(Rule.PARTICLES, "asyncparticles"),
                Map.entry(Rule.SDM, "sdmcore"),
                Map.entry(Rule.FLYWHEEL, "flywheel"),
                Map.entry(Rule.LITTLE_TILES, "littletiles"),
                Map.entry(Rule.BETTER_P2P, "betterp2p"),
                Map.entry(Rule.YUNGS_FOG, "yungscavebiomes"),
                Map.entry(Rule.AVARITIA, "avaritia"))
                .forEach((rule, id) -> decisions.put(rule, new Decision(mods.has(id), id)));
        decisions.put(Rule.LITTLE_TILES, versionDecision(mods, "littletiles", "1.6.0-pre161"));
        decisions.put(Rule.BETTER_P2P, versionDecision(mods, "betterp2p", "1.5.0"));
        decisions.put(Rule.YUNGS_FOG, versionDecision(mods, "yungscavebiomes", "1.20.1-Forge-2.0.5"));
        decisions.put(Rule.AVARITIA, versionDecision(mods, "avaritia", "1.3.9.8"));
        if (mods.has("flywheel")) {
            decisions.put(Rule.LAYOUT, new Decision(layout.enabled(), layout.reason()));
            decisions.put(Rule.CREATION, new Decision(creation.enabled(), creation.reason()));
        }
        decisions.put(Rule.MODERN, new Decision(core.enabled(RenderPlan.Rule.MODERN),
                core.nativeBridge() ? "native" : "semantic"));
        decisions.forEach((rule, decision) -> {
            if (!decision.enabled()) return;
            rule.mixins.forEach(name -> allowed.add("compatibility." + name));
        });
        if (core.enabled(RenderPlan.Rule.MODERN)) {
            if (core.nativeBridge()) NATIVE.forEach(name -> allowed.add("compatibility." + name));
            else allowed.add("compatibility." + ARC);
        }
        var exactCancellations = new HashMap<String, String>();
        if (decisions.get(Rule.LITTLE_TILES).enabled() && mods.has("radium")) {
            exactCancellations.put("me.jellysquid.mods.lithium.mixin.entity.collisions.intersection.WorldMixin",
                    "radium.littletiles.collision");
        }
        return new Plan(allowed, new MixinCancellations(core.enabled(RenderPlan.Rule.RENDERER), exactCancellations), decisions);
    }

    private static Decision versionDecision(ModSnapshot mods, String id, String testedVersion) {
        if (!mods.has(id)) return new Decision(false, "absent");
        String version = mods.version(id);
        boolean tested = testedVersion.equals(version);
        return new Decision(tested, tested ? "tested" : "unverified:" + version);
    }

    public static FlywheelRules.Match[] flywheelMatches(ModSnapshot mods, LoadingModList list) {
        var absent = new FlywheelRules.Match(false, "absent");
        if (!mods.has("flywheel")) return new FlywheelRules.Match[]{absent, absent};
        var root = list.getModFileById("flywheel").getFile().getSecureJar().getRootPath();
        var layout = FlywheelRules.layout(mods.version("flywheel"), root);
        if (layout.unsafe()) throw new IllegalStateException("Flywheel uniform write exceeds allocation: "
                + layout.reason() + " " + mods.entries().get("flywheel"));
        var creation = FlywheelRules.creation(mods.version("flywheel"), root);
        return new FlywheelRules.Match[]{layout, creation};
    }

    public static Plan current(LoadingModList list) {
        var launch = GlRedirectLaunchState.current();
        if (launch == null) throw new IllegalStateException("Launch state not frozen");
        var matches = flywheelMatches(launch.mods(), list);
        return resolve(launch.mods(), launch.plan(), matches[0], matches[1]);
    }

    public static Set<String> optionalMixins() {
        var names = new HashSet<String>();
        for (Rule rule : Rule.values()) names.addAll(rule.mixins);
        names.addAll(NATIVE);
        names.add(ARC);
        return Set.copyOf(names);
    }
}
