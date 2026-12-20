package net.vulkanmod.vulkan.shader.descriptor;
/** Deliberately no layout/offset/allocation behavior. */
public final class UBO {
 public final int binding,stages;
 public UBO(){this(0,0);}
 public UBO(int binding,int stages){this.binding=binding;this.stages=stages;}
}
