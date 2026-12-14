package test.glredirect;

import net.vulkanmod.gl.GlTextureObjectState;
import java.util.ArrayList;
import static net.vulkanmod.gl.GlTextureObjectState.*;

/** Real host texture semantics, no GL or Vulkan device. */
public final class TextureObjectSemanticRegressionTest {
    private static int assertions;
    private static void check(boolean value){assertions++;if(!value)throw new AssertionError("texture assertion "+assertions);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var errors=new ArrayList<Integer>();var texture=new GlTextureObjectState(errors::add);
        check(!texture.created());check(texture.target()==0);check(texture.bind(TEXTURE_CUBE_MAP));check(texture.created());
        check(texture.target()==TEXTURE_CUBE_MAP);check(!texture.bind(TEXTURE_2D));check(errors.remove(0)==0x502);
        check(!texture.bind(0x0DE0));check(errors.remove(0)==0x502);check(texture.target()==TEXTURE_CUBE_MAP);
        check(!texture.bind(0x8C18));check(errors.remove(0)==0x500);check(texture.target()==TEXTURE_CUBE_MAP);
        var line=new GlTextureObjectState(errors::add);check(line.bind(0x0DE0));
        check(line.validateImage(0x0DE0,0,8,1,1,0,1));check(errors.isEmpty());
        check(!line.validateImage(0x0DE0,0,8,2,1,0,1));check(errors.remove(0)==0x501);
        check(!line.validateImage(0x0DE0,0,8,1,1,0,false));check(errors.remove(0)==0x500);
        check(!line.validateImage(TEXTURE_2D,0,8,1,1,0,1));check(errors.remove(0)==0x500);
        check(!texture.validateImage(TEXTURE_CUBE_MAP,0,4,4,1,0,false));check(errors.remove(0)==0x500);
        check(!texture.validateImage(POSITIVE_X,0,4,3,1,0,false));check(errors.remove(0)==0x501);
        check(!texture.validateImage(POSITIVE_X,-1,4,4,1,0,false));check(errors.remove(0)==0x501);
        check(!texture.validateImage(POSITIVE_X,0,4,4,1,1,false));check(errors.remove(0)==0x501);
        check(!texture.cubeComplete(0));
        for(int face=POSITIVE_X;face<=NEGATIVE_Z;face++){
            check(texture.validateImage(face,0,4,4,1,0,false));
            texture.define(face,0,new GlTextureObjectState.Level(4,4,1,0x8058,false,0));
            check(texture.cubeComplete(0)==(face==NEGATIVE_Z));
        }
        check(texture.subImage(POSITIVE_X,0,0,0,0,4,4,1));
        check(!texture.subImage(POSITIVE_X,0,Integer.MAX_VALUE,0,0,2,1,1));check(errors.remove(0)==0x501);
        check(!texture.subImage(POSITIVE_X,1,0,0,0,1,1,1));check(errors.remove(0)==0x502);
        var array=new GlTextureObjectState(errors::add);check(array.bind(TEXTURE_2D_ARRAY));
        check(array.validateImage(TEXTURE_2D_ARRAY,1,4,8,12,0,true));
        array.define(TEXTURE_2D_ARRAY,1,new GlTextureObjectState.Level(4,8,12,0x8058,false,0));
        check(array.subImage(TEXTURE_2D_ARRAY,1,0,0,11,4,8,1));
        check(!array.subImage(TEXTURE_2D_ARRAY,1,0,0,11,4,8,2));check(errors.remove(0)==0x501);
        check(array.parameter(0x8072,0x8370));check(array.sampler().wrapR()==0x8370);
        check(array.parameter(0x813A,-2.75f));check(array.sampler().minLod()==-2.75f);
        check(array.parameter(0x813C,2));check(array.baseLevel()==2);check(array.parameter(0x813D,5));check(array.maxLevel()==5);
        check(!array.parameter(0x813C,-1));check(errors.remove(0)==0x501);check(array.baseLevel()==2);
        check(!array.parameter(0x2801,0x2600+0.25f));check(errors.remove(0)==0x500);check(array.sampler().minFilter()==0x2702);
        check(array.parameterInts(0x8E46,new int[]{0x1903,0x1904,0x1905,0x1906,0xDEADBEEF},0));
        check(array.swizzle()[0]==0x1903);
        check(array.parameterInts(0x8E46,new int[]{0x1906,0x1905,0,1},0));
        check(array.swizzle()[0]==0x1906);int[] escaped=array.swizzle();escaped[0]=0;check(array.swizzle()[0]==0x1906);
        check(!array.parameterInts(0x8E46,new int[]{0x1903,0x1904,0x1905,22},0));check(errors.remove(0)==0x500);check(array.swizzle()[0]==0x1906);
        check(array.parameterFloats(0x1004,new float[]{0.1f,-2,3,4}));check(array.sampler().borderFloat(0)==0.1f);
        check(array.parameterInts(0x1004,new int[]{-1,0,1,0x80000000},2));check(array.sampler().borderInteger(3)==0x80000000);
        check(array.parameter(0x8E46).length==4);check(array.parameter(0xDEAD)==null);check(errors.remove(0)==0x500);
        check(GlTextureObjectState.unpackBytes(3,2,2,4,8,4,3,1,1,2)==16L*3*2+16+4+16L*3+16+12);
        check(GlTextureObjectState.unpackBytes(0,2,2,4,4,0,0,0,0,0)==0);
        boolean overflow=false;try{GlTextureObjectState.unpackBytes(Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE,16,8,0,0,0,0,0);}catch(ArithmeticException e){overflow=true;}check(overflow);
        boolean invalid=false;try{GlTextureObjectState.unpackBytes(1,1,1,4,3,0,0,0,0,0);}catch(IllegalArgumentException e){invalid=true;}check(invalid);
        check(errors.isEmpty());
        System.out.println("PASS texture object semantics assertions="+assertions);
    }
}
