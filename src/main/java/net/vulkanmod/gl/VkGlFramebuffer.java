package net.vulkanmod.gl;

import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;
import net.vulkanmod.gpu.vulkan.VkTarget;
import net.vulkanmod.gpu.vulkan.VulkanTextures;
import net.vulkanmod.render.TargetGpuRouting;
import net.vulkanmod.integration.opengl.*;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.framebuffer.Framebuffer;
import net.vulkanmod.vulkan.framebuffer.RenderPass;
import net.vulkanmod.vulkan.texture.ImageUtil;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryUtil;
import java.nio.IntBuffer;
import java.nio.FloatBuffer;
import java.util.*;
import static org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT;
import static org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT;
import static org.lwjgl.vulkan.VK10.*;

/** GL3.3 framebuffer objects. GL slots and output locations are never compacted together. */
public class VkGlFramebuffer {
    public static final int MAX_COLOR_ATTACHMENTS=8,MAX_DRAW_BUFFERS=8;
    private static final int FRAMEBUFFER=0x8D40,DRAW=0x8CA9,READ=0x8CA8,COLOR0=0x8CE0,DEPTH=0x8D00,STENCIL=0x8D20,DEPTH_STENCIL=0x821A;
    private static int next=1;
    private static final Int2ReferenceOpenHashMap<VkGlFramebuffer> map=new Int2ReferenceOpenHashMap<>();
    private static VkGlFramebuffer boundFramebuffer,readFramebuffer;
    private static int[] defaultDraw={0x402,0,0,0,0,0,0,0};
    private static int defaultDrawQuery=0x405,defaultRead=0x402,defaultReadQuery=0x405;
    private static final GlAttachmentLifetime<VulkanImage> ATTACHMENT_LIFETIME=new GlAttachmentLifetime<>(image->{
        if(TargetGpuRouting.ENABLED)VulkanTextures.closeWrapper(image);image.free();
    });
    private static final Map<VulkanImage,Runnable> BORROWED_RETIREMENTS=new IdentityHashMap<>();
    private static void drawResourceChanged(){GlDrawStateVersion.resourceChanged();}
    private static void error(int e){VRenderSystem.getCompatState().errors().record(e);}
    private static boolean target(int t){if(t==FRAMEBUFFER||t==DRAW||t==READ)return true;error(0x500);return false;}
    private static boolean attachment(int a){return a>=COLOR0&&a<COLOR0+8||a==DEPTH||a==STENCIL||a==DEPTH_STENCIL;}
    private static VkGlFramebuffer selected(int t){return t==READ?readFramebuffer:boundFramebuffer;}
    private static boolean complete(Runnable operation){
        try{GlFrameSync.submitAndWait(()->{operation.run();drawResourceChanged();return null;});return true;}
        catch(IllegalArgumentException|IllegalStateException failure){error(0x502);return false;}
        catch(OutOfMemoryError failure){error(0x505);return false;}
    }
    public static int genFramebufferId(){int name=genInternalFramebufferId();VkGlFramebuffer f=map.get(name);if(f!=null)f.glRowOrder=!vanillaTargetAllocation.getAsBoolean();return name;}
    /** True while a vanilla RenderTarget allocates its buffers; installed at client init. */
    public static java.util.function.BooleanSupplier vanillaTargetAllocation=()->false;
    /** Framebuffer names for VulkanMod's own targets: these keep the flipped row convention of its main target. */
    public static int genInternalFramebufferId(){while(next!=0&&map.containsKey(next))next++;if(next==0){error(0x505);return 0;}int name=next++;map.put(name,new VkGlFramebuffer(name));return name;}
    public static boolean isFramebuffer(int name){var f=map.get(name);return f!=null&&f.created;}
    public static void genFramebuffers(int n,long out){if(n<0||n>0&&out==0){error(0x501);return;}for(int i=0;i<n;i++)MemoryUtil.memPutInt(out+4L*i,genFramebufferId());}
    public static void deleteFramebuffers(int n,long names){if(n<0||n>0&&names==0){error(0x501);return;}for(int i=0;i<n;i++)deleteFramebuffer(MemoryUtil.memGetInt(names+4L*i));}
    /** Depth of internal GL completion scopes (GlFrameSync): their pass ends are not binding changes, and they rebind. */
    private static int preserveBinding;
    public static void preserveBindingBegin(){preserveBinding++;}
    public static void preserveBindingEnd(){if(preserveBinding>0)preserveBinding--;}
    public static void resetBoundFramebuffer(){if(preserveBinding>0)return;boundFramebuffer=null;VRenderSystem.getCompatState().bindDrawFramebuffer(0);drawResourceChanged();}
    public static void bindFramebuffer(int t,int name){
        if(!target(t))return;
        VkGlFramebuffer f=name==0?null:map.get(name);
        if(name!=0&&f==null){error(0x502);return;}
        if(f!=null)f.created=true;
        drawResourceChanged();
        if(t!=READ){
            Renderer renderer = Renderer.getInstance();
            // Rebinding the current draw target still updates the read binding and viewport.
            // Keep its active pass, including in-flight query segments, when no rebuild is due.
            if (renderer != null && Renderer.isRecording() && f == boundFramebuffer && isActiveTarget(renderer, f)) {
                Framebuffer current = renderer.getBoundFramebuffer();
                Renderer.setViewportState(0, 0, current.getWidth(), current.getHeight());
                Renderer.setScissor(0, 0, current.getWidth(), current.getHeight());
                VRenderSystem.getCompatState().bindDrawFramebuffer(name);
            } else {
                if (renderer != null) renderer.endRenderPass();
                boundFramebuffer = f;
                VRenderSystem.getCompatState().bindDrawFramebuffer(name);
                if (f == null) {
                    if (renderer != null && Renderer.isRecording()) renderer.getMainPass().rebindMainTarget();
                } else {
                    if (f.needsUpdate) f.create();
                    if (f.framebuffer != null) beginRendering(f);
                }
            }
        }
        if(t!=DRAW){readFramebuffer=f;VRenderSystem.getCompatState().bindReadFramebuffer(name);}
    }
    private static boolean isActiveTarget(Renderer renderer, VkGlFramebuffer target) {
        if (target == null) return renderer.isSwapchainPassActive();
        RenderPass pass = target.getRenderPass();
        return !target.needsUpdate && target.apiTarget == null && target.framebuffer != null
                && renderer.getBoundFramebuffer() == target.framebuffer && pass != null
                && renderer.getBoundRenderPass() == pass && pass.isActive();
    }
    public static void deleteFramebuffer(int name){
        VkGlFramebuffer f=map.get(name);if(f==null)return;
        Runnable delete=()->{
            if(boundFramebuffer==f){Renderer r=Renderer.getInstance();if(r!=null)r.endRenderPass();boundFramebuffer=null;VRenderSystem.getCompatState().bindDrawFramebuffer(0);if(r!=null&&Renderer.isRecording())r.getMainPass().rebindMainTarget();}
            if(readFramebuffer==f){readFramebuffer=null;VRenderSystem.getCompatState().bindReadFramebuffer(0);}
            f.cleanUp(false);f.detachAllAttachments();map.remove(name);drawResourceChanged();
        };
        boolean holdsImages=false;for(Ref ref:f.refs)holdsImages|=ref!=null&&ref.image!=null;
        if(f.framebuffer==null&&!holdsImages){delete.run();return;}complete(delete);
    }
    public static void beginRendering(VkGlFramebuffer f){
        if(f==null){boundFramebuffer=null;drawResourceChanged();return;}
        if(f.needsUpdate)f.create();
        RenderPass pass=f.getRenderPass();if(f.framebuffer==null||pass==null)return;
        boolean began=Renderer.getInstance().beginRenderPass(pass,f.framebuffer);
        if(began&&f.apiTarget!=null){Renderer.setInvertedViewport(0,0,f.framebuffer.getWidth(),f.framebuffer.getHeight());Renderer.setScissor(0,0,f.framebuffer.getWidth(),f.framebuffer.getHeight());VRenderSystem.disableCull();}
        boundFramebuffer=f;
        // beginRenderPass ends the previous pass, which resets the GL draw binding to 0; f is still the bound
        // draw framebuffer, so put it back or later restores (frame sync, state queries) see the default target.
        VRenderSystem.getCompatState().bindDrawFramebuffer(f.id);
        drawResourceChanged();
    }
    boolean beginRendering(){beginRendering(this);return framebuffer!=null;}
    public static VkGlFramebuffer getBoundFramebuffer(){return boundFramebuffer;}
    public static VkGlFramebuffer getFramebuffer(int name){return map.get(name);}

