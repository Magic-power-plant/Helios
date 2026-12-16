package net.vulkanmod.vulkan;
import net.vulkanmod.integration.opengl.*;import net.vulkanmod.vulkan.framebuffer.*;import net.vulkanmod.vulkan.texture.*;import net.vulkanmod.render.engine.VkGpuTexture;
/** Only the GPU/MC command boundary, never GL routing or validation. */
public final class Renderer {
 public boolean isSwapchainPassActive() { return recording; }
 private static final Renderer INSTANCE=new Renderer();public static boolean recording;public Framebuffer bound;public int begins,ends,clears;public GlClearPlan clear;public boolean clearAllowed=true;
 public VulkanImage mainColor,mainDepth;public static Renderer getInstance(){return INSTANCE;}public static boolean isRecording(){return recording;}
 private RenderPass pass;
 public void endRenderPass(){ends++;pass=null;}
 public boolean beginRenderPass(RenderPass p,Framebuffer f){begins++;bound=f;pass=p;return true;}
 public RenderPass getBoundRenderPass(){return pass;}
 public static void setViewportState(int x,int y,int w,int h){}
 public Framebuffer getBoundFramebuffer(){return bound;}public static void setInvertedViewport(int x,int y,int w,int h){}public static void setScissor(int x,int y,int w,int h){}
 public Main getMainPass(){return new Main();}public Swap getSwapChain(){return new Swap();}
 public final class Main {public void rebindMainTarget(){}public Object getColorAttachment(){return mainColor==null?null:new VkGpuTexture(mainColor);}public Object getDepthAttachment(){return mainDepth==null?null:new VkGpuTexture(mainDepth);}}
 public final class Swap{public VulkanImage getColorAttachment(){return mainColor;}public VulkanImage getDepthAttachment(){return mainDepth;}}
 public boolean executeCompatClear(GlClearPlan p){clear=p;clears++;return clearAllowed;}
 public int mainMask;
 public float mainRed, mainDepthValue;
 public void clearMainAttachments(int mask,float r,float g,float b,float a,float depth){
     mainMask=mask;mainRed=r;mainDepthValue=depth;
     if(mask!=0)clears++;
 }
}
