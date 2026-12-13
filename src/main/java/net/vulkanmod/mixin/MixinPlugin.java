package net.vulkanmod.mixin;

import net.vulkanmod.integration.OpenGlOnlyMixinGate;
import net.vulkanmod.integration.launch.RenderPlan;
import net.vulkanmod.integration.opengl.GlRedirectLaunchState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class MixinPlugin implements IMixinConfigPlugin {
    private static final String RESOURCE_KEY_LOCATION_ALIAS_MIXIN = "net.vulkanmod.mixin.compatibility.sinytra.ResourceKeyLocationAliasMixin";
    private static final String RESOURCE_KEY_CLASS = "net/minecraft/resources/ResourceKey";
    private static final String RESOURCE_LOCATION_DESCRIPTOR = "()Lnet/minecraft/resources/ResourceLocation;";

    private boolean needsResourceKeyLocationAlias;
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
        needsResourceKeyLocationAlias = plan.enabled(RenderPlan.Rule.ALIAS)
                && classNeedsMethodAlias(RESOURCE_KEY_CLASS, "m_135782_", RESOURCE_LOCATION_DESCRIPTOR);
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
        if (RESOURCE_KEY_LOCATION_ALIAS_MIXIN.equals(mixinClassName)) return needsResourceKeyLocationAlias;
        if ((mixinClassName.startsWith("net.vulkanmod.mixin.compatibility.")
                && !mixinClassName.startsWith("net.vulkanmod.mixin.compatibility.gl.")
                && !mixinClassName.equals("net.vulkanmod.mixin.compatibility.PostPassM"))
                || mixinClassName.equals("net.vulkanmod.mixin.render.frapi.ItemRendererM")) {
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

    private static boolean classNeedsMethodAlias(String internalClassName, String methodName, String descriptor) {
        String resourceName = internalClassName + ".class";
        ClassLoader classLoader = MixinPlugin.class.getClassLoader();

        try (InputStream inputStream = classLoader.getResourceAsStream(resourceName)) {
            if (inputStream == null) {
                return false;
            }

            ClassNode classNode = new ClassNode();
            new ClassReader(inputStream).accept(classNode, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            boolean hasMethod = classNode.methods.stream()
                    .anyMatch(method -> method.name.equals(methodName) && method.desc.equals(descriptor));
            return !hasMethod;
        } catch (IOException ignored) {
            return false;
        }
    }
}