    private record Ref(int type,int name,Object owner,int textureTarget,int level,int layer,boolean layered,VulkanImage image){
        Ref image(VulkanImage replacement){return new Ref(type,name,owner,textureTarget,level,layer,layered,replacement);}
    }
    private static boolean validateAttachmentOwner(int t,int a){
        if(!target(t))return false;if(!attachment(a)){error(0x500);return false;}if(selected(t)==null){error(0x502);return false;}return true;
    }
    public static void framebufferTexture2D(int t,int a,int textureTarget,int texture,int level){
        if(!validateAttachmentOwner(t,a))return;
        if(texture==0){selected(t).replaceAttachment(a,null);return;}
        if(textureTarget!=0xDE1&&textureTarget!=0x9100&&!GlTextureObjectState.cubeFace(textureTarget)){error(0x500);return;}
        attachTexture(selected(t),a,textureTarget,texture,level,0,false);
    }
    public static void framebufferTexture1D(int t,int a,int textureTarget,int texture,int level){
        if(!validateAttachmentOwner(t,a))return;
        if(texture==0){selected(t).replaceAttachment(a,null);return;}
        if(textureTarget!=GlTextureObjectState.TEXTURE_1D){error(0x500);return;}
        attachTexture(selected(t),a,textureTarget,texture,level,0,false);
    }
    public static void framebufferTexture3D(int t,int a,int textureTarget,int texture,int level,int zoffset){
        if(!validateAttachmentOwner(t,a))return;
        if(texture==0){selected(t).replaceAttachment(a,null);return;}
        if(textureTarget!=0x806F){error(0x500);return;}
        attachTexture(selected(t),a,textureTarget,texture,level,zoffset,false);
    }
    public static void framebufferTextureLayer(int t,int a,int texture,int level,int layer){
        if(!validateAttachmentOwner(t,a))return;
        if(texture==0){selected(t).replaceAttachment(a,null);return;}
        VkGlTexture object=VkGlTexture.getTexture(texture);
        if(object==null||!VkGlTexture.isTexture(texture)){error(0x502);return;}
        if(object.getTarget()!=0x806F&&object.getTarget()!=0x8C1A&&object.getTarget()!=0x9102){error(0x502);return;}
        attachTexture(selected(t),a,object.getTarget(),texture,level,layer,false);
    }
    public static void framebufferTexture(int t,int a,int texture,int level){
        if(!validateAttachmentOwner(t,a))return;
        if(texture==0){selected(t).replaceAttachment(a,null);return;}
        VkGlTexture object=VkGlTexture.getTexture(texture);
        if(object==null||!VkGlTexture.isTexture(texture)){error(0x502);return;}
        int textureTarget=object.getTarget();
        if(!GlTextureObjectState.supportedTarget(textureTarget)&&!GlTextureObjectState.multisample(textureTarget)){error(0x502);return;}
        // Only 3D, array and cube textures attach layered; 1D and 2D attach their single image.
        attachTexture(selected(t),a,textureTarget,texture,level,0,textureTarget!=0xDE1&&textureTarget!=0x9100&&textureTarget!=GlTextureObjectState.TEXTURE_1D);
    }
    private static void attachTexture(VkGlFramebuffer f,int a,int textureTarget,int name,int level,int layer,boolean layered){
        if(level<0||level>30||layer<0||level!=0&&GlTextureObjectState.multisample(textureTarget)){error(0x501);return;}
        VkGlTexture object=VkGlTexture.getTexture(name);
        if(object==null||!VkGlTexture.isTexture(name)||object.getTarget()!=GlTextureObjectState.bindingTarget(textureTarget)){error(0x502);return;}
        f.replaceAttachment(a,new Ref(0x1702,name,object,textureTarget,level,GlTextureObjectState.cubeFace(textureTarget)?GlTextureObjectState.face(textureTarget):layer,layered,object.getVulkanImage()));
    }
    public static void framebufferRenderbuffer(int t,int a,int renderbufferTarget,int name){
        if(!validateAttachmentOwner(t,a))return;
        if(renderbufferTarget!=0x8D41){error(0x500);return;}
        if(name==0){selected(t).replaceAttachment(a,null);return;}
        VkGlRenderbuffer object=VkGlRenderbuffer.getRenderbuffer(name);
        if(object==null||!VkGlRenderbuffer.isRenderbuffer(name)){error(0x502);return;}
        selected(t).replaceAttachment(a,new Ref(0x8D41,name,object,0,0,0,false,object.getVulkanImage()));
    }
    public void setAttachmentTexture(int a,int name){
        if(!attachment(a)){error(0x500);return;}
        if(name==0){replaceAttachment(a,null);return;}
        attachTexture(this,a,0xDE1,name,0,0,false);
    }
    public void setAttachmentRenderbuffer(int a,int name){
        if(!attachment(a)){error(0x500);return;}
        VkGlRenderbuffer object=VkGlRenderbuffer.getRenderbuffer(name);
        if(object==null){error(0x502);return;}
        replaceAttachment(a,new Ref(0x8D41,name,object,0,0,0,false,object.getVulkanImage()));
    }
    public void setAttachmentImage(int a,VulkanImage image){
        if(!attachment(a)){error(0x500);return;}
        Ref previous=slot(a);if(image==null){replaceAttachment(a,null);return;}
        if(previous==null){error(0x502);return;}replaceAttachment(a,previous.image(image));
    }
    private void replaceAttachment(int a,Ref replacement){
        complete(()->{
            cleanUp(false);
            if(a==DEPTH_STENCIL){setSlot(8,replacement);setSlot(9,replacement);}else setSlot(slotIndex(a),replacement);
            needsUpdate=true;
        });
    }
    private static int slotIndex(int a){return a>=COLOR0&&a<COLOR0+8?a-COLOR0:a==DEPTH?8:9;}
    private Ref slot(int a){if(a==DEPTH_STENCIL)return refs[8]!=null&&same(refs[8],refs[9])?refs[8]:null;return refs[slotIndex(a)];}
    private static boolean same(Ref a,Ref b){return a!=null&&b!=null&&a.type==b.type&&a.owner==b.owner&&a.image==b.image&&a.level==b.level&&a.layer==b.layer&&a.layered==b.layered;}
    private void setSlot(int index,Ref replacement){
        plans.invalidate();
        drawResourceChanged();
        Ref old=refs[index];if(old!=null&&replacement!=null&&old.image==replacement.image){refs[index]=replacement;syncAliases();return;}
        if(old!=null)replaceSlot(old.image,null);
        if(replacement!=null)replaceSlot(null,replacement.image);
        refs[index]=replacement;syncAliases();
    }
    private void syncAliases(){colorAttachment=refs[0]==null?null:refs[0].image;depthAttachment=refs[8]==null?null:refs[8].image;stencilAttachment=refs[9]==null?null:refs[9].image;}
    void clearAttachment(int a){replaceAttachment(a,null);}
    void setColorAttachment(VulkanImage image){setAttachmentImage(COLOR0,image);}
    void setDepthAttachment(VulkanImage image){setAttachmentImage(DEPTH,image);}
    void setStencilAttachment(VulkanImage image){setAttachmentImage(STENCIL,image);}
    void setDepthStencilAttachment(VulkanImage image){setAttachmentImage(DEPTH_STENCIL,image);}

