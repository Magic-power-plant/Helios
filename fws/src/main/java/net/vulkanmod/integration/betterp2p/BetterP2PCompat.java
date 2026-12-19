package net.vulkanmod.integration.betterp2p;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;

/** Re-runs the initialization hook omitted by BetterP2P's empty Mixin configuration. */
public final class BetterP2PCompat {
    private static final System.Logger LOG = System.getLogger("Helios");
    private static boolean invoked;
    private static volatile boolean disabled;

    private BetterP2PCompat() {
    }

    public static synchronized void initTunnels() {
        if (invoked || disabled) return;
        invoked = true;
        try {
            Class<?> mod = Class.forName("dev.lasm.betterp2p.BetterP2P");
            Field instance = mod.getField("INSTANCE");
            Object proxy = mod.getMethod("getProxy").invoke(instance.get(null));
            Class.forName("dev.lasm.betterp2p.CommonProxy").getMethod("initTunnels").invoke(proxy);
        } catch (ReflectiveOperationException | LinkageError failure) {
            disabled = true;
            Throwable cause = failure instanceof InvocationTargetException && failure.getCause() != null
                    ? failure.getCause() : failure;
            LOG.log(System.Logger.Level.ERROR, "BetterP2P tunnel initialization compatibility failed", cause);
        }
    }
}
