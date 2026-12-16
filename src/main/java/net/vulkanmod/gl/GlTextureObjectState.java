package net.vulkanmod.gl;

import net.vulkanmod.integration.opengl.GlSamplerParameters;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/** Host-side texture object description. GPU allocation is deliberately separate from GL validation. */
public final class GlTextureObjectState {
    public static final int TEXTURE_1D=0x0DE0, TEXTURE_2D=0x0DE1, TEXTURE_3D=0x806F, TEXTURE_CUBE_MAP=0x8513,
            TEXTURE_2D_ARRAY=0x8C1A, TEXTURE_BUFFER=0x8C2A, POSITIVE_X=0x8515, NEGATIVE_Z=0x851A;
    private final IntConsumer errors;
    private final Map<Long,Level> levels=new HashMap<>();
    private int target,baseLevel,maxLevel=1000;
    private final int[] swizzle={0x1903,0x1904,0x1905,0x1906};
    private GlSamplerParameters sampler=GlSamplerParameters.defaults();
    public record Level(int width,int height,int depth,int internalFormat,boolean compressed,int byteSize) {}
    public GlTextureObjectState(IntConsumer errors){this.errors=errors;}
    /** Image targets only, i.e. targets with levels, parameters and a Vulkan image. */
    public static boolean supportedTarget(int t){return t==TEXTURE_1D||t==TEXTURE_2D||t==TEXTURE_3D||t==TEXTURE_CUBE_MAP||t==TEXTURE_2D_ARRAY;}
    /** Image-specification targets of the 1D, 2D (incl. cube faces) and 3D (incl. 2D array) entry points. */
    public static boolean imageTarget(int t,int dims){
        return switch(dims){case 1->t==TEXTURE_1D;case 2->t==TEXTURE_2D||cubeFace(t);case 3->t==TEXTURE_3D||t==TEXTURE_2D_ARRAY;default->false;};
    }
    /** Every target BindTexture accepts: image targets plus buffer textures, which own no image. */
    public static boolean multisample(int t) { return t == 0x9100 || t == 0x9102; }
    public static boolean bindableTarget(int t){return supportedTarget(t)||multisample(t)||t==TEXTURE_BUFFER;}
    public static boolean cubeFace(int t){return t>=POSITIVE_X&&t<=NEGATIVE_Z;}
    public static int bindingTarget(int t){return cubeFace(t)?TEXTURE_CUBE_MAP:t;}
    private static void changed(){net.vulkanmod.integration.opengl.GlDrawStateVersion.resourceChanged();}
    public boolean bind(int t){
        if(!bindableTarget(t)){errors.accept(0x500);return false;}
        if(target!=0&&target!=t){errors.accept(0x502);return false;}
        if(target!=t){target=t;changed();}return true;
    }
    public int target(){return target;}
    public boolean created(){return target!=0;}
    public GlSamplerParameters sampler(){return sampler;}
    public void sampler(GlSamplerParameters value){var replacement=java.util.Objects.requireNonNull(value);if(!sampler.equals(replacement)){sampler=replacement;changed();}}
    public int baseLevel(){return baseLevel;}
    public int maxLevel(){return maxLevel;}
    public int[] swizzle(){return swizzle.clone();}
    public boolean hasIdentitySwizzle() {
        return swizzle[0] == 0x1903 && swizzle[1] == 0x1904 && swizzle[2] == 0x1905 && swizzle[3] == 0x1906;
    }
    public static int face(int t){return cubeFace(t)?t-POSITIVE_X:0;}
    private static long key(int t,int level){return ((long)level<<3)|face(t);}
    public Level level(int t,int level){return levels.get(key(t,level));}
    public boolean validateImage(int t,int level,int width,int height,int depth,int border,boolean threeDimensional){
        return validateImage(t,level,width,height,depth,border,threeDimensional?3:2);
    }
    /** {@code dims}: 1, 2 or 3 for the TexImage1D/2D/3D family the call came from. */
    public boolean validateImage(int t,int level,int width,int height,int depth,int border,int dims){
        if(!imageTarget(t,dims)||bindingTarget(t)!=target){errors.accept(0x500);return false;}
        if(level<0||level>30||width<0||height<0||depth<0||border!=0||cubeFace(t)&&width!=height
                ||dims==1&&(height!=1||depth!=1)){errors.accept(0x501);return false;}
        return true;
    }
    public void define(int t,int level,Level description){
        levels.put(key(t,level),description);
        net.vulkanmod.integration.opengl.GlDrawStateVersion.attachmentStorageChanged();
    }
    public boolean subImage(int t,int level,int x,int y,int z,int width,int height,int depth){
        if(bindingTarget(t)!=target||!supportedTarget(t)&&!cubeFace(t)){errors.accept(0x500);return false;}
        Level image=level(t,level);
        if(level<0||level>30){errors.accept(0x501);return false;}
        if(image==null){errors.accept(0x502);return false;}
        if(!range(x,width,image.width)||!range(y,height,image.height)||!range(z,depth,image.depth)){errors.accept(0x501);return false;}
        return true;
    }
    private static boolean range(int offset,int size,int limit){return offset>=0&&size>=0&&offset<=limit&&size<=limit-offset;}
    public boolean cubeComplete(int level){
        if(target!=TEXTURE_CUBE_MAP)return false;
        Level first=level(POSITIVE_X,level);if(first==null||first.width==0||first.width!=first.height)return false;
        for(int f=1;f<6;f++)if(!first.equals(level(POSITIVE_X+f,level)))return false;
        return true;
    }
    public boolean parameter(int pname,float value){
        if(pname==0x813C||pname==0x813D){
            if(!Float.isFinite(value)||value<0||value>Integer.MAX_VALUE){errors.accept(0x501);return false;}
            if(pname==0x813C)baseLevel=(int)value;else maxLevel=(int)value;changed();return true;
        }
        if(pname>=0x8E42&&pname<=0x8E45){
            int e=(int)value;if(value!=e||!validSwizzle(e)){errors.accept(0x500);return false;}swizzle[pname-0x8E42]=e;changed();return true;
        }
        if(!GlSamplerParameters.accepts(pname)||pname==GlSamplerParameters.BORDER_COLOR){errors.accept(0x500);return false;}
        if(!GlSamplerParameters.isReal(pname)&&(value!=(int)value||!GlSamplerParameters.validEnum(pname,(int)value))){errors.accept(0x500);return false;}
        sampler(sampler.withScalar(pname,value));return true;
    }
    public boolean parameterInts(int pname,int[] values,int integerKind){
        int count=pname==0x8E46||pname==GlSamplerParameters.BORDER_COLOR?4:1;
        if(values==null||values.length<count){errors.accept(0x501);return false;}
        if(pname==0x8E46){
            for(int i=0;i<4;i++)if(!validSwizzle(values[i])){errors.accept(0x500);return false;}
            System.arraycopy(values,0,swizzle,0,4);changed();return true;
        }
        if(pname==GlSamplerParameters.BORDER_COLOR){
            int[] bits=new int[4];for(int i=0;i<4;i++)bits[i]=integerKind==0?Float.floatToRawIntBits(GlSamplerParameters.normalizedSigned(values[i])):values[i];
            sampler(sampler.withBorder(integerKind==0?GlSamplerParameters.BorderKind.FLOAT:integerKind==1?GlSamplerParameters.BorderKind.SIGNED_INTEGER:GlSamplerParameters.BorderKind.UNSIGNED_INTEGER,bits));return true;
        }
        return parameter(pname,integerKind==2&&GlSamplerParameters.isReal(pname)?(float)Integer.toUnsignedLong(values[0]):values[0]);
    }
    public boolean parameterFloats(int pname,float[] values){
        int count=pname==0x8E46||pname==GlSamplerParameters.BORDER_COLOR?4:1;
        if(values==null||values.length<count){errors.accept(0x501);return false;}
        if(pname==GlSamplerParameters.BORDER_COLOR){int[] bits=new int[4];for(int i=0;i<4;i++)bits[i]=Float.floatToRawIntBits(values[i]);sampler(sampler.withBorder(GlSamplerParameters.BorderKind.FLOAT,bits));return true;}
        if(pname==0x8E46){int[] ints=new int[4];for(int i=0;i<4;i++){ints[i]=(int)values[i];if(values[i]!=ints[i]){errors.accept(0x500);return false;}}return parameterInts(pname,ints,0);}
        return parameter(pname,values[0]);
    }
    public double[] parameter(int pname){
        if(pname==0x813C)return new double[]{baseLevel};if(pname==0x813D)return new double[]{maxLevel};
        if(pname>=0x8E42&&pname<=0x8E45)return new double[]{swizzle[pname-0x8E42]};
        if(pname==0x8E46)return new double[]{swizzle[0],swizzle[1],swizzle[2],swizzle[3]};
        if(!GlSamplerParameters.accepts(pname)){errors.accept(0x500);return null;}
        if(pname==GlSamplerParameters.BORDER_COLOR)return new double[]{sampler.borderFloat(0),sampler.borderFloat(1),sampler.borderFloat(2),sampler.borderFloat(3)};
        return new double[]{sampler.scalar(pname)};
    }
    private static boolean validSwizzle(int v){return v==0||v==1||v>=0x1903&&v<=0x1906;}
    /** Last source byte required, including skips. No multiplication can silently overflow. */
    public static long unpackBytes(int width,int height,int depth,int bytesPerPixel,int alignment,int rowLength,int imageHeight,int skipPixels,int skipRows,int skipImages){
        if(width<0||height<0||depth<0||bytesPerPixel<=0||rowLength<0||imageHeight<0||skipPixels<0||skipRows<0||skipImages<0||(alignment!=1&&alignment!=2&&alignment!=4&&alignment!=8))throw new IllegalArgumentException("invalid pixel layout");
        if(width==0||height==0||depth==0)return 0;
        long row=Math.multiplyExact((long)(rowLength==0?width:rowLength),bytesPerPixel);
        row=Math.addExact(row,alignment-1)/alignment*alignment;
        long image=Math.multiplyExact(row,(long)(imageHeight==0?height:imageHeight));
        long skip=Math.addExact(Math.multiplyExact((long)skipImages,image),Math.addExact(Math.multiplyExact((long)skipRows,row),Math.multiplyExact((long)skipPixels,bytesPerPixel)));
        return Math.addExact(skip,Math.addExact(Math.multiplyExact((long)depth-1,image),Math.addExact(Math.multiplyExact((long)height-1,row),Math.multiplyExact((long)width,bytesPerPixel))));
    }
}
