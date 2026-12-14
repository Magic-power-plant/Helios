package net.vulkanmod.vulkan;

import net.vulkanmod.vulkan.shader.Pipeline;

public final class Renderer {
    public static Renderer getInstance() { return new Renderer(); }
    public static boolean isRecording() { return false; }
    public Pipeline getBoundPipeline() { return null; }
    public void flushForReadback() { throw new AssertionError("CPU test must not submit GPU"); }
    public void restoreGraphicsPipeline(Pipeline pipeline) { }
    public long getFrameSerial() { return 0; }
    public MainPass getMainPass() { return new MainPass(); }
    public static Scissor getScissor() { return null; }
    public static void restoreScissor(Scissor scissor) { }
    public record Scissor() { }
    public static final class MainPass {
        public void rebindMainTarget() { }
    }
}
