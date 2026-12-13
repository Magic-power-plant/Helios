package net.vulkanmod.integration.opengl;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Immutable description of a compatibility context. Callable entry points can exceed its version. */
public interface GlCapabilitySource {
    int major();
    int minor();
    List<String> extensions();
    Set<String> flags();
    Set<String> functions();
    Map<Integer, Integer> limits();
    Map<String, String> exclusions();

    default String version() {
        return major() + "." + minor() + " VulkanMod Compatibility";
    }
}
