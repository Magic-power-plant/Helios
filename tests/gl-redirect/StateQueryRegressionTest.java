package test.glredirect;

import net.vulkanmod.integration.opengl.*;
import net.vulkanmod.gl.*;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.system.MemoryUtil;
import java.nio.*;
import java.util.*;
import static org.lwjgl.opengl.GL32.*;

/** Real canonical state, buffers, VAO and typed source; only GPU environment facts are stubbed. */
public final class StateQueryRegressionTest {
    private static int assertions;
    private static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
    private static GlCompatState state(){return VRenderSystem.getCompatState();}
    private static void error(int expected,String message){check(state().errors().getAndClear()==expected,message);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        state().reset();
        check(GlCompatQueries.scalar(0x8A2F)==36,"UBO binding query meets 36-slot minimum");
        check(GlCompatQueries.scalar(0x8A2B)==12&&GlCompatQueries.scalar(0x8A2D)==12,"both supported stages report twelve block capacity");
        check(GlCompatQueries.scalar(0x8A2E)==36,"combined uniform block query reports thirty-six");
        check(GlCompatQueries.scalar(0x8B4D)==48,"combined texture unit query follows actual forty-eight-unit store");
        state().setViewport(-7,5,1920,1080);state().setScissorBox(3,4,200,100);
        state().setClearColor(-1,.5f,1,-0.0f);state().setClearDepth(.25);
        state().smallState().setBlendColor(.125f,.25f,.5f,1);state().smallState().setDepthRange(.125,.875);
        state().smallState().setSampleCoverage(.25f,true);state().smallState().setCapability(GlSmallState.SAMPLE_COVERAGE,true);
        state().smallState().setSampleMask(1,0x81234567);
        state().setIndexedColorMask(7,true,false,true,false);state().setIndexedBlendEnabled(7,false);
        VRenderSystem.slope=2.75f;VRenderSystem.units=-2.75f;
        int[] pnames={0x84E0,0x8069,0x806A,0x8514,0x8C1D,0x8894,0x8895,0x85B5,0x8CA6,0x8CAA,0x8CA7,0x8B8D,
                0x0B74,0x0B72,0x80C9,0x80C8,0x80CB,0x80CA,0x8009,0x883D,0x0B92,0x0B97,0x0B93,0x0B98,
                0x8800,0x8CA3,0x8CA4,0x8CA5,0x0B45,0x0B46,0x0B91,0x0D05,0x0CF5,0x0D02,0x0CF2,0x0D04,0x0CF4,
                0x0D03,0x0CF3,0x806C,0x806E,0x806B,0x806D,0x0BA2,0x0C10,0x0C23,0x0C22,0x0B73,0x0B40,0x8038,0x2A00,
                0x0BF1,0x0B94,0x0B95,0x0B96,0x8801,0x8802,0x8803,0x0BE2,0x0B71,0x0B90,0x0B44,0x0C11,0x8037,0x0BF2,0x884F,
                0x86A3,0x86A2,0x8D57,0x84E8,0x0C01,0x0C02,0x8824,0x8CDF,0x8869,0x8919,0x8F36,0x8F37,0x88ED,0x88EF,
                0x8A28,0x8A2F,0x8A34,0x8A30,0x8A2B,0x8A2D,0x8A2E,0x821B,0x821C,0x821D,0x821E,0x9126,0x0D33,0x8B4D,
                0x8005,0x0B70,0x0B11,0x80AA,0x80AB,0x80A0,0x8E51,0x809D,0x8E59,0x8E4F,0x8F9E,0x891C,0x8073,0x851C,0x88FF,0x0D3A,0x8872,0x8B4C};
        ByteBuffer nativeOut=MemoryUtil.memAlloc(256).order(ByteOrder.nativeOrder());
        try {
            for(int pname:pnames)compareOutputs(pname,nativeOut);
            for(int i=0;i<8;i++)compareOutputs(0x8825+i,nativeOut);
            check(GlCompatQueries.scalar(0x0BA2)==-7,"scalar and vector share viewport first component");
            check(GlCompatQueries.scalar(0x8038)==3&&GlCompatQueries.scalar(0x2A00)==-3,"ordinary floating state rounds nearest");
            int[] color=new int[4];GlCompatQueries.glGetIntegerv(0x0C22,color);
            check(Arrays.equals(color,new int[]{Integer.MIN_VALUE,1073741823,Integer.MAX_VALUE,0}),"RGBA uses table4.9 INT formula and cast, not ordinary rounding");
            check(GlCompatQueries.scalar(0x0B73)==536870911,"depth clear uses normalized INT conversion");
            long[] normalized64=new long[2];GlCompatQueries.glGetInteger64v(0x0B70,normalized64);
            check(normalized64[0]==268435455L&&normalized64[1]==1879048191L,"GetInteger64v normalized depth follows table INT conversion");
            state().setClearColor(Float.NaN,-0.0f,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY);
            byte[] booleans=new byte[4];GlCompatQueries.glGetBooleanv(0x0C22,booleans);
            check(Arrays.equals(booleans,new byte[]{1,0,1,1}),"NaN/infinity nonzero true, signed zero false");
            state().setClearColor(-1,.5f,1,-0.0f);
            GlCompatQueries.writeBoolean(0x0C23,MemoryUtil.memAddress(nativeOut));
            check(nativeOut.get(0)==1&&nativeOut.get(1)==1&&nativeOut.get(2)==1&&nativeOut.get(3)==1,"GLboolean writes one byte per component");
            errorsAndOutputs(nativeOut);indexedAndBuffers(nativeOut);conversionBoundaries();directOutputOrder();
            check("GL_ARB_shader_bit_encoding".equals(GlCompatQueries.glGetStringi(0x1F03,0)),"extension index0 is the one advertised extension");error(GL_NO_ERROR,"extension index0 valid");
            check(GlCompatQueries.scalar(0x821D)==1&&GlCompatQueries.scalar(0x821B)==2&&GlCompatQueries.scalar(0x821C)==1,"GL_NUM_EXTENSIONS 1, version 2.1");
            check(GlCompatQueries.scalar(0x9126)==1&&GlCompatQueries.scalar(0x821E)==0,"core profile mask, no context flags");
            check(GlCompatQueries.glGetStringi(0x1F03,1)==null,"index past GL_NUM_EXTENSIONS returns no string");error(GL_INVALID_VALUE,"extension index1 invalid");
            GlCompatQueries.glGetStringi(0x1F03,-1);error(GL_INVALID_VALUE,"unsigned extension index out of range");
            GlCompatQueries.glGetStringi(-1,-1);error(GL_INVALID_ENUM,"unknown string name validated before index");
            error(GL_NO_ERROR,"no pending query errors");
        }finally{MemoryUtil.memFree(nativeOut);}
        System.out.println("PASS real typed state query semantics assertions="+assertions);
    }
    private static void compareOutputs(int pname,ByteBuffer nativeOut){
        GlQueryValues v=GlCompatQueries.values(pname);check(v!=null,"real pname supported "+Integer.toHexString(pname));int n=v.count();
        check(GlCompatQueries.integerComponentCount(pname)==n,"one component-count source");
        int[] ints=new int[n];long[] longs=new long[n];float[] floats=new float[n];double[] doubles=new double[n];byte[] bools=new byte[n];
        check(GlCompatQueries.glGetIntegerv(pname,ints)&&GlCompatQueries.glGetInteger64v(pname,longs)&&GlCompatQueries.glGetFloatv(pname,floats)
                &&GlCompatQueries.glGetDoublev(pname,doubles)&&GlCompatQueries.glGetBooleanv(pname,bools),"all array query kinds");
        IntBuffer ib=IntBuffer.allocate(n+2);ib.position(1).limit(n+1);LongBuffer lb=LongBuffer.allocate(n+2);lb.position(1).limit(n+1);
        FloatBuffer fb=FloatBuffer.allocate(n+2);fb.position(1).limit(n+1);DoubleBuffer db=DoubleBuffer.allocate(n+2);db.position(1).limit(n+1);ByteBuffer bb=ByteBuffer.allocate(n+2);bb.position(1).limit(n+1);
        check(GlCompatQueries.glGetIntegerv(pname,ib)&&GlCompatQueries.glGetInteger64v(pname,lb)&&GlCompatQueries.glGetFloatv(pname,fb)
                &&GlCompatQueries.glGetDoublev(pname,db)&&GlCompatQueries.glGetBooleanv(pname,bb),"all NIO query kinds");
        for(int i=0;i<n;i++)check(ints[i]==v.integer(i)&&longs[i]==v.integer64(i)&&Double.compare(doubles[i],v.real(i))==0
                &&Float.compare(floats[i],(float)v.real(i))==0&&bools[i]==(v.bool(i)?1:0)&&ib.get(i+1)==ints[i]&&lb.get(i+1)==longs[i]
                &&Float.compare(fb.get(i+1),floats[i])==0&&Double.compare(db.get(i+1),doubles[i])==0&&bb.get(i+1)==bools[i],"all conversions match same typed source");
        check(ib.position()==1&&lb.position()==1&&fb.position()==1&&db.position()==1&&bb.position()==1,"query positions preserved");
        long ptr=MemoryUtil.memAddress(nativeOut);
        check(GlCompatQueries.writeInteger(pname,ptr),"raw integer writer");for(int i=0;i<n;i++)check(nativeOut.getInt(i*4)==ints[i],"raw integer matches array");
        check(GlCompatQueries.writeInteger64(pname,ptr),"raw int64 writer");for(int i=0;i<n;i++)check(nativeOut.getLong(i*8)==longs[i],"raw int64 matches array");
        check(GlCompatQueries.writeFloat(pname,ptr),"raw float writer");for(int i=0;i<n;i++)check(Float.compare(nativeOut.getFloat(i*4),floats[i])==0,"raw float matches array");
        check(GlCompatQueries.writeDouble(pname,ptr),"raw double writer");for(int i=0;i<n;i++)check(Double.compare(nativeOut.getDouble(i*8),doubles[i])==0,"raw double matches array");
        nativeOut.put(200,(byte)0x55);check(GlCompatQueries.writeBoolean(pname,ptr),"raw boolean writer");for(int i=0;i<n;i++)check(nativeOut.get(i)==bools[i],"raw bool matches array");check(nativeOut.get(200)==0x55,"raw output does not overwrite sentinel");
        error(GL_NO_ERROR,"valid shared-source query");
    }
    private static void errorsAndOutputs(ByteBuffer nativeOut){
        for(int pname:new int[]{-1,0xDEADBEEF}){
            int[] ints={41,42,43,44};long[] longs={41,42,43,44};float[] floats={41,42,43,44};double[] doubles={41,42,43,44};byte[] bytes={41,42,43,44};
            check(!GlCompatQueries.glGetIntegerv(pname,ints),"unknown int query fails");error(GL_INVALID_ENUM,"unknown int enum");
            check(!GlCompatQueries.glGetInteger64v(pname,longs),"unknown int64 fails");error(GL_INVALID_ENUM,"unknown int64 enum");
            check(!GlCompatQueries.glGetFloatv(pname,floats),"unknown float fails");error(GL_INVALID_ENUM,"unknown float enum");
            check(!GlCompatQueries.glGetDoublev(pname,doubles),"unknown double fails");error(GL_INVALID_ENUM,"unknown double enum");
            check(!GlCompatQueries.glGetBooleanv(pname,bytes),"unknown bool fails");error(GL_INVALID_ENUM,"unknown bool enum");
            check(ints[0]==41&&longs[0]==41&&floats[0]==41&&doubles[0]==41&&bytes[0]==41,"failed outputs untouched");
            nativeOut.putLong(0,0x1122334455667788L);check(!GlCompatQueries.writeInteger(pname,MemoryUtil.memAddress(nativeOut)),"unknown raw query fails");error(GL_INVALID_ENUM,"raw enum validation");check(nativeOut.getLong(0)==0x1122334455667788L,"raw failure untouched");
            GlCompatQueries.scalar(pname);error(GL_INVALID_ENUM,"scalar cannot bypass source validation");
        }
        int[] shortOut={81,82,83};check(!GlCompatQueries.glGetIntegerv(0x0BA2,shortOut),"short output rejected");error(GL_INVALID_VALUE,"short output error");check(Arrays.equals(shortOut,new int[]{81,82,83}),"no partial vector writes");
        check(!GlCompatQueries.glGetFloatv(0x0BA2,FloatBuffer.allocate(4).asReadOnlyBuffer()),"readonly float rejected");error(GL_INVALID_VALUE,"readonly float code");
        check(!GlCompatQueries.glGetBooleanv(0x0C23,ByteBuffer.allocate(4).asReadOnlyBuffer()),"readonly boolean rejected");error(GL_INVALID_VALUE,"readonly boolean code");
        check(!GlCompatQueries.writeDouble(0x0BA2,0),"null native output");error(GL_INVALID_VALUE,"null output error");
        check(!GlCompatQueries.writeDouble(-1,0),"bad pname wins before pointer");error(GL_INVALID_ENUM,"enum-first validation");
        state().errors().record(GL_INVALID_OPERATION);GlCompatQueries.scalar(-1);error(GL_INVALID_OPERATION,"first-error ledger preserved");
        VkGlTexture.formats=new int[0];check(GlCompatQueries.writeInteger(0x86A3,0),"empty compressed format output may be null");error(GL_NO_ERROR,"empty variable-length query");VkGlTexture.formats=new int[]{0x8DBB,0x8DBD};
    }
    private static void indexedAndBuffers(ByteBuffer nativeOut){
        byte[] masks=new byte[4];check(GlCompatQueries.glGetBooleani_v(0x0C23,7,masks),"indexed mask boolean vector");check(Arrays.equals(masks,new byte[]{1,0,1,0}),"indexed mask true values");
        int[] im=new int[4];check(GlCompatQueries.glGetIntegeri_v(0x0C23,7,im),"indexed mask integer conversion");check(Arrays.equals(im,new int[]{1,0,1,0}),"same indexed mask source");
        check(!GlCompatQueries.scalarBoolean(0x0BE2,7),"indexed blend independent from generic0");check(GlCompatQueries.scalarBoolean(0x0BE2),"generic blend is index0");
        check(GlCompatQueries.scalarInteger64(0x8E52,1)==0x81234567L,"sample mask unsigned bits preserved in int64");
        state().configureDrawBufferLimit(4);Arrays.fill(im,91);check(!GlCompatQueries.glGetIntegeri_v(0x0C23,7,im),"indexed device clamp enforced");error(GL_INVALID_VALUE,"index beyond physical draw limit");check(im[0]==91,"index failure output preserved");state().configureDrawBufferLimit(8);
        check(GlCompatQueries.scalar(0x8C8F)==0 && GlCompatQueries.glGetIntegeri_v(0x8C8F,0,im),
                "initial generic and indexed transform feedback bindings");
        for(int pname:new int[]{0x8919,-1}){check(!GlCompatQueries.glGetIntegeri_v(pname,0,im),"GL4 sampler or invalid target rejected");error(GL_INVALID_ENUM,"indexed illegal target");}
        int id=VkGlBuffer.glGenBuffers();VkGlBuffer.glBindBuffer(GL_UNIFORM_BUFFER,id);VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER,64,GL_STATIC_DRAW);VkGlBuffer.glBindBufferBase(GL_UNIFORM_BUFFER,3,id);
        check(GlCompatQueries.scalarInteger(0x8A28,3)==id&&GlCompatQueries.scalarInteger64(0x8A29,3)==0&&GlCompatQueries.scalarInteger64(0x8A2A,3)==64,"base UBO queries use real CPU store");
        VkGlBuffer.glBufferData(GL_UNIFORM_BUFFER,96,GL_STATIC_DRAW);check(GlCompatQueries.scalarInteger64(0x8A2A,3)==96,"base query follows storage resize");
        VkGlBuffer.glBindBufferRange(GL_UNIFORM_BUFFER,3,id,16,32);check(GlCompatQueries.scalarInteger64(0x8A29,3)==16&&GlCompatQueries.scalarInteger64(0x8A2A,3)==32,"range offset/size query exact");
        LongBuffer out=LongBuffer.allocate(3);out.position(1);GlCompatQueries.glGetInteger64i_v(0x8A2A,3,out);check(out.position()==1&&out.get(1)==32,"indexed int64 NIO bounds");
        GlCompatQueries.glGetInteger64i_v(0x8A29,3,MemoryUtil.memAddress(nativeOut));check(nativeOut.getLong(0)==16,"indexed raw int64");
        GlCompatQueries.glGetBooleani_v(0x8A28,3,MemoryUtil.memAddress(nativeOut));check(nativeOut.get(0)==1,"indexed UBO bool conversion");
        VkGlBuffer.glDeleteBuffers(id);check(GlCompatQueries.scalarInteger(0x8A28,3)==0&&GlCompatQueries.scalarInteger64(0x8A2A,3)==0,"delete clears indexed query source");
        GlCompatQueries.scalarInteger64(0x8A2A,VkGlBuffer.getUniformBufferBindingCount());error(GL_INVALID_VALUE,"indexed UBO count validation");
        int pbo=VkGlBuffer.glGenBuffers();VkGlBuffer.glBindBuffer(GL_PIXEL_PACK_BUFFER,pbo);check(GlCompatQueries.scalar(0x88ED)==pbo,"real PBO binding query");VkGlBuffer.glDeleteBuffers(pbo);
        int sampler=state().samplers().gen();state().samplers().bind(2,sampler);state().activeTexture(GL_TEXTURE0+2);check(GlCompatQueries.scalar(0x8919)==sampler,"sampler binding ordinary query uses active unit");state().activeTexture(GL_TEXTURE0);
        VkGlVertexArray.bind(VkGlVertexArray.gen());int ebo=VkGlBuffer.glGenBuffers();VkGlBuffer.glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,ebo);check(GlCompatQueries.scalar(0x8895)==ebo,"element binding belongs to real VAO");VkGlVertexArray.bind(VkGlVertexArray.gen());check(GlCompatQueries.scalar(0x8895)==0,"VAO switch changes shared query value");VkGlBuffer.glDeleteBuffers(ebo);
        GlCompatQueries.scalarInteger64(0x8E52,2);error(GL_INVALID_VALUE,"sample mask word upper bound");
        var device=net.vulkanmod.vulkan.device.DeviceManager.deviceProperties;
        net.vulkanmod.vulkan.device.DeviceManager.deviceProperties=null;
        int[] keep={123};check(!GlCompatQueries.glGetIntegerv(0x8073,keep),"unavailable device fails physical query");error(GL_INVALID_OPERATION,"no fabricated physical limit");check(keep[0]==123,"physical failure preserves output");
        net.vulkanmod.vulkan.device.DeviceManager.deviceProperties=device;
        error(GL_NO_ERROR,"indexed stores complete");
    }
    private static void directOutputOrder(){
        ByteOrder reversed=ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN?ByteOrder.BIG_ENDIAN:ByteOrder.LITTLE_ENDIAN;
        ByteBuffer bytes=MemoryUtil.memAlloc(64).order(reversed);
        try{
            IntBuffer ints=bytes.asIntBuffer();ints.position(1).limit(5);GlCompatQueries.glGetIntegerv(0x0BA2,ints);
            check(MemoryUtil.memGetInt(MemoryUtil.memAddress(bytes)+4)==-7&&ints.position()==1,"direct int output writes native bytes independent of Java view order");
            FloatBuffer floats=bytes.asFloatBuffer();floats.position(1).limit(5);GlCompatQueries.glGetFloatv(0x0BA2,floats);
            check(MemoryUtil.memGetFloat(MemoryUtil.memAddress(bytes)+4)==-7&&floats.position()==1,"direct float output native contract");
            DoubleBuffer doubles=bytes.asDoubleBuffer();doubles.position(1).limit(5);GlCompatQueries.glGetDoublev(0x0BA2,doubles);
            check(MemoryUtil.memGetDouble(MemoryUtil.memAddress(bytes)+8)==-7&&doubles.position()==1,"direct double output native contract");
            LongBuffer longs=bytes.asLongBuffer();longs.position(1).limit(5);GlCompatQueries.glGetInteger64v(0x0BA2,longs);
            check(MemoryUtil.memGetLong(MemoryUtil.memAddress(bytes)+8)==-7&&longs.position()==1,"direct int64 output native contract");
        }finally{MemoryUtil.memFree(bytes);}
    }
    private static void conversionBoundaries(){
        long exact=9007199254740993L;GlQueryValues v=GlQueryValues.integers(exact,Long.MIN_VALUE,Long.MAX_VALUE);
        check(v.integer64(0)==exact,"int64 source never routed through double");check(v.integer(0)==Integer.MAX_VALUE&&v.integer(1)==Integer.MIN_VALUE,"narrow integer saturates");
        long[] mutable={exact};v=GlQueryValues.integers(mutable);mutable[0]=0;check(v.integer64(0)==exact,"typed integer snapshot is defensive");
        double[] source={Double.NaN,-0.0,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,2.75,-2.75};v=GlQueryValues.real(source);source[4]=0;
        check(v.bool(0)&&!v.bool(1)&&v.integer64(0)==0&&v.integer64(2)==Long.MAX_VALUE&&v.integer64(3)==Long.MIN_VALUE,"NaN/overflow conversion deterministic and boolean rule exact");
        check(v.integer64(4)==3&&v.integer64(5)==-3,"ordinary nearest conversion");
        check(GlQueryValues.real(Double.MAX_VALUE,-Double.MAX_VALUE).floating(0)==Float.MAX_VALUE
                &&GlQueryValues.real(Double.MAX_VALUE,-Double.MAX_VALUE).floating(1)==-Float.MAX_VALUE,"finite float narrowing saturates to nearest representable value");
        check(GlQueryValues.normalized(-1,0,1).integer64(0)==Integer.MIN_VALUE&&GlQueryValues.normalized(-1,0,1).integer64(1)==0&&GlQueryValues.normalized(-1,0,1).integer64(2)==Integer.MAX_VALUE,"normalized endpoint INT table independent of query width");
    }
}
