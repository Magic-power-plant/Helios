package test.glredirect;

import net.vulkanmod.integration.opengl.GlCompatState;
import static org.lwjgl.opengl.GL33C.*;

/** Real context state, no renderer/context/device. Names here are state values, not object-store creation. */
public final class TextureStateRegressionTest {
    private static int assertions;
    private static void check(boolean value,String why){assertions++;if(!value)throw new AssertionError(why);}
    private static void error(GlCompatState s,int expected){check(s.errors().getAndClear()==expected,"error "+expected);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var s=new GlCompatState();
        int[] targets={GL_TEXTURE_2D,GL_TEXTURE_2D_ARRAY,GL_TEXTURE_CUBE_MAP,GL_TEXTURE_3D};
        int[] queries={GL_TEXTURE_BINDING_2D,GL_TEXTURE_BINDING_2D_ARRAY,GL_TEXTURE_BINDING_CUBE_MAP,GL_TEXTURE_BINDING_3D};
        for(int unit:new int[]{0,3,47})for(int target:targets)check(s.textureBinding(unit,target)==0,"initial unit/target binding");
        for(int unit:new int[]{0,3,47}){
            s.activeTexture(GL_TEXTURE0+unit);
            for(int i=0;i<targets.length;i++)check(s.bindTexture(targets[i],100+unit*10+i),"target bind");
        }
        for(int unit:new int[]{0,3,47}){
            s.activeTexture(GL_TEXTURE0+unit);
            for(int i=0;i<targets.length;i++){
                check(s.textureBinding(unit,targets[i])==100+unit*10+i,"unit target isolation");
                check(s.getInteger(queries[i])==100+unit*10+i,"active-unit binding query");
            }
        }
        s.activeTexture(GL_TEXTURE0+3);s.bindTexture2D(919);
        check(s.textureBinding2D()==919&&s.textureBinding2D(3)==919&&s.textureBinding(3,GL_TEXTURE_2D)==919,"legacy 2D alias shares state");
        check(s.textureBinding(3,GL_TEXTURE_CUBE_MAP)==132,"2D alias preserves cube");
        check(s.bindTexture(GL_TEXTURE_3D,0x80000001),"GLuint high bit is valid state");
        check(s.textureBinding(3,GL_TEXTURE_3D)==0x80000001,"GLuint bits preserved");
        int old=s.textureBinding2D();check(s.bindTexture(GL_TEXTURE_1D,5)&&s.textureBinding(3,GL_TEXTURE_1D)==5,"1D target has its own binding");
        check(!s.bindTexture(0x8C18,5),"deferred target rejected");error(s,GL_INVALID_ENUM);
        check(s.textureBinding2D()==old,"invalid target preserves bindings");
        check(s.textureBinding(-1,GL_TEXTURE_2D)==0,"negative unit rejected");error(s,GL_INVALID_VALUE);
        check(s.textureBinding(s.samplers().unitCount(),GL_TEXTURE_2D)==0,"unit upper bound");error(s,GL_INVALID_VALUE);
        check(s.textureBinding(0,GL_TEXTURE_CUBE_MAP_POSITIVE_X)==0,"face is not binding target");error(s,GL_INVALID_ENUM);
        s.activeTexture(GL_TEXTURE0);s.bindTexture(GL_TEXTURE_2D_ARRAY,777);
        s.activeTexture(GL_TEXTURE0+31);s.bindTexture(GL_TEXTURE_3D,777);
        s.deleteTextureBindings(777);
        check(s.textureBinding(0,GL_TEXTURE_2D_ARRAY)==0&&s.textureBinding(31,GL_TEXTURE_3D)==0,"delete unbinds all units and targets");
        check(s.textureBinding(3,GL_TEXTURE_2D)==919,"delete leaves other names");
        int[] pixel={GL_PACK_IMAGE_HEIGHT,GL_UNPACK_IMAGE_HEIGHT,GL_PACK_SKIP_IMAGES,GL_UNPACK_SKIP_IMAGES};
        for(int i=0;i<pixel.length;i++){
            s.pixelStore(pixel[i],7+i);check(s.getInteger(pixel[i])==7+i,"3D pixel state query");
            s.pixelStore(pixel[i],-1);error(s,GL_INVALID_VALUE);
            check(s.getInteger(pixel[i])==7+i,"invalid layout preserves state");
        }
        check(s.packImageHeight()==7&&s.unpackImageHeight()==8&&s.packSkipImages()==9&&s.unpackSkipImages()==10,"3D layout getters");
        check(!s.cubeMapSeamless()&&!s.isEnabled(GL_TEXTURE_CUBE_MAP_SEAMLESS),"cube seamless default false");
        check(s.enable(GL_TEXTURE_CUBE_MAP_SEAMLESS)&&s.cubeMapSeamless()&&s.getInteger(GL_TEXTURE_CUBE_MAP_SEAMLESS)==1,"seamless state enabled and queried");
        check(s.disable(GL_TEXTURE_CUBE_MAP_SEAMLESS)&&!s.cubeMapSeamless(),"seamless disabled");
        var other=new GlCompatState();
        check(other.textureBinding(3,GL_TEXTURE_2D)==0&&other.unpackImageHeight()==0,"independent context state");
        s.reset();
        for(int unit:new int[]{0,3,47})for(int target:targets)check(s.textureBinding(unit,target)==0,"reset clears all target bindings");
        check(s.packImageHeight()==0&&s.unpackImageHeight()==0&&s.packSkipImages()==0&&s.unpackSkipImages()==0,"reset clears 3D pixel state");
        check(s.activeTexture()==GL_TEXTURE0,"reset active unit");error(s,GL_NO_ERROR);
        System.out.println("PASS real texture target state assertions="+assertions);
    }
}
