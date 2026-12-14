package net.vulkanmod.integration.opengl;

public final class GlFrameSync {
    public static <T> T submitAndWait(java.util.function.Supplier<T> read) {
        throw new AssertionError("CPU test must not submit GPU work");
    }
}
