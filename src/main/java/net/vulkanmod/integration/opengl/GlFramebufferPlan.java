package net.vulkanmod.integration.opengl;

import org.lwjgl.vulkan.*;
import java.util.*;
import static org.lwjgl.vulkan.VK10.*;

/** Immutable production input for compatibility FBO/render-pass construction.
 * Normative source: GL 3.3 core (2010-03-11), 4.2.1 pp210-214,
 * 4.4.4 pp242-246, 4.4.7 pp248-249:
 * https://registry.khronos.org/OpenGL/specs/gl/glspec33.core.pdf
 * There is no EXT-style equal-dimensions completeness rule. Extent is the
 * intersection; physical attachment indices are NOT fragment output locations.
 */
public final class GlFramebufferPlan {
    public static final int COLOR_SLOTS=8, NONE=0, COLOR_ATTACHMENT0=0x8CE0;
    public static final int FRONT_LEFT=0x400, FRONT_RIGHT=0x401, BACK_LEFT=0x402, BACK_RIGHT=0x403,
            FRONT=0x404, BACK=0x405, LEFT=0x406, RIGHT=0x407, FRONT_AND_BACK=0x408;
    public static final int INVALID_ENUM=0x500, INVALID_VALUE=0x501, INVALID_OPERATION=0x502,
            INVALID_FRAMEBUFFER_OPERATION=0x506;
    public static final int COMPLETE=0x8CD5, UNDEFINED=0x8219, INCOMPLETE_ATTACHMENT=0x8CD6,
            MISSING_ATTACHMENT=0x8CD7, INCOMPLETE_DRAW_BUFFER=0x8CDB, INCOMPLETE_READ_BUFFER=0x8CDC,
            UNSUPPORTED=0x8CDD, INCOMPLETE_MULTISAMPLE=0x8D56, INCOMPLETE_LAYER_TARGETS=0x8DA8;
    public enum Category { UNORM, SNORM, FLOAT, SINT, UINT, DEPTH, STENCIL, DEPTH_STENCIL;
        public boolean color(){return ordinal()<=UINT.ordinal();}
        public boolean integer(){return this==SINT||this==UINT;}
        public int numericClass(){return this==SINT?1:this==UINT?2:0;}
    }
    /** All sizes describe the selected mip, not the level-zero store. samples is
     * GL's sample count (0 for a single-sample image); layerCount is the full
     * attached layer count for layered images and 1 for a selected face/slice.
     * Object/image lifetime remains owned by the caller, never by this plan.
     */
    public record Attachment(int objectType,int objectName,Object identity,int textureTarget,
            int mip,int layer,boolean layered,int layerCount,int width,int height,int samples,
            boolean fixedSampleLocations,int format,Category category,int aspect,
            long image,long view,boolean renderable) {
        public int vkSamples(){return samples==0?VK_SAMPLE_COUNT_1_BIT:samples;}
        public boolean valid(){return identity!=null&&objectName!=0&&(objectType==0x1702||objectType==0x8D41)
                &&(textureTarget==0?objectType==0x8D41&&mip==0&&layer==0&&!layered:objectType==0x1702)
                &&mip>=0&&layer>=0&&layerCount>0
                &&(!layered?layerCount==1:true)&&width>0&&height>0&&samples>=0
                &&(samples==0||Integer.bitCount(samples)==1)&&category!=null&&aspect!=0&&renderable;}
    }
    public record Selection(int[] buffers,int error,String limit) {
        public Selection(int[] buffers,int error){this(buffers,error,null);}
        public Selection {buffers=buffers==null?null:buffers.clone();}
        @Override public int[] buffers(){return buffers==null?null:buffers.clone();}
        public boolean ok(){return error==0;}
    }
    /** limit is a Vulkan/backend limitation, not a fabricated GL specification error. */
    public record Build(GlFramebufferPlan plan,int status,int error,String limit) {
        public boolean complete(){return status==COMPLETE&&error==0;}
    }
    private final boolean defaultFramebuffer;
    private final Attachment[] colors;
    private final Attachment depth,stencil;
    private final int[] drawBuffers,physicalByLocation;
    private final int readBuffer,width,height,samples,layers;
    private final List<Attachment> physical;
    private final int depthIndex,stencilIndex;
    private GlFramebufferPlan(boolean defaultFramebuffer,Attachment[] colors,Attachment depth,Attachment stencil,
            int[] drawBuffers,int readBuffer,int width,int height,int samples,int layers,
            List<Attachment> physical,int[] references,int depthIndex,int stencilIndex) {
        this.defaultFramebuffer=defaultFramebuffer;this.colors=colors.clone();this.depth=depth;this.stencil=stencil;
        this.drawBuffers=drawBuffers.clone();this.readBuffer=readBuffer;this.width=width;this.height=height;
        this.samples=samples;this.layers=layers;this.physical=List.copyOf(physical);
        this.physicalByLocation=references.clone();this.depthIndex=depthIndex;this.stencilIndex=stencilIndex;
    }
    private static int index(boolean defaults,int token){return defaults?token-FRONT_LEFT:token-COLOR_ATTACHMENT0;}
    private static boolean defaultToken(int token){return token>=FRONT_LEFT&&token<=FRONT_AND_BACK;}
    /** glDrawBuffers: BACK is intentionally invalid here; glDrawBuffer accepts it. */
    public static Selection drawBuffers(boolean defaults,Attachment[] colors,int[] tokens) {
        if(tokens==null||tokens.length>COLOR_SLOTS)return new Selection(null,INVALID_VALUE);
        if(colors==null||colors.length!=(defaults?4:COLOR_SLOTS))return new Selection(null,INVALID_VALUE);
        int used = 0;
        int[] result=new int[COLOR_SLOTS];
        for(int i=0;i<tokens.length;i++) {
            int token=tokens[i];if(token==NONE)continue;
            if(defaults) {
                if(token>=COLOR_ATTACHMENT0&&token<COLOR_ATTACHMENT0+32)return new Selection(null,INVALID_OPERATION);
                if(token<FRONT_LEFT||token>BACK_RIGHT)return new Selection(null,INVALID_ENUM);
                if(colors[index(true,token)]==null)return new Selection(null,INVALID_OPERATION);
            } else {
                if(defaultToken(token)||token>=COLOR_ATTACHMENT0+COLOR_SLOTS&&token<COLOR_ATTACHMENT0+32)
                    return new Selection(null,INVALID_OPERATION);
                if(token<COLOR_ATTACHMENT0||token>=COLOR_ATTACHMENT0+COLOR_SLOTS)return new Selection(null,INVALID_ENUM);
            }
            int bit = 1 << index(defaults, token);
            if ((used & bit) != 0) return new Selection(null, INVALID_OPERATION);
            used |= bit;
            result[i]=token;
        }
        return new Selection(result,0);
    }
    /** Single DrawBuffer resets every other location. Default aliases may name
     * several buffers; this backend represents only aliases selecting one image.
     * Such multi-image aliases are explicitly limited, never silently reduced.
     */
    public static Selection drawBuffer(boolean defaults,Attachment[] colors,int token) {
        if(defaults&&defaultToken(token)&&token>BACK_RIGHT) {
            int[] candidates=switch(token){case FRONT->new int[]{0,1};case BACK->new int[]{2,3};
                case LEFT->new int[]{0,2};case RIGHT->new int[]{1,3};default->new int[]{0,1,2,3};};
            if(colors==null||colors.length!=4)return new Selection(null,INVALID_VALUE);
            int selected=NONE,count=0;for(int i:candidates)if(colors[i]!=null){selected=FRONT_LEFT+i;count++;}
            if(count==0)return new Selection(null,INVALID_OPERATION);
            if(count>1)return new Selection(null,INVALID_OPERATION,"Default framebuffer alias selects multiple images; requires true broadcast rendering");
            return drawBuffers(true,colors,new int[]{selected});
        }
        if(!defaults&&defaultToken(token))return new Selection(null,INVALID_OPERATION);
        if(!defaults&&token>=COLOR_ATTACHMENT0+COLOR_SLOTS&&token<COLOR_ATTACHMENT0+32)
            return new Selection(null,INVALID_VALUE);
        return drawBuffers(defaults,colors,new int[]{token});
    }
    /** ReadBuffer aliases FRONT/BACK choose the left buffer; no multiple-source read. */
    public static Selection readBuffer(boolean defaults,Attachment[] colors,int token) {
        if(defaults&&(token==FRONT||token==LEFT||token==FRONT_AND_BACK))token=FRONT_LEFT;
        if(defaults&&token==BACK)token=BACK_LEFT;
        if(defaults&&token==RIGHT)token=FRONT_RIGHT;
        if(!defaults&&token>=COLOR_ATTACHMENT0+COLOR_SLOTS&&token<COLOR_ATTACHMENT0+32)return new Selection(null,INVALID_ENUM);
        Selection selected=drawBuffer(defaults,colors,token);
        return selected.ok()?new Selection(new int[]{selected.buffers[0]},0):selected;
    }
    public static Build build(boolean defaults,boolean defaultExists,Attachment[] colors,Attachment depth,Attachment stencil,
            int[] drawBuffers,int readBuffer,boolean legacy) {
        if(colors==null||colors.length!=(defaults?4:COLOR_SLOTS)||drawBuffers==null||drawBuffers.length!=COLOR_SLOTS)
            return new Build(null,0,INVALID_VALUE,null);
        if(defaults&&!defaultExists)return new Build(null,UNDEFINED,0,null);
        // Input routes are canonical (DrawBuffer aliases resolved by selection).
        Selection draw=drawBuffers(defaults,colors,drawBuffers),read=readBuffer(defaults,colors,readBuffer);
        if(!draw.ok()||!read.ok())return new Build(null,0,!draw.ok()?draw.error():read.error(),null);
        List<Attachment> all=new ArrayList<>();int[] colorPhysical=new int[colors.length];Arrays.fill(colorPhysical,VK_ATTACHMENT_UNUSED);
        for(int i=0;i<colors.length;i++)if(colors[i]!=null){colorPhysical[i]=all.size();all.add(colors[i]);}
        int di=depth==null?-1:all.size();if(depth!=null)all.add(depth);
        boolean shared=depth!=null&&stencil!=null&&sameImage(depth,stencil);
        int si=stencil==null?-1:shared?di:all.size();if(stencil!=null&&!shared)all.add(stencil);
        if(all.isEmpty())return new Build(null,defaults?COMPLETE:MISSING_ATTACHMENT,0,"No backing images to build a Vulkan framebuffer");
        for(Attachment a:all)if(!a.valid())return new Build(null,INCOMPLETE_ATTACHMENT,0,null);
        for(Attachment c:colors)if(c!=null&&(!c.category.color()||c.aspect!=VK_IMAGE_ASPECT_COLOR_BIT))return new Build(null,INCOMPLETE_ATTACHMENT,0,null);
        if(depth!=null&&(depth.aspect&VK_IMAGE_ASPECT_DEPTH_BIT)==0||stencil!=null&&(stencil.aspect&VK_IMAGE_ASPECT_STENCIL_BIT)==0)
            return new Build(null,INCOMPLETE_ATTACHMENT,0,null);
        int[] refs=new int[COLOR_SLOTS];Arrays.fill(refs,VK_ATTACHMENT_UNUSED);
        for(int i=0;i<COLOR_SLOTS;i++)if(drawBuffers[i]!=NONE){
            int slot=index(defaults,drawBuffers[i]);if(colors[slot]==null)return new Build(null,INCOMPLETE_DRAW_BUFFER,0,null);
            refs[i]=colorPhysical[slot];
        }
        if(readBuffer!=NONE&&colors[index(defaults,read.buffers[0])]==null)return new Build(null,INCOMPLETE_READ_BUFFER,0,null);
        int w=Integer.MAX_VALUE,h=Integer.MAX_VALUE,s=all.get(0).samples,l=Integer.MAX_VALUE;
        boolean layered=all.get(0).layered,anyRb=false,anyVariable=false;
        Boolean textureFixed=null;Integer colorTarget=null;
        for(Attachment a:all){
            w=Math.min(w,a.width);h=Math.min(h,a.height);l=Math.min(l,a.layerCount);
            if(a.samples!=s)return new Build(null,INCOMPLETE_MULTISAMPLE,0,null);
            if(a.textureTarget==0)anyRb=true;else{
                if(textureFixed!=null&&textureFixed!=a.fixedSampleLocations)return new Build(null,INCOMPLETE_MULTISAMPLE,0,null);
                textureFixed=a.fixedSampleLocations;anyVariable|=!a.fixedSampleLocations;
            }
            if(a.layered!=layered)return new Build(null,INCOMPLETE_LAYER_TARGETS,0,null);
        }
        if(anyRb&&anyVariable)return new Build(null,INCOMPLETE_MULTISAMPLE,0,null);
        if(layered)for(Attachment c:colors)if(c!=null){
            if(colorTarget!=null&&colorTarget!=c.textureTarget)return new Build(null,INCOMPLETE_LAYER_TARGETS,0,null);
            colorTarget=c.textureTarget;
        }
        String limit=legacy&&depth!=null&&stencil!=null&&!shared?"Legacy Vulkan requires a shared depth/stencil image":null;
        GlFramebufferPlan plan=new GlFramebufferPlan(defaults,colors,depth,stencil,drawBuffers,read.buffers[0],w,h,s,l,all,refs,di,si);
        return new Build(plan,limit!=null&&legacy&&depth!=null&&stencil!=null&&!shared?UNSUPPORTED:COMPLETE,0,limit);
    }
    public static boolean sameImage(Attachment a,Attachment b){return a.identity==b.identity&&a.mip==b.mip&&a.layer==b.layer&&a.layered==b.layered;}
    public boolean defaultFramebuffer(){return defaultFramebuffer;}
    public int width(){return width;}public int height(){return height;}public int samples(){return samples;}
    public int vkSamples(){return samples==0?VK_SAMPLE_COUNT_1_BIT:samples;}
    public int layers(){return layers;}public boolean layered(){return physical.get(0).layered;}
    public List<Attachment> physicalAttachments(){return physical;}
    /** A GL-complete FBO may still require an unimplemented Vulkan alias layout.
     * Keep this separate from build()/CheckFramebufferStatus: rejecting native
     * recording must not fabricate a GL completeness failure or drop a slot.
     * Shared depth/stencil has already been deduplicated in the physical list.
     */
    public String backendLimitation(){
        for(int i=0;i<physical.size();i++)for(int j=i+1;j<physical.size();j++){
            Attachment a=physical.get(i),b=physical.get(j);
            if(a.identity()!=b.identity()||a.mip()!=b.mip())continue;
            long aStart=a.layer(),bStart=b.layer();
            long aEnd=aStart+a.layerCount(),bEnd=bStart+b.layerCount();
            if(aStart<bEnd&&bStart<aEnd)
                return "Overlapping attachment image subresources (physical "+i+" and "+j+") require an explicit Vulkan alias render-pass layout";
        }
        return null;
    }
    public int[] references(){return physicalByLocation.clone();}
    public int physicalIndex(int location) { return physicalByLocation[location]; }
    public int[] drawBuffers(){return drawBuffers.clone();}
    /** Vulkan may omit only trailing NONE outputs; interior holes retain their location. */
    public int outputCount(){int n=COLOR_SLOTS;while(n>0&&drawBuffers[n-1]==NONE)n--;return n;}
    public int[] outputFormats(){return Arrays.copyOf(colorFormats(),outputCount());}
    public int readBuffer(){return readBuffer;}
    public Attachment depth(){return depth;}public Attachment stencil(){return stencil;}
    public int depthIndex(){return depthIndex;}public int stencilIndex(){return stencilIndex;}
    public Attachment colorAtLocation(int location){return location<0||location>=COLOR_SLOTS||physicalByLocation[location]==VK_ATTACHMENT_UNUSED?null:physical.get(physicalByLocation[location]);}
    public Attachment readColor(){return readBuffer==NONE?null:colors[index(defaultFramebuffer,readBuffer)];}
    public int[] colorFormats(){int[] out=new int[COLOR_SLOTS];for(int i=0;i<out.length;i++){Attachment a=colorAtLocation(i);out[i]=a==null?VK_FORMAT_UNDEFINED:a.format;}return out;}
    /** Physical render-pass descriptions use the same format/sample metadata as
     * references and dynamic pipeline formats. GL attachment binding never clears
     * contents implicitly: existing data is LOADed until an explicit clear.
     */
    public boolean describeAttachments(VkAttachmentDescription.Buffer out){
        if(out==null||out.remaining()<physical.size())return false;
        for(int i=0;i<physical.size();i++){
            Attachment a=physical.get(i);boolean color=a.category.color();
            int layout=color?VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL:VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
            out.get(out.position()+i).flags(0).format(a.format).samples(a.vkSamples())
                .loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .stencilLoadOp((a.aspect&VK_IMAGE_ASPECT_STENCIL_BIT)!=0?VK_ATTACHMENT_LOAD_OP_LOAD:VK_ATTACHMENT_LOAD_OP_DONT_CARE)
                .stencilStoreOp((a.aspect&VK_IMAGE_ASPECT_STENCIL_BIT)!=0?VK_ATTACHMENT_STORE_OP_STORE:VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .initialLayout(layout).finalLayout(layout);
        }return true;
    }
    /** Legacy references preserve all locations, with NONE represented by UNUSED. */
    public boolean describeReferences(VkAttachmentReference.Buffer out){
        int count=outputCount();
        if(out==null||out.remaining()<count)return false;
        for(int i=0;i<count;i++)out.get(out.position()+i).attachment(physicalByLocation[i]).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        return true;
    }
    /** Dynamic rendering uses null views for holes, never compacted locations. */
    public boolean describeRendering(VkRenderingAttachmentInfo.Buffer out){
        int count=outputCount();
        if(out==null||out.remaining()<count)return false;
        for(int i=0;i<count;i++){Attachment a=colorAtLocation(i);if(a!=null&&a.view==0)return false;}
        for(int i=0;i<count;i++){
            Attachment a=colorAtLocation(i);out.get(out.position()+i).sType$Default().pNext(0).imageView(a==null?0:a.view)
                .imageLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL).resolveMode(0).resolveImageView(0)
                .resolveImageLayout(VK_IMAGE_LAYOUT_UNDEFINED).loadOp(VK_ATTACHMENT_LOAD_OP_LOAD).storeOp(VK_ATTACHMENT_STORE_OP_STORE);
        }return true;
    }
    /** GL 3.3 has indexed enable/mask, but shared blend factors/equations.
     * Vulkan factors/ops are passed already translated by the existing semantic source. */
    public boolean describeBlend(VkPipelineColorBlendAttachmentState.Buffer out,boolean[] enabled,int[] masks,
            int srcRgb,int dstRgb,int rgbOp,int srcAlpha,int dstAlpha,int alphaOp){
        int count=outputCount();
        if(out==null||out.remaining()<count||enabled==null||enabled.length<count||masks==null||masks.length<count)return false;
        for(int i=0;i<count;i++){
            Attachment a=colorAtLocation(i);out.get(out.position()+i).blendEnable(a!=null&&!a.category.integer()&&enabled[i])
                .colorWriteMask(a==null?0:masks[i]&15).srcColorBlendFactor(srcRgb).dstColorBlendFactor(dstRgb)
                .colorBlendOp(rgbOp).srcAlphaBlendFactor(srcAlpha).dstAlphaBlendFactor(dstAlpha).alphaBlendOp(alphaOp);
        }return true;
    }
}
