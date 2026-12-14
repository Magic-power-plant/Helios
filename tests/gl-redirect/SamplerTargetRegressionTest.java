package test.glredirect;

import net.vulkanmod.integration.opengl.*;
import net.vulkanmod.integration.opengl.shader.GlSamplerType;
import static net.vulkanmod.integration.opengl.GlSamplerParameters.*;
import static org.lwjgl.vulkan.VK10.*;

/** Pure target/view/format validation shared by native and cached descriptors. */
public final class SamplerTargetRegressionTest {
    private static int assertions,calls;
    private static final GlCompatErrors errors=new GlCompatErrors();
    private static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
    private static long resolve(GlSamplerParameters p,GlSamplerType type,GlSamplerBindings.ImageInfo image) {
        return GlSamplerBindings.resolveParameters(p,type.glsl(),image,(parameters,info)->{calls++;return 43;},errors::record);
    }
    private static GlSamplerBindings.ImageInfo image(GlSamplerType type,int format,boolean seamless) {
        return new GlSamplerBindings.ImageInfo(format,type.viewType(),4,
                VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT|VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT,true,
                type.target()==0x8513?6:type.target()==0x8C1A?8:1,type.target()==0x806F?8:1,seamless);
    }
    private static void reject(GlSamplerParameters p,GlSamplerType type,GlSamplerBindings.ImageInfo image,String message) {
        int before=calls;check(resolve(p,type,image)==0,message);check(errors.getAndClear()==0x502,message+" error");check(calls==before,message+" no backend");
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        for(var type:GlSamplerType.values()) {
            int format=type.shadow()?VK_FORMAT_D32_SFLOAT:type.numericType()==1?VK_FORMAT_R32_SINT:type.numericType()==2?VK_FORMAT_R32_UINT:VK_FORMAT_R8G8B8A8_UNORM;
            var parameters=GlSamplerParameters.defaults().withScalar(MIN_FILTER,0x2600).withScalar(MAG_FILTER,0x2600)
                    .withScalar(COMPARE_MODE,type.shadow()?0x884E:0);
            var info=image(type,format,false);
            check(resolve(parameters,type,info)==43,"real target view type "+type);
            check(errors.getAndClear()==0,"valid target no errors "+type);
            for(var other:GlSamplerType.values())if(other.viewType()!=type.viewType()) {
                reject(parameters,type,image(other,format,true),"wrong view rejected "+type+" versus "+other);
            }
            if(type.integer()) {
                reject(parameters.withScalar(MAG_FILTER,0x2601),type,info,"integer linear invalid "+type);
            } else {
                var linear=parameters.withScalar(MIN_FILTER,0x2601).withScalar(MAG_FILTER,0x2601);
                if(type.target()==0x8513) {
                    reject(linear,type,info,"nonseamless linear cube unavailable "+type);
                    check(resolve(linear,type,image(type,format,true))==43,"seamless linear cube allowed "+type);
                } else check(resolve(linear,type,info)==43,"linear target supported "+type);
            }
            if(type.shadow())reject(parameters,type,image(type,VK_FORMAT_R8G8B8A8_UNORM,true),"shadow requires depth "+type);
            else reject(parameters.withScalar(COMPARE_MODE,0x884E),type,info,"ordinary sample cannot use compare "+type);
        }
        var nearest=GlSamplerParameters.defaults().withScalar(MIN_FILTER,0x2600).withScalar(MAG_FILTER,0x2600);
        var badCube=new GlSamplerBindings.ImageInfo(VK_FORMAT_R8_UNORM,VK_IMAGE_VIEW_TYPE_CUBE,1,VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT,true,5,1,false);
        reject(nearest,GlSamplerType.SAMPLER_CUBE,badCube,"cube needs exactly six layers");
        var bad3D=new GlSamplerBindings.ImageInfo(VK_FORMAT_R8_UNORM,VK_IMAGE_VIEW_TYPE_3D,1,VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT,true,2,8,false);
        reject(nearest,GlSamplerType.SAMPLER_3D,bad3D,"3D cannot have array layers");
        var cubeBorder=nearest.withScalar(WRAP_S,0x812D).withBorder(GlSamplerParameters.BorderKind.FLOAT,
                new int[]{Float.floatToRawIntBits(.25f),0,0,Float.floatToRawIntBits(1)});
        check(GlSamplerBindings.resolveParameters(cubeBorder,"samplerCube",image(GlSamplerType.SAMPLER_CUBE,VK_FORMAT_R8_UNORM,false),
                (p,i)->{check(p.wrapS()==0x812F&&p.wrapT()==0x812F&&p.wrapR()==0x812F,"cube effective wrap ignored");return 43;},errors::record)==43,
                "cube does not spuriously reject arbitrary unused border");
        check(cubeBorder.wrapS()==0x812D,"cube query parameters unchanged");
        check(GlSamplerType.fromGlsl("sampler3DShadow")==null,"no fake 3D shadow");
        check(GlSamplerType.fromGlsl("sampler1D")==GlSamplerType.SAMPLER_1D&&GlSamplerType.SAMPLER_1D.viewType()==0&&GlSamplerType.SAMPLER_1D.dim()==0,"1D sampler is a native 1D view");
        check(GlSamplerType.fromGlsl("sampler1DArray")==null,"phase two types excluded");
        check(GlSamplerType.fromGlsl("samplerBuffer")==GlSamplerType.BUFFER&&GlSamplerType.BUFFER.buffer()&&GlSamplerType.BUFFER.target()==0x8C2A
                &&GlSamplerType.fromGlsl("isamplerBuffer").numericType()==1&&GlSamplerType.fromGlsl("usamplerBuffer").numericType()==2
                &&!GlSamplerType.SAMPLER_2D.buffer(),"buffer sampler types are texel buffers, not images");
        check(GlSamplerType.fromImage(new net.vulkanmod.integration.opengl.shader.GlSamplerReflection.Image(5,false,0,2,32,false,1))==GlSamplerType.UINT_BUFFER,
                "SPIR-V Dim Buffer reflects to usamplerBuffer");
        System.out.println("PASS sampler target compatibility assertions="+assertions);
    }
}
