package net.vulkanmod.vulkan.framebuffer;
import net.vulkanmod.vulkan.shader.PipelineState;
/** Render-pass identity/shape boundary only. */
public final class RenderPass {
    private final Framebuffer framebuffer;
    private final PipelineState.Cache states = new PipelineState.Cache();
    public PipelineState.Cache pipelineStates() { return states; }
    public RenderPass(int samples){framebuffer=new Framebuffer(samples);}
    public Framebuffer getFramebuffer(){return framebuffer;}
}