    public static void drawBuffers(int[] tokens){
        if(tokens==null||tokens.length>VRenderSystem.getCompatState().maxDrawBuffers()){error(0x501);return;}
        VkGlFramebuffer f=boundFramebuffer;var colors=f==null?defaultColors(false):f.descriptions(false);
        GlFramebufferPlan.Selection selection=GlFramebufferPlan.drawBuffers(f==null,colors,tokens);
        if(!selection.ok()){error(selection.error());return;}
        if(f==null){defaultDraw=selection.buffers();defaultDrawQuery=defaultDraw[0];drawResourceChanged();}
        else complete(()->{f.cleanUp(false);f.drawBuffers=selection.buffers();f.needsUpdate=true;});
    }
    public static void drawBuffers(IntBuffer tokens){if(tokens==null){error(0x501);return;}int[] a=new int[tokens.remaining()];for(int i=0;i<a.length;i++)a[i]=tokens.get(tokens.position()+i);drawBuffers(a);}
    public static void drawBuffers(int count,long tokens){if(count<0||count>VRenderSystem.getCompatState().maxDrawBuffers()||count>0&&tokens==0){error(0x501);return;}int[] a=new int[count];for(int i=0;i<count;i++)a[i]=MemoryUtil.memGetInt(tokens+4L*i);drawBuffers(a);}
    public static void drawBuffer(int token){
        VkGlFramebuffer f=boundFramebuffer;var colors=f==null?defaultColors(false):f.descriptions(false);
        var selection=GlFramebufferPlan.drawBuffer(f==null,colors,token);if(!selection.ok()){error(selection.error());return;}
        if(f==null){defaultDraw=selection.buffers();defaultDrawQuery=token;drawResourceChanged();}
        else complete(()->{f.cleanUp(false);f.drawBuffers=selection.buffers();f.needsUpdate=true;});
    }
    public static void readBuffer(int token){
        VkGlFramebuffer f=readFramebuffer;var colors=f==null?defaultColors(false):f.descriptions(false);
        var selection=GlFramebufferPlan.readBuffer(f==null,colors,token);if(!selection.ok()){error(selection.error());return;}
        if(f==null){defaultRead=selection.buffers()[0];defaultReadQuery=token;}else f.readBuffer=selection.buffers()[0];
        drawResourceChanged();
    }
    public static int getDrawBuffer(int index){if(index<0||index>=VRenderSystem.getCompatState().maxDrawBuffers()){error(0x501);return 0;}return boundFramebuffer==null?(index==0?defaultDrawQuery:defaultDraw[index]):boundFramebuffer.drawBuffers[index];}
    public static int getReadBuffer(){return readFramebuffer==null?defaultReadQuery:readFramebuffer.readBuffer;}
    private GlFramebufferPlan.Attachment[] descriptions(boolean views){var colors=new GlFramebufferPlan.Attachment[8];for(int i=0;i<8;i++)colors[i]=describe(refs[i],views);return colors;}
    private final PlanCache plans = new PlanCache();

    /** Routes are replaced as a unit. Metadata queries must never force a native view creation. */
    private static final class PlanCache {
        private long storageVersion;
        private int[] draw;
        private int read;
        private boolean legacy;
        private GlFramebufferPlan.Build metadata, withViews;

        void invalidate() {
            metadata = withViews = null;
        }

        GlFramebufferPlan.Build lookup(boolean views, boolean legacy, int[] draw, int read) {
            long version = GlDrawStateVersion.attachmentStorageVersion();
            if (version != storageVersion || this.draw != draw || this.read != read || this.legacy != legacy) {
                invalidate();
                storageVersion = version;
                this.draw = draw;
                this.read = read;
                this.legacy = legacy;
            }
            return views ? withViews : metadata;
        }

        GlFramebufferPlan.Build store(boolean views, GlFramebufferPlan.Build build) {
            if (views) withViews = build;
            else metadata = build;
            return build;
        }
    }

    private GlFramebufferPlan.Build plan(boolean views){return plan(views,false);}
    private GlFramebufferPlan.Build plan(boolean views, boolean legacy) {
        var cached = plans.lookup(views, legacy, drawBuffers, readBuffer);
        if (cached != null) return cached;
        return plans.store(views, GlFramebufferPlan.build(false, true, descriptions(views),
                describe(refs[8], views), describe(refs[9], views), drawBuffers, readBuffer, legacy));
    }
    private static GlCompatState validatedContext;
    private static long validatedStateVersion,validatedResourceVersion;
    private static int validatedDrawName,validatedError;
    private static boolean validationCached;
    /** Draw-time guard only: never starts a pass, allocates a framebuffer, or falls back to MC.
     * Cached failures still record their GL error on every invocation.
     */
    public static boolean validateDrawFramebuffer(){
        GlCompatState state=VRenderSystem.getCompatState();
        int name=state.drawFramebuffer();if(name==0)return true;
        long stateVersion=state.drawStateVersion(),resourceVersion=GlDrawStateVersion.resourcesVersion();
        if(!validationCached||validatedContext!=state||validatedStateVersion!=stateVersion||validatedResourceVersion!=resourceVersion||validatedDrawName!=name){
            VkGlFramebuffer f=map.get(name);
            int failure=f==null||!f.plan(false).complete()?0x506:
                    f.needsUpdate||f.framebuffer==null||f.getRenderPass()==null?0x502:0;
            validatedContext=state;validatedStateVersion=stateVersion;validatedResourceVersion=resourceVersion;
            validatedDrawName=name;validatedError=failure;validationCached=true;
        }
        if(validatedError!=0){error(validatedError);return false;}
        return true;
    }

