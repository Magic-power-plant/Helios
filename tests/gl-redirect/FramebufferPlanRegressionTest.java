package test.glredirect;

import net.vulkanmod.integration.opengl.*;
import net.vulkanmod.integration.opengl.GlFramebufferPlan.*;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import java.util.*;
import static net.vulkanmod.integration.opengl.GlFramebufferPlan.*;
import static org.lwjgl.vulkan.VK10.*;

/** Host-only tests of the exact plans consumed by future GL FBO/backend wiring. */
public final class FramebufferPlanRegressionTest {
    private static int assertions;
    private static void check(boolean ok,String why){assertions++;if(!ok)throw new AssertionError(why);}
    private static Attachment image(Object identity,int target,int layer,boolean layered,int count,int width,int height,int samples,Category type,int format,int aspect,long handle){
        return new Attachment(target==0?0x8D41:0x1702,7,identity,target,target==0?0:1,layer,layered,count,width,height,samples,true,format,type,aspect,handle,handle+100,true);
    }
    private static Attachment color(int width,int height,int samples,Category type,int format,long handle){return image(new Object(),0x0DE1,0,false,1,width,height,samples,type,format,VK_IMAGE_ASPECT_COLOR_BIT,handle);}
    private static int[] route(int... values){int[] out=new int[8];System.arraycopy(values,0,out,0,values.length);return out;}
    private static GlFramebufferPlan plan(Attachment[] colors,int[] route,int read){
        var result=GlFramebufferPlan.build(false,true,colors,null,null,route,read,false);
        check(result.complete(),"complete FBO: "+result);return result.plan();
    }
    private static GlBlitPlan.Result blit(GlFramebufferPlan from,GlFramebufferPlan to,GlBlitPlan.Rect a,GlBlitPlan.Rect b,int mask,int filter){return GlBlitPlan.prepare(from,to,a,b,mask,filter,null);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        Attachment a=color(64,32,0,Category.FLOAT,VK_FORMAT_R32G32B32A32_SFLOAT,10);
        Attachment b=color(32,64,0,Category.SINT,VK_FORMAT_R32G32B32A32_SINT,20);
        Attachment[] colors=new Attachment[8];colors[2]=b;colors[7]=a;
        int[] routes=route(COLOR_ATTACHMENT0+7,NONE,COLOR_ATTACHMENT0+2);
        GlFramebufferPlan p=plan(colors,routes,COLOR_ATTACHMENT0+7);
        check(p.width()==32&&p.height()==32,"unequal dimensions allowed; intersect extents");
        check(p.outputCount()==3&&p.outputFormats().length==3,"trim only trailing NONE, preserve middle hole");
        check(plan(new Attachment[]{a,null,null,null,null,null,null,null},route(COLOR_ATTACHMENT0),NONE).outputCount()==1,"one draw output does not require eight Vulkan outputs");
        check(plan(new Attachment[]{a,null,null,null,null,null,null,null},route(NONE,NONE,NONE,NONE,NONE,NONE,NONE,COLOR_ATTACHMENT0),NONE).outputCount()==8,"highest enabled location seven requires eight outputs");
        check(plan(new Attachment[]{a,null,null,null,null,null,null,null},route(),NONE).outputCount()==0,"all NONE means zero Vulkan color outputs");
        check(p.references()[0]==1&&p.references()[1]==VK_ATTACHMENT_UNUSED&&p.references()[2]==0,"physical compression preserves output locations");
        check(p.readColor()==a&&p.colorAtLocation(2)==b,"read and draw selections independent");
        colors[7]=null;routes[0]=NONE;
        check(p.colorAtLocation(0)==a&&p.drawBuffers()[0]==COLOR_ATTACHMENT0+7,"input defensive copies");
        int[] referenceCopy=p.references();referenceCopy[0]=99;check(p.references()[0]==1,"references defensive copy");
        check(p.colorFormats()[1]==VK_FORMAT_UNDEFINED&&p.colorFormats()[2]==b.format(),"format holes retained");
        try(MemoryStack stack=MemoryStack.stackPush()){
            var descriptions=VkAttachmentDescription.calloc(2,stack);
            check(p.describeAttachments(descriptions),"physical attachment descriptions built");
            check(descriptions.get(0).format()==b.format()&&descriptions.get(1).format()==a.format(),"description order matches physical refs");
            check(descriptions.get(0).samples()==VK_SAMPLE_COUNT_1_BIT&&descriptions.get(0).loadOp()==VK_ATTACHMENT_LOAD_OP_LOAD,"sample zero maps one with no implicit clear");
            var refs=VkAttachmentReference.calloc(8,stack);check(p.describeReferences(refs),"legacy refs built");
            check(refs.get(0).attachment()==1&&refs.get(1).attachment()==VK_ATTACHMENT_UNUSED&&refs.get(2).attachment()==0,"actual refs exact");
            var dynamic=VkRenderingAttachmentInfo.calloc(8,stack);check(p.describeRendering(dynamic),"dynamic attachments built");
            check(dynamic.get(0).imageView()==110&&dynamic.get(1).imageView()==0&&dynamic.get(2).imageView()==120,"dynamic holes not compressed");
            boolean[] enabled=new boolean[8];Arrays.fill(enabled,true);int[] masks={1,2,4,8,15,15,15,15};
            var blend=VkPipelineColorBlendAttachmentState.calloc(8,stack);
            check(p.describeBlend(blend,enabled,masks,VK_BLEND_FACTOR_SRC_ALPHA,VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA,VK_BLEND_OP_ADD,VK_BLEND_FACTOR_ONE,VK_BLEND_FACTOR_ZERO,VK_BLEND_OP_SUBTRACT),"blend built");
            check(blend.get(0).blendEnable()&&blend.get(0).colorWriteMask()==1,"float indexed mask");
            check(!blend.get(1).blendEnable()&&blend.get(1).colorWriteMask()==0,"NONE slot disabled");
            check(!blend.get(2).blendEnable()&&blend.get(2).colorWriteMask()==4,"integer blend disabled without losing indexed mask");
            check(blend.get(0).alphaBlendOp()==VK_BLEND_OP_SUBTRACT,"shared factors and alpha equation exact");
            check(!p.describeReferences(VkAttachmentReference.calloc(2,stack)),"short destination rejected");
        }
        Attachment[] empty=new Attachment[8];
        check(GlFramebufferPlan.build(false,true,empty,null,null,route(),NONE,false).status()==MISSING_ATTACHMENT,"no images incomplete");
        empty[0]=a;
        check(GlFramebufferPlan.build(false,true,empty,null,null,route(COLOR_ATTACHMENT0+1),NONE,false).status()==INCOMPLETE_DRAW_BUFFER,"3.3 draw completeness");
        check(GlFramebufferPlan.build(false,true,empty,null,null,route(COLOR_ATTACHMENT0),COLOR_ATTACHMENT0+1,false).status()==INCOMPLETE_READ_BUFFER,"3.3 read completeness");
        check(drawBuffers(false,empty,new int[]{COLOR_ATTACHMENT0,COLOR_ATTACHMENT0}).error()==INVALID_OPERATION,"duplicate draw target");
        check(drawBuffers(false,empty,new int[]{NONE,NONE}).ok(),"duplicate NONE permitted");
        check(drawBuffers(false,empty,new int[9]).error()==INVALID_VALUE,"too many outputs");
        check(drawBuffer(false,empty,BACK).error()==INVALID_OPERATION,"BACK invalid on FBO");
        check(drawBuffer(false,empty,COLOR_ATTACHMENT0+8).error()==INVALID_VALUE,"DrawBuffer beyond attachment limit");
        check(drawBuffers(false,empty,new int[]{COLOR_ATTACHMENT0+8}).error()==INVALID_OPERATION,"DrawBuffers limit error version distinction");
        Attachment[] defaults=new Attachment[4];defaults[2]=a;
        check(drawBuffer(true,defaults,BACK).ok()&&drawBuffer(true,defaults,BACK).buffers()[0]==BACK_LEFT,"single DrawBuffer BACK resolves default image");
        check(drawBuffers(true,defaults,new int[]{BACK}).error()==INVALID_ENUM,"DrawBuffers rejects BACK alias");
        check(readBuffer(true,defaults,BACK).buffers()[0]==BACK_LEFT,"default read BACK distinct from user attachment");
        defaults[0]=a;
        check(readBuffer(true,defaults,FRONT_AND_BACK).buffers()[0]==FRONT_LEFT,"ReadBuffer FRONT_AND_BACK is front-left in GL3.3 p221");
        check(drawBuffer(true,defaults,FRONT_AND_BACK).limit()!=null,"multi-image default alias explicitly limited, not reduced");
        check(drawBuffers(true,defaults,new int[]{COLOR_ATTACHMENT0}).error()==INVALID_OPERATION,"user attachment on default FBO refused");
        check(readBuffer(false,empty,COLOR_ATTACHMENT0+8).error()==INVALID_ENUM,"ReadBuffer beyond defined color attachment token range");
        defaults[0]=null;
        check(drawBuffer(true,defaults,NONE).buffers()[0]==NONE,"default NONE no output");
        check(GlFramebufferPlan.build(true,false,defaults,null,null,route(BACK_LEFT),BACK_LEFT,false).status()==UNDEFINED,"absent default framebuffer");
        var dp=GlFramebufferPlan.build(true,true,defaults,null,null,route(BACK_LEFT),BACK_LEFT,false);
        check(dp.complete()&&dp.plan().readColor()==a,"default backing selects actual BACK image");
        Attachment[] mixed=new Attachment[8];mixed[0]=a;mixed[1]=color(64,32,4,Category.FLOAT,a.format(),30);
        check(GlFramebufferPlan.build(false,true,mixed,null,null,route(COLOR_ATTACHMENT0),NONE,false).status()==INCOMPLETE_MULTISAMPLE,"sample mismatch");
        Attachment layered=image(new Object(),0x8C1A,0,true,6,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,40);
        mixed[1]=layered;
        check(GlFramebufferPlan.build(false,true,mixed,null,null,route(COLOR_ATTACHMENT0),NONE,false).status()==INCOMPLETE_LAYER_TARGETS,"mixed layered/nonlayered");
        Attachment[] array=new Attachment[8];array[0]=layered;
        var layeredResult=GlFramebufferPlan.build(false,true,array,null,null,route(COLOR_ATTACHMENT0),COLOR_ATTACHMENT0,false);
        check(layeredResult.complete()&&layeredResult.plan().layered()&&layeredResult.limit()==null,"whole-layered preserved with layer-zero raster and all-layer clear semantics");
        Attachment bad=image(new Object(),0x0DE1,0,false,1,0,1,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,50);
        array[0]=bad;check(GlFramebufferPlan.build(false,true,array,null,null,route(),NONE,false).status()==INCOMPLETE_ATTACHMENT,"zero width incomplete");

        Object aliasIdentity=new Object();
        Attachment[] aliases=new Attachment[8];
        aliases[0]=image(aliasIdentity,0x8C1A,2,false,1,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,201);
        aliases[1]=image(aliasIdentity,0x8C1A,2,false,1,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,201);
        var aliasResult=GlFramebufferPlan.build(false,true,aliases,null,null,route(COLOR_ATTACHMENT0,COLOR_ATTACHMENT0+1),NONE,false);
        check(aliasResult.complete(),"native alias limitation must not fabricate GL incomplete status");
        check(aliasResult.plan().backendLimitation()!=null,"same mip/layer overlapping attachment alias rejected by production preflight");
        aliases[1]=image(aliasIdentity,0x8C1A,3,false,1,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,201);
        check(plan(aliases,route(COLOR_ATTACHMENT0,COLOR_ATTACHMENT0+1),NONE).backendLimitation()==null,"disjoint layers allowed");
        Attachment otherMip=new Attachment(0x1702,7,aliasIdentity,0x8C1A,2,2,false,1,16,16,0,true,a.format(),Category.FLOAT,VK_IMAGE_ASPECT_COLOR_BIT,201,301,true);
        aliases[1]=otherMip;
        check(plan(aliases,route(COLOR_ATTACHMENT0,COLOR_ATTACHMENT0+1),NONE).backendLimitation()==null,"different mips allowed");
        aliases[0]=image(aliasIdentity,0x8C1A,0,true,6,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,201);
        aliases[1]=image(aliasIdentity,0x8C1A,4,true,3,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,201);
        check(plan(aliases,route(COLOR_ATTACHMENT0,COLOR_ATTACHMENT0+1),NONE).backendLimitation()!=null,"overlapping layered intervals rejected");
        aliases[1]=image(aliasIdentity,0x8C1A,6,true,3,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,201);
        check(plan(aliases,route(COLOR_ATTACHMENT0,COLOR_ATTACHMENT0+1),NONE).backendLimitation()==null,"adjacent layered intervals allowed");
        int[] masks=new int[8];Arrays.fill(masks,15);
        var signed=GlClearPlan.prepare(p,GlClearPlan.COLOR,2,GlClearPlan.Value.signed(-1,7,Integer.MIN_VALUE,4),masks,true,255,null);
        check(signed.ok(),"signed clear chosen by routed drawbuffer");
        try(MemoryStack stack=MemoryStack.stackPush()){
            var clear=VkClearAttachment.calloc(1,stack);var rect=VkClearRect.calloc(stack);
            check(signed.plan().describe(clear,rect),"typed signed struct");
            check(clear.get(0).colorAttachment()==2&&clear.get(0).clearValue().color().int32(0)==-1&&clear.get(0).clearValue().color().int32(2)==Integer.MIN_VALUE,"signed raw values retained");
            check(rect.rect().extent().width()==32,"intersection clear extent");
            var floatClear=GlClearPlan.prepare(p,GlClearPlan.COLOR,0,GlClearPlan.Value.floating(-2,3,0.5f,1),masks,true,255,new GlClearPlan.Rect(-4,8,16,100));
            check(floatClear.ok()&&floatClear.plan().describe(clear,rect),"float clear and scissor struct");
            check(clear.get(0).clearValue().color().float32(0)==-2&&rect.rect().offset().x()==0&&rect.rect().extent().width()==12&&rect.rect().extent().height()==24,"float HDR preserved, scissor clipped");
            var fullLayers=GlClearPlan.prepare(layeredResult.plan(),GlClearPlan.COLOR,0,GlClearPlan.Value.floating(0,0,0,0),masks,true,255,null);
            check(fullLayers.plan().describe(clear,rect)&&rect.layerCount()==6,"whole-layer clear all layers");
        }
        Attachment[] twoLayers=new Attachment[8];
        twoLayers[0]=image(new Object(),0x8C1A,0,true,2,64,64,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,41);
        var twoLayerPlan=plan(twoLayers,route(COLOR_ATTACHMENT0),NONE);
        var clearInFramebuffer=GlClearPlan.prepare(twoLayerPlan,GlClearPlan.COLOR,0,GlClearPlan.Value.floating(1,2,3,4),masks,true,255,new GlClearPlan.Rect(3,5,7,11)).plan();
        try(MemoryStack stack=MemoryStack.stackPush()){
            var clear=VkClearAttachment.calloc(1,stack);var rectOut=VkClearRect.calloc(stack);
            check(clearInFramebuffer.describeOneInFramebuffer(0,clear,rectOut,64,64,2),"actual framebuffer description accepts full two-layer clear");
            check(rectOut.rect().offset().x()==3&&rectOut.rect().offset().y()==48
                    &&rectOut.rect().extent().width()==7&&rectOut.rect().extent().height()==11,"production GL-to-Vulkan clear rectangle uses y=64-5-11");
            check(rectOut.baseArrayLayer()==0&&rectOut.layerCount()==2,"actual framebuffer clear retains both layers");
            org.lwjgl.system.MemoryUtil.memSet(clear.address(),0x5a,VkClearAttachment.SIZEOF);
            org.lwjgl.system.MemoryUtil.memSet(rectOut.address(),0x6b,VkClearRect.SIZEOF);
            byte[] beforeClear=structBytes(clear.address(),VkClearAttachment.SIZEOF),beforeRect=structBytes(rectOut.address(),VkClearRect.SIZEOF);
            check(!clearInFramebuffer.describeOneInFramebuffer(0,clear,rectOut,64,64,1),"clear exceeding framebuffer layer count rejected");
            check(Arrays.equals(beforeClear,structBytes(clear.address(),VkClearAttachment.SIZEOF))&&Arrays.equals(beforeRect,structBytes(rectOut.address(),VkClearRect.SIZEOF)),"layer rejection preserves every output sentinel byte");
            check(!clearInFramebuffer.describeOneInFramebuffer(0,clear,rectOut,9,64,2),"rectangle exceeding framebuffer width rejected");
            check(Arrays.equals(beforeClear,structBytes(clear.address(),VkClearAttachment.SIZEOF))&&Arrays.equals(beforeRect,structBytes(rectOut.address(),VkClearRect.SIZEOF)),"width rejection preserves every output sentinel byte");
            check(!clearInFramebuffer.describeOneInFramebuffer(0,clear,rectOut,64,15,2),"rectangle exceeding framebuffer height rejected");
            check(Arrays.equals(beforeClear,structBytes(clear.address(),VkClearAttachment.SIZEOF))&&Arrays.equals(beforeRect,structBytes(rectOut.address(),VkClearRect.SIZEOF)),"height rejection preserves every output sentinel byte");
            check(!clearInFramebuffer.describeOneInFramebuffer(0,clear,rectOut,-1,64,2),"negative framebuffer extent rejected");
            check(!clearInFramebuffer.describeOneInFramebuffer(1,clear,rectOut,64,64,2),"invalid selected clear index rejected");
            check(Arrays.equals(beforeClear,structBytes(clear.address(),VkClearAttachment.SIZEOF))&&Arrays.equals(beforeRect,structBytes(rectOut.address(),VkClearRect.SIZEOF)),"all invalid-framebuffer descriptions preserve sentinel bytes");
        }
        masks[2]=0;check(GlClearPlan.prepare(p,GlClearPlan.COLOR,2,GlClearPlan.Value.signed(1,2,3,4),masks,true,255,null).plan().empty(),"zero mask noop");
        masks[2]=3;var partial=GlClearPlan.prepare(p,GlClearPlan.COLOR,2,GlClearPlan.Value.signed(1,2,3,4),masks,true,255,null);
        check(partial.error()==INVALID_OPERATION&&partial.limit()!=null&&partial.plan()==null,"partial mask explicit unsupported");
        masks[2]=15;
        var mismatch=GlClearPlan.prepare(p,GlClearPlan.COLOR,2,GlClearPlan.Value.floating(1,2,3,4),masks,true,255,null);
        check(mismatch.error()==0&&mismatch.limit()!=null,"undefined typed mismatch not fabricated GL error");
        check(GlClearPlan.prepare(p,GlClearPlan.COLOR,8,GlClearPlan.Value.floating(0,0,0,0),masks,true,255,null).error()==INVALID_VALUE,"invalid clear index");
        check(GlClearPlan.prepare(p,GlClearPlan.COLOR,1,GlClearPlan.Value.floating(0,0,0,0),masks,true,255,null).plan().empty(),"NONE clear noop");
        check(GlClearPlan.prepare(p,0xdead,0,GlClearPlan.Value.floating(0),masks,true,255,null).error()==INVALID_ENUM,"unknown clear buffer");
        Attachment[] uintImages=new Attachment[8];uintImages[0]=color(32,32,0,Category.UINT,VK_FORMAT_R32G32B32A32_UINT,60);
        var uintPlan=plan(uintImages,route(COLOR_ATTACHMENT0),COLOR_ATTACHMENT0);
        try(MemoryStack stack=MemoryStack.stackPush()){
            var clear=VkClearAttachment.calloc(1,stack);var rect=VkClearRect.calloc(stack);
            var result=GlClearPlan.prepare(uintPlan,GlClearPlan.COLOR,0,GlClearPlan.Value.unsigned(-1,Integer.MIN_VALUE,0,1),masks,true,255,null);
            check(result.ok()&&result.plan().describe(clear,rect),"unsigned struct");
            check(clear.get(0).clearValue().color().uint32(0)==-1&&clear.get(0).clearValue().color().uint32(1)==Integer.MIN_VALUE,"unsigned bits unmodified");
        }
        Attachment ds=image(new Object(),0,0,false,1,32,32,0,Category.DEPTH_STENCIL,VK_FORMAT_D24_UNORM_S8_UINT,VK_IMAGE_ASPECT_DEPTH_BIT|VK_IMAGE_ASPECT_STENCIL_BIT,70);
        var dsPlan=GlFramebufferPlan.build(false,true,new Attachment[8],ds,ds,route(),NONE,false).plan();
        check(dsPlan!=null&&dsPlan.depthIndex()==dsPlan.stencilIndex(),"shared depth stencil physical view");
        check(dsPlan.backendLimitation()==null,"deduplicated shared depth stencil not treated as alias");
        try(MemoryStack stack=MemoryStack.stackPush()){
            var clear=VkClearAttachment.calloc(1,stack);var rect=VkClearRect.calloc(stack);
            var result=GlClearPlan.prepare(dsPlan,GlClearPlan.DEPTH_STENCIL,0,GlClearPlan.Value.depthStencil(3,0x123),masks,true,255,null);
            check(result.ok()&&result.plan().describe(clear,rect),"combined clear struct");
            check(clear.get(0).aspectMask()==(VK_IMAGE_ASPECT_DEPTH_BIT|VK_IMAGE_ASPECT_STENCIL_BIT)&&clear.get(0).clearValue().depthStencil().depth()==1&&clear.get(0).clearValue().depthStencil().stencil()==0x23,"depth clamp stencil mask");
        }
        Attachment depthOnly=image(new Object(),0x8C1A,0,true,6,32,32,0,Category.DEPTH,VK_FORMAT_D32_SFLOAT,VK_IMAGE_ASPECT_DEPTH_BIT,71);
        Attachment stencilOnly=image(new Object(),0x8C1A,0,true,3,32,32,0,Category.STENCIL,VK_FORMAT_S8_UINT,VK_IMAGE_ASPECT_STENCIL_BIT,72);
        var differentLayers=GlFramebufferPlan.build(false,true,new Attachment[8],depthOnly,stencilOnly,route(),NONE,false);
        check(differentLayers.complete()&&differentLayers.plan().layers()==3,"different layered counts remain complete with minimum raster extent");
        check(GlFramebufferPlan.build(false,true,new Attachment[8],depthOnly,stencilOnly,route(),NONE,true).status()==UNSUPPORTED,"legacy separate depth stencil unsupported");
        try(MemoryStack stack=MemoryStack.stackPush()){
            var clear=VkClearAttachment.calloc(2,stack);var rectOut=VkClearRect.calloc(stack);
            var result=GlClearPlan.prepare(differentLayers.plan(),GlClearPlan.DEPTH_STENCIL,0,GlClearPlan.Value.depthStencil(0.5f,7),masks,true,255,null);
            check(result.ok()&&result.plan().clears().size()==2,"separate depth stencil clear planned");
            check(!result.plan().describe(clear,rectOut),"different layer counts cannot share one VkClearRect");
            check(result.plan().describeOne(0,clear,rectOut)&&rectOut.layerCount()==6,"depth clears all six layers");
            check(result.plan().describeOne(1,clear,rectOut)&&rectOut.layerCount()==3,"stencil clears all three layers");
        }
        check(GlClearPlan.prepare(dsPlan,GlClearPlan.DEPTH,0,GlClearPlan.Value.floating(1),masks,false,255,null).plan().empty(),"depth writemask noop");
        check(GlClearPlan.prepare(dsPlan,GlClearPlan.STENCIL,0,GlClearPlan.Value.signed(1),masks,true,3,null).limit()!=null,"masked stencil unsupported");

        var noDepth=GlClearPlan.prepare(p,GlClearPlan.DEPTH,0,GlClearPlan.Value.floating(1),masks,true,255,null);
        check(noDepth.ok()&&noDepth.plan().empty(),"clearing absent depth is no-op, not fabricated error");
        check(GlClearPlan.prepare(p,GlClearPlan.DEPTH,1,GlClearPlan.Value.floating(1),masks,true,255,null).error()==INVALID_VALUE,"noncolor clear index must zero");
        check(GlClearPlan.prepare(p,GlClearPlan.DEPTH_STENCIL,0,GlClearPlan.Value.floating(1),masks,true,255,null).error()==INVALID_ENUM,"FI and vector buffer enums distinct");
        Attachment[] normImages=new Attachment[8];normImages[0]=color(32,32,0,Category.UNORM,VK_FORMAT_R8G8B8A8_UNORM,61);
        var norm=plan(normImages,route(COLOR_ATTACHMENT0),NONE);
        check(GlClearPlan.prepare(norm,GlClearPlan.COLOR,0,GlClearPlan.Value.floating(-1,2,0.5f,1),masks,true,255,null).plan().clears().get(0).value().floats()[0]==0,"UNORM clamps negative clear");
        check(GlClearPlan.prepare(norm,GlClearPlan.COLOR,0,GlClearPlan.Value.floating(-1,2,0.5f,1),masks,true,255,null).plan().clears().get(0).value().floats()[1]==1,"UNORM clamps high clear");
        Attachment[] src=new Attachment[8];src[0]=color(32,32,0,Category.FLOAT,a.format(),80);
        Attachment[] dst=new Attachment[8];dst[1]=color(32,32,0,Category.FLOAT,a.format(),90);dst[7]=color(32,32,0,Category.FLOAT,a.format(),100);
        var source=plan(src,route(COLOR_ATTACHMENT0),COLOR_ATTACHMENT0);
        var destination=plan(dst,route(COLOR_ATTACHMENT0+7,NONE,COLOR_ATTACHMENT0+1),NONE);
        var rect=new GlBlitPlan.Rect(0,0,16,16);
        var copyResult=blit(source,destination,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST);
        check(copyResult.ok()&&copyResult.plan().transfers().size()==2,"one read color copied to all draw destinations");
        try(MemoryStack stack=MemoryStack.stackPush()){
            var copy=VkImageCopy.calloc(stack);var transfer=copyResult.plan().transfers().get(0);
            check(transfer.mode()==GlBlitPlan.Mode.COPY&&transfer.destination()==dst[7]&&transfer.describeCopy(copy),"routed copy struct");
            check(copy.srcSubresource().mipLevel()==1&&copy.extent().width()==16,"copy mip exact");
            var flip=blit(source,destination,rect,new GlBlitPlan.Rect(16,0,0,16),GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST);
            var actual=VkImageBlit.calloc(stack);check(flip.ok()&&flip.plan().transfers().get(0).describeBlit(actual),"flip uses blit");
            check(actual.dstOffsets(0).x()==16&&actual.dstOffsets(1).x()==0,"flip endpoints retained");
            var scale=blit(source,destination,rect,new GlBlitPlan.Rect(0,0,32,32),GlBlitPlan.COLOR_BIT,GlBlitPlan.LINEAR);
            check(scale.ok()&&scale.plan().transfers().get(0).mode()==GlBlitPlan.Mode.BLIT,"scaling uses blit");
            src[0]=color(32,32,4,Category.FLOAT,a.format(),110);var ms=plan(src,route(COLOR_ATTACHMENT0),COLOR_ATTACHMENT0);
            var descriptions=VkAttachmentDescription.calloc(1,stack);
            check(ms.describeAttachments(descriptions)&&descriptions.get(0).samples()==VK_SAMPLE_COUNT_4_BIT,"actual MS attachment samples propagated");
            var result=blit(ms,destination,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST);var resolve=VkImageResolve.calloc(stack);
            check(result.ok()&&result.plan().transfers().get(0).describeResolve(resolve),"N->1 actual resolve struct");
            check(resolve.srcSubresource().mipLevel()==1&&resolve.srcSubresource().aspectMask()==VK_IMAGE_ASPECT_COLOR_BIT&&resolve.extent().width()==16,"resolve subresource exact");
            check(blit(ms,destination,rect,new GlBlitPlan.Rect(0,0,32,32),GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST).error()==INVALID_OPERATION,"MS scale GL error");
            check(blit(source,ms,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST).limit()!=null,"1->N explicit backend limitation");
        }
        Attachment[] cubeFace=new Attachment[8];cubeFace[0]=image(new Object(),0x8513,5,false,1,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,120);
        Attachment[] slice=new Attachment[8];slice[0]=image(new Object(),0x806F,2,false,1,32,32,0,Category.FLOAT,a.format(),VK_IMAGE_ASPECT_COLOR_BIT,130);
        var cubePlan=plan(cubeFace,route(COLOR_ATTACHMENT0),COLOR_ATTACHMENT0);
        var slicePlan=plan(slice,route(COLOR_ATTACHMENT0),COLOR_ATTACHMENT0);
        try(MemoryStack stack=MemoryStack.stackPush()){
            var copy=VkImageCopy.calloc(stack);
            var result=blit(cubePlan,slicePlan,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST);
            check(result.ok()&&result.plan().transfers().get(0).describeCopy(copy),"cube face to 3D slice copy described");
            check(copy.srcSubresource().baseArrayLayer()==5&&copy.dstSubresource().baseArrayLayer()==0&&copy.dstOffset().z()==2,"face layer and slice Z kept distinct");
            Attachment[] targetLayer=new Attachment[8];targetLayer[0]=layered;
            var targetPlan=plan(targetLayer,route(COLOR_ATTACHMENT0),COLOR_ATTACHMENT0);
            result=blit(source,targetPlan,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST);
            check(result.ok()&&result.plan().transfers().get(0).describeCopy(copy)&&copy.dstSubresource().baseArrayLayer()==0&&copy.dstSubresource().layerCount()==1,"whole-layered blit only layer zero");
        }
        Attachment msDepth=image(new Object(),0,0,false,1,32,32,4,Category.DEPTH,VK_FORMAT_D32_SFLOAT,VK_IMAGE_ASPECT_DEPTH_BIT,140);
        Attachment singleDepth=image(new Object(),0,0,false,1,32,32,0,Category.DEPTH,VK_FORMAT_D32_SFLOAT,VK_IMAGE_ASPECT_DEPTH_BIT,150);
        var msDepthPlan=GlFramebufferPlan.build(false,true,new Attachment[8],msDepth,null,route(),NONE,false).plan();
        var singleDepthPlan=GlFramebufferPlan.build(false,true,new Attachment[8],singleDepth,null,route(),NONE,false).plan();
        check(blit(msDepthPlan,singleDepthPlan,rect,rect,GlBlitPlan.DEPTH_BIT,GlBlitPlan.NEAREST).limit()!=null,"depth resolve explicit Vulkan limitation");
        check(blit(source,uintPlan,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST).error()==INVALID_OPERATION,"numeric category mismatch");
        check(blit(uintPlan,uintPlan,rect,new GlBlitPlan.Rect(16,16,32,32),GlBlitPlan.COLOR_BIT,GlBlitPlan.LINEAR).error()==INVALID_OPERATION,"integer linear invalid");
        check(blit(source,source,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST).error()==0&&blit(source,source,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST).limit()!=null,"undefined overlap rejected without fake GL error");
        check(blit(source,destination,rect,rect,GlBlitPlan.DEPTH_BIT,GlBlitPlan.LINEAR).error()==INVALID_OPERATION,"depth requires nearest");
        check(blit(source,destination,rect,rect,0x80000000,GlBlitPlan.NEAREST).error()==INVALID_VALUE,"unknown blit mask");
        check(blit(source,destination,rect,rect,GlBlitPlan.COLOR_BIT,0xdead).error()==INVALID_ENUM,"unknown filter");
        check(blit(source,destination,rect,rect,GlBlitPlan.DEPTH_BIT,GlBlitPlan.NEAREST).plan().empty(),"missing buffer bit ignored");
        check(blit(source,destination,new GlBlitPlan.Rect(-1,0,16,16),rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST).limit()!=null,"unsafe out of bounds transfer not submitted");
        var scissored=GlBlitPlan.prepare(source,destination,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST,new GlClearPlan.Rect(30,30,1,1));
        check(scissored.ok()&&scissored.plan().empty(),"disjoint scissor noop");
        check(GlBlitPlan.prepare(source,destination,rect,rect,GlBlitPlan.COLOR_BIT,GlBlitPlan.NEAREST,new GlClearPlan.Rect(0,0,4,4)).limit()!=null,"partial scissor needs exact clipping");
        if(args.length>0&&args[0].equals("--production-blend"))productionBlend();
        System.out.println("PASS real framebuffer/clear/blit plans assertions="+assertions);
    }

