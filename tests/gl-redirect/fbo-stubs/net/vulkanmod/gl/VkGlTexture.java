package net.vulkanmod.gl;import java.util.*;import net.vulkanmod.vulkan.texture.VulkanImage;
/** External texture fixtures; texture semantics have a separate real-object suite. */
public final class VkGlTexture {private static final Map<Integer,VkGlTexture> map=new HashMap<>();private final int target;private VulkanImage image;private final Map<Long,GlTextureObjectState.Level> levels=new HashMap<>();
boolean fixedLocations(){return true;}
private VkGlTexture(int t,VulkanImage i){target=t;image=i;}public static VkGlTexture fixture(int name,int target,VulkanImage image){var t=new VkGlTexture(target,image);map.put(name,t);return t;}
public static VkGlTexture getTexture(int name){return map.get(name);}public static boolean isTexture(int name){return map.containsKey(name);}public int getTarget(){return target;}public VulkanImage getVulkanImage(){return image;}
public void define(int target,int level,int w,int h,int d,int format){
    levels.put(((long)target<<32)|level,new GlTextureObjectState.Level(w,h,d,format,false,0));
    net.vulkanmod.integration.opengl.GlDrawStateVersion.attachmentStorageChanged();
}
public GlTextureObjectState.Level definedLevel(int target,int level){return levels.get(((long)target<<32)|level);}}

