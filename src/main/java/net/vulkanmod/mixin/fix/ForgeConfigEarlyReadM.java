package net.vulkanmod.mixin.fix;

import net.minecraftforge.common.ForgeConfigSpec;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Makes the development environment treat a config read before its file is loaded the way production does: Forge
 * returns the default value there, but throws in development ({@code FMLEnvironment.production == false}).
 * <p>
 * Forge loads CLIENT configs during the initial resource reload, so any mod whose reload listener reads its client
 * config on a worker thread races that load (GuideME's guide loader does). The throw made dev launches fail most of
 * the time. The check only runs in development, so this changes nothing for players and targets no specific mod;
 * each early-read config path is still logged once so the race stays visible.
 */
@Mixin(value = ForgeConfigSpec.ConfigValue.class, remap = false)
public abstract class ForgeConfigEarlyReadM {
    @Unique private static final Logger VULKANMOD$LOGGER = LogManager.getLogger("Helios");
    @Unique private static final Set<String> VULKANMOD$REPORTED = ConcurrentHashMap.newKeySet();

    @Shadow @Final private List<String> path;

    @Redirect(method = "get", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lcom/google/common/base/Preconditions;checkState(ZLjava/lang/Object;)V"))
    private void vulkanmod$readDefaultLikeProduction(boolean loaded, Object message) {
        if (!loaded && VULKANMOD$REPORTED.add(String.join(".", this.path))) {
            VULKANMOD$LOGGER.warn("Config value '{}' read before its config file loaded (thread {}); returning the default "
                    + "as production Forge does", String.join(".", this.path), Thread.currentThread().getName());
        }
    }
}
