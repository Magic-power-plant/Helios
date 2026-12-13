package net.vulkanmod.vulkan;
import net.vulkanmod.vulkan.shader.*;
import test.shaderapply.Trace;
public class Renderer {
 private static final Renderer INSTANCE=new Renderer(); private static final Drawer DRAWER=new Drawer(); public Pipeline bound; public boolean failBind,failUbo,failDraw; public GraphicsPipeline uploaded;
 public static Renderer getInstance(){return INSTANCE;}
 public void uploadAndBindUBOsScoped(GraphicsPipeline p){throw new AssertionError("Unexpected GL scope");}
 public static Drawer getDrawer(){return DRAWER;}
 public net.vulkanmod.vulkan.framebuffer.Framebuffer framebuffer;
 public net.vulkanmod.vulkan.framebuffer.Framebuffer getBoundFramebuffer(){return framebuffer;}
 public Pipeline getBoundPipeline(){return bound;}
 public void bindGraphicsPipeline(GraphicsPipeline p){Trace.events.add("bind:"+p.name);if(failBind)throw new IllegalStateException("bind failure");bound=p;}
 public void restoreGraphicsPipeline(GraphicsPipeline p){bound=p;Trace.events.add("restore:"+(p==null?"null":p.name));}
 public void uploadAndBindUBOs(GraphicsPipeline p){uploaded=p;Trace.events.add("ubo:"+p.name);if(failUbo)throw new IllegalStateException("UBO failure");}
 public static class Drawer { public void draw(java.nio.ByteBuffer vertices,java.nio.ByteBuffer indices,com.mojang.blaze3d.vertex.VertexFormat.Mode mode,com.mojang.blaze3d.vertex.VertexFormat format,int count,int indexCount,com.mojang.blaze3d.vertex.VertexFormat.IndexType indexType){Trace.lastIndices=indices;Trace.events.add("draw:"+INSTANCE.bound.name);if(INSTANCE.failDraw)throw new IllegalStateException("draw failure");} }
}
