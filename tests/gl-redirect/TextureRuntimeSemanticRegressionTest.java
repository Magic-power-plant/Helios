package test.glredirect;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import net.vulkanmod.gl.*;
import net.vulkanmod.integration.opengl.GlFrameSync;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.texture.*;
import org.lwjgl.system.MemoryUtil;
import static org.lwjgl.vulkan.VK10.*;

/** Executes real VkGlTexture plus real context state, replacing only GPU/MC boundaries with recording spies. */
public final class TextureRuntimeSemanticRegressionTest {
    private static int assertions;
    private static final int TWO=0xDE1,ARRAY=0x8C1A,CUBE=0x8513,THREE=0x806F,RGBA=0x1908,UBYTE=0x1401;
    private static void check(boolean v){assertions++;if(!v)throw new AssertionError("runtime texture assertion "+assertions+" events="+GlFrameSync.EVENTS);}
    private static void error(int v){check(VRenderSystem.getCompatState().errors().getAndClear()==v);}
    private static int texture(int target){int name=VkGlTexture.genTextureId();check(!VkGlTexture.isTexture(name));VkGlTexture.bindTexture(target,name);check(VkGlTexture.isTexture(name));return name;}
    private static void image(int target,int level,int w,int h,int d,ByteBuffer b,boolean three){VkGlTexture.texImage(target,level,0x8058,w,h,d,0,RGBA,UBYTE,b,three);}
    private static void glyphMask() {
        int id = texture(TWO);
        VkGlTexture.texImage(TWO, 0, 0x8229, 4, 4, 1, 0, 0x1903, UBYTE, ByteBuffer.wrap(new byte[16]), false);
        var atlas = VkGlTexture.getTexture(id);
        check(atlas.hasIdentitySwizzle());
        // Modern UI sets each GL_TEXTURE_SWIZZLE channel separately.
        VkGlTexture.textureParameter(TWO, 0x8E42, 1);
        VkGlTexture.textureParameter(TWO, 0x8E43, 1);
        VkGlTexture.textureParameter(TWO, 0x8E44, 1);
        VkGlTexture.textureParameter(TWO, 0x8E45, 0x1903);
        var view = atlas.resolveSampledView();
        check(!view.identitySwizzle() && view.baseMipLevel() == 0 && view.mipLevelCount() == 1);
        check(Arrays.equals(Arrays.copyOfRange(atlas.getVulkanImage().view, 6, 10),
                new int[]{VK_COMPONENT_SWIZZLE_ONE, VK_COMPONENT_SWIZZLE_ONE, VK_COMPONENT_SWIZZLE_ONE, VK_COMPONENT_SWIZZLE_R}));
        VkGlTexture.textureParameteriv(TWO, 0x8E46, new int[]{0x1903, 0x1904, 0x1905, 0x1906}, 0);
        check(atlas.hasIdentitySwizzle());
        VkGlTexture.glDeleteTextures(id);
        error(0);
    }
    private static void halfFloatTarget() {
        int id = texture(TWO);
        VkGlTexture.texImage(TWO, 0, 0x881A, 1, 1, 1, 0, RGBA, 0x1406, 0L, false);
        error(0);
        var image = VkGlTexture.getTexture(id).getVulkanImage();
        check(image.format == VK_FORMAT_R16G16B16A16_SFLOAT && image.lastUpload == null);
        check((image.usage & VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT) != 0);
        check(VkGlTexture.textureLevelParameter(TWO, 0, 0x805F) == 16);
        check(VkGlTexture.textureLevelParameter(TWO, 0, 0x8C10) == 0x1406);
        var floats = ByteBuffer.allocate(16).order(java.nio.ByteOrder.nativeOrder());
        floats.putFloat(-0f).putFloat(0x1p-24f).putFloat(1.00048828125f).putFloat(65504f).flip();
        VkGlTexture.texSubImage(TWO, 0, 0, 0, 0, 1, 1, 1, RGBA, 0x1406, floats, false);
        var half = ByteBuffer.allocate(8).order(java.nio.ByteOrder.nativeOrder());
        half.putShort((short) 0x8000).putShort((short) 1).putShort((short) 0x3c00).putShort((short) 0x7bff).flip();
        check(Arrays.equals(half.array(), image.lastUpload));
        ImageUtil.download = image.lastUpload;
        check(VkGlTexture.getTextureImage(TWO, 0, RGBA, 0x1406, floats));
        check(Float.floatToRawIntBits(floats.getFloat(0)) == 0x80000000 && floats.getFloat(4) == 0x1p-24f);
        check(floats.getFloat(8) == 1f && floats.getFloat(12) == 65504f);
        half.putShort(0, (short) 0xfc00);
        VkGlTexture.texImage(TWO, 0, 0x881A, 1, 1, 1, 0, RGBA, 0x140B, half, false);
        check(Arrays.equals(half.array(), image.lastUpload));
        VkGlTexture.glDeleteTextures(id);
        error(0);
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var state=VRenderSystem.getCompatState();state.reset();
        glyphMask();
        halfFloatTarget();
        int reserved=VkGlTexture.genTextureId();check(!VkGlTexture.isTexture(reserved));int events=GlFrameSync.EVENTS.size();VkGlTexture.glDeleteTextures(reserved);check(GlFrameSync.EVENTS.size()==events);
        int two=texture(TWO);VkGlTexture.bindTexture(ARRAY,two);error(0x502);check(state.textureBinding(0,ARRAY)==0);check(VkGlTexture.getTexture(two).getTarget()==TWO);
        VkGlTexture.bindTexture(TWO,800000);check(VkGlTexture.isTexture(800000));check(VkGlTexture.genTextureId()!=800000);
        VkGlTexture.bindTexture(TWO,two);
        byte[] sixteen=new byte[16];for(int i=0;i<16;i++)sixteen[i]=(byte)(i+1);
        ByteBuffer pixels=ByteBuffer.wrap(new byte[20]);pixels.position(2);pixels.put(sixteen);pixels.position(2);pixels.limit(18);
        image(TWO,0,2,2,1,pixels,false);error(0);check(pixels.position()==2&&pixels.limit()==18);
        var t=VkGlTexture.getTexture(two);var first=t.getVulkanImage();check(Arrays.equals(first.lastUpload,sixteen));
        check(first.viewType==VK_IMAGE_VIEW_TYPE_2D);check((first.usage&VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)!=0);
        check(GlFrameSync.EVENTS.indexOf("wait")<GlFrameSync.EVENTS.indexOf("upload"));
        VkGlTexture.textureParameter(TWO,0x2801,0x2600);check(t.samplingComplete(t.samplerParameters()));
        VkGlTexture.textureParameter(TWO,0x2801,0x2700);check(!t.samplingComplete(t.samplerParameters()));
        int beforeCopies=ImageUtil.copies;
        image(TWO,1,1,1,1,ByteBuffer.wrap(new byte[4]),false);error(0);check(ImageUtil.copies==beforeCopies+1);check(t.samplingComplete(t.samplerParameters()));check(t.getVulkanImage()!=first);
        check(GlFrameSync.EVENTS.lastIndexOf("copy")>GlFrameSync.EVENTS.lastIndexOf("begin-completed-operation")-2);
        // No data means undefined GL contents: preserve metadata, never copy undefined backend storage.
        int blank=texture(TWO);image(TWO,0,4,4,1,null,false);var blankImage=VkGlTexture.getTexture(blank).getVulkanImage();check(blankImage.getCurrentLayout(0)==VK_IMAGE_LAYOUT_UNDEFINED);
        beforeCopies=ImageUtil.copies;image(TWO,1,2,2,1,null,false);error(0);check(ImageUtil.copies==beforeCopies);check(VkGlTexture.textureLevelParameter(TWO,0,0x1000)==4);check(VkGlTexture.textureLevelParameter(TWO,1,0x1000)==2);
        // Copy failure leaves old image and definitions intact and frees the new allocation.
        int grow=texture(TWO);image(TWO,0,4,4,1,ByteBuffer.wrap(new byte[64]),false);error(0);var growTexture=VkGlTexture.getTexture(grow);var old=growTexture.getVulkanImage();ImageUtil.failCopy=true;int allocations=VulkanImage.allocations.size();
        image(TWO,2,1,1,1,null,false);error(0x502);check(growTexture.getVulkanImage()==old);check(VulkanImage.allocations.size()==allocations+1);check(VulkanImage.allocations.get(allocations).freed);check(VkGlTexture.textureLevelParameter(TWO,2,0x1000)==0);
        int beforeMipmapAllocations=VulkanImage.allocations.size();VkGlTexture.generateTextureMipmap(TWO);error(0x502);
        check(growTexture.getVulkanImage()==old);check(VulkanImage.allocations.size()==beforeMipmapAllocations+1);check(VulkanImage.allocations.get(beforeMipmapAllocations).freed);
        ImageUtil.failCopy=false;int afterFailedMipmap=VulkanImage.allocations.size();image(TWO,0,4,4,1,null,false);error(0);check(VulkanImage.allocations.size()==afterFailedMipmap);check(growTexture.getVulkanImage()==old);
        VkGlTexture.bindTexture(TWO,two);
        // Failed completion cannot delete or detach a name.
        GlFrameSync.failWait=true;VkGlTexture.glDeleteTextures(two);error(0x502);check(VkGlTexture.isTexture(two));check(state.textureBinding(0,TWO)==two);GlFrameSync.failWait=false;
        var selected2D=VTextureSelector.getBoundTexture(0);
        int array=texture(ARRAY);check(VTextureSelector.getBoundTexture(0)==selected2D);byte[] source=new byte[48];for(int i=0;i<source.length;i++)source[i]=(byte)i;
        state.pixelStore(0xCF2,2);state.pixelStore(0x806E,2);state.pixelStore(0xCF4,1);state.pixelStore(0xCF3,1);state.pixelStore(0x806D,1);
        image(ARRAY,0,1,1,2,ByteBuffer.wrap(source),true);error(0);var a=VkGlTexture.getTexture(array).getVulkanImage();
        check(a.arrayLayers==2&&a.depth==1&&a.viewType==VK_IMAGE_VIEW_TYPE_2D_ARRAY);check(Arrays.equals(a.lastUpload,new byte[]{28,29,30,31,44,45,46,47}));
        check(Arrays.equals(a.uploadRegion,new int[]{0,0,2,0,0,0,1,1,1}));check(VTextureSelector.getBoundTexture(0)==selected2D);
        state.pixelStore(0xCF2,0);state.pixelStore(0x806E,0);state.pixelStore(0xCF4,0);state.pixelStore(0xCF3,0);state.pixelStore(0x806D,0);
        VkGlTexture.textureParameter(ARRAY,0x2801,0x2600);check(VkGlTexture.getTexture(array).samplingComplete(VkGlTexture.getTexture(array).samplerParameters()));
        // Context unit target bindings remain independent.
        VkGlTexture.activeTexture(0x84C1);int volume=texture(THREE);image(THREE,0,1,1,2,ByteBuffer.wrap(new byte[8]),true);error(0);var v=VkGlTexture.getTexture(volume).getVulkanImage();
        check(v.depth==2&&v.arrayLayers==1&&v.viewType==VK_IMAGE_VIEW_TYPE_3D);check(v.uploadRegion[8]==2&&v.uploadRegion[2]==1);check(state.textureBinding(0,ARRAY)==array);check(state.textureBinding(1,THREE)==volume);
        int cube=texture(CUBE);for(int face=0x8515;face<=0x851A;face++){image(face,0,2,2,1,ByteBuffer.wrap(sixteen),false);error(0);check(VkGlTexture.getTexture(cube).getVulkanImage().uploadRegion[1]==face-0x8515);}
        var c=VkGlTexture.getTexture(cube);check(c.getVulkanImage().arrayLayers==6&&c.getVulkanImage().viewType==VK_IMAGE_VIEW_TYPE_CUBE);
        VkGlTexture.textureParameter(CUBE,0x2801,0x2600);check(c.samplingComplete(c.samplerParameters()));
        VkGlTexture.textureParameteriv(CUBE,0x8E46,new int[]{0x1906,0x1905,0x1904,0x1903,0xDEADBEEF},0);error(0);check(c.getSampledView()==123);check(c.getVulkanImage().view[6]==VK_COMPONENT_SWIZZLE_A);
        // Invalid enums must be rejected before dereferencing an untrusted native address.
        VkGlTexture.textureParameteriv(CUBE,0xDEAD,1L,0);error(0x500);VkGlTexture.textureParameterfv(0xDEAD,0x2801,1L);error(0x500);
        int[] output={91,92,93,94};check(!VkGlTexture.getTextureParameteriv(0x8515,0x2801,output,0));error(0x500);check(output[0]==91);check(!VkGlTexture.getTextureParameteriv(CUBE,0xDEAD,output,0));error(0x500);check(output[0]==91);
        IntBuffer readOnly=IntBuffer.wrap(output).asReadOnlyBuffer();check(!VkGlTexture.getTextureParameteriv(CUBE,0x2801,readOnly,0));error(0x501);
        int[] levelOutput={77};check(!VkGlTexture.getTextureLevelParameteriv(CUBE,0,0xDEAD,levelOutput));error(0x500);check(levelOutput[0]==77);
        // Deleting a different target must not clear the currently selected MC 2D image.
        VkGlTexture.bindTexture(TWO,two);check(VTextureSelector.getBoundTexture(1)==t.getVulkanImage());
        VkGlTexture.glDeleteTextures(volume);error(0);check(state.textureBinding(1,THREE)==0);check(state.textureBinding(1,TWO)==two);check(VTextureSelector.getBoundTexture(1)==t.getVulkanImage());
        // PBO offset bounds and mapped status are semantic checks, client-NIO cannot bypass a PBO.
        VkGlBuffer pbo=new VkGlBuffer();pbo.data=MemoryUtil.memAlloc(8);VkGlBuffer.unpack=pbo;
        VkGlTexture.texSubImage(0x8515,0,0,0,0,2,2,1,RGBA,UBYTE,0L,false);error(0x502);
        VkGlTexture.texSubImage(0x8515,0,0,0,0,1,1,1,RGBA,UBYTE,ByteBuffer.wrap(new byte[4]),false);error(0x502);
        pbo.mapped=true;VkGlTexture.texSubImage(0x8515,0,0,0,0,1,1,1,RGBA,UBYTE,0L,false);error(0x502);VkGlBuffer.unpack=null;MemoryUtil.memFree(pbo.data);
        // Real readback packing, caller NIO position preservation and failed completion preservation.
        VkGlTexture.activeTexture(0x84C0);VkGlTexture.bindTexture(TWO,two);ImageUtil.download=sixteen.clone();ByteBuffer out=ByteBuffer.allocate(20);Arrays.fill(out.array(),(byte)99);out.position(2);out.limit(18);
        check(VkGlTexture.getTextureImage(TWO,0,RGBA,UBYTE,out));error(0);check(out.position()==2&&out.limit()==18);check(out.array()[0]==99&&out.array()[19]==99);for(int i=0;i<16;i++)check(out.get(i+2)==sixteen[i]);
        byte[] saved=out.array().clone();GlFrameSync.failWait=true;check(!VkGlTexture.getTextureImage(TWO,0,RGBA,UBYTE,out));error(0x502);check(Arrays.equals(saved,out.array()));GlFrameSync.failWait=false;
        // 8-bit RGBA channel orders are reordered byte-exactly (BGRA / UNSIGNED_INT_8_8_8_8[_REV], little-endian client memory).
        int orders=texture(TWO);byte[] rgba={1,2,3,4};
        VkGlTexture.texImage(TWO,0,0x8058,1,1,1,0,0x80E1,0x8035,ByteBuffer.wrap(new byte[]{4,1,2,3}),false);error(0);
        var ordered=VkGlTexture.getTexture(orders).getVulkanImage();check(Arrays.equals(ordered.lastUpload,rgba));
        ordered.recording = true;
        ByteBuffer client = ByteBuffer.allocateDirect(6).put(new byte[]{9,3,2,1,4,9}).position(1).limit(5);
        int before = GlFrameSync.EVENTS.size();
        VkGlTexture.texSubImage(TWO,0,0,0,0,1,1,1,0x80E1,UBYTE,client,false);
        error(0);
        check(GlFrameSync.EVENTS.subList(before, GlFrameSync.EVENTS.size()).equals(java.util.List.of("frame-copy")));
        check(client.position()==1 && client.limit()==5 && client.get(1)==3);
        client.put(1,(byte)99);
        check(Arrays.equals(ordered.lastUpload,rgba));
        pbo.mapped = false;
        pbo.data = MemoryUtil.memAlloc(8);
        VkGlBuffer.unpack = pbo;
        try {
            pbo.data.put(4,rgba);
            before = GlFrameSync.EVENTS.size();
            VkGlTexture.texSubImage(TWO,0,0,0,0,1,1,1,RGBA,UBYTE,4L,false);
            error(0);
            pbo.data.put(4,(byte)99);
            check(Arrays.equals(ordered.lastUpload,rgba));
            VkGlTexture.texSubImage(TWO,0,0,0,0,1,1,1,RGBA,UBYTE,5L,false);
            error(0x502);
            check(GlFrameSync.EVENTS.subList(before, GlFrameSync.EVENTS.size()).equals(java.util.List.of("frame-copy")));
        } finally {
            VkGlBuffer.unpack = null;
            MemoryUtil.memFree(pbo.data);
        }
        ordered.recording = false;
        VkGlTexture.texSubImage(TWO,0,0,0,0,1,1,1,0x80E1,UBYTE,ByteBuffer.wrap(new byte[]{3,2,1,4}),false);error(0);check(Arrays.equals(ordered.lastUpload,rgba));
        VkGlTexture.texSubImage(TWO,0,0,0,0,1,1,1,0x80E1,0x8367,ByteBuffer.wrap(new byte[]{3,2,1,4}),false);error(0);check(Arrays.equals(ordered.lastUpload,rgba));
        VkGlTexture.texSubImage(TWO,0,0,0,0,1,1,1,RGBA,0x8035,ByteBuffer.wrap(new byte[]{4,3,2,1}),false);error(0);check(Arrays.equals(ordered.lastUpload,rgba));
        VkGlTexture.texSubImage(TWO,0,0,0,0,1,1,1,RGBA,0x8367,ByteBuffer.wrap(rgba.clone()),false);error(0);check(Arrays.equals(ordered.lastUpload,rgba));
        ImageUtil.download=rgba.clone();ByteBuffer argb=ByteBuffer.allocate(4);check(VkGlTexture.getTextureImage(TWO,0,0x80E1,0x8035,argb));error(0);check(Arrays.equals(argb.array(),new byte[]{4,1,2,3}));
        ImageUtil.download=rgba.clone();ByteBuffer bgra=ByteBuffer.allocate(4);check(VkGlTexture.getTextureImage(TWO,0,0x80E1,UBYTE,bgra));error(0);check(Arrays.equals(bgra.array(),new byte[]{3,2,1,4}));
        VkGlTexture.texSubImage(TWO,0,0,0,0,1,1,1,0x1907,0x8035,ByteBuffer.wrap(rgba.clone()),false);error(0x500);
        // Compressed input remains exact blocks; unknown format is an enum error.
        int compressed=texture(TWO);byte[] blocks={1,2,3,4,5,6,7,8};VkGlTexture.compressedTexImage(TWO,0,0x83F1,4,4,1,0,8,ByteBuffer.wrap(blocks),false);error(0);var b=VkGlTexture.getTexture(compressed).getVulkanImage();
        check(Arrays.equals(b.lastUpload,blocks));check((b.usage&VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)==0);check(VkGlTexture.textureLevelParameter(TWO,0,0x86A0)==8);
        VkGlTexture.compressedTexImage(TWO,0,0xDEAD,4,4,1,0,8,ByteBuffer.wrap(blocks),false);error(0x500);check(VkGlTexture.getTexture(compressed).getVulkanImage()==b);
        // Invalid image-query targets and levels must not dereference native destinations or change NIO output.
        check(!VkGlTexture.getCompressedTexImage(CUBE,0,1L));error(0x500);
        check(!VkGlTexture.getCompressedTexImage(TWO,-1,1L));error(0x501);
        check(VkGlTexture.compressedTextureImageByteCount(CUBE,0)==-1);error(0x500);
        check(VkGlTexture.compressedTextureImageByteCount(TWO,-1)==-1);error(0x501);
        check(VkGlTexture.textureImageByteCount(CUBE,0,RGBA,UBYTE)==-1);error(0x500);
        ByteBuffer invalidRead=ByteBuffer.wrap(new byte[]{11,22,33,44});
        check(!VkGlTexture.getCompressedTexImage(TWO,-1,invalidRead));error(0x501);check(invalidRead.get(0)==11&&invalidRead.get(3)==44);
        // First-frame deletion must submit/wait before retirement, not remove the object before waiting.
        Object deletedOwner=VkGlTexture.getTexture(compressed);
        state.bindDrawFramebuffer(12);state.bindReadFramebuffer(34);GlFrameSync.resetDrawForWait=true;
        GlFrameSync.EVENTS.clear();VkGlTexture.glDeleteTextures(compressed);error(0);check(!VkGlTexture.isTexture(compressed));check(state.textureBinding(0,TWO)==0);
        GlFrameSync.resetDrawForWait=false;
        check(VkGlFramebuffer.deletedOwner==deletedOwner);
        check(Arrays.equals(VkGlFramebuffer.deletionScope,new int[]{0x1702,compressed,12,34}));
        state.bindDrawFramebuffer(0);state.bindReadFramebuffer(0);
        check(GlFrameSync.EVENTS.indexOf("submit-uploads")<GlFrameSync.EVENTS.indexOf("retire"));check(GlFrameSync.EVENTS.indexOf("wait")<GlFrameSync.EVENTS.indexOf("retire"));
        // Read FBO metadata must survive through the real texture copy entry points.
        VkGlTexture.bindTexture(TWO,two);
        VkGlFramebuffer.read=new VulkanImage.Builder(8,8).setArrayLayers(4).setMipLevels(2).setViewType(VK_IMAGE_VIEW_TYPE_2D_ARRAY).createVulkanImage();
        VkGlFramebuffer.readMip=1;VkGlFramebuffer.readLayer=2;VkGlFramebuffer.readTarget=ARRAY;
        VkGlTexture.copyTexSubImage(TWO,0,0,0,0,1,1,1,1,false);error(0);
        check(Arrays.equals(ImageUtil.sourceRegion,new int[]{1,2,1,1,0,1,1,1,1}));
        int copyCount=ImageUtil.copies;
        VkGlTexture.copyTexSubImage(TWO,0,0,0,0,4,0,1,1,false);error(0x502);check(ImageUtil.copies==copyCount);
        VkGlFramebuffer.read=new VulkanImage.Builder(8,8).setDepth(8).setMipLevels(2).setViewType(VK_IMAGE_VIEW_TYPE_3D).createVulkanImage();
        VkGlFramebuffer.readLayer=3;VkGlFramebuffer.readTarget=THREE;
        VkGlTexture.copyTexSubImage(TWO,0,0,0,0,0,0,1,1,false);error(0);
        check(Arrays.equals(ImageUtil.sourceRegion,new int[]{1,0,0,0,3,1,1,1,1}));
        VkGlTexture.copyTexImage2D(TWO,0,0x8058,0,0,2,2,0);error(0);
        check(Arrays.equals(ImageUtil.sourceRegion,new int[]{1,0,0,0,3,2,2,1,1}));
        VkGlFramebuffer.read=null;VkGlFramebuffer.readMip=0;VkGlFramebuffer.readLayer=0;VkGlFramebuffer.readTarget=TWO;
        // Distinct borrowed GL names may share an external image; deletion is by object identity, not image alone.
        VulkanImage sharedBorrowed=new VulkanImage.Builder(4,4).setFormat(VK_FORMAT_R8G8B8A8_UNORM).createVulkanImage();
        VkGlTexture.activeTexture(0x84C0);int borrowed0=VkGlTexture.genTextureId();VkGlTexture.bindBorrowedImage(borrowed0,sharedBorrowed);VkGlTexture.bindTexture(TWO,borrowed0);
        VkGlTexture.activeTexture(0x84C1);int borrowed1=VkGlTexture.genTextureId();VkGlTexture.bindBorrowedImage(borrowed1,sharedBorrowed);VkGlTexture.bindTexture(TWO,borrowed1);
        int retireBeforeBorrowed=VkGlFramebuffer.retirements;
        VkGlTexture.glDeleteTextures(borrowed0);error(0);
        check(state.textureBinding(0,TWO)==0&&state.textureBinding(1,TWO)==borrowed1);
        check(VTextureSelector.getBoundTexture(0)==null&&VTextureSelector.getBoundTexture(1)==sharedBorrowed);
        check(VkGlFramebuffer.retirements==retireBeforeBorrowed);
        VkGlTexture.glDeleteTextures(borrowed1);error(0);check(VkGlFramebuffer.retirements==retireBeforeBorrowed);
        System.out.println("PASS real texture object runtime assertions="+assertions);
    }
}