    /** Diagnostic for throttled draw-reject logs: the plan status and why each attachment does or does not qualify. */
    public static String describeDrawFramebuffer(){
        VkGlFramebuffer f=boundFramebuffer;if(f==null)return "[default]";
        var build=f.plan(false);StringBuilder b=new StringBuilder("[status=0x").append(Integer.toHexString(build.status())).append(" needsUpdate=").append(f.needsUpdate).append(" vkFramebuffer=").append(f.framebuffer!=null);
        b.append(" drawBuffers=").append(java.util.Arrays.toString(f.drawBuffers));
        String[] slots={"c0","c1","c2","c3","c4","c5","c6","c7","depth","stencil"};
        for(int i=0;i<f.refs.length;i++){Ref r=f.refs[i];if(r==null)continue;var a=describe(r,false);
            b.append(' ').append(slots[i]).append("={name=").append(r.name).append(" type=0x").append(Integer.toHexString(r.type)).append(" target=0x").append(Integer.toHexString(r.textureTarget))
             .append(" owner=").append(r.owner!=null).append(" image=").append(r.image==null?"null":r.image.name+"/"+r.image.width+"x"+r.image.height+"/fmt"+r.image.format+"/usage0x"+Integer.toHexString(r.image.usage))
             .append(" size=").append(a.width()).append('x').append(a.height()).append(" category=").append(a.category()).append(" renderable=").append(a.renderable()).append(" valid=").append(a.valid()).append('}');}
        return b.append(']').toString();
    }
    public static GlFramebufferPlan drawPlan(){return currentPlan(false,true);}
    /** GL_SAMPLES of the current draw framebuffer: 0 when single-sampled or incomplete. */
    public static int drawSamples(){GlFramebufferPlan p=drawPlan();return p==null?0:p.samples();}
    public static GlFramebufferPlan readPlan(){return currentPlan(true,true);}
    private static GlFramebufferPlan currentPlan(boolean read,boolean views){
        VkGlFramebuffer f=read?readFramebuffer:boundFramebuffer;
        GlFramebufferPlan.Build build=f==null?defaultPlan(views):f.plan(views);
        return build.complete()?build.plan():null;
    }
    private static GlFramebufferPlan.Category category(VulkanImage image){
        if(image==null)return GlFramebufferPlan.Category.UNORM;
        if(VulkanImage.isDepthFormat(image.format))return VulkanImage.isStencilFormat(image.format)?GlFramebufferPlan.Category.DEPTH_STENCIL:GlFramebufferPlan.Category.DEPTH;
        if(VulkanImage.isStencilFormat(image.format))return GlFramebufferPlan.Category.STENCIL;
        return switch(image.format){
            case VK_FORMAT_R8_SINT,VK_FORMAT_R8G8_SINT,VK_FORMAT_R8G8B8A8_SINT,VK_FORMAT_R16_SINT,VK_FORMAT_R16G16_SINT,VK_FORMAT_R16G16B16A16_SINT,VK_FORMAT_R32_SINT,VK_FORMAT_R32G32_SINT,VK_FORMAT_R32G32B32A32_SINT->GlFramebufferPlan.Category.SINT;
            case VK_FORMAT_R8_UINT,VK_FORMAT_R8G8_UINT,VK_FORMAT_R8G8B8A8_UINT,VK_FORMAT_R16_UINT,VK_FORMAT_R16G16_UINT,VK_FORMAT_R16G16B16A16_UINT,VK_FORMAT_R32_UINT,VK_FORMAT_R32G32_UINT,VK_FORMAT_R32G32B32A32_UINT->GlFramebufferPlan.Category.UINT;
            case VK_FORMAT_R16_SFLOAT,VK_FORMAT_R16G16_SFLOAT,VK_FORMAT_R16G16B16A16_SFLOAT,VK_FORMAT_R32_SFLOAT,VK_FORMAT_R32G32_SFLOAT,VK_FORMAT_R32G32B32A32_SFLOAT->GlFramebufferPlan.Category.FLOAT;
            case VK_FORMAT_R8_SNORM,VK_FORMAT_R8G8_SNORM,VK_FORMAT_R8G8B8A8_SNORM,VK_FORMAT_R16_SNORM,VK_FORMAT_R16G16_SNORM,VK_FORMAT_R16G16B16A16_SNORM->GlFramebufferPlan.Category.SNORM;
            default->GlFramebufferPlan.Category.UNORM;
        };
    }
    private static GlFramebufferPlan.Attachment describe(Ref ref,boolean views){
        if(ref==null)return null;VulkanImage image=ref.image;
        int width=0,height=0,layers=1,samples=0;boolean defined=false;
        boolean fixed = true;
        if(ref.type==0x1702){
            VkGlTexture object=(VkGlTexture)ref.owner;
            if (GlTextureObjectState.multisample(ref.textureTarget) && image != null) {
                samples = image.samples;
                fixed = object == null || object.fixedLocations();
            }
            GlTextureObjectState.Level level=object==null?null:object.definedLevel(ref.textureTarget==0x8513?0x8515:ref.textureTarget,ref.level);
            // Deleted GL names may remain attached; the retained image still defines the attached object's storage.
            if(level!=null){width=level.width();height=level.height();defined=width>0&&height>0&&level.depth()>0;}
            else if(object==null&&image!=null&&ref.level<image.mipLevels){width=Math.max(1,image.width>>ref.level);height=Math.max(1,image.height>>ref.level);defined=true;}
            if(image!=null){layers=ref.layered?(ref.textureTarget==0x806F?Math.max(1,image.depth>>ref.level):image.arrayLayers):1;if(!ref.layered&&(ref.textureTarget==0x806F?ref.layer>=Math.max(1,image.depth>>ref.level):ref.layer>=image.arrayLayers))defined=false;}
        }else{
            VkGlRenderbuffer object=(VkGlRenderbuffer)ref.owner;
            if(object!=null){width=object.width();height=object.height();samples=object.samples();defined=width>0&&height>0;}
            else if(image!=null){width=image.width;height=image.height;samples=image.samples==1?0:image.samples;defined=true;}
        }
        int aspect=image==null?0:image.aspect;boolean renderable=defined&&image!=null&&ref.level<image.mipLevels;
        if(image!=null)renderable&=(image.usage&(category(image).color()?VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT:VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT))!=0;
        long view=0;
        if(views&&renderable){int type=ref.layered?VK_IMAGE_VIEW_TYPE_2D_ARRAY:ref.textureTarget==GlTextureObjectState.TEXTURE_1D?VK_IMAGE_VIEW_TYPE_1D:VK_IMAGE_VIEW_TYPE_2D;
            view=image.getSubresourceView(type,aspect,ref.level,1,ref.layered?0:ref.layer,ref.layered?layers:1,VK_COMPONENT_SWIZZLE_IDENTITY,VK_COMPONENT_SWIZZLE_IDENTITY,VK_COMPONENT_SWIZZLE_IDENTITY,VK_COMPONENT_SWIZZLE_IDENTITY);}
        return new GlFramebufferPlan.Attachment(ref.type,ref.name,image,ref.textureTarget,ref.level,ref.layer,ref.layered,layers,width,height,samples,fixed,image==null?0:image.format,category(image),aspect,image==null?0:image.getId(),view,renderable);
    }
    private static VulkanImage mainColor(){Renderer r=Renderer.getInstance();if(r==null)return null;if(r.getMainPass()!=null&&r.getMainPass().getColorAttachment() instanceof net.vulkanmod.render.engine.VkGpuTexture t)return t.getVulkanImage();return r.getSwapChain()==null?null:r.getSwapChain().getColorAttachment();}
    private static VulkanImage mainDepth(){Renderer r=Renderer.getInstance();if(r==null)return null;if(r.getMainPass()!=null&&r.getMainPass().getDepthAttachment() instanceof net.vulkanmod.render.engine.VkGpuTexture t)return t.getVulkanImage();return r.getSwapChain()==null?null:r.getSwapChain().getDepthAttachment();}
    private static GlFramebufferPlan.Attachment defaultAttachment(VulkanImage image,boolean views){
        if(image==null)return null;long view=views?image.getSubresourceView(VK_IMAGE_VIEW_TYPE_2D,image.aspect,0,1,0,1,VK_COMPONENT_SWIZZLE_IDENTITY,VK_COMPONENT_SWIZZLE_IDENTITY,VK_COMPONENT_SWIZZLE_IDENTITY,VK_COMPONENT_SWIZZLE_IDENTITY):0;
        return new GlFramebufferPlan.Attachment(0x1702,1,image,0xDE1,0,0,false,1,image.width,image.height,image.samples==1?0:image.samples,true,image.format,category(image),image.aspect,image.getId(),view,true);
    }
    private static GlFramebufferPlan.Attachment[] defaultColors(boolean views){var a=new GlFramebufferPlan.Attachment[4];a[2]=defaultAttachment(mainColor(),views);return a;}
    // The default target rotates through swapchain images without a GL binding change.
    private record DefaultTarget(VulkanImage color, VulkanImage depth, PlanCache plans) {}
    private static final DefaultTarget[] defaultTargets = new DefaultTarget[4];
    private static int nextDefaultTarget;

