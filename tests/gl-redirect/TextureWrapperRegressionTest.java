package test.glredirect;

import net.vulkanmod.integration.opengl.GlTextureFunctions;
import net.vulkanmod.vulkan.VRenderSystem;
import java.nio.*;
import java.util.Arrays;
import org.lwjgl.system.MemoryUtil;

/** Raw Java pixel-container wrapper regression. Actual image/PBO validation is covered by texture object tests. */
public final class TextureWrapperRegressionTest {
    private static int assertions;
    private static void check(boolean value,String why){assertions++;if(!value)throw new AssertionError(why);}
    private static Buffer view(ByteBuffer bytes,int kind){return switch(kind){case 0->bytes.asShortBuffer();case 1->bytes.asIntBuffer();case 2->bytes.asFloatBuffer();case 3->bytes.asDoubleBuffer();default->bytes.duplicate().order(bytes.order());};}
    private static int width(int kind){return switch(kind){case 0->2;case 1,2->4;case 3->8;default->1;};}
    private static void buffers(boolean direct,ByteOrder order,int kind){
        ByteBuffer backing=(direct?ByteBuffer.allocateDirect(64):ByteBuffer.allocate(64)).order(order);
        for(int i=0;i<64;i++)backing.put(i,(byte)(i*13+7));
        // Include signaling/quiet NaN payloads instead of relying on numerical equality.
        if(kind==2){backing.putInt(4,0x7fa12345);backing.putInt(8,0xffc23456);}
        if(kind==3){backing.putLong(8,0x7ff123456789abcdL);backing.putLong(16,0xfff923456789abcdL);}
        Buffer pixels=view(backing,kind);pixels.position(1).limit(3);
        int size=width(kind)*2,start=width(kind);
        byte[] before=new byte[64];for(int i=0;i<64;i++)before[i]=backing.get(i);
        GlTextureFunctions.transfer(pixels,false,bytes->{
            check(bytes.remaining()==size,"raw remaining byte count");
            for(int i=0;i<size;i++)check(bytes.get(i)==before[start+i],"source raw byte "+i);
        });
        check(pixels.position()==1&&pixels.limit()==3,"input positions unchanged");
        GlTextureFunctions.transferChecked(pixels,true,bytes->{bytes.put(size-1,(byte)0x42);return true;});
        for(int i=0;i<64;i++)check(backing.get(i)==(i==start+size-1?(byte)0x42:before[i]),"only selected output byte changes "+i);
        check(pixels.position()==1&&pixels.limit()==3,"output positions unchanged");
        if(!direct){
            byte[] preserved=new byte[64];for(int i=0;i<64;i++)preserved[i]=backing.get(i);
            GlTextureFunctions.transferChecked(pixels,true,bytes->{for(int i=0;i<size;i++)bytes.put(i,(byte)0);return false;});
            for(int i=0;i<64;i++)check(backing.get(i)==preserved[i],"failed checked output not published "+i);
        }
        if(direct){
            long address=MemoryUtil.memAddress(pixels);
            GlTextureFunctions.transfer(pixels,false,bytes->check(MemoryUtil.memAddress(bytes)==address,"direct raw view address includes current position"));
        }
    }
    private static void arrays(){
        Object[] arrays={new short[]{(short)0x1234,(short)0xfedc},new int[]{0x12345678,0xfedcba98},
                new float[]{Float.intBitsToFloat(0x7fa12345),-0f},new double[]{Double.longBitsToDouble(0x7ff123456789abcdL),-0d}};
        for(Object array:arrays){
            final byte[][] original={null};
            GlTextureFunctions.transfer(array,false,b->{original[0]=new byte[b.remaining()];b.duplicate().get(original[0]);});
            GlTextureFunctions.transferChecked(array,true,b->{b.put(0,(byte)(b.get(0)^0x55));return false;});
            GlTextureFunctions.transfer(array,false,b->{byte[] after=new byte[b.remaining()];b.duplicate().get(after);check(Arrays.equals(original[0],after),"failed primitive array output preserves raw bits");});
            GlTextureFunctions.transferChecked(array,true,b->{b.put(0,(byte)(b.get(0)^0x55));return true;});
            GlTextureFunctions.transfer(array,false,b->{for(int i=0;i<b.remaining();i++)check(b.get(i)==(i==0?(byte)(original[0][0]^0x55):original[0][i]),"primitive array raw bytes "+i);});
        }
    }
    private static void pboConflicts(){
        var state=VRenderSystem.getCompatState();
        state.errors().clear();
        int name=net.vulkanmod.gl.VkGlTexture.genTextureId();
        net.vulkanmod.gl.VkGlTexture.bindTexture(0x0DE1,name);
        var pbo=new net.vulkanmod.gl.VkGlBuffer();
        pbo.data=ByteBuffer.allocateDirect(64);
        try {
            net.vulkanmod.gl.VkGlBuffer.unpack=pbo;
            for(Object pixels:new Object[]{IntBuffer.allocate(4),ByteBuffer.allocateDirect(16).asIntBuffer(),new int[4]}) {
                GlTextureFunctions.image(0x0DE1,0,0x8058,1,1,1,0,0x1908,0x1401,pixels,false);
                check(state.errors().getAndClear()==0x502,"typed image preserves NIO/PBO conflict");
                GlTextureFunctions.subImage(0x0DE1,0,0,0,0,1,1,1,0x1908,0x1401,pixels,false);
                check(state.errors().getAndClear()==0x502,"typed subimage preserves NIO/PBO conflict");
            }
            net.vulkanmod.gl.VkGlBuffer.unpack=null;
            net.vulkanmod.gl.VkGlBuffer.pack=pbo;
            int[] output={0x12345678,0x7fa12345};
            GlTextureFunctions.getImage(0x0DE1,0,0x1908,0x1401,output);
            check(state.errors().getAndClear()==0x502,"typed readback rejects NIO/PBO conflict");
            check(output[0]==0x12345678&&output[1]==0x7fa12345,"PBO conflict preserves array output");
            net.vulkanmod.gl.VkGlBuffer.pack=null;
            GlTextureFunctions.getImage(0x0DE1,0,0x1908,0x1401,output);
            check(state.errors().getAndClear()==0x502,"undefined level readback fails");
            check(output[0]==0x12345678&&output[1]==0x7fa12345,"undefined image preserves output");
            int[] parameter={71,72,73,74};
            GlTextureFunctions.getParameterInts(0x0DE1,0xdead,parameter,0);
            check(state.errors().getAndClear()==0x500,"unknown texture parameter error");
            check(Arrays.equals(parameter,new int[]{71,72,73,74}),"unknown parameter preserves vector destination");
            float[] level={17.25f};
            GlTextureFunctions.getLevelFloats(0x0DE1,-1,0x1000,level);
            check(state.errors().getAndClear()==0x501,"invalid level query error");
            check(level[0]==17.25f,"failed level query preserves output");
        } finally {
            net.vulkanmod.gl.VkGlBuffer.pack=null;net.vulkanmod.gl.VkGlBuffer.unpack=null;
            net.vulkanmod.gl.VkGlTexture.glDeleteTextures(name);
        }
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        for(boolean direct:new boolean[]{false,true})for(ByteOrder order:new ByteOrder[]{ByteOrder.LITTLE_ENDIAN,ByteOrder.BIG_ENDIAN})for(int kind=0;kind<5;kind++)buffers(direct,order,kind);
        arrays();
        pboConflicts();
        VRenderSystem.getCompatState().errors().clear();
        VRenderSystem.getCompatState().errors().record(0x500);
        final boolean[] called={false};
        GlTextureFunctions.transferChecked(IntBuffer.allocate(4).asReadOnlyBuffer(),true,b->{called[0]=true;return true;});
        check(!called[0],"read-only output rejected before operation");
        check(VRenderSystem.getCompatState().errors().getAndClear()==0x500,"preexisting GL error not swallowed");
        GlTextureFunctions.transferChecked(DoubleBuffer.allocate(4).asReadOnlyBuffer(),true,b->{called[0]=true;return true;});
        check(VRenderSystem.getCompatState().errors().getAndClear()==0x501,"read-only output invalid value");
        GlTextureFunctions.transfer(null,false,b->check(b==null,"null image input preserved for semantic allocation"));
        System.out.println("PASS real texture Java raw wrappers assertions="+assertions);
    }
}
