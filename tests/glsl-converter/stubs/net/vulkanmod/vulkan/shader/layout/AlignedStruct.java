package net.vulkanmod.vulkan.shader.layout;
import net.vulkanmod.vulkan.shader.descriptor.UBO;
/** Test boundary only: records no GPU layout and assigns no offsets. */
public final class AlignedStruct {public static final class Builder {public void addUniformInfo(String t,String n){}public void addArrayUniformInfo(String t,String n,int len){}public UBO buildUBO(int b,int s){return new UBO(b,s);}}}
