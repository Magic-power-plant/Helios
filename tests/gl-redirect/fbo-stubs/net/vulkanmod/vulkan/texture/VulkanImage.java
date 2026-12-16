package net.vulkanmod.vulkan.texture;import static org.lwjgl.vulkan.VK10.*;import net.vulkanmod.integration.opengl.GlFrameSync;
/** GPU allocation/view boundary; only records requested descriptors. */
public final class VulkanImage {public final int width,height,depth,arrayLayers,mipLevels,format,aspect,usage,samples;public final long id;public final String name="stub";public int[] lastView;public int frees;public static int selectedSamples=1,supportedMask=15,lastRequestedSamples;private static long next=1;
VulkanImage(Builder b){width=b.w;height=b.h;depth=b.d;arrayLayers=b.layers;mipLevels=b.mips;format=b.format;usage=b.usage;samples=b.samples;aspect=isDepthFormat(format)?VK_IMAGE_ASPECT_DEPTH_BIT|(isStencilFormat(format)?VK_IMAGE_ASPECT_STENCIL_BIT:0):isStencilFormat(format)?VK_IMAGE_ASPECT_STENCIL_BIT:VK_IMAGE_ASPECT_COLOR_BIT;id=next++;}
public long getId(){return id;}public void free(){GlFrameSync.event("free-image");frees++;}
private long revision;
public long contentRevision() { return revision; }
public void markAttachmentUse() { revision++; }
public int getCurrentLayout() {
    return isDepthFormat(format) ? VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL
            : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
}
public long getSubresourceView(int type,int aspect,int mip,int levels,int layer,int layers,int r,int g,int b,int a){lastView=new int[]{type,aspect,mip,levels,layer,layers,r,g,b,a};return id*100+mip*10+layer+1;}
public static boolean isDepthFormat(int f){return f==VK_FORMAT_D16_UNORM||f==VK_FORMAT_X8_D24_UNORM_PACK32||f==VK_FORMAT_D32_SFLOAT||f==VK_FORMAT_D24_UNORM_S8_UINT||f==VK_FORMAT_D32_SFLOAT_S8_UINT;}
public static boolean isStencilFormat(int f){return f==VK_FORMAT_S8_UINT||f==VK_FORMAT_D24_UNORM_S8_UINT||f==VK_FORMAT_D32_SFLOAT_S8_UINT;}
public static boolean isDepthOrStencilFormat(int f){return isDepthFormat(f)||isStencilFormat(f);}
public static int supportedSampleCounts(int f,int view,int usage,int w,int h,int d,int l,int m){return supportedMask;}
public static int chooseSupportedSampleCount(int requested,int mask){lastRequestedSamples=requested;return selectedSamples;}
public static final class Builder {int w,h,d=1,layers=1,mips=1,format=VK_FORMAT_R8G8B8A8_UNORM,usage=VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT,samples=1;
public Builder(int w,int h){this.w=w;this.h=h;}public Builder setFormat(int f){format=f;return this;}public Builder setSamples(int s){samples=s;return this;}public Builder setMipLevels(int m){mips=m;return this;}public Builder setUsage(int u){usage=u;return this;}public Builder setName(String n){return this;}public Builder setDepth(int d){this.d=d;return this;}public Builder setArrayLayers(int l){layers=l;return this;}public VulkanImage createVulkanImage(){return new VulkanImage(this);}}
}
