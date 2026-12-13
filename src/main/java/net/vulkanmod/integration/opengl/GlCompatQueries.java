package net.vulkanmod.integration.opengl;

import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.gl.*;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryUtil;
import java.nio.*;

/** One typed state source shared by Java call sites and native providers. */
public final class GlCompatQueries {
    private GlCompatQueries() { }
    private static void error(int code){VRenderSystem.getCompatState().errors().record(code);}
    private static GlQueryValues invalid(){error(GlCompatErrors.GL_INVALID_ENUM);return null;}
    private static GlQueryValues ints(long... v){return GlQueryValues.integers(v);}
    private static GlQueryValues bools(boolean... v){long[] out=new long[v.length];for(int i=0;i<v.length;i++)out[i]=v[i]?1:0;return ints(out);}

    /** Capture each complete value before writing output; unknown state never falls through. */
    public static GlQueryValues values(int pname){
        if (pname == 0x8C89) return bools(GlTransformFeedback.discard);
        if (pname >= 0xB00 && pname <= 0xDE1 || pname == 0x4000) {
            var legacy = GlLegacy.context.query(pname);
            if (legacy != null) return legacy;
        }
        var capabilities = GlCompatCapabilities.current();
        Integer limit = capabilities.limits().get(pname);
        if (limit != null) return ints(limit);
        var s=VRenderSystem.getCompatState();
        if(pname>=0x8825&&pname<0x8825+s.maxDrawBuffers())return ints(VkGlFramebuffer.getDrawBuffer(pname-0x8825));
        switch(pname){
            case 0x86A3:{int[] formats=VkGlTexture.compressedTextureFormats();long[] out=new long[formats.length];for(int i=0;i<out.length;i++)out[i]=formats[i];return ints(out);}
            case 0x86A2:return ints(VkGlTexture.compressedTextureFormats().length);
            case 0x8D57:{int n=VkGlRenderbuffer.maxSamples();return n<=0?null:ints(n);}
            case 0x84E8:{int n=VkGlRenderbuffer.maxRenderbufferSize();return n<=0?null:ints(n);}
            case 0x0C01:return ints(VkGlFramebuffer.getDrawBuffer(0));
            case 0x0C02:return ints(VkGlFramebuffer.getReadBuffer());
            case 0x8824:return ints(s.maxDrawBuffers());
            // GL_MAX_DUAL_SOURCE_DRAW_BUFFERS: the linker allows one (GlShaderProgramStore.MAX_DUAL_SOURCE_DRAW_BUFFERS),
            // and none without the device's dualSrcBlend feature.
            case 0x88FC:return ints(Math.min(1,net.vulkanmod.vulkan.device.DeviceManager.dualSourceDrawBuffers));
            case 0x8CDF:return ints(VkGlFramebuffer.MAX_COLOR_ATTACHMENTS); // Storage slots, distinct from simultaneous draw output count.
            case 0x8869:return ints(VkGlVertexArray.MAX_ATTRIBUTES);
            case 0x8919:return ints(s.samplers().binding(s.activeTexture()-GL13.GL_TEXTURE0));
            case 0x8F36:return ints(VkGlBuffer.getCopyReadBufferBinding());
            case 0x8F37:return ints(VkGlBuffer.getCopyWriteBufferBinding());
            case 0x8C2A:return ints(VkGlBuffer.getTextureBufferBinding()); // GL_TEXTURE_BUFFER (buffer binding)
            case 0x8C2B:return ints(GlTexelBuffers.maxTexels()); // GL_MAX_TEXTURE_BUFFER_SIZE
            case 0x8C2C:return ints(s.textureBinding(s.activeTexture()-GL13.GL_TEXTURE0,0x8C2A)); // GL_TEXTURE_BINDING_BUFFER
            case 0x8C2D:return ints(GlTexelBuffers.dataStoreBinding()); // GL_TEXTURE_BUFFER_DATA_STORE_BINDING
            case 0x88ED:return ints(VkGlBuffer.getPixelPackBufferBinding());
            case 0x88EF:return ints(VkGlBuffer.getPixelUnpackBufferBinding());
            case 0x8C8F:return ints(VkGlBuffer.getFeedbackBinding());
            case 0x8C8B,0x8C80:return ints(4);
            case 0x8C8A:return ints(64);
            case 0x8A28:return ints(VkGlBuffer.getUniformBufferBinding());
            case 0x8A2F:return ints(VkGlBuffer.getUniformBufferBindingCount());
            case 0x8A34:return ints(GlBufferLimits.UNIFORM_BUFFER_OFFSET_ALIGNMENT);
            case 0x8A30:return ints(GlBufferLimits.MAX_UNIFORM_BLOCK_SIZE);
            case 0x8A2B,0x8A2D:return ints(GlBufferLimits.MAX_STAGE_UNIFORM_BLOCKS);
            case 0x8A2E:return ints(GlBufferLimits.MAX_COMBINED_UNIFORM_BLOCKS);
            case 0x821B:return ints(capabilities.major());
            case 0x821C:return ints(capabilities.minor());
            case 0x821D:return ints(GlCompatStrings.EXTENSION_NAMES.size()); // GL_NUM_EXTENSIONS
            case 0x821E:return ints(0); // GL_CONTEXT_FLAGS: no debug/robust/forward-compatible flag
            case 0x9126:return ints(1); // GL_CONTEXT_PROFILE_MASK: core profile (no fixed-function or deprecated API)
            case 0x0D33:return ints(VRenderSystem.maxSupportedTextureSize());
            case 0x8B4D:return ints(s.samplers().unitCount());
            case 0x8005:{float[] c=s.blendColor();return GlQueryValues.normalized(c[0],c[1],c[2],c[3]);}
            case 0x0B70:return GlQueryValues.normalized(s.depthRangeNear(),s.depthRangeFar());
            case 0x0B11:return GlQueryValues.real(s.pointSize());
            case 0x0B12,0x846D:return GlQueryValues.real(1.0,1.0); // Fixed shader point-size implementation, not the raw device range.
            case 0x80A9:return ints(VkGlFramebuffer.drawSamples()); // GL_SAMPLES
            case 0x80A8:return ints(VkGlFramebuffer.drawSamples()>0?1:0); // GL_SAMPLE_BUFFERS
            case 0x8128:return GlQueryValues.real(s.pointFadeThresholdSize()); // GL_POINT_FADE_THRESHOLD_SIZE
            case 0x8CA0:return ints(s.pointSpriteCoordOrigin()); // GL_POINT_SPRITE_COORD_ORIGIN
            case 0x80AA:return GlQueryValues.real(s.sampleCoverageValue());
            case 0x80AB:return bools(s.sampleCoverageInvert());
            case 0x80A0:return bools(s.sampleCoverageEnabled());
            case 0x8E51:return bools(s.sampleMaskEnabled());
            case 0x809D:return bools(s.smallState().isEnabled(GlSmallState.MULTISAMPLE));
            case 0x8E59:return ints(s.maxSampleMaskWords());
            case 0x8E4F:return ints(s.provokingVertex());
            case 0x8F9D:return bools(s.primitiveRestartEnabled());
            case 0x8F9E:return GlQueryValues.unsignedIntegers(s.primitiveRestartIndex());
            case 0x891C:return ints(s.clampReadColor());
            case 0x8073,0x851C,0x88FF,0x0D3A,0x8872,0x8B4C:return physicalLimit(pname);
            case 0x0BA2:return ints(s.viewportX(),s.viewportY(),s.viewportWidth(),s.viewportHeight());
            case 0x0C10:return ints(s.scissorX(),s.scissorY(),s.scissorWidth(),s.scissorHeight());
            case 0x0C23:return bools(s.colorMaskRed(),s.colorMaskGreen(),s.colorMaskBlue(),s.colorMaskAlpha());
            case 0x0C22:return GlQueryValues.normalized(s.clearColorRed(),s.clearColorGreen(),s.clearColorBlue(),s.clearColorAlpha());
            case 0x0B73:return GlQueryValues.normalized(s.clearDepth());
            case 0x0B40:return ints(s.polygonMode(),s.polygonMode());
            case 0x8038:return GlQueryValues.real(VRenderSystem.polygonOffsetSlope());
            case 0x2A00:return GlQueryValues.real(VRenderSystem.polygonOffsetConstant());
            case 0x0BF1:return ints(s.logicOpFunction());
            case 0x0B94:return ints(s.frontStencil().failOperation());
            case 0x0B95:return ints(s.frontStencil().depthFailOperation());
            case 0x0B96:return ints(s.frontStencil().passOperation());
            case 0x8801:return ints(s.backStencil().failOperation());
            case 0x8802:return ints(s.backStencil().depthFailOperation());
            case 0x8803:return ints(s.backStencil().passOperation());
            case 0x0BE2,0x0B71,0x0B90,0x0B44,0x0C11,0x8037,0x0BF2,0x884F:return bools(s.isEnabled(pname));
        }
        if(stateScalar(pname))return ints(s.getInteger(pname));
        return invalid();
    }
    private static GlQueryValues physicalLimit(int pname){
        var properties=net.vulkanmod.vulkan.device.DeviceManager.deviceProperties;
        if(properties==null){error(GlCompatErrors.GL_INVALID_OPERATION);return null;}
        var limits=properties.limits();
        return switch(pname){
            case 0x8073->ints(limits.maxImageDimension3D());
            case 0x851C->ints(limits.maxImageDimensionCube());
            case 0x88FF->ints(limits.maxImageArrayLayers());
            case 0x0D3A->ints(limits.maxViewportDimensions(0),limits.maxViewportDimensions(1));
            case 0x8872,0x8B4C->ints(Math.min(VRenderSystem.getCompatState().samplers().unitCount(),
                    Math.min(limits.maxPerStageDescriptorSampledImages(),limits.maxPerStageDescriptorSamplers())));
            default->throw new AssertionError(pname);
        };
    }
    private static boolean stateScalar(int pname){
        return switch(pname){
            case 0x84E0,0x8068,0x8069,0x806A,0x8514,0x8C1D,0x9104,0x9105,
                 0x8894,0x8895,0x85B5,0x8CA6,0x8CAA,0x8CA7,0x8B8D,
                 0x0B74,0x0B72,0x80C9,0x80C8,0x80CB,0x80CA,0x8009,0x883D,
                 0x0B92,0x0B97,0x0B93,0x0B98,0x8800,0x8CA3,0x8CA4,0x8CA5,
                 0x0B45,0x0B46,0x0B91,0x0D05,0x0CF5,0x0D02,0x0CF2,
                 0x0D04,0x0CF4,0x0D03,0x0CF3,0x806C,0x806E,0x806B,0x806D -> true;
            default -> false;
        };
    }
    public static GlQueryValues indexedValues(int pname,int index){
        var s=VRenderSystem.getCompatState();
        switch(pname){
            case 0x0BE2,0x0C23:
                if(index<0||index>=s.maxDrawBuffers()){error(GlCompatErrors.GL_INVALID_VALUE);return null;}
                if(pname==0x0BE2)return bools(s.indexedBlendEnabled(index));
                int mask=s.indexedColorMask(index);return bools((mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0);
            case 0x8E52:
                if(index<0||index>=GlSmallState.SAMPLE_MASK_WORDS){error(GlCompatErrors.GL_INVALID_VALUE);return null;}
                return GlQueryValues.unsignedIntegers(s.sampleMask(index));
            case 0x8C8F,0x8C84,0x8C85:
                var feedback = VkGlBuffer.feedbackInfo(index);
                if (feedback == null) return null;
                return ints(pname == 0x8C8F ? feedback.buffer() : pname == 0x8C84 ? feedback.offset() : feedback.size());
            case 0x8A28,0x8A29,0x8A2A:
                var b=VkGlBuffer.getUniformBindingInfo(index);if(b==null)return null;
                return ints(pname==0x8A28?Integer.toUnsignedLong(b.buffer()):pname==0x8A29?b.offset():b.size());
            default:return invalid(); // indexed SAMPLER_BINDING is not GL3.3.
        }
    }
    public static int integerComponentCount(int pname){var v=values(pname);return v==null?0:v.count();}
    public static int indexedComponentCount(int pname,int index){var v=indexedValues(pname,index);return v==null?0:v.count();}
    public static int scalar(int pname){var v=values(pname);return v==null||v.count()==0?0:v.integer(0);}
    public static boolean scalarBoolean(int pname){var v=values(pname);return v!=null&&v.count()!=0&&v.bool(0);}
    public static float scalarFloat(int pname){var v=values(pname);return v==null||v.count()==0?0:v.floating(0);}
    public static double scalarDouble(int pname){var v=values(pname);return v==null||v.count()==0?0:v.real(0);}
    public static long scalarInteger64(int pname){var v=values(pname);return v==null||v.count()==0?0:v.integer64(0);}
    public static int scalarInteger(int pname,int index){var v=indexedValues(pname,index);return v==null||v.count()==0?0:v.integer(0);}
    public static long scalarInteger64(int pname,int index){var v=indexedValues(pname,index);return v==null||v.count()==0?0:v.integer64(0);}
    public static boolean scalarBoolean(int pname,int index){var v=indexedValues(pname,index);return v!=null&&v.count()!=0&&v.bool(0);}
    /** glGetPointerv: a 3.3 core context has no pointer state (the debug-callback pnames arrive with 4.3). */
    public static void nglGetPointerv(int pname,long params){error(GlCompatErrors.GL_INVALID_ENUM);}
    public static String glGetStringi(int name,int index){
        if(name!=0x1F03){error(GlCompatErrors.GL_INVALID_ENUM);return null;}
        String value=GlCompatStrings.extension(index);if(value==null)error(GlCompatErrors.GL_INVALID_VALUE);return value;
    }
    public static long nglGetStringi(int name,int index){return glGetStringi(name,index)==null?0L:GlCompatStrings.extensionAddress(index);}
    public static boolean writeInteger(int pname,long out){return write(values(pname),out,2);}
    public static boolean writeBoolean(int pname,long out){return write(values(pname),out,0);}
    public static boolean writeFloat(int pname,long out){return write(values(pname),out,1);}
    public static boolean writeDouble(int pname,long out){return write(values(pname),out,3);}
    public static boolean writeInteger64(int pname,long out){return write(values(pname),out,4);}
    private static boolean write(GlQueryValues v,long out,int type){
        if(v==null)return false;
        if(v.count()!=0&&out==0){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)switch(type){
            case 0->MemoryUtil.memPutByte(out+i,(byte)(v.bool(i)?1:0));
            case 1->MemoryUtil.memPutFloat(out+4L*i,v.floating(i));
            case 2->MemoryUtil.memPutInt(out+4L*i,v.integer(i));
            case 3->MemoryUtil.memPutDouble(out+8L*i,v.real(i));
            case 4->MemoryUtil.memPutLong(out+8L*i,v.integer64(i));
            default->throw new AssertionError(type);
        }
        return true;
    }
    public static boolean glGetBooleanv(int pname,long out){return write(values(pname),out,0);}
    public static boolean glGetBooleanv(int pname,ByteBuffer out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        if(out.isDirect())return write(v,MemoryUtil.memAddress(out),0);
        for(int i=0;i<v.count();i++)out.put(out.position()+i,(byte)(v.bool(i)?1:0));return true;
    }
    public static boolean glGetBooleanv(int pname,byte[] out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.length<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)out[i]=(byte)(v.bool(i)?1:0);return true;
    }
    public static boolean glGetBooleani_v(int pname,int index,long out){return write(indexedValues(pname,index),out,0);}
    public static boolean glGetBooleani_v(int pname,int index,ByteBuffer out){
        var v=indexedValues(pname,index);if(v==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        if(out.isDirect())return write(v,MemoryUtil.memAddress(out),0);
        for(int i=0;i<v.count();i++)out.put(out.position()+i,(byte)(v.bool(i)?1:0));return true;
    }
    public static boolean glGetBooleani_v(int pname,int index,byte[] out){
        var v=indexedValues(pname,index);if(v==null)return false;
        if(out==null||out.length<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)out[i]=(byte)(v.bool(i)?1:0);return true;
    }
    public static boolean glGetFloatv(int pname,long out){return write(values(pname),out,1);}
    public static boolean glGetFloatv(int pname,FloatBuffer out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        if(out.isDirect())return write(v,MemoryUtil.memAddress(out),1);
        for(int i=0;i<v.count();i++)out.put(out.position()+i,v.floating(i));return true;
    }
    public static boolean glGetFloatv(int pname,float[] out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.length<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)out[i]=v.floating(i);return true;
    }
    public static boolean glGetIntegerv(int pname,long out){return write(values(pname),out,2);}
    public static boolean glGetIntegerv(int pname,IntBuffer out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        if(out.isDirect())return write(v,MemoryUtil.memAddress(out),2);
        for(int i=0;i<v.count();i++)out.put(out.position()+i,v.integer(i));return true;
    }
    public static boolean glGetIntegerv(int pname,int[] out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.length<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)out[i]=v.integer(i);return true;
    }
    public static boolean glGetIntegeri_v(int pname,int index,long out){return write(indexedValues(pname,index),out,2);}
    public static boolean glGetIntegeri_v(int pname,int index,IntBuffer out){
        var v=indexedValues(pname,index);if(v==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        if(out.isDirect())return write(v,MemoryUtil.memAddress(out),2);
        for(int i=0;i<v.count();i++)out.put(out.position()+i,v.integer(i));return true;
    }
    public static boolean glGetIntegeri_v(int pname,int index,int[] out){
        var v=indexedValues(pname,index);if(v==null)return false;
        if(out==null||out.length<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)out[i]=v.integer(i);return true;
    }
    public static boolean glGetDoublev(int pname,long out){return write(values(pname),out,3);}
    public static boolean glGetDoublev(int pname,DoubleBuffer out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        if(out.isDirect())return write(v,MemoryUtil.memAddress(out),3);
        for(int i=0;i<v.count();i++)out.put(out.position()+i,v.real(i));return true;
    }
    public static boolean glGetDoublev(int pname,double[] out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.length<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)out[i]=v.real(i);return true;
    }
    public static boolean glGetInteger64v(int pname,long out){return write(values(pname),out,4);}
    public static boolean glGetInteger64v(int pname,LongBuffer out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        if(out.isDirect())return write(v,MemoryUtil.memAddress(out),4);
        for(int i=0;i<v.count();i++)out.put(out.position()+i,v.integer64(i));return true;
    }
    public static boolean glGetInteger64v(int pname,long[] out){
        var v=values(pname);if(v==null)return false;
        if(out==null||out.length<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)out[i]=v.integer64(i);return true;
    }
    public static boolean glGetInteger64i_v(int pname,int index,long out){return write(indexedValues(pname,index),out,4);}
    public static boolean glGetInteger64i_v(int pname,int index,LongBuffer out){
        var v=indexedValues(pname,index);if(v==null)return false;
        if(out==null||out.isReadOnly()||out.remaining()<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        if(out.isDirect())return write(v,MemoryUtil.memAddress(out),4);
        for(int i=0;i<v.count();i++)out.put(out.position()+i,v.integer64(i));return true;
    }
    public static boolean glGetInteger64i_v(int pname,int index,long[] out){
        var v=indexedValues(pname,index);if(v==null)return false;
        if(out==null||out.length<v.count()){error(GlCompatErrors.GL_INVALID_VALUE);return false;}
        for(int i=0;i<v.count();i++)out[i]=v.integer64(i);return true;
    }
}