    private static PlanCache defaultPlans(VulkanImage color, VulkanImage depth) {
        for (DefaultTarget target : defaultTargets) {
            if (target != null && target.color == color && target.depth == depth) return target.plans;
        }
        PlanCache plans = new PlanCache();
        defaultTargets[nextDefaultTarget] = new DefaultTarget(color, depth, plans);
        nextDefaultTarget = (nextDefaultTarget + 1) % defaultTargets.length;
        return plans;
    }

    private static GlFramebufferPlan.Build defaultPlan(boolean views) {
        VulkanImage color = mainColor(), depthImage = mainDepth();
        PlanCache plans = defaultPlans(color, depthImage);
        boolean legacy = !Vulkan.DYNAMIC_RENDERING;
        var cached = plans.lookup(views, legacy, defaultDraw, defaultRead);
        if (cached != null) return cached;
        var colors = new GlFramebufferPlan.Attachment[4];
        colors[2] = defaultAttachment(color, views);
        var attachment = defaultAttachment(depthImage, views);
        var depth = depthImage != null && VulkanImage.isDepthFormat(depthImage.format) ? attachment : null;
        var stencil = depthImage != null && VulkanImage.isStencilFormat(depthImage.format) ? attachment : null;
        return plans.store(views, GlFramebufferPlan.build(true, color != null, colors, depth, stencil,
                defaultDraw, defaultRead, legacy));
    }
    public static int glCheckFramebufferStatus(int t){if(!target(t))return 0;VkGlFramebuffer f=selected(t);return (f==null?defaultPlan(false):f.plan(false)).status();}
    public static VulkanImage getReadColorAttachment(){if(readFramebuffer==null)return defaultRead==0?null:mainColor();int slot=readFramebuffer.readBuffer-COLOR0;return slot<0||slot>=8||readFramebuffer.refs[slot]==null?null:readFramebuffer.refs[slot].image;}
    public static VulkanImage getReadDepthAttachment(){return readFramebuffer==null?mainDepth():readFramebuffer.depthAttachment;}
    public static GlFramebufferPlan.Attachment getReadColorSelection(){GlFramebufferPlan p=readPlan();return p==null?null:p.readColor();}

    public static Integer attachmentParameterValue(int t,int a,int pname){
        if(!target(t))return null;VkGlFramebuffer f=selected(t);Ref ref;
        if(f==null){
            if(a!=0x400&&a!=0x401&&a!=0x402&&a!=0x403&&a!=0x1801&&a!=0x1802){error(0x500);return null;}
            VulkanImage image=a==0x1801||a==0x1802?mainDepth():a==0x402?mainColor():null;
            if(pname==0x8CD0)return image==null?0:0x8218;
            if(pname==0x8CD1||pname==0x8CD2||pname==0x8CD3||pname==0x8CD4||pname==0x8DA7){error(0x500);return null;}
            return imageParameter(image,pname,a==0x1801?VK_IMAGE_ASPECT_DEPTH_BIT:a==0x1802?VK_IMAGE_ASPECT_STENCIL_BIT:VK_IMAGE_ASPECT_COLOR_BIT);
        }
        if(!attachment(a)){error(0x500);return null;}
        if(a==DEPTH_STENCIL&&!same(f.refs[8],f.refs[9])){error(0x502);return null;}
        ref=f.slot(a);
        if(pname==0x8CD0)return ref==null?0:ref.type;
        if(pname==0x8CD1)return ref==null?0:ref.name;
        if(ref==null){error(0x502);return null;}
        if(pname==0x8DA7)return ref.layered?1:0;
        if(pname==0x8CD2||pname==0x8CD3||pname==0x8CD4){
            if(ref.type!=0x1702){error(0x500);return null;}
            return switch(pname){case 0x8CD2->ref.level;case 0x8CD3->GlTextureObjectState.cubeFace(ref.textureTarget)?ref.textureTarget:0;default->ref.textureTarget==0x806F||ref.textureTarget==0x8C1A||ref.textureTarget==0x9102?ref.layer:0;};
        }
        return imageParameter(ref.image,pname,a>=COLOR0&&a<COLOR0+8?VK_IMAGE_ASPECT_COLOR_BIT:a==DEPTH?VK_IMAGE_ASPECT_DEPTH_BIT:a==STENCIL?VK_IMAGE_ASPECT_STENCIL_BIT:VK_IMAGE_ASPECT_DEPTH_BIT|VK_IMAGE_ASPECT_STENCIL_BIT);
    }
    private static int componentType(VulkanImage image,int aspect){
        if((aspect&VK_IMAGE_ASPECT_STENCIL_BIT)!=0&&(aspect&VK_IMAGE_ASPECT_DEPTH_BIT)==0)return 0x1405;
        if((aspect&VK_IMAGE_ASPECT_DEPTH_BIT)!=0)return image!=null&&(image.format==VK_FORMAT_D32_SFLOAT||image.format==VK_FORMAT_D32_SFLOAT_S8_UINT)?0x1406:0x8C17;
        return switch(category(image)){case SINT->0x1404;case UINT->0x1405;case FLOAT->0x1406;case SNORM->0x8F9C;default->0x8C17;};
    }
    private static Integer imageParameter(VulkanImage image,int pname,int aspect){
        return switch(pname){
            case 0x8210->image!=null&&(image.format==VK_FORMAT_R8G8B8A8_SRGB||image.format==VK_FORMAT_B8G8R8A8_SRGB)?0x8C40:0x2601;
            case 0x8211->componentType(image,aspect);
            case 0x8212->VkGlRenderbuffer.componentBits(image,0);case 0x8213->VkGlRenderbuffer.componentBits(image,1);case 0x8214->VkGlRenderbuffer.componentBits(image,2);case 0x8215->VkGlRenderbuffer.componentBits(image,3);
            case 0x8216->VkGlRenderbuffer.depthBits(image);case 0x8217->VkGlRenderbuffer.stencilBits(image);
            default->{error(0x500);yield null;}
        };
    }
    public static int getFramebufferAttachmentParameteri(int t,int a,int pname){Integer value=attachmentParameterValue(t,a,pname);return value==null?0:value;}
    public static boolean getFramebufferAttachmentParameteriv(int t,int a,int pname,long out){Integer value=attachmentParameterValue(t,a,pname);if(value==null)return false;if(out==0){error(0x501);return false;}MemoryUtil.memPutInt(out,value);return true;}
    public static boolean getFramebufferAttachmentParameteriv(int t,int a,int pname,int[] out){Integer value=attachmentParameterValue(t,a,pname);if(value==null)return false;if(out==null||out.length==0){error(0x501);return false;}out[0]=value;return true;}
    public static boolean getFramebufferAttachmentParameteriv(int t,int a,int pname,IntBuffer out){Integer value=attachmentParameterValue(t,a,pname);if(value==null)return false;if(out==null||out.isReadOnly()||!out.hasRemaining()){error(0x501);return false;}out.put(out.position(),value);return true;}

