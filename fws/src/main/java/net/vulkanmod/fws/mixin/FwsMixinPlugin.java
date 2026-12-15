package net.vulkanmod.fws.mixin;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;
import net.vulkanmod.fws.compat.CompatibilityRules;
import net.vulkanmod.integration.OpenGlOnlyMixinGate;
import net.vulkanmod.integration.opengl.GlRedirectLaunchState;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Applies only the optional compatibility mixins selected by the main jar's frozen render plan. */
public final class FwsMixinPlugin implements IMixinConfigPlugin {
    private boolean openGlBackend;
    private Set<String> allowed = Set.of();

    @Override
    public void onLoad(String mixinPackage) {
        var mods = FMLLoader.getLoadingModList();
        var list = mods == null ? LoadingModList.get() : mods;
        var launch = GlRedirectLaunchState.freeze(FMLLoader.getDist() == Dist.CLIENT, list);
        this.openGlBackend = !launch.vulkanBackend();
        if (openGlBackend) return;
        var compatibility = CompatibilityRules.current(list);
        OpenGlOnlyMixinGate.register(compatibility.cancellations());
        allowed = compatibility.mixins().stream().map(name -> mixinPackage + "." + name)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return !openGlBackend && allowed.contains(mixinClassName);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
