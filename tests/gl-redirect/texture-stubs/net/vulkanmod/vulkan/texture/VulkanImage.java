package net.vulkanmod.vulkan.texture;
import java.nio.ByteBuffer;import static org.lwjgl.vulkan.VK10.*;import net.vulkanmod.integration.opengl.GlFrameSync;
/** GPU boundary only: records descriptors and uploaded bytes; does not implement texture semantics. */
public final class VulkanImage {
 public final int samples;
 public final int width,height,depth,arrayLayers,mipLevels,format,viewType,usage,aspect;
 public final int[] layouts;public byte[] lastUpload;public int[] uploadRegion,view;public boolean freed;
 public static final java.util.List<VulkanImage> allocations=new java.util.ArrayList<>();public static boolean supported=true;
 VulkanImage(Builder b){samples=b.samples;width=b.w;height=b.h;depth=b.d;arrayLayers=b.layers;mipLevels=b.mips;format=b.format;viewType=b.type;usage=b.usage;aspect=isDepthOrStencilFormat(format)?VK_IMAGE_ASPECT_DEPTH_BIT:VK_IMAGE_ASPECT_COLOR_BIT;layouts=new int[mipLevels];allocations.add(this);}
 public static boolean isDepthOrStencilFormat(int f){return f==VK_FORMAT_D16_UNORM||f==VK_FORMAT_D32_SFLOAT;}
 public static VulkanImage createDepthImage(int f,int w,int h,int u,boolean a,boolean b){return new Builder(w,h).setFormat(f).setUsage(u).createVulkanImage();}
 public static boolean isFormatSupported(int f,int type,int usage,int w,int h,int d,int layers,int mips){return supported;}
 public long getSampler(){return 321L;}
 public void setSampler(long v){}public void free(){freed=true;}
 public int getCurrentLayout(int mip){return layouts[mip];}
 public boolean recording;
 public boolean tryUploadInFrame(int mip,int x,int y,int w,int h,ByteBuffer bytes){
  if(!recording)return false;
  GlFrameSync.EVENTS.add("frame-copy");
  uploadRegion=new int[]{mip,0,1,x,y,0,w,h,1};
  lastUpload=new byte[bytes.remaining()];
  bytes.duplicate().get(lastUpload);
  return true;
 }
 public void uploadSubresourceTightlyPacked(int mip,int layer,int count,int x,int y,int z,int w,int h,int d,ByteBuffer bytes){
  GlFrameSync.check("upload");uploadRegion=new int[]{mip,layer,count,x,y,z,w,h,d};lastUpload=new byte[bytes.remaining()];bytes.duplicate().get(lastUpload);layouts[mip]=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
 }
 public long getSubresourceView(int type,int aspect,int mip,int levels,int layer,int layers,int r,int g,int b,int a){view=new int[]{type,aspect,mip,levels,layer,layers,r,g,b,a};return 123;}
 public void uploadSubTextureAsync(int mip,int w,int h,int x,int y,int skipX,int skipY,int row,ByteBuffer b){}
 public static int supportedSampleCounts(int format,int type,int usage,int w,int h,int d,int layers,int mips) { return supported ? 7 : 0; }
 public static int chooseSupportedSampleCount(int samples, int supported) {
     return Integer.lowestOneBit(supported & -samples);
 }
 public static final class Builder{
  int samples=1;
  public Builder setSamples(int count){samples=count;return this;}
  int w,h,d=1,layers=1,mips=1,format=VK_FORMAT_R8G8B8A8_UNORM,type=VK_IMAGE_VIEW_TYPE_2D,usage=VK_IMAGE_USAGE_SAMPLED_BIT;
  public Builder(int w,int h){this.w=w;this.h=h;}public Builder setDepth(int x){d=x;return this;}public Builder setArrayLayers(int x){layers=x;return this;}public Builder setMipLevels(int x){mips=x;return this;}public Builder setFormat(int x){format=x;return this;}public Builder setViewType(int x){type=x;return this;}public Builder setUsage(int x){usage=x;return this;}public Builder addUsage(int x){usage|=x;return this;}public Builder setName(String x){return this;}public VulkanImage createVulkanImage(){return new VulkanImage(this);}
 }
}
