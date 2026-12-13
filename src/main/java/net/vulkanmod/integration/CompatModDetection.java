package net.vulkanmod.integration;

import net.vulkanmod.integration.launch.ModSnapshot;
import net.vulkanmod.integration.opengl.GlRedirectLaunchState;
import net.minecraftforge.fml.loading.LoadingModList;

/** Shared early-safe Forge mod metadata detection for compatibility policy. */
public final class CompatModDetection {
    public static final String CREATE_MOD_ID = "create";
    public static final String FLYWHEEL_MOD_ID = "flywheel";
    public static final String CONNECTOR_MOD_ID = "connector";
    public static final String INDIGO_MOD_ID = "fabric_renderer_indigo";

    private CompatModDetection() {
    }

    public static ModSnapshot metadata() {
        var launch = GlRedirectLaunchState.current();
        return launch == null ? ModSnapshot.discover(LoadingModList.get()) : launch.mods();
    }

    public static CompatEnvironment snapshot() {
        var mods = metadata();
        return new CompatEnvironment(mods.has(CREATE_MOD_ID), mods.version(CREATE_MOD_ID),
                mods.has(FLYWHEEL_MOD_ID), mods.version(FLYWHEEL_MOD_ID),
                mods.has(CONNECTOR_MOD_ID), mods.version(CONNECTOR_MOD_ID),
                mods.has(INDIGO_MOD_ID), mods.version(INDIGO_MOD_ID), mods.failed());
    }

    public static boolean isModLoaded(String id) { return metadata().has(id); }
    public static String version(String id) { return metadata().version(id); }
}
