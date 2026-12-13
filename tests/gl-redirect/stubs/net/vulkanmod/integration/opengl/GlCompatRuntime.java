package net.vulkanmod.integration.opengl;
public final class GlCompatRuntime {
    public static org.lwjgl.opengl.GLCapabilities capabilities() { return null; }
    public static boolean present;
    public static int lookups;
    private static final Provider PROVIDER = new Provider();
    public static Provider provider() { lookups++; return present ? PROVIDER : null; }
    public static final class Provider {
        private final Diagnostics diagnostics = new Diagnostics();
        public Diagnostics diagnostics() { return diagnostics; }
    }
    public static final class Diagnostics {
        public int wrongThread, errors;
        public void wrongThreadCall() { wrongThread++; }
        public void recordThreadError(int code) { errors++; }
    }
}
