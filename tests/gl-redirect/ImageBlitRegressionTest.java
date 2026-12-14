package test.glredirect;

import net.vulkanmod.vulkan.texture.*;
import net.vulkanmod.integration.opengl.GlBlitPlan;
import net.vulkanmod.integration.opengl.GlFramebufferPlan;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import static org.lwjgl.vulkan.VK10.*;

/** Actual multisample create info, shared GL transfer structs, and production physical preflight; no device. */
public final class ImageBlitRegressionTest {
    private static int assertions;
    private static void check(boolean value){assertions++;if(!value)throw new AssertionError("image blit assertion "+assertions);}
    private static void invalid(Runnable call){assertions++;try{call.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError("expected invalid sample descriptor");}
    private static final int USAGE=VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    private static final int FEATURES=VK_FORMAT_FEATURE_BLIT_SRC_BIT|VK_FORMAT_FEATURE_BLIT_DST_BIT|VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT;
    private static GlFramebufferPlan.Attachment attachment(ImageSubresourcePlan.Image image,long handle,int format,int aspect,GlFramebufferPlan.Category category,int mip,int layer){
        int target=image.type()==VK_IMAGE_TYPE_3D?0x806F:image.viewType()==VK_IMAGE_VIEW_TYPE_CUBE?0x8513:
            image.viewType()==VK_IMAGE_VIEW_TYPE_2D_ARRAY?0x8C1A:0x0DE1;
        return new GlFramebufferPlan.Attachment(0x1702,(int)handle,new Object(),target,mip,layer,false,1,
            image.mipWidth(mip),image.mipHeight(mip),image.samples()==1?0:image.samples(),true,format,category,aspect,handle,handle+100,true);
    }
    private static String limit(GlBlitPlan.Transfer transfer,ImageSubresourcePlan.Image source,ImageSubresourcePlan.Image destination,int sourceFeatures,int destinationFeatures){
        return ImageBlitPlan.limitation(transfer,source,transfer.source().format(),transfer.source().aspect(),USAGE,
            destination,transfer.destination().format(),transfer.destination().aspect(),USAGE,sourceFeatures,destinationFeatures);
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        for(int count:new int[]{1,2,4,8,16,32,64}){
            var image=new ImageSubresourcePlan.Image(16,8,1,2,1,VK_IMAGE_VIEW_TYPE_2D_ARRAY,count);
            check(image.samples()==count);
            try(MemoryStack stack=MemoryStack.stackPush()){
                var info=image.describe(VkImageCreateInfo.calloc(stack),VK_FORMAT_R8G8B8A8_UNORM,VK_IMAGE_TILING_OPTIMAL,USAGE);
                check(info.samples()==count && info.imageType()==VK_IMAGE_TYPE_2D && info.mipLevels()==1 && info.arrayLayers()==2);
                if(count>1){
                    invalid(image::requireHostTransfer);
                    invalid(()->image.describe(info,VK_FORMAT_BC4_UNORM_BLOCK,VK_IMAGE_TILING_OPTIMAL,USAGE));
                }else image.requireHostTransfer();
            }
        }
        check(ImageSubresourcePlan.restingLayout(VK_IMAGE_ASPECT_COLOR_BIT,USAGE)==VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        check(ImageSubresourcePlan.restingLayout(VK_IMAGE_ASPECT_DEPTH_BIT,VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT)==VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        check(ImageSubresourcePlan.restingLayout(VK_IMAGE_ASPECT_COLOR_BIT,VK_IMAGE_USAGE_SAMPLED_BIT|USAGE)==VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        check(ImageSubresourcePlan.restingLayout(VK_IMAGE_ASPECT_DEPTH_BIT|VK_IMAGE_ASPECT_STENCIL_BIT,VK_IMAGE_USAGE_SAMPLED_BIT)==VK_IMAGE_LAYOUT_DEPTH_STENCIL_READ_ONLY_OPTIMAL);
        check(ImageSubresourcePlan.restingLayout(VK_IMAGE_ASPECT_COLOR_BIT,VK_IMAGE_USAGE_TRANSFER_DST_BIT)==VK_IMAGE_LAYOUT_GENERAL);
        check(ImageBlitPlan.vkFilter(GlBlitPlan.NEAREST)==VK_FILTER_NEAREST);
        check(ImageBlitPlan.vkFilter(GlBlitPlan.LINEAR)==VK_FILTER_LINEAR);
        invalid(()->ImageBlitPlan.vkFilter(0));
        var legacy=new ImageSubresourcePlan.Image(8,8,1,1,4,VK_IMAGE_VIEW_TYPE_2D);
        check(legacy.samples()==VK_SAMPLE_COUNT_1_BIT);
        for(int bad:new int[]{0,-1,3,5,65,128})invalid(()->new ImageSubresourcePlan.Image(8,8,1,1,1,VK_IMAGE_VIEW_TYPE_2D,bad));
        invalid(()->new ImageSubresourcePlan.Image(8,8,1,1,2,VK_IMAGE_VIEW_TYPE_2D,4));
        invalid(()->new ImageSubresourcePlan.Image(8,8,2,1,1,VK_IMAGE_VIEW_TYPE_3D,4));
        invalid(()->new ImageSubresourcePlan.Image(8,8,1,6,1,VK_IMAGE_VIEW_TYPE_CUBE,4));
        check(ImageSubresourcePlan.chooseSampleCount(0,1|4|8)==1);
        check(ImageSubresourcePlan.chooseSampleCount(1,1|4|8)==1);
        check(ImageSubresourcePlan.chooseSampleCount(2,1|4|8)==4);
        check(ImageSubresourcePlan.chooseSampleCount(3,1|4|8)==4);
        check(ImageSubresourcePlan.chooseSampleCount(5,1|4|8)==8);
        check(ImageSubresourcePlan.chooseSampleCount(9,1|4|8)==0);
        check(ImageSubresourcePlan.chooseSampleCount(0,0)==0);
        check(ImageSubresourcePlan.chooseSampleCount(Integer.MAX_VALUE,127)==0);
        invalid(()->ImageSubresourcePlan.chooseSampleCount(-1,127));
        var ms=new ImageSubresourcePlan.Image(16,16,1,2,1,VK_IMAGE_VIEW_TYPE_2D_ARRAY,4);
        var single=new ImageSubresourcePlan.Image(16,16,1,2,1,VK_IMAGE_VIEW_TYPE_2D_ARRAY);
        var src=attachment(ms,10,VK_FORMAT_R8G8B8A8_UNORM,VK_IMAGE_ASPECT_COLOR_BIT,GlFramebufferPlan.Category.UNORM,0,1);
        var dst=attachment(single,20,VK_FORMAT_R8G8B8A8_UNORM,VK_IMAGE_ASPECT_COLOR_BIT,GlFramebufferPlan.Category.UNORM,0,0);
        var from=new GlBlitPlan.Rect(2,3,10,11);
        var to=new GlBlitPlan.Rect(4,5,12,13);
        var resolve=new GlBlitPlan.Transfer(GlBlitPlan.Mode.RESOLVE,src,dst,VK_IMAGE_ASPECT_COLOR_BIT,from,to,GlBlitPlan.NEAREST);
        check(limit(resolve,ms,single,0,0)==null);
        try(MemoryStack stack=MemoryStack.stackPush()){
            var region=VkImageResolve.calloc(stack);
            check(resolve.describeResolve(region));
            check(region.srcSubresource().mipLevel()==0 && region.srcSubresource().baseArrayLayer()==1 && region.srcSubresource().layerCount()==1);
            check(region.dstSubresource().baseArrayLayer()==0 && region.srcOffset().x()==2 && region.dstOffset().y()==5);
            check(region.extent().width()==8 && region.extent().height()==8 && region.extent().depth()==1);
            var msDst=attachment(ms,30,VK_FORMAT_R8G8B8A8_UNORM,VK_IMAGE_ASPECT_COLOR_BIT,GlFramebufferPlan.Category.UNORM,0,0);
            var copy=new GlBlitPlan.Transfer(GlBlitPlan.Mode.COPY,src,msDst,VK_IMAGE_ASPECT_COLOR_BIT,from,to,GlBlitPlan.NEAREST);
            check(limit(copy,ms,ms,0,0)==null);
            var copyInfo=VkImageCopy.calloc(stack);
            check(copy.describeCopy(copyInfo) && copyInfo.srcSubresource().baseArrayLayer()==1 && copyInfo.extent().width()==8);
            check(limit(new GlBlitPlan.Transfer(GlBlitPlan.Mode.COPY,src,dst,VK_IMAGE_ASPECT_COLOR_BIT,from,to,GlBlitPlan.NEAREST),ms,single,0,0)!=null);
            var singleSrc=attachment(single,40,VK_FORMAT_R8G8B8A8_UNORM,VK_IMAGE_ASPECT_COLOR_BIT,GlFramebufferPlan.Category.UNORM,0,1);
            var flipped=new GlBlitPlan.Rect(12,13,4,5);
            var blit=new GlBlitPlan.Transfer(GlBlitPlan.Mode.BLIT,singleSrc,dst,VK_IMAGE_ASPECT_COLOR_BIT,from,flipped,GlBlitPlan.LINEAR);
            check(limit(blit,single,single,FEATURES,FEATURES)==null);
            var blitInfo=VkImageBlit.calloc(stack);
            check(blit.describeBlit(blitInfo));
            check(blitInfo.srcOffsets(0).x()==2 && blitInfo.dstOffsets(0).x()==12 && blitInfo.dstOffsets(1).x()==4);
            check(blitInfo.srcOffsets(0).z()==0 && blitInfo.srcOffsets(1).z()==1);
            check(limit(blit,single,single,FEATURES & ~VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT,FEATURES)!=null);
            check(limit(blit,single,single,FEATURES,0)!=null);
            check(limit(blit,ms,single,FEATURES,FEATURES)!=null);
            check(limit(new GlBlitPlan.Transfer(GlBlitPlan.Mode.RESOLVE,src,dst,VK_IMAGE_ASPECT_COLOR_BIT,from,flipped,GlBlitPlan.NEAREST),ms,single,FEATURES,FEATURES)!=null);
            check(limit(new GlBlitPlan.Transfer(GlBlitPlan.Mode.RESOLVE,src,dst,VK_IMAGE_ASPECT_COLOR_BIT,from,new GlBlitPlan.Rect(0,0,4,4),GlBlitPlan.NEAREST),ms,single,FEATURES,FEATURES)!=null);
            check(limit(new GlBlitPlan.Transfer(GlBlitPlan.Mode.RESOLVE,singleSrc,msDst,VK_IMAGE_ASPECT_COLOR_BIT,from,to,GlBlitPlan.NEAREST),single,ms,FEATURES,FEATURES)!=null);
            int both=VK_IMAGE_ASPECT_DEPTH_BIT|VK_IMAGE_ASPECT_STENCIL_BIT;
            var depthSrc=attachment(ms,50,VK_FORMAT_D24_UNORM_S8_UINT,both,GlFramebufferPlan.Category.DEPTH_STENCIL,0,0);
            var depthDst=attachment(ms,60,VK_FORMAT_D24_UNORM_S8_UINT,both,GlFramebufferPlan.Category.DEPTH_STENCIL,0,0);
            for(int aspect:new int[]{VK_IMAGE_ASPECT_DEPTH_BIT,VK_IMAGE_ASPECT_STENCIL_BIT}){
                var depthCopy=new GlBlitPlan.Transfer(GlBlitPlan.Mode.COPY,depthSrc,depthDst,aspect,from,to,GlBlitPlan.NEAREST);
                check(limit(depthCopy,ms,ms,0,0)==null);
                depthCopy.describeCopy(copyInfo);
                check(copyInfo.srcSubresource().aspectMask()==aspect && copyInfo.dstSubresource().aspectMask()==aspect);
                var resolveDepth=new GlBlitPlan.Transfer(GlBlitPlan.Mode.RESOLVE,depthSrc,depthDst,aspect,from,to,GlBlitPlan.NEAREST);
                check(limit(resolveDepth,ms,ms,FEATURES,FEATURES)!=null);
            }
            check(limit(new GlBlitPlan.Transfer(GlBlitPlan.Mode.COPY,depthSrc,depthDst,both,from,to,GlBlitPlan.NEAREST),ms,ms,FEATURES,FEATURES)!=null);
            var outOfBounds=new GlBlitPlan.Transfer(GlBlitPlan.Mode.RESOLVE,src,dst,VK_IMAGE_ASPECT_COLOR_BIT,new GlBlitPlan.Rect(-1,0,7,8),to,GlBlitPlan.NEAREST);
            check(limit(outOfBounds,ms,single,FEATURES,FEATURES)!=null);
            var same=new GlBlitPlan.Transfer(GlBlitPlan.Mode.COPY,singleSrc,singleSrc,VK_IMAGE_ASPECT_COLOR_BIT,from,from,GlBlitPlan.NEAREST);
            check(limit(same,single,single,FEATURES,FEATURES)!=null);
            check(ImageBlitPlan.limitation(resolve,ms,src.format(),src.aspect(),0,single,dst.format(),dst.aspect(),USAGE,FEATURES,FEATURES)!=null);
            var badFormat=new GlBlitPlan.Transfer(GlBlitPlan.Mode.RESOLVE,src,attachment(single,70,VK_FORMAT_R16G16B16A16_SFLOAT,VK_IMAGE_ASPECT_COLOR_BIT,GlFramebufferPlan.Category.FLOAT,0,0),VK_IMAGE_ASPECT_COLOR_BIT,from,to,GlBlitPlan.NEAREST);
            check(limit(badFormat,ms,single,FEATURES,FEATURES)!=null);
        }
        System.out.println("PASS MSAA allocation/sample selection/physical copy-blit-resolve assertions="+assertions);
    }
}