    private static byte[] structBytes(long address,int size){
        byte[] bytes=new byte[size];org.lwjgl.system.MemoryUtil.memByteBuffer(address,size).get(bytes);return bytes;
    }

    /** Optional: build/classes/java/main supplies the REAL production helper and
     * nested state codec. Reflection keeps the standalone plan suite independent
     * of engine classes; neither PipelineState outer initialization nor a GPU is used.
     */
    private static void productionBlend(){
        try(MemoryStack stack=MemoryStack.stackPush()){
            Class<?> infoType=Class.forName("net.vulkanmod.vulkan.shader.PipelineState$BlendInfo");
            Object info=infoType.getConstructor(boolean.class,int.class,int.class,int.class,int.class,int.class)
                    .newInstance(true,VK_BLEND_FACTOR_SRC_ALPHA,VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA,VK_BLEND_FACTOR_ONE,VK_BLEND_FACTOR_ZERO,VK_BLEND_OP_ADD);
            Class<?> codec=Class.forName("net.vulkanmod.vulkan.shader.PipelineState$BlendState");
            int packed=(int)codec.getMethod("getState",infoType).invoke(null,info);
            Class<?> helper=Class.forName("net.vulkanmod.vulkan.shader.ColorBlendAttachmentState");
            var configure=helper.getMethod("configure",VkPipelineColorBlendAttachmentState.class,int.class,int.class,int.class);
            var supported=helper.getMethod("supported",int[].class,int[].class,int[].class,boolean.class);
            var target=VkPipelineColorBlendAttachmentState.calloc(stack);
            configure.invoke(null,target,VK_FORMAT_R8G8B8A8_UNORM,packed,5);
            check(target.blendEnable()&&target.colorWriteMask()==5&&target.srcColorBlendFactor()==VK_BLEND_FACTOR_SRC_ALPHA,"production blend actual indexed mask/factors");
            configure.invoke(null,target,VK_FORMAT_R32_UINT,packed,15);
            check(!target.blendEnable()&&target.srcColorBlendFactor()==VK_BLEND_FACTOR_ZERO,"production integer clear reused-struct fields");
            configure.invoke(null,target,VK_FORMAT_UNDEFINED,packed,15);
            check(!target.blendEnable()&&target.colorWriteMask()==0,"production NONE slot disabled");
            configure.invoke(null,target,VK_FORMAT_R64_UINT,packed,15);
            check(!target.blendEnable(),"existing 64-bit integer backend preserved");
            int[] formats={VK_FORMAT_R8G8B8A8_UNORM,VK_FORMAT_R8G8B8A8_UNORM};int[] states={packed,packed};int[] masks={15,15};
            check((boolean)supported.invoke(null,formats,states,masks,false),"no independent feature equal states supported");
            masks[1]=3;check(!(boolean)supported.invoke(null,formats,states,masks,false),"mask mismatch rejected before pipeline creation");
            check((boolean)supported.invoke(null,formats,states,masks,true),"independent feature permits indexed masks");
            masks[1]=15;formats[1]=VK_FORMAT_UNDEFINED;
            check(!(boolean)supported.invoke(null,formats,states,masks,false),"sparse hole also obeys no independent state restriction");
            formats[1]=VK_FORMAT_R32_UINT;
            check(!(boolean)supported.invoke(null,formats,states,masks,false),"integer effective blend mismatch rejected");
            states[0]=states[1]=packed&~(1<<24);
            check((boolean)supported.invoke(null,formats,states,masks,false),"both disabled effective states compatible");
        }catch(ReflectiveOperationException error){throw new AssertionError("Production blend helper validation failed",error);}
    }
}
