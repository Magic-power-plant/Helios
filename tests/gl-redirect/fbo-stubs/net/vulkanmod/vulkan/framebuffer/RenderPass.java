package net.vulkanmod.vulkan.framebuffer;

public final class RenderPass {
    public final int load;
    RenderPass(int load) { this.load = load; }
    public boolean isActive() { return true; }
    public void cleanUp() {}
    public static Builder builder(Framebuffer f) { return new Builder(); }
    public static final class Builder {
        int load;
        public Builder setLoadOp(int value) { load = value; return this; }
        public RenderPass build() { return new RenderPass(load); }
    }
}
