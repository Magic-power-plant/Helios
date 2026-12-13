package net.vulkanmod.integration;

import com.bawnorton.mixinsquared.canceller.MixinCancellerRegistrar;
import net.vulkanmod.integration.launch.MixinCancellations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

public final class OpenGlOnlyMixinGate {
    private static final Pattern LEGACY = Pattern.compile("(^|[.])(iris|oculus|iris_like)[.]", Pattern.CASE_INSENSITIVE);
    private static final System.Logger LOG = System.getLogger("VulkanMod");
    private static boolean registered;

    private OpenGlOnlyMixinGate() {}

    public static synchronized void register(MixinCancellations index) {
        if (registered) return;
        MixinCancellerRegistrar.register((targets, mixin) -> {
            String source = index.source(mixin);
            boolean legacy = !mixin.startsWith("net.vulkanmod.") && LEGACY.matcher(mixin).find();
            if (source == null && legacy && dependsOnIris(mixin)) source = "oculus.shaders";
            if (legacy && source == null)
                LOG.log(System.Logger.Level.INFO, "VULKANMOD_MIXIN_DELTA legacy=cancel current=allow mixin={0}", mixin);
            if (source != null)
                LOG.log(System.Logger.Level.DEBUG, "VULKANMOD_MIXIN_CANCEL rule={0} mixin={1}", source, mixin);
            return source != null;
        });
        registered = true;
    }

    // Read the original class resource, without initializing an optional mod or its mixin.
    private static boolean dependsOnIris(String name) {
        try (var input = OpenGlOnlyMixinGate.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (input == null) return false;
            String constants = new String(input.readAllBytes(), StandardCharsets.ISO_8859_1).replace('/', '.');
            return constants.contains("net.irisshaders.iris.") || constants.contains("net.coderbot.iris.")
                    || constants.contains("net.irisshaders.batchedentityrendering.");
        } catch (IOException error) {
            LOG.log(System.Logger.Level.WARNING, "Cannot inspect " + name, error);
            return false;
        }
    }
}
