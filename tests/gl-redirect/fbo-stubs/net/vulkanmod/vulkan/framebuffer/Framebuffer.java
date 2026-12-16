package net.vulkanmod.vulkan.framebuffer;import net.vulkanmod.integration.opengl.GlFramebufferPlan;import net.vulkanmod.vulkan.texture.VulkanImage;
public class Framebuffer {public final GlFramebufferPlan plan;public final VulkanImage[] images;public boolean cleaned;public boolean glRowOrder;public static Framebuffer last;
public int getColorAttachmentCount() {
    return (int) plan.physicalAttachments().stream().filter(a -> a.category().color()).count();
}
Framebuffer(GlFramebufferPlan p,VulkanImage[] i){plan=p;images=i;last=this;}public int getWidth(){return plan.width();}public int getHeight(){return plan.height();}public VulkanImage getColorAttachment(){return images[0];}public VulkanImage getDepthAttachment(){return null;}public void cleanUp(boolean own){if(own)throw new AssertionError("GL framebuffer must not own images");cleaned=true;}
public static Builder builder(GlFramebufferPlan p,VulkanImage[] i){if(p.backendLimitation()!=null)throw new IllegalArgumentException(p.backendLimitation());return new Builder(p,i);}public static final class Builder{final GlFramebufferPlan p;final VulkanImage[] i;Builder(GlFramebufferPlan p,VulkanImage[] i){this.p=p;this.i=i;}public Framebuffer build(){return new Framebuffer(p,i);}}}