    private static boolean rowOrderGl(VkGlFramebuffer f) {
        return f != null && f.glRowOrder;
    }

    public static boolean readUsesGlRows() {
        return rowOrderGl(readFramebuffer);
    }

    public void useGlRows() {
        glRowOrder = true;
        if (framebuffer != null) framebuffer.glRowOrder = true;
    }
    public static void glBlitFramebuffer(int sx0,int sy0,int sx1,int sy1,int dx0,int dy0,int dx1,int dy1,int mask,int filter){
        if (net.vulkanmod.integration.opengl.GlQueryObjects.skipRendering() || net.vulkanmod.integration.opengl.GlCompatFunctions.isEnabled(0x8C89)) return;
        GlFramebufferPlan source=readPlan(),destination=drawPlan();
        var state=VRenderSystem.getCompatState();GlClearPlan.Rect scissor=state.scissorEnabled()?new GlClearPlan.Rect(state.scissorX(),state.scissorY(),state.scissorWidth(),state.scissorHeight()):null;
        // Rows are addressed as stored. When exactly one side keeps GL row order, mirror the other side's
        // rectangle so GL's bottom-up coordinates land on the same image content.
        boolean sourceGl=rowOrderGl(readFramebuffer),destinationGl=rowOrderGl(boundFramebuffer);
        if(sourceGl!=destinationGl&&source!=null&&destination!=null){
            if(sourceGl){int h=destination.height();dy0=h-dy0;dy1=h-dy1;}
            else{int h=source.height();sy0=h-sy0;sy1=h-sy1;}
        }
        var result=GlBlitPlan.prepare(source,destination,new GlBlitPlan.Rect(sx0,sy0,sx1,sy1),new GlBlitPlan.Rect(dx0,dy0,dx1,dy1),mask,filter,scissor);
        if(!result.ok()){if(result.error()!=0)error(result.error());return;}
        for(var operation:result.plan().transfers())if(!ImageUtil.canExecuteFramebufferBlit(operation,(VulkanImage)operation.source().identity(),(VulkanImage)operation.destination().identity())){error(0x502);return;}
        complete(()->{for(var operation:result.plan().transfers())ImageUtil.executeFramebufferBlit(operation,(VulkanImage)operation.source().identity(),(VulkanImage)operation.destination().identity());});
    }
    public static void clearBufferiv(int buffer,int drawbuffer,int[] values){if(clearComponents(buffer,drawbuffer,false,false)==0)return;clear(buffer,drawbuffer,GlClearPlan.Value.signed(values));}
    public static void clearBufferuiv(int buffer,int drawbuffer,int[] values){if(clearComponents(buffer,drawbuffer,false,true)==0)return;clear(buffer,drawbuffer,GlClearPlan.Value.unsigned(values));}
    public static void clearBufferfv(int buffer,int drawbuffer,float[] values){if(clearComponents(buffer,drawbuffer,true,false)==0)return;clear(buffer,drawbuffer,GlClearPlan.Value.floating(values));}
    public static void clearBufferfi(int buffer,int drawbuffer,float depth,int stencil){clear(buffer,drawbuffer,GlClearPlan.Value.depthStencil(depth,stencil));}
    private static void clear(int buffer,int drawbuffer,GlClearPlan.Value value){
        if (net.vulkanmod.integration.opengl.GlQueryObjects.skipRendering() || net.vulkanmod.integration.opengl.GlCompatFunctions.isEnabled(0x8C89)) return;
        if(!validateDrawFramebuffer())return;
        var state=VRenderSystem.getCompatState();int[] masks=new int[8];for(int i=0;i<state.maxDrawBuffers();i++)masks[i]=state.indexedColorMask(i);
        GlClearPlan.Rect scissor=state.scissorEnabled()?new GlClearPlan.Rect(state.scissorX(),state.scissorY(),state.scissorWidth(),state.scissorHeight()):null;
        var result=GlClearPlan.prepare(drawPlan(),buffer,drawbuffer,value,masks,state.depthWriteMask(),state.frontStencil().writeMask(),scissor);
        if(!result.ok()){if(result.error()!=0)error(result.error());return;}
        if(!result.plan().empty()&&!Renderer.getInstance().executeCompatClear(result.plan()))error(0x502);
    }
    public static void clearBufferiv(int buffer,int drawbuffer,IntBuffer values){if(values==null){error(0x501);return;}int[] a=new int[values.remaining()];for(int i=0;i<a.length;i++)a[i]=values.get(values.position()+i);clearBufferiv(buffer,drawbuffer,a);}
    public static void clearBufferuiv(int buffer,int drawbuffer,IntBuffer values){if(values==null){error(0x501);return;}int[] a=new int[values.remaining()];for(int i=0;i<a.length;i++)a[i]=values.get(values.position()+i);clearBufferuiv(buffer,drawbuffer,a);}
    public static void clearBufferfv(int buffer,int drawbuffer,FloatBuffer values){if(values==null){error(0x501);return;}float[] a=new float[values.remaining()];for(int i=0;i<a.length;i++)a[i]=values.get(values.position()+i);clearBufferfv(buffer,drawbuffer,a);}
    private static int clearComponents(int buffer,int drawbuffer,boolean floating,boolean unsigned){
        if(buffer!=0x1800&&buffer!=0x1801&&buffer!=0x1802){error(0x500);return 0;}
        if(buffer==0x1800?(drawbuffer<0||drawbuffer>=VRenderSystem.getCompatState().maxDrawBuffers()):drawbuffer!=0){error(0x501);return 0;}
        if(buffer==0x1801&&(!floating||unsigned)||buffer==0x1802&&(floating||unsigned))return 0; // GL3.3 p218 undefined conversion: no command and no fabricated error
        GlFramebufferPlan framebuffer=drawPlan();if(framebuffer==null){error(0x506);return 0;}
        if(buffer==0x1800){var attachment=framebuffer.colorAtLocation(drawbuffer);if(attachment==null)return 0;
            boolean correct=attachment.category()==GlFramebufferPlan.Category.SINT?!floating&&!unsigned:attachment.category()==GlFramebufferPlan.Category.UINT?unsigned:floating;
            if(!correct)return 0;
        }
        return buffer==0x1800?4:1;
    }
    public static void clearBufferiv(int buffer,int drawbuffer,long values){int n=clearComponents(buffer,drawbuffer,false,false);if(n==0)return;if(values==0){error(0x501);return;}int[] a=new int[n];for(int i=0;i<n;i++)a[i]=MemoryUtil.memGetInt(values+4L*i);clearBufferiv(buffer,drawbuffer,a);}
    public static void clearBufferuiv(int buffer,int drawbuffer,long values){int n=clearComponents(buffer,drawbuffer,false,true);if(n==0)return;if(values==0){error(0x501);return;}int[] a=new int[n];for(int i=0;i<n;i++)a[i]=MemoryUtil.memGetInt(values+4L*i);clearBufferuiv(buffer,drawbuffer,a);}
    public static void clearBufferfv(int buffer,int drawbuffer,long values){int n=clearComponents(buffer,drawbuffer,true,false);if(n==0)return;if(values==0){error(0x501);return;}float[] a=new float[n];for(int i=0;i<n;i++)a[i]=MemoryUtil.memGetFloat(values+4L*i);clearBufferfv(buffer,drawbuffer,a);}

