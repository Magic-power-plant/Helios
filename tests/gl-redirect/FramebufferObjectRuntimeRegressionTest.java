package test.glredirect;

import java.nio.*;
import net.vulkanmod.gl.*;
import net.vulkanmod.integration.opengl.*;
import net.vulkanmod.vulkan.*;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.framebuffer.MainPassClearState;
import net.vulkanmod.vulkan.texture.*;
import static org.lwjgl.vulkan.VK10.*;

/** Real GL objects/context/plans; external GPU boundaries record descriptors and execution. */
public final class FramebufferObjectRuntimeRegressionTest {
    private static int assertions;
    private static final int FB=0x8D40,DRAW=0x8CA9,READ=0x8CA8,C0=0x8CE0,RBO=0x8D41,TWO=0xDE1;
    private static void check(boolean value){assertions++;if(!value)throw new AssertionError("FBO runtime assertion "+assertions+" events="+GlFrameSync.events);}
    private static void error(int value){check(VRenderSystem.getCompatState().errors().getAndClear()==value);}
    private static VulkanImage image(int w,int h,int d,int layers,int mips,int samples,int format){return new VulkanImage.Builder(w,h).setDepth(d).setArrayLayers(layers).setMipLevels(mips).setSamples(samples).setFormat(format).setUsage(VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT|VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT).createVulkanImage();}
    private static VkGlTexture texture(int name,int target,VulkanImage image){
        var t=VkGlTexture.fixture(name,target,image);
        for(int m=0;m<image.mipLevels;m++){
            if(target==0x8513)for(int face=0x8515;face<=0x851A;face++)t.define(face,m,Math.max(1,image.width>>m),Math.max(1,image.height>>m),1,0x8058);
            else t.define(target,m,Math.max(1,image.width>>m),Math.max(1,image.height>>m),target==0x806F?Math.max(1,image.depth>>m):target==0x8C1A?image.arrayLayers:1,0x8058);
        }return t;
    }
    private static int framebuffer(){int name=VkGlFramebuffer.genFramebufferId();check(!VkGlFramebuffer.isFramebuffer(name));VkGlFramebuffer.bindFramebuffer(FB,name);check(VkGlFramebuffer.isFramebuffer(name));return name;}
    private static void bind(int name){VkGlFramebuffer.bindFramebuffer(FB,name);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var state=VRenderSystem.getCompatState();state.reset();Renderer renderer=Renderer.getInstance();
        renderer.mainColor=image(32,32,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);renderer.mainDepth=image(32,32,1,1,1,1,VK_FORMAT_D16_UNORM);
        check(VkGlFramebuffer.validateDrawFramebuffer());
        check(VkGlFramebuffer.glCheckFramebufferStatus(FB) == GlFramebufferPlan.COMPLETE);
        check(renderer.mainColor.lastView == null);
        var firstColor = renderer.mainColor;
        var firstPlan = VkGlFramebuffer.drawPlan();
        check(firstPlan.readColor().view() != 0 && firstPlan == VkGlFramebuffer.readPlan());
        renderer.mainColor = image(32,32,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);
        check(VkGlFramebuffer.drawPlan().readColor().identity() == renderer.mainColor);
        renderer.mainColor = firstColor;
        check(firstPlan == VkGlFramebuffer.drawPlan());
        VkGlFramebuffer.readBuffer(0);
        check(VkGlFramebuffer.readPlan().readColor() == null);
        VkGlFramebuffer.readBuffer(GlFramebufferPlan.BACK);
        check(VkGlFramebuffer.readPlan().readColor().identity() == firstColor);
        verifyMainClears(renderer);
        int empty=framebuffer();check(VkGlFramebuffer.glCheckFramebufferStatus(FB)==0x8CD7);check(!VkGlFramebuffer.validateDrawFramebuffer());error(0x506);
        VkGlFramebuffer.bindFramebuffer(READ,999999);error(0x502);check(state.readFramebuffer()==empty);
        VkGlFramebuffer.deleteFramebuffer(999999);error(0);
        int draw=framebuffer();VulkanImage[] images=new VulkanImage[8];
        for(int i=0;i<8;i++){
            images[i]=image(i==1?8:16,i==1?8:16,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);texture(100+i,TWO,images[i]);
            VkGlFramebuffer.framebufferTexture2D(FB,C0+i,TWO,100+i,0);error(0);
        }
        bind(draw);check(VkGlFramebuffer.validateDrawFramebuffer());error(0);check(VkGlFramebuffer.glCheckFramebufferStatus(FB)==0x8CD5);
        check(VkGlFramebuffer.getFramebuffer(draw).getRenderPass().load==VK_ATTACHMENT_LOAD_OP_LOAD);
        VkGlFramebuffer.drawBuffers(new int[]{C0+7,0,C0});bind(draw);error(0);
        var plan=VkGlFramebuffer.drawPlan();check(plan!=null&&plan.width()==8&&plan.height()==8);check(plan.physicalAttachments().size()==8);
        check(plan.references()[0]==7&&plan.references()[1]==VK_ATTACHMENT_UNUSED&&plan.references()[2]==0);
        check(plan.colorAtLocation(0).objectName()==107&&plan.colorAtLocation(2).objectName()==100);
        check(plan == VkGlFramebuffer.readPlan());
        check(plan.physicalIndex(0) == 7 && plan.physicalIndex(1) == VK_ATTACHMENT_UNUSED);
        VkGlFramebuffer.readBuffer(C0+1);
        check(VkGlFramebuffer.drawPlan().readColor().identity() == images[1]);
        VkGlFramebuffer.readBuffer(C0);
        var stored = VkGlFramebuffer.drawPlan();
        bind(draw);
        check(stored == VkGlFramebuffer.drawPlan());
        var texture = VkGlTexture.getTexture(101);
        texture.define(TWO,0,4,8,1,0x8058);
        check(VkGlFramebuffer.drawPlan().width() == 4 && stored.width() == 8);
        texture.define(TWO,0,8,8,1,0x8058);
        check(VkGlFramebuffer.drawPlan().width() == 8);
        check(VkGlFramebuffer.getFramebuffer(draw).getFramebuffer().images[7]==images[7]);
        check(VkGlFramebuffer.getDrawBuffer(0)==C0+7&&VkGlFramebuffer.getDrawBuffer(1)==0);
        VkGlFramebuffer.drawBuffers(new int[]{C0,C0});error(0x502);check(VkGlFramebuffer.getDrawBuffer(0)==C0+7);
        VkGlFramebuffer.drawBuffer(C0+8);error(0x501);check(VkGlFramebuffer.getDrawBuffer(0)==C0+7);
        // READ target modification must never modify the draw object's attachments.
        int read=VkGlFramebuffer.genFramebufferId();VkGlFramebuffer.bindFramebuffer(READ,read);check(state.drawFramebuffer()==draw&&state.readFramebuffer()==read);
        var readImage=image(16,16,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);texture(200,TWO,readImage);
        VkGlFramebuffer.framebufferTexture2D(READ,C0,TWO,200,0);error(0);
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(READ,C0,0x8CD1)==200);
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(DRAW,C0,0x8CD1)==100);
        check(VkGlFramebuffer.getReadColorAttachment()==readImage);
        VkGlFramebuffer.bindFramebuffer(READ,0);check(VkGlFramebuffer.getReadColorAttachment()==renderer.mainColor);check(VkGlFramebuffer.getReadColorAttachment()!=images[0]);
        VkGlFramebuffer.bindFramebuffer(READ,read);check(VkGlFramebuffer.getReadColorSelection().identity()==readImage);
        // Route state belongs to each FBO and persists over bind changes.
        VkGlFramebuffer.readBuffer(C0);bind(draw);check(VkGlFramebuffer.getDrawBuffer(0)==C0+7);check(VkGlFramebuffer.getReadBuffer()==C0);
        // Generic clear preflights all selected outputs and uses draw-buffer locations.
        int clears=renderer.clears;VkGlFramebuffer.clearBufferfv(0x1800,0,new float[]{2,-1,.5f,1});error(0);check(renderer.clears==clears+1);
        check(renderer.clear.clears().get(0).location()==0);check(renderer.clear.clears().get(0).value().floats()[0]==1&&renderer.clear.clears().get(0).value().floats()[1]==0);
        state.setIndexedColorMask(2,true,false,true,true);clears=renderer.clears;VkGlFramebuffer.clear(0x4000);error(0x502);check(renderer.clears==clears);
        state.setIndexedColorMask(2,true,true,true,true);VkGlFramebuffer.clear(0x4000);error(0);check(renderer.clears==clears+2);
        VkGlFramebuffer.clear(0x80000000);error(0x501);
        // Original GL3.3 undefined typed conversions: reject before dereferencing ptr=1, no fabricated error.
        clears=renderer.clears;VkGlFramebuffer.clearBufferiv(0x1801,0,1L);error(0);VkGlFramebuffer.clearBufferuiv(0x1802,0,1L);error(0);VkGlFramebuffer.clearBufferfv(0x1802,0,1L);error(0);
        VkGlFramebuffer.clearBufferiv(0x1800,0,1L);error(0);check(renderer.clears==clears);
        VkGlFramebuffer.clearBufferfv(0xDEAD,0,1L);error(0x500);
        // Checked queries preserve outputs and caller NIO position/limit on all failures.
        int[] out={77};check(!VkGlFramebuffer.getFramebufferAttachmentParameteriv(FB,C0,0xDEAD,out));error(0x500);check(out[0]==77);
        IntBuffer io=IntBuffer.wrap(new int[]{9,10,11});io.position(1);io.limit(2);check(VkGlFramebuffer.getFramebufferAttachmentParameteriv(FB,C0+7,0x8CD1,io));check(io.get(1)==107&&io.position()==1&&io.limit()==2);
        check(!VkGlFramebuffer.getFramebufferAttachmentParameteriv(FB,C0,0x8CD1,io.asReadOnlyBuffer()));error(0x501);
        check(!VkGlFramebuffer.getFramebufferAttachmentParameteriv(0xDEAD,C0,0x8CD1,1L));error(0x500);
        // Blit routes one read source to every enabled output, with actual source/destination identity.
        VkGlFramebuffer.bindFramebuffer(READ,read);ImageUtil.submitted.clear();VkGlFramebuffer.glBlitFramebuffer(0,0,4,4,0,0,4,4,0x4000,0x2600);error(0);check(ImageUtil.submitted.size()==2);
        check(ImageUtil.submitted.get(0).source().identity()==readImage&&ImageUtil.submitted.get(0).destination().identity()==images[7]);check(ImageUtil.submitted.get(1).destination().identity()==images[0]);
        int submitted=ImageUtil.submitted.size();ImageUtil.allowed=false;VkGlFramebuffer.glBlitFramebuffer(0,0,4,4,0,0,4,4,0x4000,0x2600);error(0x502);check(ImageUtil.submitted.size()==submitted);ImageUtil.allowed=true;
        // Layer and mip attachment queries/views use exact selected subresources.
        int layered=framebuffer();var arrayImage=image(16,8,1,4,2,1,VK_FORMAT_R8G8B8A8_UNORM);texture(300,0x8C1A,arrayImage);
        VkGlFramebuffer.framebufferTextureLayer(FB,C0,300,1,2);bind(layered);error(0);plan=VkGlFramebuffer.drawPlan();check(plan.width()==8&&plan.height()==4&&plan.layers()==1);
        check(arrayImage.lastView[0]==VK_IMAGE_VIEW_TYPE_2D&&arrayImage.lastView[2]==1&&arrayImage.lastView[4]==2&&arrayImage.lastView[5]==1);
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD2)==1);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD4)==2);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8DA7)==0);
        VkGlFramebuffer.framebufferTexture(FB,C0,300,0);bind(layered);error(0);plan=VkGlFramebuffer.drawPlan();check(plan.layered()&&plan.layers()==4);check(arrayImage.lastView[0]==VK_IMAGE_VIEW_TYPE_2D_ARRAY&&arrayImage.lastView[5]==4);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8DA7)==1);
        VkGlFramebuffer.clearBufferfv(0x1800,0,new float[]{0,0,0,0});check(renderer.clear.clears().get(0).layers()==4);
        var volume=image(8,8,4,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);texture(301,0x806F,volume);VkGlFramebuffer.framebufferTexture3D(FB,C0,0x806F,301,0,3);bind(layered);error(0);check(volume.lastView[4]==3&&volume.lastView[5]==1);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD4)==3);
        var cube=image(8,8,1,6,1,1,VK_FORMAT_R8G8B8A8_UNORM);texture(302,0x8513,cube);VkGlFramebuffer.framebufferTexture2D(FB,C0,0x851A,302,0);bind(layered);error(0);check(cube.lastView[4]==5);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD3)==0x851A);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD4)==0);
        // Renderbuffer reserved names, storage sample count, output queries and failure preservation.
        int rb=VkGlRenderbuffer.genId();check(!VkGlRenderbuffer.isRenderbuffer(rb));VkGlRenderbuffer.bindRenderbuffer(RBO,rb);check(VkGlRenderbuffer.isRenderbuffer(rb));check(VkGlRenderbuffer.getRenderbufferParameteri(RBO,0x8D44)==0x1908);check(VkGlRenderbuffer.getRenderbufferParameteri(RBO,0x8D42)==0);check(VkGlRenderbuffer.getRenderbufferParameteri(RBO,0x8CAB)==0);
        VkGlRenderbuffer.bindRenderbuffer(RBO,999999);error(0x502);check(VkGlRenderbuffer.getBound().id==rb);
        VulkanImage.selectedSamples=4;VkGlRenderbuffer.renderbufferStorageMultisample(RBO,3,0x8058,16,16);error(0);var multisample=VkGlRenderbuffer.getRenderbuffer(rb).getVulkanImage();check(multisample.samples==4&&VulkanImage.lastRequestedSamples==3);
        check(VkGlRenderbuffer.getRenderbufferParameteri(RBO,0x8CAB)==4);check(VkGlRenderbuffer.getRenderbufferParameteri(RBO,0x8D42)==16);check(VkGlRenderbuffer.getRenderbufferParameteri(RBO,0x8D50)==8);
        VkGlRenderbuffer.renderbufferStorage(RBO,0x8058,4096,16);error(0x501);check(VkGlRenderbuffer.getRenderbuffer(rb).getVulkanImage()==multisample);
        GlFrameSync.fail=true;VkGlRenderbuffer.renderbufferStorage(RBO,0x8058,32,32);error(0x502);check(VkGlRenderbuffer.getRenderbuffer(rb).getVulkanImage()==multisample);check(VkGlRenderbuffer.getRenderbufferParameteri(RBO,0x8D42)==16);GlFrameSync.fail=false;
        int ms=framebuffer();VkGlFramebuffer.framebufferRenderbuffer(FB,C0,RBO,rb);bind(ms);error(0);check(VkGlFramebuffer.drawPlan().samples()==4);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8DA7)==0);
        check(VkGlRenderbuffer.maxRenderbufferSize()==2048);check(VkGlRenderbuffer.maxSamples()==8);error(0);
        // MSAA color resolve is an actual RESOLVE transfer, not a single-sample copy.
        VkGlFramebuffer.bindFramebuffer(READ,ms);VkGlFramebuffer.bindFramebuffer(DRAW,draw);ImageUtil.submitted.clear();VkGlFramebuffer.glBlitFramebuffer(0,0,4,4,0,0,4,4,0x4000,0x2600);error(0);check(ImageUtil.submitted.size()==2);check(ImageUtil.submitted.get(0).mode()==GlBlitPlan.Mode.RESOLVE);
        // A complete GL FBO can still be rejected by backend alias validation. No fallback draw is allowed.
        int alias=framebuffer();var shared=image(8,8,1,1,2,1,VK_FORMAT_R8G8B8A8_UNORM);texture(400,TWO,shared);
        VkGlFramebuffer.framebufferTexture2D(FB,C0,TWO,400,0);VkGlFramebuffer.framebufferTexture2D(FB,C0+1,TWO,400,0);VkGlFramebuffer.drawBuffers(new int[]{C0,C0+1});bind(alias);error(0x502);
        check(VkGlFramebuffer.glCheckFramebufferStatus(FB)==0x8CD5);check(!VkGlFramebuffer.validateDrawFramebuffer());error(0x502);
        VkGlFramebuffer.framebufferTexture2D(FB,C0+1,TWO,400,1);bind(alias);error(0);check(VkGlFramebuffer.validateDrawFramebuffer());check(VkGlFramebuffer.drawPlan().width()==4);
        // Queries reflect actual component storage, including absent RGB alpha and floating depth.
        int queries=framebuffer();var rgb=image(8,8,1,1,1,1,VK_FORMAT_R8G8B8_UNORM);texture(550,TWO,rgb);VkGlFramebuffer.framebufferTexture2D(FB,C0,TWO,550,0);bind(queries);error(0);
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8212)==8);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8215)==0);
        var ds=image(8,8,1,1,1,1,VK_FORMAT_D32_SFLOAT_S8_UINT);texture(551,TWO,ds).define(TWO,0,8,8,1,0x8CAD);VkGlFramebuffer.framebufferTexture2D(FB,0x821A,TWO,551,0);bind(queries);error(0);
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,0x8D00,0x8211)==0x1406);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,0x8D20,0x8211)==0x1405);
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,0x8D00,0x8216)==32);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,0x8D20,0x8217)==8);
        // Device output capacity is independent of the eight attachment storage slots.
        state.configureDrawBufferLimit(4);int reduced=framebuffer();var highSlot=image(8,8,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);texture(552,TWO,highSlot);
        VkGlFramebuffer.framebufferTexture2D(FB,C0+7,TWO,552,0);VkGlFramebuffer.drawBuffer(C0+7);VkGlFramebuffer.readBuffer(C0+7);bind(reduced);error(0);
        check(VkGlFramebuffer.validateDrawFramebuffer());check(VkGlFramebuffer.drawPlan().colorAtLocation(0).objectName()==552);check(VkGlFramebuffer.drawPlan().outputCount()==1);
        VkGlFramebuffer.drawBuffers(new int[]{C0+7,0,0,0,0});error(0x501);check(VkGlFramebuffer.getDrawBuffer(0)==C0+7);
        check(VkGlFramebuffer.getDrawBuffer(4)==0);error(0x501);VkGlFramebuffer.clearBufferfv(0x1800,4,1L);error(0x501);
        clears=renderer.clears;VkGlFramebuffer.clear(0x4000);error(0);check(renderer.clears==clears+1);state.configureDrawBufferLimit(8);
        // Every MRT slot participates in lifetime bookkeeping, including slot seven.
        int life=framebuffer();var retained=image(8,8,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);texture(500,TWO,retained);
        VkGlFramebuffer.framebufferTexture2D(FB,C0,TWO,500,0);VkGlFramebuffer.framebufferTexture2D(FB,C0+7,TWO,500,0);
        GlFrameSync.submitAndWait(()->{VkGlFramebuffer.onGlObjectDeleted(retained);return null;});check(retained.frees==0);
        VkGlFramebuffer.framebufferTexture2D(FB,C0,TWO,0,0);check(retained.frees==0);VkGlFramebuffer.framebufferTexture2D(FB,C0+7,TWO,0,0);check(retained.frees==1);
        // Named deletion captures both GL bindings before completion resets the recorder state.
        VulkanImage.selectedSamples=1;int deleteRb=VkGlRenderbuffer.genId();VkGlRenderbuffer.bindRenderbuffer(RBO,deleteRb);VkGlRenderbuffer.renderbufferStorage(RBO,0x88F0,8,8);error(0);
        var deletedRb=VkGlRenderbuffer.getRenderbuffer(deleteRb);var deletedImage=deletedRb.getVulkanImage();
        int deleteDraw=framebuffer();VkGlFramebuffer.framebufferRenderbuffer(FB,0x821A,RBO,deleteRb);VkGlFramebuffer.framebufferRenderbuffer(FB,C0+7,RBO,deleteRb);
        var sameNumberTexture=image(8,8,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);texture(deleteRb,TWO,sameNumberTexture);VkGlFramebuffer.framebufferTexture2D(FB,C0,TWO,deleteRb,0);
        int deleteRead=framebuffer();VkGlFramebuffer.framebufferRenderbuffer(FB,0x821A,RBO,deleteRb);
        int keepUnbound=framebuffer();VkGlFramebuffer.framebufferRenderbuffer(FB,0x821A,RBO,deleteRb);
        VkGlFramebuffer.bindFramebuffer(DRAW,deleteDraw);VkGlFramebuffer.bindFramebuffer(READ,deleteRead);error(0);
        // Matching a numeric name and type is insufficient if the actual object identity differs.
        GlFrameSync.submitAndWait(()->{VkGlFramebuffer.onGlNamedObjectDeleted(RBO,deleteRb,new VkGlRenderbuffer(deleteRb),deletedImage,false,deleteDraw,deleteRead);return null;});
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(DRAW,0x8D00,0x8CD0)==RBO);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(READ,0x8D20,0x8CD0)==RBO);
        GlFrameSync.fail=true;VkGlRenderbuffer.deleteRenderbuffer(deleteRb);error(0x502);check(VkGlRenderbuffer.isRenderbuffer(deleteRb));check(state.renderbuffer()==deleteRb);
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(DRAW,C0+7,0x8CD1)==deleteRb);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(READ,0x8D00,0x8CD1)==deleteRb);GlFrameSync.fail=false;
        GlFrameSync.clearBindingsBeforeCallback=true;VkGlRenderbuffer.deleteRenderbuffer(deleteRb);GlFrameSync.clearBindingsBeforeCallback=false;error(0);
        check(!VkGlRenderbuffer.isRenderbuffer(deleteRb));check(state.renderbuffer()==0);check(deletedImage.frees==0);
        bind(deleteDraw);error(0);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,0x8D00,0x8CD0)==0);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,0x8D20,0x8CD0)==0);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0+7,0x8CD0)==0);
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD0)==0x1702);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD1)==deleteRb);
        bind(deleteRead);error(0);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,0x8D00,0x8CD0)==0);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,0x8D20,0x8CD0)==0);
        bind(keepUnbound);VkGlFramebuffer.drawBuffer(0);VkGlFramebuffer.readBuffer(0);bind(keepUnbound);error(0);
        check(VkGlFramebuffer.glCheckFramebufferStatus(FB)==0x8CD5);check(VkGlFramebuffer.drawPlan().depth().identity()==deletedImage);check(VkGlFramebuffer.drawPlan().width()==8);check(deletedImage.frees==0);
        VkGlFramebuffer.deleteFramebuffer(keepUnbound);error(0);check(deletedImage.frees==1);
        // A deleted texture retained by an unbound FBO must not start describing a reused name's new object.
        int reuseFbo=framebuffer();var oldTextureImage=image(8,8,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);var oldTexture=texture(700,TWO,oldTextureImage);VkGlFramebuffer.framebufferTexture2D(FB,C0,TWO,700,0);
        int third=framebuffer();GlFrameSync.submitAndWait(()->{VkGlFramebuffer.onGlNamedObjectDeleted(0x1702,700,oldTexture,oldTextureImage,true,third,third);return null;});check(oldTextureImage.frees==0);
        var replacementImage=image(32,32,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);var replacementTexture=texture(700,TWO,replacementImage);
        bind(reuseFbo);error(0);check(VkGlFramebuffer.glCheckFramebufferStatus(FB)==0x8CD5);check(VkGlFramebuffer.drawPlan().width()==8);check(VkGlFramebuffer.drawPlan().readColor().identity()==oldTextureImage);
        GlFrameSync.submitAndWait(()->{VkGlFramebuffer.onGlNamedObjectDeleted(0x1702,700,replacementTexture,replacementImage,false,reuseFbo,reuseFbo);return null;});
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD1)==700);check(VkGlFramebuffer.drawPlan().width()==8);
        GlFrameSync.submitAndWait(()->{VkGlFramebuffer.onGlNamedObjectDeleted(0x1702,700,oldTexture,oldTextureImage,true,reuseFbo,reuseFbo);return null;});
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD0)==0);check(oldTextureImage.frees==1); // same draw/read is deduplicated
        // Borrowed images still detach matching names, but another texture owner sharing the image stays attached.
        int borrowedFbo=framebuffer();var sharedBorrowed=image(8,8,1,1,1,1,VK_FORMAT_R8G8B8A8_UNORM);var borrowed=texture(710,TWO,sharedBorrowed);texture(711,TWO,sharedBorrowed);
        VkGlFramebuffer.framebufferTexture2D(FB,C0,TWO,710,0);VkGlFramebuffer.framebufferTexture2D(FB,C0+7,TWO,710,0);VkGlFramebuffer.framebufferTexture2D(FB,C0+1,TWO,711,0);
        GlFrameSync.submitAndWait(()->{VkGlFramebuffer.onGlNamedObjectDeleted(0x1702,710,borrowed,sharedBorrowed,false,borrowedFbo,borrowedFbo);return null;});
        check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0,0x8CD0)==0);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0+7,0x8CD0)==0);check(VkGlFramebuffer.getFramebufferAttachmentParameteri(FB,C0+1,0x8CD1)==711);check(sharedBorrowed.frees==0);
        VkGlFramebuffer.drawBuffer(C0+1);VkGlFramebuffer.readBuffer(C0+1);bind(borrowedFbo);error(0);check(VkGlFramebuffer.drawPlan().readColor().identity()==sharedBorrowed);

        // Callback wait failure cannot delete object state or bindings.
        bind(draw);GlFrameSync.fail=true;VkGlFramebuffer.deleteFramebuffer(draw);error(0x502);check(VkGlFramebuffer.isFramebuffer(draw));check(state.drawFramebuffer()==draw);GlFrameSync.fail=false;
        VkGlFramebuffer.deleteFramebuffer(draw);error(0);check(!VkGlFramebuffer.isFramebuffer(draw));check(state.drawFramebuffer()==0&&state.readFramebuffer()==0);
        verifyTargetClearReuse();
        System.out.println("PASS real framebuffer/renderbuffer object runtime assertions="+assertions);
    }

    private static void verifyMainClears(Renderer renderer) {
        var state = VRenderSystem.getCompatState();
        renderer.bound = Framebuffer.builder(VkGlFramebuffer.drawPlan(),
                new VulkanImage[]{renderer.mainColor, renderer.mainDepth}).build();
        Renderer.recording = true;
        int ends = renderer.ends;
        bind(0);
        check(renderer.ends == ends);
        state.setClearColor(2, 0, 0, 1);
        state.setClearDepth(0.25);
        int before = renderer.clears;
        VkGlFramebuffer.clear(0x4100);
        check(renderer.clears == before + 1 && renderer.mainMask == 0x4100);
        check(renderer.mainRed == 1 && renderer.mainDepthValue == 0.25f);
        state.setDepthMask(false);
        VkGlFramebuffer.clear(0x4100);
        check(renderer.mainMask == 0x4000);
        VkGlFramebuffer.clear(0x100);
        check(renderer.clears == before + 2);
        state.setDepthMask(true);
        state.enable(0x0C11);
        state.setScissorBox(3, 4, 5, 6);
        VkGlFramebuffer.clear(0x100);
        check(renderer.clear.rect().equals(new GlClearPlan.Rect(3, 4, 5, 6)));
        state.disable(0x0C11);
        state.setIndexedColorMask(0, false, true, true, true);
        VkGlFramebuffer.clear(0x4100);
        error(0x502);
        check(renderer.clears == before + 3);
        Renderer.recording = false;
        state.reset();

        var known = new MainPassClearState();
        known.record(0x4100, 1, 0, 0, 1, 1);
        check(known.requiredMask(0x4100, 1, 0, 0, 1, 1) == 0);
        check(known.requiredMask(0x4100, 1, 0, 0, 0, 1) == 0x4000);
        check(known.requiredMask(0x4100, 1, 0, 0, 1, 0) == 0x100);
        known.record(0x100, 0, 0, 0, 0, 0);
        check(known.requiredMask(0x4100, 1, 0, 0, 1, 0) == 0);
        known.onDraw(false);
        check(known.requiredMask(0x4100, 1, 0, 0, 1, 0) == 0x4000);
        check(known.requiredMask(0x100, 1, 0, 0, 1, 1) == 0x100);
        known.onDraw(true);
        check(known.requiredMask(0x100, 1, 0, 0, 1, 0) == 0x100);
        known.record(0x4100, 1, 0, 0, 1, 0);
        known.invalidate();
        check(known.requiredMask(0x4100, 1, 0, 0, 1, 0) == 0x4100);
    }

    private static void verifyTargetClearReuse() {
        var state = VRenderSystem.getCompatState();
        state.reset();
        Renderer.recording = true;
        int name = VkGlFramebuffer.genInternalFramebufferId();
        bind(name);
        var color = image(8, 8, 1, 1, 1, 1, VK_FORMAT_R8G8B8A8_UNORM);
        var depth = image(8, 8, 1, 1, 1, 1, VK_FORMAT_D32_SFLOAT);
        texture(801, TWO, color);
        texture(802, TWO, depth).define(TWO, 0, 8, 8, 1, 0x8CAC);
        VkGlFramebuffer.framebufferTexture2D(FB, C0, TWO, 801, 0);
        VkGlFramebuffer.framebufferTexture2D(FB, 0x8D00, TWO, 802, 0);
        var target = VkGlFramebuffer.getFramebuffer(name);
        bind(name);
        Renderer renderer = Renderer.getInstance();
        int begins = renderer.begins;
        int ends = renderer.ends;
        VkGlFramebuffer.bindFramebuffer(READ, 0);
        bind(name);
        check(renderer.begins == begins && renderer.ends == ends);
        check(state.drawFramebuffer() == name && state.readFramebuffer() == name);
        float[] channels = {0, 0, 0, 0};
        state.setClearColor(0, 0, 0, 0);
        clearTarget(target, channels);
        check(target.canReuseTargetClear(channels));
        channels[0] = 1;
        check(!target.canReuseTargetClear(channels));
        channels[0] = 0;
        depth.markAttachmentUse();
        check(!target.canReuseTargetClear(channels));
        state.enable(0x0C11);
        state.setScissorBox(1, 1, 2, 2);
        clearTarget(target, channels);
        state.disable(0x0C11);
        check(!target.canReuseTargetClear(channels));
        state.setDepthMask(false);
        clearTarget(target, channels);
        state.setDepthMask(true);
        check(!target.canReuseTargetClear(channels));
        clearTarget(target, channels);
        check(target.canReuseTargetClear(channels));
        color.markAttachmentUse();
        check(!target.canReuseTargetClear(channels));
        clearTarget(target, channels);
        GlFrameSync.submitAndWait(() -> {
            VkGlFramebuffer.onImageReplaced(color, image(8, 8, 1, 1, 1, 1, VK_FORMAT_R8G8B8A8_UNORM));
            return null;
        });
        check(!target.canReuseTargetClear(channels));
        VkGlFramebuffer.deleteFramebuffer(name);
        Renderer.recording = false;
    }

    private static void clearTarget(VkGlFramebuffer target, float[] channels) {
        bind(target.id);
        long previous = target.fullClearSerial();
        VkGlFramebuffer.clear(0x4100);
        error(0);
        bind(0);
        target.rememberTargetClear(previous, channels);
    }
}
