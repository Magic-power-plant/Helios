package test.glredirect;

import net.vulkanmod.gl.VkGlVertexArray;
import net.vulkanmod.integration.opengl.GlVertexAttributeFunctions;
import net.vulkanmod.integration.opengl.GlVertexAttributeConstants;
import net.vulkanmod.vulkan.VRenderSystem;

/** Checks scalar ABI conveniences against real context constants and VAO query conversion. */
public final class VertexAttributeHelperRegressionTest {
    private static int assertions;
    private static void check(boolean value,String why){assertions++;if(!value)throw new AssertionError(why);}
    private static void error(int expected){check(VRenderSystem.getCompatState().errors().getAndClear()==expected,"GL error "+expected);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var state=VRenderSystem.getCompatState();state.errors().clear();
        GlVertexAttributeFunctions.normalizedBytes(2,(byte)0x80,(byte)0xff,(byte)0, (byte)0x7f);
        var values=state.vertexAttributes();
        check(values.doubleValue(2,0)==128.0/255,"Java signed byte preserves unsigned 0x80");
        check(values.doubleValue(2,1)==1,"Java signed byte preserves unsigned 0xff");
        check(values.doubleValue(2,2)==0&&values.doubleValue(2,3)==127.0/255,"all unsigned normalized byte channels");
        GlVertexAttributeFunctions.normalizedBytes(3,128,255,0,127);
        for(int i=0;i<4;i++)check(values.doubleValue(2,i)==values.doubleValue(3,i),"native uint8 and Java byte share semantics "+i);
        int current=VkGlVertexArray.CURRENT_VERTEX_ATTRIB;
        values.set(2,17.6,8,9,10);
        check(GlVertexAttributeFunctions.integer(2,current,GlVertexAttributeConstants.QUERY_INT)==18,"scalar ordinary query uses four-component conversion storage");
        values.setInteger(2,true,0xffffffff,7,8,9);
        check(GlVertexAttributeFunctions.integer(2,current,GlVertexAttributeConstants.QUERY_UNSIGNED)==-1,"scalar unsigned query preserves all 32 bits");
        check(GlVertexAttributeFunctions.integer(2,current,GlVertexAttributeConstants.QUERY_SIGNED)==-1,"signed query keeps integer bit pattern");
        values.set(0,12,13,14,15);
        check(GlVertexAttributeFunctions.integer(0,current,GlVertexAttributeConstants.QUERY_INT)==12,"core current attribute zero query allowed");
        int vao=VkGlVertexArray.gen();VkGlVertexArray.bind(vao);
        check(GlVertexAttributeFunctions.integer(2,0x8623,GlVertexAttributeConstants.QUERY_INT)==4,"VAO scalar format query uses same helper");
        VkGlVertexArray.delete(vao);
        check(GlVertexAttributeFunctions.integer(2,current,GlVertexAttributeConstants.QUERY_UNSIGNED)==-1,"constant state survives VAO deletion");
        check(GlVertexAttributeFunctions.integer(16,current,GlVertexAttributeConstants.QUERY_INT)==0,"invalid index returns neutral scalar");error(0x501);
        check(GlVertexAttributeFunctions.integer(2,0xdead,GlVertexAttributeConstants.QUERY_INT)==0,"invalid pname returns neutral scalar");error(0x500);
        state.errors().record(0x500);
        GlVertexAttributeFunctions.normalizedBytes(16,0,0,0,0);
        error(0x500);
        error(0);
        System.out.println("PASS vertex attribute scalar helper assertions="+assertions);
    }
}
