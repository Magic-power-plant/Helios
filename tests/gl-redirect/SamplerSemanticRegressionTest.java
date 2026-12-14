package test.glredirect;

import net.vulkanmod.gl.GlSamplerObjects;
import net.vulkanmod.integration.opengl.GlCompatErrors;
import net.vulkanmod.integration.opengl.GlSamplerParameters;
import java.nio.IntBuffer;
import java.nio.FloatBuffer;
import java.util.Arrays;
import static net.vulkanmod.integration.opengl.GlSamplerParameters.*;

/** No GL context, Vulkan device, game or native library is initialized. */
public final class SamplerSemanticRegressionTest {
    private static int assertions;
    private static final GlCompatErrors errors=new GlCompatErrors();
    private static void check(boolean b,String why){assertions++;if(!b)throw new AssertionError(why);}
    private static void error(int e,String why){check(errors.getAndClear()==e,why);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        GlSamplerObjects s=new GlSamplerObjects(4,errors::record);
        check(!s.isSampler(0)&&!s.isSampler(-1),"zero and ungenerated names are not objects");
        int n=s.gen();check(n!=0&&s.isSampler(n),"generation immediately creates sampler");
        GlSamplerParameters d=s.parameters(n);
        check(d.minFilter()==0x2702&&d.magFilter()==0x2601,"default filters");
        check(d.wrapS()==0x2901&&d.wrapT()==0x2901&&d.wrapR()==0x2901,"default wrapping");
        check(d.minLod()==-1000&&d.maxLod()==1000&&d.lodBias()==0,"default LOD");
        check(d.compareMode()==0&&d.compareFunc()==0x203,"default comparison");
        check(Arrays.equals(d.borderBits(),new int[4]),"default transparent border");
        s.bind(0,n);s.bind(3,n);check(s.binding(0)==n&&s.binding(3)==n,"independent units");
        check(s.effectiveParameters(0,d)==s.parameters(n),"sampler overrides texture parameters");
        check(s.effectiveParameters(1,d)==d,"unbound sampler uses texture parameters");
        s.bind(0,123456);error(0x502,"unknown bind is invalid operation");check(s.binding(0)==n,"failed bind preserves binding");
        for(int u:new int[]{-1,4,Integer.MIN_VALUE}){s.bind(u,n);error(0x501,"out of range unit");}
        s.parameteri(0,MIN_FILTER,0x2600);error(0x501,"zero parameter object invalid");
        s.parameterf(n,1234,0);error(0x500,"unknown pname");
        check(s.parameters(n)==d,"invalid pname leaves state");
        int[][] valid={{MIN_FILTER,0x2600,0x2601,0x2700,0x2701,0x2702,0x2703},{MAG_FILTER,0x2600,0x2601},
            {WRAP_S,0x2901,0x8370,0x812F,0x812D},{WRAP_T,0x2901,0x8370,0x812F,0x812D},
            {WRAP_R,0x2901,0x8370,0x812F,0x812D},{COMPARE_MODE,0,0x884E},{COMPARE_FUNC,0x200,0x201,0x202,0x203,0x204,0x205,0x206,0x207}};
        int[] out=new int[1];
        for(int[] family:valid){
            for(int i=1;i<family.length;i++){
                s.parameteri(n,family[0],family[i]);s.getParameteriv(n,family[0],out);check(out[0]==family[i],"enum set/get");
            }
            GlSamplerParameters before=s.parameters(n);s.parameteri(n,family[0],-1);error(0x500,"invalid enum");check(s.parameters(n)==before,"bad enum atomic");
        }
        s.parameteri(n,WRAP_R,0x8743);error(0x500,"GL4.4 mirror clamp not accepted");
        s.parameteri(n,0x84FE,4);error(0x500,"unadvertised anisotropy rejected");
        s.parameterf(n,BORDER_COLOR,0);error(0x500,"border requires vector setter");
        for(int p:new int[]{MIN_LOD,MAX_LOD,LOD_BIAS}){
            s.parameterf(n,p,-3.25f);float[] f=new float[1];s.getParameterfv(n,p,f);check(f[0]==-3.25f,"real LOD round trip");
            s.getParameteriv(n,p,out);check(out[0]==-3,"real query rounds");
        }
        s.parameterf(n,LOD_BIAS,1000);check(s.parameters(n).lodBias()==1000,"LOD bias storage not backend-clamped");
        s.parameteriv(n,BORDER_COLOR,new int[]{Integer.MIN_VALUE,Integer.MAX_VALUE,0,1073741824});
        float[] f=new float[4];s.getParameterfv(n,BORDER_COLOR,f);
        check(f[0]==-1&&f[1]==1&&f[2]>=0&&Math.abs(f[3]-0.5f)<0.00001f,"ordinary iv normalized border");
        int[] c={Integer.MIN_VALUE,Integer.MAX_VALUE,-1,42};
        s.parameterIiv(n,BORDER_COLOR,c);int[] got=new int[4];s.getParameterIiv(n,BORDER_COLOR,got);
        check(Arrays.equals(c,got)&&s.parameters(n).borderKind()==GlSamplerParameters.BorderKind.SIGNED_INTEGER,"signed border exact");
        s.parameterIuiv(n,BORDER_COLOR,c);s.getParameterIuiv(n,BORDER_COLOR,got);
        check(Arrays.equals(c,got)&&s.parameters(n).borderKind()==GlSamplerParameters.BorderKind.UNSIGNED_INTEGER,"unsigned border exact");
        check(s.parameters(n).borderFloat(2)>4e9f,"unsigned value not sign extended");
        c[0]=0;check(s.parameters(n).borderBits()[0]==Integer.MIN_VALUE,"input copied");
        int[] copy=s.parameters(n).borderBits();copy[0]=0;check(s.parameters(n).borderBits()[0]==Integer.MIN_VALUE,"output copied");
        s.parameterfv(n,BORDER_COLOR,new float[]{-0f,Float.intBitsToFloat(0x7fc01234),2,-2});
        GlSamplerParameters key=s.parameters(n);
        check(key.borderBits()[0]==0x80000000&&key.borderBits()[1]==0x7fc01234,"float border raw bits retained");
        check(key.equals(key.withBorder(key.borderKind(),key.borderBits()))&&key.hashCode()==key.withBorder(key.borderKind(),key.borderBits()).hashCode(),"value cache keys");
        check(!key.equals(key.withBorder(key.borderKind(),new int[]{0,0x7fc01234,Float.floatToIntBits(2),Float.floatToIntBits(-2)})),"signed zero affects exact cache key");
        GlSamplerParameters beforeFraction=s.parameters(n);
        s.parameterf(n,WRAP_S,0x2901+0.25f);error(0x500,"fractional enum is not a legal token");
        check(s.parameters(n)==beforeFraction,"fractional enum leaves state unchanged");
        s.parameterf(n,WRAP_S,0x2901);error(0,"exact floating enum accepted");
        s.parameterIiv(n,WRAP_S,new int[]{0x812F});s.getParameterIiv(n,WRAP_S,out);
        check(out[0]==0x812F,"I forms accept scalar pname per common parameter list");
        s.parameterIuiv(n,MIN_LOD,new int[]{-1});
        check(s.parameters(n).minLod()==(float)0xffffffffL,"unsigned I scalar real conversion");
        for(float value:new float[]{0,-0f,0.1f,-0.1f,1,-1,0x1p-32f,-0x1p-32f,0x1p-33f,-0x1p-33f}){
            s.parameterfv(n,BORDER_COLOR,new float[]{value,value,value,value});
            s.getParameteriv(n,BORDER_COLOR,got);
            int expected=value<=-1?Integer.MIN_VALUE:value>=1?Integer.MAX_VALUE:(int)((value*4294967295.0-1.0)/2.0);
            check(got[0]==expected&&got[3]==expected,"border query uses formula then cast, not round");
        }
        check(GlSamplerParameters.denormalizedSigned(-0x1p-32f)==0,"negative small border cast counterexample");
        s.parameterf(n,MAG_FILTER,Float.NaN);error(0x500,"NaN is not an enum");
        s.parameterf(n,MIN_LOD,-0f);GlSamplerParameters negativeZero=s.parameters(n);
        s.parameterf(n,MIN_LOD,0f);check(!negativeZero.equals(s.parameters(n)),"LOD signed zero cache distinction");
        s.parameterf(n,MIN_LOD,Float.intBitsToFloat(0x7fc01234));GlSamplerParameters nanKey=s.parameters(n);
        s.parameterf(n,MIN_LOD,Float.intBitsToFloat(0x7fc05678));check(!nanKey.equals(s.parameters(n)),"LOD NaN payload cache distinction");
        testBuffers(s,n);
        GlSamplerObjects other=new GlSamplerObjects(4,errors::record);check(!other.isSampler(n)&&other.binding(0)==0,"context state isolation");
        s.delete(n);check(!s.isSampler(n)&&s.binding(0)==0&&s.binding(3)==0,"delete unbinds all units");
        s.delete(n);s.delete(0);s.delete(-1);error(0,"delete nonexistent is ignored");
        out[0]=12345;s.getParameteriv(n,MIN_FILTER,out);error(0x501,"query deleted sampler");
        check(out[0]==12345,"failed query does not write output");
        s.bind(0,n);error(0x502,"deleted object cannot rebind");
        int[] names=new int[3];s.gen(names);check(names[0]!=names[1]&&names[1]!=names[2],"unique generation");s.delete(names);
        for(int name:names)check(!s.isSampler(name),"bulk delete");
        error(0,"no unexpected pending errors");
        System.out.println("PASS sampler semantics assertions="+assertions);
    }
    private static void testBuffers(GlSamplerObjects s,int n) {
        IntBuffer ib=IntBuffer.allocate(8);ib.position(2).limit(6);
        ib.put(2,11).put(3,-22).put(4,33).put(5,-44);
        s.parameterIiv(n,BORDER_COLOR,ib);check(ib.position()==2&&ib.limit()==6,"input NIO position preserved");
        IntBuffer ob=IntBuffer.allocate(8);ob.position(3).limit(7);s.getParameterIiv(n,BORDER_COLOR,ob);
        check(ob.position()==3&&ob.limit()==7&&ob.get(3)==11&&ob.get(6)==-44&&ob.get(2)==0,"output NIO window preserved");
        FloatBuffer fb=FloatBuffer.allocate(7);fb.position(1).limit(5);fb.put(1,.1f).put(2,.2f).put(3,.3f).put(4,.4f);
        s.parameterfv(n,BORDER_COLOR,fb);check(fb.position()==1,"float input position preserved");
        FloatBuffer fo=FloatBuffer.allocate(7);fo.position(2).limit(6);s.getParameterfv(n,BORDER_COLOR,fo);
        check(fo.position()==2&&fo.get(2)==.1f&&fo.get(5)==.4f,"float output position preserved");
        GlSamplerParameters before=s.parameters(n);
        s.parameteriv(n,BORDER_COLOR,IntBuffer.allocate(3));error(0x501,"short input");check(s.parameters(n)==before,"short input atomic");
        s.parameterfv(n,BORDER_COLOR,(float[])null);error(0x501,"null input");check(s.parameters(n)==before,"null input atomic");
        s.parameterIiv(n,BORDER_COLOR,ib.asReadOnlyBuffer());error(0,"readonly setter input is legal");
        check(s.parameters(n).borderInteger(0)==11,"readonly input read from position");
        FloatBuffer shortOut=FloatBuffer.allocate(3);shortOut.put(0,77);
        s.getParameterfv(n,BORDER_COLOR,shortOut);error(0x501,"short output rejected");check(shortOut.get(0)==77,"short output unchanged");
        s.getParameterfv(n,BORDER_COLOR,fo.asReadOnlyBuffer());error(0x501,"readonly output rejected");
        s.getParameterIiv(n,BORDER_COLOR,ob.asReadOnlyBuffer());error(0x501,"readonly integer output rejected");
        fo.put(2,99);s.getParameterfv(n,-1,fo);error(0x500,"invalid pname output");check(fo.get(2)==99,"error output unmodified");
        IntBuffer names=IntBuffer.allocate(5);names.position(1).limit(4);s.gen(names);
        check(names.position()==1&&names.get(0)==0&&s.isSampler(names.get(1))&&s.isSampler(names.get(3)),"gen NIO window");
        s.delete(names.asReadOnlyBuffer());check(names.position()==1&&!s.isSampler(names.get(1)),"delete readable NIO window");
        s.gen(names.asReadOnlyBuffer());error(0x501,"gen readonly rejected");
    }
}
