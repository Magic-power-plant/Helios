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
        MODERN("modernui.context", "modernui.ModernUiManagerMixin", "modernui.ModernUiViewRootAccessor");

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
        Map.of(Rule.EMBEDDIUM, "embeddium", Rule.IMMEDIATE, "immediatelyfast", Rule.OCULUS, "oculus",
                Rule.IRIS_FLW, "irisflw", Rule.CHLORIDE, "chloride", Rule.ACCELERATED, "acceleratedrendering",
                Rule.PARTICLES, "asyncparticles", Rule.SDM, "sdmcore", Rule.FLYWHEEL, "flywheel")
                .forEach((rule, id) -> decisions.put(rule, new Decision(mods.has(id), id)));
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
        return new Plan(allowed, new MixinCancellations(core.enabled(RenderPlan.Rule.RENDERER)), decisions);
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
