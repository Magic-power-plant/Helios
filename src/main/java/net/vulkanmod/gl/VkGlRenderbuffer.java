package net.vulkanmod.gl;

import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;
import net.vulkanmod.integration.opengl.GlFrameSync;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryUtil;
import java.nio.IntBuffer;
import static org.lwjgl.vulkan.VK10.*;

/** Context-owned renderbuffer names and actual Vulkan storage. Renderbuffers never bind texture selectors. */
public class VkGlRenderbuffer {
    private static int next=1;
    private static final Int2ReferenceOpenHashMap<VkGlRenderbuffer> map=new Int2ReferenceOpenHashMap<>();
    private static VkGlRenderbuffer bound;
    private static void error(int value){VRenderSystem.getCompatState().errors().record(value);}
    public static int genId(){
        while(next!=0&&map.containsKey(next))next++;
        if(next==0){error(0x505);return 0;}
        int id=next++;map.put(id,new VkGlRenderbuffer(id));return id;
    }
    public static boolean isRenderbuffer(int id){var r=map.get(id);return r!=null&&r.created;}
    public static void genRenderbuffers(int count,long out){
        if(count<0||count>0&&out==0){error(0x501);return;}
        for(int i=0;i<count;i++)MemoryUtil.memPutInt(out+4L*i,genId());
    }
    public static void bindRenderbuffer(int target,int id){
        if(target!=0x8D41){error(0x500);return;}
        VkGlRenderbuffer r=id==0?null:map.get(id);
        if(id!=0&&r==null){error(0x502);return;}
        bound=r;if(r!=null)r.created=true;
        VRenderSystem.getCompatState().bindRenderbuffer(id);
    }
    public static void deleteRenderbuffer(int id){
        VkGlRenderbuffer r=map.get(id);if(r==null)return;
        var state=VRenderSystem.getCompatState();int drawId=state.drawFramebuffer(),readId=state.readFramebuffer();
        Runnable delete=()->{
            map.remove(id);
            if(bound==r){bound=null;VRenderSystem.getCompatState().bindRenderbuffer(0);}
            VkGlFramebuffer.onGlNamedObjectDeleted(0x8D41,id,r,r.vulkanImage,true,drawId,readId);
        };
        if(r.vulkanImage==null){delete.run();return;}
        complete(delete);
    }
    public static void deleteRenderbuffers(int count,long names){
        if(count<0||count>0&&names==0){error(0x501);return;}
        for(int i=0;i<count;i++)deleteRenderbuffer(MemoryUtil.memGetInt(names+4L*i));
    }
    public static VkGlRenderbuffer getRenderbuffer(int id){return map.get(id);}
    public static VkGlRenderbuffer getBound(){return bound;}
    public static void renderbufferStorage(int target,int internalFormat,int width,int height){renderbufferStorageMultisample(target,0,internalFormat,width,height);}
    public static void renderbufferStorageMultisample(int target,int samples,int internalFormat,int width,int height){
        if(target!=0x8D41){error(0x500);return;}
        if(samples<0||width<0||height<0){error(0x501);return;}
        VkGlRenderbuffer r=bound;if(r==null){error(0x502);return;}
        int maximum=maxRenderbufferSize();if(maximum==0)return;
        if(width>maximum||height>maximum){error(0x501);return;}
        int format;
        try{format=storageFormat(internalFormat);}catch(IllegalArgumentException|IllegalStateException bad){error(0x500);return;}
        int usage=VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT|
                (VulkanImage.isDepthOrStencilFormat(format)?VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT:VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT);
        int selected=VulkanImage.chooseSupportedSampleCount(samples,VulkanImage.supportedSampleCounts(format,VK_IMAGE_VIEW_TYPE_2D,usage,Math.max(1,width),Math.max(1,height),1,1,1));
        if(selected==0){error(0x501);return;}
        complete(()->{
            VulkanImage replacement=width==0||height==0?null:new VulkanImage.Builder(width,height).setFormat(format).setSamples(selected).setMipLevels(1).setUsage(usage).setName("GlRenderbuffer "+r.id).createVulkanImage();
            VulkanImage old=r.vulkanImage;
            r.vulkanImage=replacement;r.internalFormat=internalFormat;r.width=width;r.height=height;r.samples=samples==0?0:selected;
            VkGlFramebuffer.onImageReplaced(old,replacement);
        });
    }
    static int storageFormat(int internal){
        return switch(internal){
            case 0x8058->VK_FORMAT_R8G8B8A8_UNORM;case 0x8C43->VK_FORMAT_R8G8B8A8_SRGB;
            case 0x8229->VK_FORMAT_R8_UNORM;case 0x822B->VK_FORMAT_R8G8_UNORM;
            case 0x8814->VK_FORMAT_R32G32B32A32_SFLOAT;case 0x881A->VK_FORMAT_R16G16B16A16_SFLOAT;
            case 0x822E->VK_FORMAT_R32_SFLOAT;case 0x8230->VK_FORMAT_R32G32_SFLOAT;
            case 0x8D70->VK_FORMAT_R32G32B32A32_UINT;case 0x8D82->VK_FORMAT_R32G32B32A32_SINT;
            case 0x8D7C->VK_FORMAT_R8G8B8A8_UINT;case 0x8D8E->VK_FORMAT_R8G8B8A8_SINT;
            case 0x8236->VK_FORMAT_R32_UINT;case 0x8235->VK_FORMAT_R32_SINT;
            default->GlUtil.vulkanFormat(internal);
        };
    }
    /** Device-backed global upper bound over formats this renderbuffer implementation can allocate. */
    public static int maxSamples(){
        int mask=0;
        for(int format:new int[]{VK_FORMAT_R8G8B8A8_UNORM,VK_FORMAT_R32G32B32A32_SFLOAT,VK_FORMAT_R32G32B32A32_UINT,VK_FORMAT_D16_UNORM,VK_FORMAT_D24_UNORM_S8_UINT,VK_FORMAT_D32_SFLOAT,VK_FORMAT_S8_UINT}){
            int usage=VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT|(VulkanImage.isDepthOrStencilFormat(format)?VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT:VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT);
            mask|=VulkanImage.supportedSampleCounts(format,VK_IMAGE_VIEW_TYPE_2D,usage,1,1,1,1,1);
        }
        if(mask==0){error(0x502);return 0;}return Integer.highestOneBit(mask);
    }
    public static int maxRenderbufferSize(){
        var properties=net.vulkanmod.vulkan.device.DeviceManager.deviceProperties;
        if(properties==null){error(0x502);return 0;}
        var limits=properties.limits();return Math.min(limits.maxImageDimension2D(),Math.min(limits.maxFramebufferWidth(),limits.maxFramebufferHeight()));
    }

