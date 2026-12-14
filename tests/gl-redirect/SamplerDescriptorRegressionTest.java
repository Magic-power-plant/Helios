package test.glredirect;

import net.vulkanmod.integration.opengl.GlSamplerDescription;
import net.vulkanmod.integration.opengl.GlSamplerParameters;
import net.vulkanmod.integration.opengl.GlSamplerParameters.BorderKind;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import static net.vulkanmod.integration.opengl.GlSamplerParameters.*;
import static org.lwjgl.vulkan.VK10.*;

/** Real VkSamplerCreateInfo fields, host allocations only: no device/context/game. */
public final class SamplerDescriptorRegressionTest {
    private static int assertions;
    private static final List<Integer> errors=new ArrayList<>();
    private static void check(boolean condition,String message) {
        assertions++;if(!condition)throw new AssertionError(message);
    }
    private static GlSamplerDescription describe(GlSamplerParameters p) {
        return GlSamplerDescription.describe(p,VK_FORMAT_R8G8B8A8_UNORM,5,false,4,4,errors::add);
    }
    private static GlSamplerParameters border(GlSamplerParameters p,BorderKind domain,int... value) {
        return p.withBorder(domain,value);
    }
    private static int f(float value){return Float.floatToRawIntBits(value);}
    private static void rejected(GlSamplerDescription value,int code,String message) {
        check(value==null,message);check(errors.remove(errors.size()-1)==code,message+" error");
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        var defaults=GlSamplerParameters.defaults();
        var defaultDescription=describe(defaults);
        check(defaultDescription!=null,"default representable");
        try(MemoryStack stack=MemoryStack.stackPush()) {
            VkSamplerCreateInfo info=defaultDescription.createInfo(stack);
            check(info.sType()==VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO,"sType");
            check(info.pNext()==0&&info.flags()==0,"no extension or flags");
            check(!info.anisotropyEnable()&&info.maxAnisotropy()==1,"anisotropy disabled");
            check(!info.unnormalizedCoordinates(),"normalized coordinates");
            check(info.minLod()==-1000&&info.maxLod()==1000,"float lod defaults preserved");
            check(info.mipLodBias()==0,"GL unbiased; legacy cache independent");
            check(info.minFilter()==VK_FILTER_NEAREST&&info.magFilter()==VK_FILTER_LINEAR,"GL default min/mag");
            check(info.mipmapMode()==VK_SAMPLER_MIPMAP_MODE_LINEAR,"GL default mipmode");
            check(info.borderColor()==VK_BORDER_COLOR_FLOAT_TRANSPARENT_BLACK,"GL zero border");
        }
        int[] filters={0x2600,0x2601,0x2700,0x2701,0x2702,0x2703};
        for(int filter:filters)for(int mag:new int[]{0x2600,0x2601}) {
            var p=defaults.withScalar(MIN_FILTER,filter).withScalar(MAG_FILTER,mag);
            var d=describe(p);
            try(MemoryStack stack=MemoryStack.stackPush()) {
                var info=d.createInfo(stack);
                check(info.minFilter()==((filter==0x2600||filter==0x2700||filter==0x2702)?VK_FILTER_NEAREST:VK_FILTER_LINEAR),"min filter "+filter);
                check(info.magFilter()==(mag==0x2600?VK_FILTER_NEAREST:VK_FILTER_LINEAR),"mag filter "+mag);
                check(info.mipmapMode()==(filter==0x2702||filter==0x2703?VK_SAMPLER_MIPMAP_MODE_LINEAR:VK_SAMPLER_MIPMAP_MODE_NEAREST),"mipmap mode");
                if(filter==0x2600||filter==0x2601) {
                    check(info.minLod()==0&&info.maxLod()==0.25f,"no mip preserves min/mag selection");
                    var one=GlSamplerDescription.describe(p,VK_FORMAT_R8G8B8A8_UNORM,1,false,4,4,errors::add);
                    check(one.maxLod()==0.25f,"one-level view must not force magnification");
                }
            }
        }
        int[] wraps={0x2901,0x8370,0x812F,0x812D};
        for(int u=0;u<4;u++)for(int v=0;v<4;v++)for(int w=0;w<4;w++) {
            var d=describe(defaults.withScalar(WRAP_S,wraps[u]).withScalar(WRAP_T,wraps[v]).withScalar(WRAP_R,wraps[w]));
            try(MemoryStack stack=MemoryStack.stackPush()) {
                var info=d.createInfo(stack);
                check(info.addressModeU()==u&&info.addressModeV()==v&&info.addressModeW()==w,"independent UVW");
            }
        }
        for(int compare=0x200;compare<=0x207;compare++) {
            var p=defaults.withScalar(COMPARE_MODE,0x884E).withScalar(COMPARE_FUNC,compare);
            try(MemoryStack stack=MemoryStack.stackPush()) {
                var info=describe(p).createInfo(stack);
                check(info.compareEnable()&&info.compareOp()==compare-0x200,"compare mapping");
            }
        }
        var fractional=defaults.withScalar(MIN_LOD,0.125f).withScalar(MAX_LOD,3.875f).withScalar(LOD_BIAS,0.375f);
        var fd=describe(fractional);
        try(MemoryStack stack=MemoryStack.stackPush()) {
            var info=fd.createInfo(stack);
            check(info.minLod()==0.125f&&info.maxLod()==3.875f&&info.mipLodBias()==0.375f,"fractional float fields");
        }
        var cache=new HashMap<GlSamplerDescription,Integer>();cache.put(fd,1);
        check(cache.get(describe(fractional))==1,"equal key cache lookup");
        check(!fd.equals(describe(fractional.withScalar(MAX_LOD,3.75f))),"fractional max not truncated");
        check(!fd.equals(describe(fractional.withScalar(MIN_LOD,0.25f))),"fractional min key");
        check(!fd.equals(describe(fractional.withScalar(LOD_BIAS,0.5f))),"fractional bias key");
        check(!describe(defaults.withScalar(LOD_BIAS,-0.0f)).equals(describe(defaults.withScalar(LOD_BIAS,0.0f))),"signed zero key");
        check(!fd.equals(GlSamplerDescription.describe(fractional,VK_FORMAT_R8_UNORM,5,false,4,4,errors::add)),"format key");
        check(!fd.equals(GlSamplerDescription.describe(fractional,VK_FORMAT_R8G8B8A8_UNORM,4,false,4,4,errors::add)),"view mip count key");
        var originalBias=defaults.withScalar(LOD_BIAS,20);
        rejected(describe(originalBias),0x502,"large bias cannot be preclamped before shader bias sum");
        check(originalBias.lodBias()==20,"unrepresentable bias query state retained");
        var original=defaults.withScalar(MIN_LOD,7).withScalar(MAX_LOD,2);
        rejected(describe(original),0x502,"reversed GL LOD range cannot be represented directly");
        check(original.minLod()==7&&original.maxLod()==2,"query state not changed");
        rejected(GlSamplerDescription.describe(defaults.withScalar(LOD_BIAS,9),VK_FORMAT_R8_UNORM,1,false,8,4,errors::add),0x502,"exposed GL bias unsupported on device");
        var active=defaults.withScalar(WRAP_S,0x812D);
        var black=border(active,BorderKind.FLOAT,f(0),f(0),f(0),f(1));
        var white=border(active,BorderKind.FLOAT,f(1),f(1),f(1),f(1));
        check(describe(black).borderColor()==VK_BORDER_COLOR_FLOAT_OPAQUE_BLACK,"float black");
        check(describe(white).borderColor()==VK_BORDER_COLOR_FLOAT_OPAQUE_WHITE,"float white");
        var custom=border(active,BorderKind.FLOAT,f(0.2f),f(0),f(0),f(1));
        rejected(describe(custom),0x502,"arbitrary active border rejected");
        check(describe(custom.withScalar(WRAP_S,0x2901))!=null,"inactive arbitrary border never sampled");
        for(var domain:new BorderKind[]{BorderKind.SIGNED_INTEGER,BorderKind.UNSIGNED_INTEGER}) {
            for(int palette=0;palette<3;palette++) {
                int rgb=palette==2?1:0,alpha=palette==0?0:1;
                var p=border(active,domain,rgb,rgb,rgb,alpha);
                var d=GlSamplerDescription.describe(p,VK_FORMAT_R8G8B8A8_UINT,5,true,4,4,errors::add);
                check(d!=null&&d.borderColor()==(palette==0?VK_BORDER_COLOR_INT_TRANSPARENT_BLACK:palette==1?VK_BORDER_COLOR_INT_OPAQUE_BLACK:VK_BORDER_COLOR_INT_OPAQUE_WHITE),"integer palette "+domain);
                check(d.borderDomain()==domain,"domain retained");
            }
        }
        rejected(describe(border(active,BorderKind.UNSIGNED_INTEGER,-1,0,0,1)),0x502,"unsigned full range not white");
        rejected(GlSamplerDescription.describe(active,VK_FORMAT_R8_UINT,1,true,4,4,errors::add),0x502,"undefined cross-domain border refused");
        rejected(describe(defaults.withScalar(MIN_LOD,Float.NaN)),0x502,"NaN LOD refused");
        rejected(describe(defaults.withScalar(MAX_LOD,Float.POSITIVE_INFINITY)),0x502,"infinite LOD refused");
        rejected(describe(defaults.withScalar(LOD_BIAS,Float.NaN)),0x502,"NaN bias refused");
        rejected(GlSamplerDescription.describe(defaults,VK_FORMAT_UNDEFINED,1,false,4,4,errors::add),0x501,"no image format");
        rejected(GlSamplerDescription.describe(defaults,VK_FORMAT_R8_UNORM,0,false,4,4,errors::add),0x501,"no view levels");
        check(errors.isEmpty(),"all errors expected");
        System.out.println("PASS real sampler descriptor assertions="+assertions);
    }
}