    /** Generic GL clear: validate every selected output before submitting the first clear. */
    public static void clear(int mask) {
        if (net.vulkanmod.integration.opengl.GlQueryObjects.skipRendering() || net.vulkanmod.integration.opengl.GlCompatFunctions.isEnabled(0x8C89)) return;
        if((mask&~(0x4000|0x100|0x400))!=0){error(0x501);return;}
        if(!validateDrawFramebuffer())return;
        GlFramebufferPlan framebuffer=currentPlan(false, false);if(framebuffer==null){error(0x506);return;}
        var state = VRenderSystem.getCompatState();
        Renderer renderer = Renderer.getInstance();
        if (renderer == null) { error(0x502); return; }
        if (boundFramebuffer == null && renderer.isSwapchainPassActive()
                && !state.scissorEnabled() && (mask & ~(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT)) == 0
                && framebuffer.width() == renderer.getBoundFramebuffer().getWidth()
                && framebuffer.height() == renderer.getBoundFramebuffer().getHeight()
                && defaultDraw[0] == GlFramebufferPlan.BACK_LEFT && framebuffer.colorAtLocation(0) != null
                && framebuffer.colorAtLocation(0).category() == GlFramebufferPlan.Category.UNORM
                && state.indexedColorMask(0) == 15) {
            if (!state.depthWriteMask() || framebuffer.depth() == null) mask &= ~GL_DEPTH_BUFFER_BIT;
            renderer.clearMainAttachments(mask, unorm(state.clearColorRed()), unorm(state.clearColorGreen()),
                    unorm(state.clearColorBlue()), unorm(state.clearColorAlpha()), state.clearDepth());
            return;
        }
        int[] masks=new int[8];for(int i=0;i<state.maxDrawBuffers();i++)masks[i]=state.indexedColorMask(i);
        GlClearPlan.Rect scissor=state.scissorEnabled()?new GlClearPlan.Rect(state.scissorX(),state.scissorY(),state.scissorWidth(),state.scissorHeight()):null;
        java.util.List<GlClearPlan> operations=new java.util.ArrayList<>();
        if((mask&0x4000)!=0)for(int location=0;location<state.maxDrawBuffers();location++){
            var attachment=framebuffer.colorAtLocation(location);if(attachment==null)continue;
            if(attachment.category().integer()){error(0x502);return;} // float-to-integer glClear conversion remains explicitly limited
            var result=GlClearPlan.prepare(framebuffer,0x1800,location,GlClearPlan.Value.floating(state.clearColorRed(),state.clearColorGreen(),state.clearColorBlue(),state.clearColorAlpha()),masks,state.depthWriteMask(),state.frontStencil().writeMask(),scissor);
            if(!result.ok()){error(result.error()!=0?result.error():0x502);return;}if(!result.plan().empty())operations.add(result.plan());
        }
        if((mask&(0x100|0x400))!=0){
            int buffer=(mask&0x100)!=0?(mask&0x400)!=0?0x84F9:0x1801:0x1802;
            GlClearPlan.Value value=buffer==0x84F9?GlClearPlan.Value.depthStencil(state.clearDepth(),state.clearStencil()):buffer==0x1801?GlClearPlan.Value.floating(state.clearDepth()):GlClearPlan.Value.signed(state.clearStencil());
            var result=GlClearPlan.prepare(framebuffer,buffer,0,value,masks,state.depthWriteMask(),state.frontStencil().writeMask(),scissor);
            if(!result.ok()){error(result.error()!=0?result.error():0x502);return;}if(!result.plan().empty())operations.add(result.plan());
        }
        for (int i = 0; i < operations.size(); i++) {
            if (!renderer.executeCompatClear(operations.get(i))) { error(0x502); return; }
        }
        if (boundFramebuffer != null && mask == (0x4000 | 0x100) && scissor == null
                && masks[0] == 15 && state.depthWriteMask() && operations.size() == 2
                && renderer.getBoundFramebuffer() == boundFramebuffer.framebuffer) {
            boundFramebuffer.fullClearSerial++;
        }
    }

    private static float unorm(float value) {
        return Math.max(0, Math.min(1, value));
    }

    private long fullClearSerial;
    private long clearedColorRevision, clearedDepthRevision;
    private float[] clearedChannels;

    public long fullClearSerial() {
        return fullClearSerial;
    }

    /** Called after unbind, once the clear pass has stored both images and applied its final layouts. */
    public void rememberTargetClear(long previousSerial, float[] channels) {
        if (previousSerial == fullClearSerial || !simpleTarget()) return;
        if (clearedChannels == null) clearedChannels = new float[4];
        System.arraycopy(channels, 0, clearedChannels, 0, 4);
        clearedColorRevision = colorAttachment.contentRevision();
        clearedDepthRevision = depthAttachment.contentRevision();
    }

    private boolean simpleTarget() {
        return !needsUpdate && framebuffer != null && apiTarget == null && !glRowOrder
                && framebuffer.getColorAttachmentCount() == 1 && drawBuffers[0] == COLOR0
                && colorAttachment != null && depthAttachment != null && stencilAttachment == null
                && refs[0].level == 0 && refs[8].level == 0 && !refs[0].layered && !refs[8].layered
                && colorAttachment.getCurrentLayout() == VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL
                && depthAttachment.getCurrentLayout() == VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
    }