    private static void complete(Runnable op){
        try{GlFrameSync.submitAndWait(()->{op.run();return null;});}
        catch(IllegalArgumentException|IllegalStateException failure){error(0x502);}
        catch(OutOfMemoryError failure){error(0x505);}
    }
    public static Integer parameterValue(int target,int pname){
        if(target!=0x8D41){error(0x500);return null;}
        if(bound==null){error(0x502);return null;}
        return switch(pname){
            case 0x8D42->bound.width;case 0x8D43->bound.height;case 0x8D44->bound.internalFormat;case 0x8CAB->bound.samples;
            case 0x8D50->componentBits(bound.vulkanImage,0);case 0x8D51->componentBits(bound.vulkanImage,1);
            case 0x8D52->componentBits(bound.vulkanImage,2);case 0x8D53->componentBits(bound.vulkanImage,3);
            case 0x8D54->depthBits(bound.vulkanImage);case 0x8D55->stencilBits(bound.vulkanImage);
            default->{error(0x500);yield null;}
        };
    }
    public static int getRenderbufferParameteri(int target,int pname){Integer v=parameterValue(target,pname);return v==null?0:v;}
    public static boolean getRenderbufferParameteriv(int target,int pname,long out){Integer v=parameterValue(target,pname);if(v==null)return false;if(out==0){error(0x501);return false;}MemoryUtil.memPutInt(out,v);return true;}
    public static boolean getRenderbufferParameteriv(int target,int pname,int[] out){Integer v=parameterValue(target,pname);if(v==null)return false;if(out==null||out.length==0){error(0x501);return false;}out[0]=v;return true;}
    public static boolean getRenderbufferParameteriv(int target,int pname,IntBuffer out){Integer v=parameterValue(target,pname);if(v==null)return false;if(out==null||out.isReadOnly()||!out.hasRemaining()){error(0x501);return false;}out.put(out.position(),v);return true;}
    static int componentBits(VulkanImage image,int component){
        if(image==null||VulkanImage.isDepthOrStencilFormat(image.format))return 0;
        int channels=switch(image.format){case VK_FORMAT_R8_UNORM,VK_FORMAT_R32_SFLOAT,VK_FORMAT_R32_UINT,VK_FORMAT_R32_SINT->1;case VK_FORMAT_R8G8_UNORM,VK_FORMAT_R32G32_SFLOAT->2;case VK_FORMAT_R8G8B8_UNORM,VK_FORMAT_R8G8B8_SRGB,VK_FORMAT_B8G8R8_UNORM,VK_FORMAT_B8G8R8_SRGB->3;default->4;};
        if(component>=channels)return 0;
        return switch(image.format){case VK_FORMAT_R32_SFLOAT,VK_FORMAT_R32G32_SFLOAT,VK_FORMAT_R32G32B32A32_SFLOAT,VK_FORMAT_R32_UINT,VK_FORMAT_R32_SINT,VK_FORMAT_R32G32B32A32_UINT,VK_FORMAT_R32G32B32A32_SINT->32;case VK_FORMAT_R16G16B16A16_SFLOAT->16;default->8;};
    }
    static int depthBits(VulkanImage image){if(image==null)return 0;return switch(image.format){case VK_FORMAT_D16_UNORM,VK_FORMAT_D16_UNORM_S8_UINT->16;case VK_FORMAT_X8_D24_UNORM_PACK32,VK_FORMAT_D24_UNORM_S8_UINT->24;case VK_FORMAT_D32_SFLOAT,VK_FORMAT_D32_SFLOAT_S8_UINT->32;default->0;};}
    static int stencilBits(VulkanImage image){return image!=null&&VulkanImage.isStencilFormat(image.format)?8:0;}
    public final int id;
    VulkanImage vulkanImage;
    int internalFormat=0x1908;
    private boolean created;
    private int width,height,samples;
    public VkGlRenderbuffer(int id){this.id=id;}
    public VulkanImage getVulkanImage(){return vulkanImage;}
    public int width(){return width;}public int height(){return height;}public int samples(){return samples;}
    public static void setVulkanImage(int id,VulkanImage image){var r=map.get(id);if(r==null){error(0x502);return;}r.setVulkanImage(image);}
    public void setVulkanImage(VulkanImage image){
        complete(()->{VulkanImage old=vulkanImage;vulkanImage=image;created=true;width=image==null?0:image.width;height=image==null?0:image.height;samples=image==null||image.samples==1?0:image.samples;VkGlFramebuffer.onImageReplaced(old,image);});
    }
    /** These obsolete internal texture-like entry points have no renderbuffer counterpart in GL core. */
    public static void texParameteri(int target,int pname,int value){error(0x500);}
    public static int getTexLevelParameter(int target,int level,int pname){error(0x500);return 0;}
    public static void generateMipmap(int target){error(0x500);}
}
