package net.vulkanmod.mixin;

import net.vulkanmod.integration.OpenGlOnlyMixinGate;
import net.vulkanmod.integration.opengl.GlRedirectLaunchState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public class MixinPlugin implements IMixinConfigPlugin {
    private boolean openGlBackend;
    private Set<String> allowed;

    @Override
    public void onLoad(String mixinPackage) {
        var mods = FMLLoader.getLoadingModList();
        var launch = GlRedirectLaunchState.freeze(FMLLoader.getDist() == Dist.CLIENT, mods == null ? LoadingModList.get() : mods);
        this.openGlBackend = !launch.vulkanBackend();
        org.apache.logging.log4j.LogManager.getLogger("VulkanModGLRedirect").info(
                "VULKANMOD_GL_REDIRECT stage=mixin decision={}", launch);
        if (openGlBackend) return;
        var plan = launch.plan();
        OpenGlOnlyMixinGate.register(plan.cancellations);
        allowed = plan.mixins.stream().map(name -> mixinPackage + "." + name)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (this.openGlBackend) {
            return false;
        }
        if (mixinClassName.equals("net.vulkanmod.mixin.render.ArrayUniformMixin")) {
            // Each fork is optional. Probe the class resource without loading a mod during discovery.
            return getClass().getClassLoader().getResource(targetClassName.replace('.', '/') + ".class") != null;
        }
        if (mixinClassName.startsWith("net.vulkanmod.mixin.compatibility.")
                && !mixinClassName.startsWith("net.vulkanmod.mixin.compatibility.gl.")
                && !mixinClassName.equals("net.vulkanmod.mixin.compatibility.PostPassM")) {
            return allowed.contains(mixinClassName);
        }
        if ("net.vulkanmod.mixin.screen.ForgeGuiAuditM".equals(mixinClassName)) {
            return Boolean.getBoolean("vulkanmod.devMode")
                    && "gui_final".equals(System.getProperty("vulkanmod.devCameraSequenceKind"));
        }
        return true;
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