    public boolean canReuseTargetClear(float[] channels) {
        if (clearedChannels == null || boundFramebuffer != null || readFramebuffer != null
                || !simpleTarget() || clearedColorRevision != colorAttachment.contentRevision()
                || clearedDepthRevision != depthAttachment.contentRevision()
                || !Arrays.equals(clearedChannels, channels)) return false;

        var state = VRenderSystem.getCompatState();
        Renderer renderer = Renderer.getInstance();
        return renderer != null && renderer.isSwapchainPassActive()
                && state.drawFramebuffer() == 0 && state.readFramebuffer() == 0
                && !state.scissorEnabled() && state.indexedColorMask(0) == 15 && state.depthWriteMask()
                && !GlQueryObjects.skipRendering() && !GlCompatFunctions.isEnabled(0x8C89);
    }

    public final int id;
    private boolean created;
    private final Ref[] refs=new Ref[10];
    private int[] drawBuffers={COLOR0,0,0,0,0,0,0,0};private int readBuffer=COLOR0;
    Framebuffer framebuffer;private VkTarget apiTarget;RenderPass clearRenderPass,loadRenderPass;
    VulkanImage colorAttachment,depthAttachment,stencilAttachment;
    boolean needsUpdate=true,clearOnFirstBind=false;
    /** True for FBOs a mod created through raw GL (outside vanilla RenderTarget allocation): stored in GL row order. */
    boolean glRowOrder;
    VkGlFramebuffer(int name){id=name;}
    public Framebuffer getFramebuffer(){return framebuffer;}
    public RenderPass getRenderPass(){return apiTarget!=null?apiTarget.loadPass():loadRenderPass;}
    public void create(){
        drawResourceChanged();
        try{createNative();}
        catch(IllegalArgumentException|IllegalStateException failure){cleanUp(false);needsUpdate=false;error(0x502);}
        catch(OutOfMemoryError failure){cleanUp(false);needsUpdate=false;error(0x505);}
    }
    private void createNative(){
        GlFramebufferPlan.Build build=plan(true,!Vulkan.DYNAMIC_RENDERING);
        if(!build.complete()){cleanUp(false);needsUpdate=false;if(build.limit()!=null&&plan(false).complete())error(0x502);return;}
        cleanUp(false);
        boolean legacy=refs[0]!=null&&refs[0].textureTarget==0xDE1&&refs[0].level==0&&!refs[0].layered&&refs[9]==null&&drawBuffers[0]==COLOR0&&readBuffer==COLOR0;
        for(int i=1;i<8;i++)legacy&=refs[i]==null&&drawBuffers[i]==0;
        if(refs[8]!=null)legacy&=refs[8].level==0&&!refs[8].layered;
        legacy&=build.plan().samples()==0;
        if (TargetGpuRouting.ENABLED && legacy) {
            apiTarget = VulkanTextures.compatibilityTarget(colorAttachment, depthAttachment);
            if (apiTarget != null) {
                framebuffer = apiTarget.framebuffer();
                framebuffer.glRowOrder = glRowOrder;
                needsUpdate = false;
                return;
            }
        }
        VulkanImage[] images=build.plan().physicalAttachments().stream().map(a->(VulkanImage)a.identity()).toArray(VulkanImage[]::new);
        framebuffer=Framebuffer.builder(build.plan(),images).build();framebuffer.glRowOrder=glRowOrder;
        loadRenderPass=RenderPass.builder(framebuffer).setLoadOp(VK_ATTACHMENT_LOAD_OP_LOAD).build();
        clearRenderPass=null;clearOnFirstBind=false;needsUpdate=false;
    }
    void cleanUp(boolean freeAttachments){
        clearedChannels = null;
        drawResourceChanged();
        if(framebuffer!=null&&apiTarget==null)framebuffer.cleanUp(false);
        if(loadRenderPass!=null)loadRenderPass.cleanUp();if(clearRenderPass!=null&&clearRenderPass!=loadRenderPass)clearRenderPass.cleanUp();
        framebuffer=null;apiTarget=null;loadRenderPass=null;clearRenderPass=null;
    }
    /** GL name deletion. Must run after completion; bindings were captured before the frame flush.
     * Type, name and actual object identity prevent another GL name or a reused name from being detached.
     */
    public static void onGlNamedObjectDeleted(int type,int name,Object owner,VulkanImage image,boolean retire,int drawId,int readId){
        if(name==0||owner==null)return;
        if(drawId!=0){VkGlFramebuffer f=map.get(drawId);if(f!=null)f.detachDeletedObject(type,name,owner);}
        if(readId!=0&&readId!=drawId){VkGlFramebuffer f=map.get(readId);if(f!=null)f.detachDeletedObject(type,name,owner);}
        if(retire)ATTACHMENT_LIFETIME.retire(image);
    }
    private void detachDeletedObject(int type,int name,Object owner){
        boolean changed=false;
        for(int i=0;i<refs.length;i++)if(refs[i]!=null&&refs[i].type==type&&refs[i].name==name&&refs[i].owner==owner){
            if(!changed)cleanUp(false);setSlot(i,null);changed=true;
        }
        if(changed){needsUpdate=true;drawResourceChanged();}
    }
    /** External image-owner retirement is not GL name deletion and must not detach arbitrary GL objects. */
    public static void onGlObjectDeleted(VulkanImage image){ATTACHMENT_LIFETIME.retire(image);}
    public static void releaseWhenDetached(VulkanImage image,Runnable release){if(ATTACHMENT_LIFETIME.referenceCount(image)==0)release.run();else BORROWED_RETIREMENTS.put(image,release);}
    public static void onImageReplaced(VulkanImage oldImage,VulkanImage newImage){onImageReplaced(oldImage,newImage,true);}
    static void onImageReplaced(VulkanImage oldImage,VulkanImage newImage,boolean retire){
        GlDrawStateVersion.attachmentStorageChanged();
        if(oldImage==null||oldImage==newImage)return;
        for(VkGlFramebuffer f:map.values()){
            boolean changed=false;for(int i=0;i<f.refs.length;i++)if(f.refs[i]!=null&&f.refs[i].image==oldImage){if(!changed)f.cleanUp(false);f.setSlot(i,f.refs[i].image(newImage));changed=true;}
            if(changed)f.needsUpdate=true;
        }
        if(retire)ATTACHMENT_LIFETIME.retire(oldImage);
    }
    private void replaceSlot(VulkanImage oldImage,VulkanImage newImage){
        if(oldImage==newImage)return;
        if(oldImage!=null){ATTACHMENT_LIFETIME.detach(oldImage);if(ATTACHMENT_LIFETIME.referenceCount(oldImage)==0){Runnable release=BORROWED_RETIREMENTS.remove(oldImage);if(release!=null)release.run();}}
        if(newImage!=null)ATTACHMENT_LIFETIME.attach(newImage);
    }
    private void detachAllAttachments(){for(int i=0;i<refs.length;i++)setSlot(i,null);}
}
