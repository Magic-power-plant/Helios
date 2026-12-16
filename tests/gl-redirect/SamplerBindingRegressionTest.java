package test.glredirect;

import net.vulkanmod.gl.GlSamplerObjects;
import net.vulkanmod.integration.opengl.*;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import java.util.HashMap;
import java.util.Map;
import static net.vulkanmod.integration.opengl.GlSamplerParameters.*;
import static org.lwjgl.vulkan.VK10.*;

/** Real selector, descriptor, unit resolver and sampler store; external MC/device boundaries only are stubs. */
public final class SamplerBindingRegressionTest {
    private static int assertions,factoryCalls,submissions;
    private static final GlCompatErrors errors=new GlCompatErrors();
    private static final Map<GlSamplerDescription,Long> handles=new HashMap<>();
    private static void check(boolean value,String why){assertions++;if(!value)throw new AssertionError(why);}
    private static void error(int expected){check(errors.getAndClear()==expected,"GL error "+expected);}
    private static final GlSamplerBindings.ImageInfo COLOR=new GlSamplerBindings.ImageInfo(
            VK_FORMAT_R8G8B8A8_UNORM,VK_IMAGE_VIEW_TYPE_2D,4,
            VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT|VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT,true);
    private static final GlSamplerBindings.SamplerFactory FACTORY=(p,image)->{
        factoryCalls++;
        var d=GlSamplerDescription.describe(p,image.format(),image.mipLevels(),
                GlSamplerBindings.isIntegerFormat(image.format()),4,4,errors::record);
        return d==null?0:handles.computeIfAbsent(d,key->1000L+handles.size());
    };
    private static long resolve(GlSamplerObjects s,int unit,String type,GlSamplerBindings.ImageInfo info,long legacy){
        return GlSamplerBindings.resolve(s,unit,type,info,legacy,FACTORY,errors::record);
    }
    private static void reject(GlSamplerObjects s,int unit,String type,GlSamplerBindings.ImageInfo info){
        int before=submissions;
        try{GlSamplerBindings.require(resolve(s,unit,type,info,444));submissions++;throw new AssertionError("unrejected draw");}
        catch(GlSamplerBindings.RejectedDraw expected){check(submissions==before,"no failed draw submission");}
        error(GlCompatErrors.GL_INVALID_OPERATION);
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var store=new GlSamplerObjects(32,errors::record);
        check(resolve(store,0,"sampler2D",null,741)==741,"MC zero sampler preserves exact legacy handle");
        check(factoryCalls==0,"MC zero sampler never creates new Vk sampler");
        check(resolve(store,-1,"sampler2D",null,743)==743,"explicit non-GL source preserves handle");
        int n=store.gen();store.bind(7,n);
        var before=GlSamplerBindings.snapshot(store);
        long first=resolve(store,7,"sampler2D",COLOR,741);
        check(first>=1000,"nonzero sampler overrides legacy handle");
        // Two descriptor slots can reference GL unit seven; their slot numbers
        // never participate in store lookup or sampler key generation.
        long second=resolve(store,7,"sampler2D",COLOR,999);
        check(first==second,"same GL unit multiple descriptor slots");
        check(before.equals(GlSamplerBindings.snapshot(store)),"queries preserve snapshot");
        check(!GlSamplerBindings.snapshot(store,false).equals(GlSamplerBindings.snapshot(store,true)),
                "cube seamless toggle changes cached draw snapshot");
        store.parameterf(n,LOD_BIAS,0.125f);
        check(!before.equals(GlSamplerBindings.snapshot(store)),"mutation changes immutable snapshot");
        check(resolve(store,7,"sampler2D",COLOR,741)!=first,"next draw sees parameter mutation");
        var mutated=GlSamplerBindings.snapshot(store);
        store.delete(n);
        check(!mutated.equals(GlSamplerBindings.snapshot(store)),"delete to zero detected");
        check(resolve(store,7,"sampler2D",null,741)==741,"deletion immediately restores legacy texture sampler");
        var empty=GlSamplerBindings.snapshot(store);
        var reset=new GlSamplerObjects(32,errors::record);
        check(!empty.equals(GlSamplerBindings.snapshot(reset)),"reset identity detected despite identical unit values");
        try{empty.units().clear();throw new AssertionError("mutable snapshot");}catch(UnsupportedOperationException expected){check(true,"snapshot immutable");}
        n=store.gen();store.bind(7,n);
        reject(store,32,"sampler2D",COLOR);
        reject(store,-2,"sampler2D",COLOR);
        reject(store,7,"samplerCube",COLOR);
        reject(store,7,"sampler2DShadow",COLOR);
        var array=new GlSamplerBindings.ImageInfo(COLOR.format(),VK_IMAGE_VIEW_TYPE_2D_ARRAY,4,COLOR.formatFeatures(),true);
        reject(store,7,"sampler2D",array);
        var noFeatures=new GlSamplerBindings.ImageInfo(COLOR.format(),VK_IMAGE_VIEW_TYPE_2D,4,0,true);
        reject(store,7,"sampler2D",noFeatures);
        var noLinear=new GlSamplerBindings.ImageInfo(COLOR.format(),VK_IMAGE_VIEW_TYPE_2D,4,VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT,true);
        reject(store,7,"sampler2D",noLinear);
        store.parameteri(n,MIN_FILTER,0x2600);store.parameteri(n,MAG_FILTER,0x2600);
        check(resolve(store,7,"sampler2D",noLinear,741)!=0,"nearest on non-linear-capable format");
        var integer=new GlSamplerBindings.ImageInfo(VK_FORMAT_R8_UINT,VK_IMAGE_VIEW_TYPE_2D,1,VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT,true);
        check(resolve(store,7,"usampler2D",integer,741)!=0,"integer nearest combination");
        reject(store,7,"isampler2D",integer);
        reject(store,7,"sampler2D",integer);
        store.parameteri(n,MAG_FILTER,0x2601);reject(store,7,"usampler2D",integer);
        store.parameteri(n,MAG_FILTER,0x2600);
        var depth=new GlSamplerBindings.ImageInfo(VK_FORMAT_D32_SFLOAT,VK_IMAGE_VIEW_TYPE_2D,1,COLOR.formatFeatures(),true);
        store.parameteri(n,COMPARE_MODE,0x884E);
        check(resolve(store,7,"sampler2DShadow",depth,741)!=0,"shadow depth and compare match");
        reject(store,7,"sampler2D",depth);
        reject(store,7,"sampler2DShadow",COLOR);
        store.parameteri(n,COMPARE_MODE,0);
        store.parameteri(n,WRAP_S,0x812D);
        var swizzled=new GlSamplerBindings.ImageInfo(COLOR.format(),VK_IMAGE_VIEW_TYPE_2D,4,COLOR.formatFeatures(),false);
        reject(store,7,"sampler2D",swizzled);
        store.parameterfv(n,BORDER_COLOR,new float[]{0.25f,0,0,1});
        reject(store,7,"sampler2D",COLOR);
        check(resolve(store,7,"sampler2D",COLOR,741)==0,"backend refusal never falls back to legacy handle");error(0x502);
        var image=new VulkanImage(100,VK_FORMAT_R8G8B8A8_UNORM);
        var otherImage=new VulkanImage(200,VK_FORMAT_R8G8B8A8_UNORM);
        VTextureSelector.bindTexture(3,image);
        var entry=VTextureSelector.captureBinding(3);
        check(entry.source().glUnit()==3&&!entry.source().compatibilityProgram(),"MC source unit");
        VTextureSelector.bindTexture(3, otherImage);
        check(entry.source() == VTextureSelector.getSamplingSource(3), "legacy source reused across images");
        int lastSlot = VTextureSelector.SIZE - 1;
        VTextureSelector.bindTexture(lastSlot, image);
        check(VTextureSelector.getSamplingSource(lastSlot).glUnit() == -1, "high descriptor has no inferred GL unit");
        VTextureSelector.bindImage(3, image, 1);
        check(VTextureSelector.getSamplingSource(3) == VTextureSelector.getSamplingSource(lastSlot), "shared unmapped source");
        VTextureSelector.bindTextureFromUnit(3,7,otherImage);
        VTextureSelector.bindTextureFromUnit(11,7,image);
        VTextureSelector.bindTextureFromUnit(12,7,otherImage);
        check(VTextureSelector.getSamplingSource(11) == VTextureSelector.getSamplingSource(12), "program source reused by GL unit");
        check(VTextureSelector.getSamplingSource(11).glUnit()==7 && VTextureSelector.getSamplingSource(12).glUnit()==7,
                "real selector multiple slots preserve one GL unit");
        check(VTextureSelector.getImage(11)==image && VTextureSelector.getImage(12)==otherImage,
                "slot images independent from GL sampler source");
        check(VTextureSelector.getSamplingSource(3).glUnit()==7,"custom slot three unit seven");
        check(VTextureSelector.getSamplingSource(3).compatibilityProgram(),"custom origin captured");
        entry.restore(3);
        check(entry.equals(VTextureSelector.captureBinding(3)),"capture restore includes source and texture");
        var preparedStore=new GlSamplerObjects(32,errors::record);
        int preparedName=preparedStore.gen(); preparedStore.bind(7,preparedName);
        var gate=new net.vulkanmod.vulkan.DescriptorDrawGate();
        Object owner=new Object();
        int[] sourceUsed={-1},refreshes={0};
        VTextureSelector.bindTextureFromUnit(3,7,otherImage);
        gate.bind(owner,true,()->sourceUsed[0]=VTextureSelector.getSamplingSource(3).glUnit(),
                ()->GlSamplerBindings.snapshot(preparedStore));
        entry.restore(3);
        check(sourceUsed[0]==7 && VTextureSelector.getSamplingSource(3).glUnit()==3,
                "prepared custom descriptor source differs from restored real MC selector");
        preparedStore.parameterf(preparedName,LOD_BIAS,0.25f);
        check(!gate.prepare(owner,GlSamplerBindings.snapshot(preparedStore),()->refreshes[0]++,
                ()->errors.record(GlCompatErrors.GL_INVALID_OPERATION)),
                "changed scoped sampler rejects instead of refreshing MC sources");
        error(GlCompatErrors.GL_INVALID_OPERATION);
        check(refreshes[0]==0&&!gate.ready(),"wrong GL unit source never reread or submitted");
        check(!gate.prepare(owner,GlSamplerBindings.snapshot(preparedStore),()->refreshes[0]++,()->{}),
                "scoped rejection persists across cached draws");
        VTextureSelector.bindTextureFromUnit(3,7,otherImage);
        gate.bind(owner,true,()->sourceUsed[0]=VTextureSelector.getSamplingSource(3).glUnit(),
                ()->GlSamplerBindings.snapshot(preparedStore));
        entry.restore(3);
        check(gate.prepare(owner,GlSamplerBindings.snapshot(preparedStore),()->refreshes[0]++,()->{})
                && sourceUsed[0]==7 && refreshes[0]==0,"new explicit prepare recovers correct custom source");
        var view=new VTextureSelector.SampledView(888,999,1,2);
        VTextureSelector.bindSampledViewFromUnit(3,7,image,view);
        var typedBinding=VTextureSelector.captureBinding(3);
        check(typedBinding.sampledView()==view&&typedBinding.source().glUnit()==7&&typedBinding.source().compatibilityProgram(),
                "atomic explicit view and GL unit association");
        entry.restore(3); typedBinding.restore(3);
        check(VTextureSelector.getSampledView(3)==view&&VTextureSelector.getSamplingSource(3).glUnit()==7,
                "view-unit association capture restore");
        VTextureSelector.bindSampledView(3,image,view);
        var viewed=VTextureSelector.captureBinding(3);
        VTextureSelector.bindTextureFromUnit(3,7,otherImage);
        viewed.restore(3);
        check(VTextureSelector.getSampledView(3)==view,"sampled view restored");
        check(VTextureSelector.getSamplingSource(3).glUnit()==3,"sampled view unit restored");
        var descriptor=new ImageDescriptor(1,"sampler2D","test",3);
        check(descriptor.getSampler(image)==999,"MC sampler zero preserves explicit view sampler");
        check(descriptor.getImageView(image)==888,"MC view not replaced by sampler override plumbing");
        var mask = new VulkanImage(300, VK_FORMAT_R8_UNORM);
        var atlas = new net.vulkanmod.gl.VkGlTexture(40, mask);
        atlas.swizzledView = new VTextureSelector.SampledView(901, mask.getSampler(), 0, 1, false);
        new net.vulkanmod.gl.VkGlTexture(41, mask);
        VTextureSelector.bindShaderTexture(descriptor, 40, "text");
        check(descriptor.getImageView(mask) == 901 && descriptor.getSampler(mask) == mask.getSampler(),
                "MC sampler uses the glyph mask mapping");
        VTextureSelector.bindShaderTexture(descriptor, 41, "text");
        check(descriptor.getImageView(mask) == mask.getImageView(), "identity alias clears glyph mapping");
        com.mojang.blaze3d.systems.RenderSystem.setShaderTexture(3, 40);
        VTextureSelector.bindRenderSystemTexture(3);
        check(descriptor.getImageView(mask) == 901, "custom RenderSystem slot uses glyph mapping");
        atlas.swizzledView = null;
        VTextureSelector.bindRenderSystemTexture(3);
        check(descriptor.getImageView(mask) == mask.getImageView(), "rebinding observes swizzle reset");
        VTextureSelector.bindTextureFromUnit(3,7,image);
        var runtime=VRenderSystem.getCompatState();
        int runtimeName=runtime.samplers().gen();runtime.samplers().bind(7,runtimeName);
        try{descriptor.getSampler(image);throw new AssertionError("missing device not rejected");}
        catch(GlSamplerBindings.RejectedDraw expected){check(true,"production descriptor rejects via exact type");}
        check(runtime.errors().getAndClear()==0x502,"production descriptor records missing-device error");
        runtime.samplers().delete(runtimeName);
        try{descriptor.getSampler(image);throw new AssertionError("custom zero must validate texture parameters and device");}
        catch(GlSamplerBindings.RejectedDraw expected){check(true,"custom zero cannot silently use MC legacy sampler");}
        check(runtime.errors().getAndClear()==0x502,"custom zero missing device error");
        VTextureSelector.bindTexture(3,image);
        check(descriptor.getSampler(image)==image.getSampler(),"delete restores real MC descriptor legacy handle");
        VRenderSystem.reset();
        check(descriptor.getSampler(image)==image.getSampler(),"descriptor rereads new context on reset");
        VTextureSelector.bindTexture(3,image);
        check(VTextureSelector.getSamplingSource(3).glUnit()==3,"MC rebind clears custom unit source");
        var storage=new ImageDescriptor(2,"image2D","storage",3,true);
        check(storage.getSampler(image)==0,"storage image legitimately has no sampler");
        check(errors.getAndClear()==0,"no unconsumed bridge errors");
        System.out.println("PASS real sampler binding bridge assertions="+assertions);
    }
}
