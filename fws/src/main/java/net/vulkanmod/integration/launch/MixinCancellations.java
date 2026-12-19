package net.vulkanmod.integration.launch;

import java.util.HashMap;
import java.util.Map;

/** Package boundaries here are independent of GL rewrite exclusions. */
public final class MixinCancellations {
    private final Map<String, String> prefixes;
    private final Map<String, String> exact;
    private final boolean vulkan;

    public MixinCancellations(boolean vulkan) {
        this(vulkan, Map.of());
    }

    public MixinCancellations(boolean vulkan, Map<String, String> exact) {
        this.vulkan = vulkan;
        this.exact = Map.copyOf(exact);
        var packages = new HashMap<String, String>();
        if (vulkan) {
            packages.put("net.irisshaders.iris.mixin.", "oculus.shaders");
            packages.put("net.irisshaders.batchedentityrendering.mixin.", "oculus.shaders");
            packages.put("top.leonx.irisflw.mixin.", "irisflw.shaders");
            packages.put("top.leonx.irisflw.forge.mixin.", "irisflw.shaders");
            packages.put("me.srrapero720.chloride.mixins.", "chloride.events");
            packages.put("com.moepus.flerovium.mixins.", "flerovium");
            packages.put("forge.fun.qu_an.minecraft.asyncparticles.client.mixin.compat.forge.flerovium.", "flerovium");
            packages.put("com.github.argon4w.acceleratedrendering.", "acceleratedrendering.buffers");
            packages.put("net.raphimc.immediatelyfast.injection.mixins.", "immediatelyfast.batch");
            packages.put("net.raphimc.immediatelyfast.forge.injection.mixins.", "immediatelyfast.batch");
            packages.put("traben.entity_texture_features.mixin.mixins.mods.iris.", "oculus.shaders");
            packages.put("forge.fun.qu_an.minecraft.asyncparticles.client.mixin.compat.iris_like.", "oculus.shaders");
        }
        prefixes = Map.copyOf(packages);
    }

    public String source(String name) {
        if (!vulkan) return null;
        String exactSource = exact.get(name);
        if (exactSource != null) return exactSource;
        if (name.startsWith("net.irisshaders.iris.compat.") && name.contains(".mixin.")) return "oculus.shaders";
        for (var entry : prefixes.entrySet()) {
            if (name.startsWith(entry.getKey())) return entry.getValue();
        }
        return null;
    }
}
