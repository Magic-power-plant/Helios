package test.glredirect;

import net.vulkanmod.integration.opengl.GlFramebufferFunctions;
import net.vulkanmod.integration.opengl.GlProgramRuntime;
import net.vulkanmod.vulkan.VRenderSystem;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import org.lwjgl.system.MemoryUtil;

/** Real helper and real GL object name stores; shader runtime is an explicit recording boundary. */
public final class FramebufferHelperRegressionTest {
    private static int assertions;
    private static void check(boolean value,String why){assertions++;if(!value)throw new AssertionError(why);}
    private static void error(int expected){check(VRenderSystem.getCompatState().errors().getAndClear()==expected,"GL error "+expected);}
    private static void names(){
        ByteBuffer bytes=ByteBuffer.wrap(new byte[]{99,'c','o','l','o','r',0,88});bytes.position(1).limit(7);
        check("color".equals(GlFramebufferFunctions.name(bytes)),"bounded positioned UTF8 name");
        check(bytes.position()==1&&bytes.limit()==7,"name position/limit preserved");
        ByteBuffer ro=bytes.asReadOnlyBuffer();
        check("color".equals(GlFramebufferFunctions.name(ro)),"readonly name is legal input");
        GlFramebufferFunctions.bindFragDataLocation(17,3,ro);
        check(GlProgramRuntime.program==17&&GlProgramRuntime.color==3&&"color".equals(GlProgramRuntime.name),"bind preserves program/color/decoded name");
        check(GlFramebufferFunctions.getFragDataLocation(19,ro)==5&&GlProgramRuntime.program==19,"get returns actual runtime result");
        byte[] utf="片元_é\0tail".getBytes(StandardCharsets.UTF_8);
        check("片元_é".equals(GlFramebufferFunctions.name(ByteBuffer.wrap(utf))),"UTF8 byte decoding ends at first NUL");
        check("".equals(GlFramebufferFunctions.name(ByteBuffer.wrap(new byte[]{0}))),"empty terminated string remains semantic runtime decision");
        ByteBuffer invalid=ByteBuffer.wrap(new byte[]{'x',0});invalid.limit(1);
        int calls=GlProgramRuntime.calls;
        GlFramebufferFunctions.bindFragDataLocation(1,0,invalid);error(0x501);
        check(GlProgramRuntime.calls==calls&&invalid.position()==0&&invalid.limit()==1,"NUL outside limit neither read nor delegated");
        check(GlFramebufferFunctions.getFragDataLocation(1,ByteBuffer.allocate(0))==-1,"empty unterminated input rejected");error(0x501);
        GlFramebufferFunctions.bindFragDataLocation(1,0,(ByteBuffer)null);error(0x501);
        check(GlFramebufferFunctions.getFragDataLocation(1,(ByteBuffer)null)==-1,"null buffer returns missing location");error(0x501);
        GlFramebufferFunctions.bindFragDataLocation(1,0,(CharSequence)null);error(0x501);
        check(GlFramebufferFunctions.getFragDataLocation(1,(CharSequence)null)==-1,"null text returns missing location");error(0x501);
        GlFramebufferFunctions.bindFragDataLocation(1,0,0L);error(0x501);
        check(GlFramebufferFunctions.getFragDataLocation(1,0L)==-1,"native null checked before decode");error(0x501);
        check(GlProgramRuntime.calls==calls,"all invalid names skip runtime entirely");
        ByteBuffer nativeName=MemoryUtil.memUTF8("native_name");
        try {
            long pointer=MemoryUtil.memAddress(nativeName);
            GlFramebufferFunctions.bindFragDataLocation(23,6,pointer);
            check(GlProgramRuntime.program==23&&GlProgramRuntime.color==6&&"native_name".equals(GlProgramRuntime.name),"native UTF8 bind");
            check(GlFramebufferFunctions.getFragDataLocation(24,pointer)==5&&GlProgramRuntime.program==24,"native UTF8 query");
        } finally {MemoryUtil.memFree(nativeName);}
        VRenderSystem.getCompatState().errors().record(0x500);
        GlFramebufferFunctions.name((ByteBuffer)null);
        error(0x500);
    }
    private static void lifecycle(){
        for(boolean renderbuffer:new boolean[]{false,true}) {
            IntBuffer names=IntBuffer.wrap(new int[]{71,72,73,74});names.position(1).limit(3);
            GlFramebufferFunctions.gen(renderbuffer,names);
            check(names.get(0)==71&&names.get(1)!=0&&names.get(2)!=0,"gen writes exactly positioned remaining names");
            check(names.position()==1&&names.limit()==3,"gen caller position preserved");
            check(!renderbuffer?!net.vulkanmod.gl.VkGlFramebuffer.isFramebuffer(names.get(1)):!net.vulkanmod.gl.VkGlRenderbuffer.isRenderbuffer(names.get(1)),"reserved name has not become a bound object");
            GlFramebufferFunctions.delete(renderbuffer,names);
            check(names.position()==1&&names.limit()==3,"delete input position preserved");
            int[] array=new int[2];GlFramebufferFunctions.gen(renderbuffer,array);
            check(array[0]!=0&&array[1]!=0&&array[0]!=array[1],"array gen distinct names");
            GlFramebufferFunctions.delete(renderbuffer,array);
            IntBuffer readonly=IntBuffer.wrap(new int[]{83}).asReadOnlyBuffer();
            GlFramebufferFunctions.gen(renderbuffer,readonly);error(0x501);
            check(readonly.get(0)==83,"readonly gen unchanged");
            GlFramebufferFunctions.gen(renderbuffer,(int[])null);error(0x501);
            GlFramebufferFunctions.delete(renderbuffer,(int[])null);error(0x501);
            GlFramebufferFunctions.delete(renderbuffer,(IntBuffer)null);error(0x501);
        }
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){VRenderSystem.getCompatState().errors().clear();names();lifecycle();error(0);System.out.println("PASS real framebuffer Java helper assertions="+assertions);}
}
