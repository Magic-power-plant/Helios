package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.gl.VkGlBuffer;
import net.vulkanmod.gl.VkGlVertexArray;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import java.nio.*;
import static org.lwjgl.vulkan.VK10.*;

/** Runs production runtime, packer, stores and actual shaderc; only GPU/MC boundaries are stubs. */
public final class GlNativeDrawRuntimeTest {
    private static int assertions;
    private static final int ARRAY=0x8892,ELEMENT=0x8893,STATIC=0x88E4;
    private static final Renderer.Drawer DRAWER=Renderer.DRAWER;
    private static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
    private static void arrays(int first,int count,int instances){GlProgramRuntime.drawNative(0,first,count,false,0,0,instances,0);}
    private static void elements(int count,long offset,int instances,int base){GlProgramRuntime.drawNative(4,0,count,true,0x1401,offset,instances,base);}
    private static void error(int expected,String message){int actual=VRenderSystem.getCompatState().errors().getAndClear();check(actual==expected,message+" expected="+expected+" actual="+actual);}
    private static void rejected(String label,Runnable action,int expected){
        VRenderSystem.getCompatState().errors().clear();
        int nativeBefore=DRAWER.nativeCalls,mcBefore=DRAWER.mcCalls,prepares=GlProgramPipelines.nativePrepares;
        action.run();
        check(DRAWER.nativeCalls==nativeBefore,label+": no native backend submission");
        check(DRAWER.mcCalls==mcBefore,label+": no MC fallback");
        check(GlProgramPipelines.nativePrepares==prepares,label+": no premature pipeline preparation");
        error(expected,label);
    }
    private static int shader(int type,String source){
        int shader=GlProgramRuntime.glCreateShader(type);
        // Real public runtime pointer ingress, not reflection into or a replacement for the store.
        try(MemoryStack stack=MemoryStack.stackPush()){
            ByteBuffer text=stack.UTF8(source,false);
            var strings=stack.pointers(MemoryUtil.memAddress(text));
            IntBuffer lengths=stack.ints(text.remaining());
            GlProgramRuntime.nglShaderSource(shader,1,MemoryUtil.memAddress(strings),MemoryUtil.memAddress(lengths));
        }
        GlProgramRuntime.glCompileShader(shader);
        check(GlProgramRuntime.glGetShaderi(shader,0x8B81)==1,GlProgramRuntime.glGetShaderInfoLog(shader,65536));
        return shader;
    }
    private static int program(String declarations,String position){
        int vertex=shader(0x8B31,"#version 450\n"+declarations+"\nvoid main(){gl_Position="+position+";}\n");
        int fragment=shader(0x8B30,"#version 450\nout vec4 color;\nvoid main(){color=vec4(1);}\n");
        int program=GlProgramRuntime.glCreateProgram();
        GlProgramRuntime.glAttachShader(program,vertex);GlProgramRuntime.glAttachShader(program,fragment);
        GlProgramRuntime.glLinkProgram(program);
        check(GlProgramRuntime.glGetProgrami(program,0x8B82)==1,GlProgramRuntime.glGetProgramInfoLog(program,65536));
        return program;
    }
    private static int buffer(int target,float[] values){
        int name=VkGlBuffer.glGenBuffers();VkGlBuffer.glBindBuffer(target,name);VkGlBuffer.glBufferData(target,values,STATIC);return name;
    }
    private static int indices(){
        int name=VkGlBuffer.glGenBuffers();VkGlBuffer.glBindBuffer(ELEMENT,name);
        try(MemoryStack stack=MemoryStack.stackPush()){
            ByteBuffer bytes=stack.bytes((byte)2,(byte)0,(byte)1);VkGlBuffer.glBufferData(ELEMENT,bytes,STATIC);
        }
        return name;
    }
    private static void pointer(){VkGlVertexArray.pointer(0,3,0x1406,false,false,0,0);VkGlVertexArray.enable(0,true);}
    private static void backendRejection(){
        int calls=DRAWER.nativeCalls,mc=DRAWER.mcCalls,prepares=GlProgramPipelines.nativePrepares;
        VRenderSystem.topology=999;
        GlProgramPipelines.rejectNative=true;arrays(0,3,1);GlProgramPipelines.rejectNative=false;
        check(GlProgramPipelines.nativePrepares==prepares+1,"pipeline null path reaches native pipeline boundary");
        check(DRAWER.nativeCalls==calls,"pipeline null suppresses submission");
        check(DRAWER.mcCalls==mc&&VRenderSystem.topology==999,"pipeline null never falls back to MC and restores topology");
        error(0x502,"pipeline rejection retains backend-owned error policy");
        GlProgramPipelines.failNative=true;arrays(0,3,1);GlProgramPipelines.failNative=false;
        check(DRAWER.nativeCalls==calls&&DRAWER.mcCalls==mc&&VRenderSystem.topology==999,"pipeline exception has no submission or MC fallback and restores topology");
        error(0x502,"pipeline exception translated to INVALID_OPERATION");
        long successful=GlProgramRuntime.statistics().get("vkDraws");
        DRAWER.fail=true;arrays(0,3,1);DRAWER.fail=false;
        check(DRAWER.nativeCalls==calls+1&&DRAWER.mcCalls==mc,"backend exception attempted native only");
        check(GlProgramRuntime.statistics().get("vkDraws")==successful,"backend failure not counted as successful draw");
        error(0x502,"backend exception translated to INVALID_OPERATION");
    }
    private static void vertexConstants() {
        var current=VRenderSystem.getCompatState().vertexAttributes();current.reset();
        int vao=VkGlVertexArray.gen();VkGlVertexArray.bind(vao);
        int floating=program("layout(location=3) in vec4 constantValue;","constantValue");GlProgramRuntime.glUseProgram(floating);
        current.set(3,2.25,-7.5,0.125,1);int before=DRAWER.nativeCalls;arrays(0,2,1);
        check(DRAWER.nativeCalls==before+1,"current float reaches native draw runtime");
        check(DRAWER.vertices.remaining()==32&&DRAWER.vertices.getFloat(0)==2.25f&&DRAWER.vertices.getFloat(4)==-7.5f&&DRAWER.vertices.getFloat(24)==0.125f,"real constant bytes reach Drawer");
        check(GlProgramPipelines.lastLayout.attributes().get(0).format()==VK_FORMAT_R32G32B32A32_SFLOAT,"real float program constant layout");
        check(!VkGlVertexArray.current().attribute(3).enabled&&VkGlVertexArray.current().attribute(3).buffer==null,"constant draw leaves VAO disabled and bufferless");
        int unsigned=program("layout(location=3) in uvec4 constantValue;","vec4(constantValue)");GlProgramRuntime.glUseProgram(unsigned);
        current.setInteger(3,true,0xffffffff,0x80000000,7);arrays(0,1,1);
        check(DRAWER.vertices.getInt(0)==-1&&DRAWER.vertices.getInt(4)==Integer.MIN_VALUE&&DRAWER.vertices.getInt(8)==7&&DRAWER.vertices.getInt(12)==1,"real uint program preserves high bits and default w");
        check(GlProgramPipelines.lastLayout.attributes().get(0).format()==VK_FORMAT_R32G32B32A32_UINT,"shaderc uvec input selects UINT Vulkan format");
        int other=VkGlVertexArray.gen();VkGlVertexArray.bind(other);VkGlVertexArray.delete(vao);arrays(0,1,1);
        check(DRAWER.vertices.getInt(0)==-1,"current constant survives real runtime VAO deletion");
        int signed=program("layout(location=3) in ivec4 constantValue;","vec4(constantValue)");GlProgramRuntime.glUseProgram(signed);current.setInteger(3,false,-19,23);arrays(0,1,1);
        check(DRAWER.vertices.getInt(0)==-19&&DRAWER.vertices.getInt(4)==23&&DRAWER.vertices.getInt(8)==0&&DRAWER.vertices.getInt(12)==1,"real signed program defaults and bytes");
        check(GlProgramPipelines.lastLayout.attributes().get(0).format()==VK_FORMAT_R32G32B32A32_SINT,"shaderc ivec input selects SINT Vulkan format");
        current.reset();GlProgramRuntime.glUseProgram(0);VkGlVertexArray.delete(other);
        error(0,"current constants runtime cleanup");
    }
    private static void fragmentDeviceLimits(){
        int runtimeProgram=GlProgramRuntime.glCreateProgram();
        GlProgramRuntime.glBindFragDataLocation(runtimeProgram,7,"color");error(0,"runtime color below context limit accepted");
        GlProgramRuntime.glBindFragDataLocation(runtimeProgram,8,"color");error(0x501,"runtime color at context limit rejected");
        GlProgramRuntime.glBindFragDataLocation(runtimeProgram,-1,"color");error(0x501,"runtime unsigned negative color rejected");
        GlProgramRuntime.glDeleteProgram(runtimeProgram);
        try(var store=new net.vulkanmod.integration.opengl.shader.GlShaderProgramStore()) {
            int vertex=store.createShader(0x8B31);
            store.shaderSource(vertex,"#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}");store.compileShader(vertex);
            check(store.getShaderi(vertex,0x8B81)==1,store.getShaderInfoLog(vertex,65536));
            String[] sources={
                "layout(location=7) out vec4 last;void main(){last=vec4(1);}",
                "layout(location=3) out vec4 colors[2];void main(){colors[0]=vec4(1);colors[1]=vec4(2);}",
                "layout(location=2) out vec4 colors[2];void main(){colors[0]=vec4(1);colors[1]=vec4(2);}",
                "void main(){}"
            };
            for(int i=0;i<sources.length;i++) {
                int fragment=store.createShader(0x8B30);store.shaderSource(fragment,"#version 330 core\n"+sources[i]);store.compileShader(fragment);
                check(store.getShaderi(fragment,0x8B81)==1,store.getShaderInfoLog(fragment,65536));
                int program=store.createProgram();store.attachShader(program,vertex);store.attachShader(program,fragment);store.linkProgram(program);
                check(store.getProgrami(program,0x8B82)==1,store.getProgramInfoLog(program,65536));store.useProgram(program);
                var executable=store.currentExecutable();
                check(net.vulkanmod.integration.opengl.shader.GlFragmentOutputLimits.validateOutputLimit(executable,8),"pure GL link model retains eight output slots");
                check(net.vulkanmod.integration.opengl.shader.GlFragmentOutputLimits.validateOutputLimit(executable,4)==(i>=2),
                        "device4 validates actual occupied locations, case "+i);
                if(i==0)check(executable.fragmentOutputs().size()==1&&executable.fragmentOutputs().get(0).location()==7,"single high output not mistaken for count one");
                if(i==1)check(executable.fragmentOutputs().get(0).count()==2&&executable.fragmentOutputs().get(0).location()==3,"real SPIRV output array spans device limit");
                check(!net.vulkanmod.integration.opengl.shader.GlFragmentOutputLimits.validateOutputLimit(executable,-1),"invalid device limit rejected");
            }
            check(!net.vulkanmod.integration.opengl.shader.GlFragmentOutputLimits.validateOutputLimit(null,8),"missing executable rejected");
        }
    }
    private static void objectLifecycleWrappers(){
        check(!GlProgramRuntime.glIsShader(0)&&!GlProgramRuntime.glIsProgram(0),"runtime is zero returns false");error(0,"is zero does not record error");
        int shader=GlProgramRuntime.glCreateShader(0x8B31),program=GlProgramRuntime.glCreateProgram(),other=GlProgramRuntime.glCreateProgram();
        check(GlProgramRuntime.glIsShader(shader)&&GlProgramRuntime.glIsProgram(program),"runtime real object identification");
        check(!GlProgramRuntime.glIsProgram(shader)&&!GlProgramRuntime.glIsShader(program),"runtime wrong type false");error(0,"wrong type is query is not error");
        check(!GlProgramRuntime.glIsShader(Integer.MAX_VALUE)&&!GlProgramRuntime.glIsProgram(Integer.MAX_VALUE),"runtime unknown is false");error(0,"unknown is query is not error");
        GlProgramRuntime.glDetachShader(Integer.MAX_VALUE,shader);error(0x501,"runtime unknown program error recorded");
        GlProgramRuntime.glDetachShader(program,Integer.MAX_VALUE);error(0x501,"runtime unknown shader error recorded");
        GlProgramRuntime.glDetachShader(shader,shader);error(0x502,"runtime wrong program type caught");
        GlProgramRuntime.glDetachShader(program,other);error(0x502,"runtime wrong shader type caught");
        GlProgramRuntime.glDetachShader(program,shader);error(0x502,"runtime unattached shader caught");
        GlProgramRuntime.glAttachShader(program,shader);GlProgramRuntime.glAttachShader(other,shader);GlProgramRuntime.glDeleteShader(shader);
        check(GlProgramRuntime.glIsShader(shader),"runtime pending-delete shader remains object");
        GlProgramRuntime.glDetachShader(program,shader);error(0,"runtime detach first shared reference");
        check(GlProgramRuntime.glIsShader(shader),"runtime shared reference survives first detach");
        GlProgramRuntime.glDetachShader(other,shader);error(0,"runtime detach final shared reference");
        check(!GlProgramRuntime.glIsShader(shader),"runtime last detach frees pending-delete shader");
        GlProgramRuntime.glDeleteProgram(program);GlProgramRuntime.glDeleteProgram(other);
        check(!GlProgramRuntime.glIsProgram(program)&&!GlProgramRuntime.glIsProgram(other),"runtime deleted unselected programs false");error(0,"lifecycle wrappers no leaked API exceptions");
    }
    private static void setOriginalSource(int shader,String source){
        byte[] utf8=source.getBytes(java.nio.charset.StandardCharsets.UTF_8);ByteBuffer text=MemoryUtil.memAlloc(utf8.length);
        try(MemoryStack stack=MemoryStack.stackPush()){
            text.put(utf8).flip();
            GlProgramRuntime.nglShaderSource(shader,1,MemoryUtil.memAddress(stack.pointers(MemoryUtil.memAddress(text))),MemoryUtil.memAddress(stack.ints(utf8.length)));
        } finally { MemoryUtil.memFree(text); }
    }
    private static void programQueryOutputs(){
        int shader=GlProgramRuntime.glCreateShader(0x8B31),program=GlProgramRuntime.glCreateProgram(),other=GlProgramRuntime.glCreateProgram();
        check(GlProgramRuntime.glGetShaderSource(shader).equals(""),"runtime empty source distinct from query failure");
        check(GlProgramRuntime.glGetShaderi(shader,0x8B88)==0,"runtime new source length zero");
        int largeShader=GlProgramRuntime.glCreateShader(0x8B30);
        String largeSource="A".repeat(100*1024);setOriginalSource(largeShader,largeSource);
        check(GlProgramRuntime.glGetShaderSource(largeShader,largeSource.length()+1).equals(largeSource),
                "100KiB String source query uses heap native allocation without MemoryStack overflow");
        GlProgramRuntime.glDeleteShader(largeShader);
        String original="A中文😀Z\0B";byte[] utf8=original.getBytes(java.nio.charset.StandardCharsets.UTF_8);setOriginalSource(shader,original);
        check(GlProgramRuntime.glGetShaderSource(shader).equals(original),"runtime original source including embedded NUL");
        ByteBuffer output=ByteBuffer.allocate(40);for(int i=0;i<40;i++)output.put(i,(byte)77);output.position(3).limit(30);
        IntBuffer length=IntBuffer.wrap(new int[]{91,92,93});length.position(1);
        GlProgramRuntime.glGetShaderSource(shader,length,output);
        check(length.get(1)==utf8.length&&length.position()==1&&output.position()==3&&output.limit()==30,"source positions and byte count");
        for(int i=0;i<utf8.length;i++)check(output.get(3+i)==utf8[i],"source exact UTF8 byte "+i);
        check(output.get(3+utf8.length)==0&&output.get(2)==77,"source final NUL and prefix untouched");
        ByteBuffer shortOut=ByteBuffer.allocate(3);int[] arrayLength={99};GlProgramRuntime.glGetShaderSource(shader,arrayLength,shortOut);
        check(arrayLength[0]==2&&shortOut.get(0)==utf8[0]&&shortOut.get(1)==utf8[1]&&shortOut.get(2)==0,"raw GLchar truncation can split UTF8 codepoint");
        ByteBuffer one=ByteBuffer.allocate(1);one.put(0,(byte)55);GlProgramRuntime.glGetShaderSource(shader,(int[])null,one);check(one.get(0)==0,"max one writes terminator only");
        ByteBuffer zero=ByteBuffer.allocate(2);zero.put(0,(byte)44);zero.limit(0);GlProgramRuntime.glGetShaderSource(shader,arrayLength,zero);check(arrayLength[0]==0&&zero.capacity()==2&&zero.duplicate().clear().get(0)==44,"max zero does not write destination and returns length zero");
        ByteBuffer failedOut=ByteBuffer.allocate(5);failedOut.put(0,(byte)66);int[] failedLength={88};
        GlProgramRuntime.glGetShaderSource(program,failedLength,failedOut);error(0x502,"wrong-kind source query");check(failedLength[0]==88&&failedOut.get(0)==66,"object failure preserves every output");
        GlProgramRuntime.nglGetShaderSource(program,4,1,1);error(0x502,"wrong source object checked before invalid pointer");
        GlProgramRuntime.nglGetShaderSource(shader,-1,1,1);error(0x501,"negative source size checked before pointer");
        GlProgramRuntime.glGetShaderSource(shader,IntBuffer.allocate(0),failedOut);error(0x501,"short length preflight");check(failedOut.get(0)==66,"short length prevents first source write");
        IntBuffer readOnlyLength=IntBuffer.wrap(new int[]{72}).asReadOnlyBuffer();GlProgramRuntime.glGetShaderSource(shader,readOnlyLength,failedOut);error(0x501,"readonly length preflight");check(failedOut.get(0)==66,"readonly length prevents source write");
        GlProgramRuntime.glGetShaderSource(shader,failedLength,failedOut.asReadOnlyBuffer());error(0x501,"readonly source preflight");check(failedLength[0]==88,"readonly source prevents length write");
        check(GlProgramRuntime.glGetShaderSource(program)==null,"String checked error returns null");error(0x502,"String wrong-kind error");
        check(GlProgramRuntime.glGetShaderSource(shader,0).isEmpty()&&GlProgramRuntime.glGetShaderSource(shader,1).isEmpty(),"String max zero and one empty");
        try(MemoryStack stack=MemoryStack.stackPush()){
            ByteBuffer nativeText=stack.malloc(40);long ptr=MemoryUtil.memAddress(nativeText);IntBuffer nativeLength=stack.ints(77);
            GlProgramRuntime.nglGetShaderSource(shader,3,MemoryUtil.memAddress(nativeLength),ptr);
            check(nativeLength.get(0)==2&&nativeText.get(0)==utf8[0]&&nativeText.get(1)==utf8[1]&&nativeText.get(2)==0,"raw source exact byte truncation");
            check(GlProgramRuntime.glGetShaderSource(shader,3).equals(MemoryUtil.memUTF8(ptr,2)),"String truncation follows actual LWJGL UTF8 decoder");
            GlProgramRuntime.nglGetShaderSource(shader,0,MemoryUtil.memAddress(nativeLength),1);check(nativeLength.get(0)==0,"zero raw source does not touch address one");
            ByteOrder reverse=ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN?ByteOrder.BIG_ENDIAN:ByteOrder.LITTLE_ENDIAN;
            IntBuffer reversed=stack.malloc(12).order(reverse).asIntBuffer();reversed.position(1).limit(2);long intPtr=MemoryUtil.memAddress(reversed);
            GlProgramRuntime.glGetShaderSource(shader,reversed,ByteBuffer.allocate(4));check(MemoryUtil.memGetInt(intPtr)==3&&reversed.position()==1,"direct reversed length uses native bytes at position");
            GlProgramRuntime.glAttachShader(program,shader);GlProgramRuntime.glAttachShader(other,shader);int second=GlProgramRuntime.glCreateShader(0x8B30);GlProgramRuntime.glAttachShader(program,second);GlProgramRuntime.glDeleteShader(shader);
            int[] count={-1},ids={0,0,0};GlProgramRuntime.glGetAttachedShaders(program,count,ids);
            check(count[0]==2&&ids[0]==shader&&ids[1]==second,"array attached ids include delete-pending shared shader");ids[0]=-5;
            IntBuffer heap=IntBuffer.wrap(new int[]{71,72,73,74});heap.position(1).limit(2);IntBuffer heapCount=IntBuffer.wrap(new int[]{81,82});heapCount.position(1);
            GlProgramRuntime.glGetAttachedShaders(program,heapCount,heap);check(heapCount.get(1)==1&&heap.get(1)==shader&&heap.get(0)==71&&heap.position()==1&&heapCount.position()==1,"heap attached mincapacity with preserved positions");
            GlProgramRuntime.glGetAttachedShaders(program,reversed,reversed.duplicate());check(MemoryUtil.memGetInt(intPtr)==1,"direct count and shaders native bytes (alias output valid)");
            IntBuffer directIds=stack.malloc(16).order(reverse).asIntBuffer();directIds.position(1);long idsPtr=MemoryUtil.memAddress(directIds);
            GlProgramRuntime.glGetAttachedShaders(program,reversed,directIds);check(MemoryUtil.memGetInt(intPtr)==2&&MemoryUtil.memGetInt(idsPtr)==shader&&MemoryUtil.memGetInt(idsPtr+4)==second,"direct reversed attached and count use native byte writes");
            GlProgramRuntime.nglGetAttachedShaders(program,1,MemoryUtil.memAddress(nativeLength),ptr);check(nativeLength.get(0)==1&&MemoryUtil.memGetInt(ptr)==shader,"raw attached maxCount truncates snapshot");
            GlProgramRuntime.nglGetAttachedShaders(program,0,MemoryUtil.memAddress(nativeLength),1);check(nativeLength.get(0)==0,"raw max zero does not access invalid shaders pointer");
            GlProgramRuntime.nglGetAttachedShaders(program,0,0,0);error(0,"raw max zero null outputs allowed");
            GlProgramRuntime.nglGetAttachedShaders(shader,3,1,1);error(0x502,"attached wrong-kind precedes pointer access");
            GlProgramRuntime.nglGetAttachedShaders(program,-1,1,1);error(0x501,"attached negative max precedes pointers");
            GlProgramRuntime.nglGetAttachedShaders(program,1,MemoryUtil.memAddress(nativeLength),0);error(0x501,"attached null nonzero destination");
            check(nativeLength.get(0)==0,"failed raw output preserves count");
            int[] badCount={65},badIds={54};GlProgramRuntime.glGetAttachedShaders(Integer.MAX_VALUE,badCount,badIds);error(0x501,"attached unknown object");check(badCount[0]==65&&badIds[0]==54,"bad object preserves array outputs");
            GlProgramRuntime.glGetAttachedShaders(program,new int[0],badIds);error(0x501,"attached short count preflight");check(badIds[0]==54,"short count prevents shader array write");
            IntBuffer roIds=IntBuffer.wrap(new int[]{67}).asReadOnlyBuffer();GlProgramRuntime.glGetAttachedShaders(program,heapCount,roIds);error(0x501,"attached readonly shaders rejected");check(heapCount.get(1)==1,"readonly shaders preserve count");
            IntBuffer roCount=IntBuffer.wrap(new int[]{68}).asReadOnlyBuffer();GlProgramRuntime.glGetAttachedShaders(program,roCount,heap);error(0x501,"attached readonly count rejected");check(heap.get(1)==shader,"readonly count preserves ids");
            GlProgramRuntime.glGetAttachedShaders(program,count,(int[])null);check(count[0]==0,"typed max zero null shaders allowed");
            GlProgramRuntime.glDetachShader(program,shader);GlProgramRuntime.glGetAttachedShaders(program,count,ids);check(count[0]==1&&ids[0]==second,"detach reflected in next snapshot");
            GlProgramRuntime.glDetachShader(other,shader);check(!GlProgramRuntime.glIsShader(shader),"query snapshot does not retain deleted shader reference");
            GlProgramRuntime.glDeleteShader(second);
        }
        GlProgramRuntime.glDeleteProgram(program);GlProgramRuntime.glDeleteProgram(other);error(0,"source and attachment query tests leave no errors");
    }
    private static void parameterQuery(boolean program,int object,int pname,int expected){
        int scalar=program?GlProgramRuntime.glGetProgrami(object,pname):GlProgramRuntime.glGetShaderi(object,pname);
        check(scalar==expected,"canonical scalar parameter value");
        int[] array={77,78};if(program)GlProgramRuntime.glGetProgramiv(object,pname,array);else GlProgramRuntime.glGetShaderiv(object,pname,array);
        check(array[0]==expected&&array[1]==78,"array parameter matches scalar and canary");
        IntBuffer heap=IntBuffer.wrap(new int[]{55,56,57});heap.position(1).limit(2);
        if(program)GlProgramRuntime.glGetProgramiv(object,pname,heap);else GlProgramRuntime.glGetShaderiv(object,pname,heap);
        check(heap.get(1)==expected&&heap.get(0)==55&&heap.position()==1&&heap.limit()==2,"heap parameter position limit and canary");
        try(MemoryStack stack=MemoryStack.stackPush()){
            IntBuffer raw=stack.ints(88,89,90);long ptr=MemoryUtil.memAddress(raw)+4;
            if(program)GlProgramRuntime.nglGetProgramiv(object,pname,ptr);else GlProgramRuntime.nglGetShaderiv(object,pname,ptr);
            check(raw.get(1)==expected&&raw.get(0)==88&&raw.get(2)==90,"raw parameter matches scalar native memory");
            ByteOrder reverse=ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN?ByteOrder.BIG_ENDIAN:ByteOrder.LITTLE_ENDIAN;
            IntBuffer direct=stack.malloc(12).order(reverse).asIntBuffer();direct.position(1).limit(2);long address=MemoryUtil.memAddress(direct);
            MemoryUtil.memPutInt(address-4,65);MemoryUtil.memPutInt(address+4,67);
            if(program)GlProgramRuntime.glGetProgramiv(object,pname,direct);else GlProgramRuntime.glGetShaderiv(object,pname,direct);
            check(MemoryUtil.memGetInt(address)==expected&&MemoryUtil.memGetInt(address-4)==65&&MemoryUtil.memGetInt(address+4)==67&&direct.position()==1,"direct reversed parameter native bytes and offset");
        }error(0,"supported parameter query no errors including zero values");
    }
    private static void programParameterOutputs(){
        int vertex=shader(0x8B31,"#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}");
        int fragment=shader(0x8B30,"#version 330 core\nout vec4 color;void main(){color=vec4(1);}");
        int p=GlProgramRuntime.glCreateProgram();GlProgramRuntime.glAttachShader(p,vertex);GlProgramRuntime.glAttachShader(p,fragment);GlProgramRuntime.glLinkProgram(p);
        int[] shaderNames={0x8B81,0x8B80,0x8B84,0x8B88,0x8B4F};
        for(int pname:shaderNames)parameterQuery(false,vertex,pname,GlProgramRuntime.glGetShaderi(vertex,pname));
        int[] programNames={0x8B82,0x8B80,0x8B84,0x8B85,0x8B86};
        for(int pname:programNames)parameterQuery(true,p,pname,GlProgramRuntime.glGetProgrami(p,pname));
        int[] destination={101,102};IntBuffer out=IntBuffer.wrap(new int[]{71,72,73});out.position(1);
        for(boolean isProgram:new boolean[]{false,true}){
            int valid=isProgram?p:vertex,wrong=isProgram?vertex:p,known=isProgram?0x8B82:0x8B81;
            if(isProgram)GlProgramRuntime.nglGetProgramiv(wrong,known,1);else GlProgramRuntime.nglGetShaderiv(wrong,known,1);error(0x502,"wrong type checked before address one");
            if(isProgram)GlProgramRuntime.nglGetProgramiv(Integer.MAX_VALUE,0,1);else GlProgramRuntime.nglGetShaderiv(Integer.MAX_VALUE,0,1);error(0x501,"unknown name before invalid pname/pointer");
            if(isProgram)GlProgramRuntime.nglGetProgramiv(valid,0,1);else GlProgramRuntime.nglGetShaderiv(valid,0,1);error(0x500,"invalid pname before address one");
            if(isProgram)GlProgramRuntime.glGetProgramiv(wrong,0,destination);else GlProgramRuntime.glGetShaderiv(wrong,0,destination);error(0x502,"wrong type before invalid pname");check(destination[0]==101&&destination[1]==102,"failed array query preserves all outputs");
            if(isProgram)GlProgramRuntime.glGetProgramiv(valid,0,out);else GlProgramRuntime.glGetShaderiv(valid,0,out);error(0x500,"bad pname typed query");check(out.get(1)==72&&out.position()==1,"bad query preserves NIO output position and contents");
            if(isProgram)GlProgramRuntime.nglGetProgramiv(valid,known,0);else GlProgramRuntime.nglGetShaderiv(valid,known,0);error(0x501,"zero raw destination rejected");
            if(isProgram)GlProgramRuntime.glGetProgramiv(valid,known,(int[])null);else GlProgramRuntime.glGetShaderiv(valid,known,(int[])null);error(0x501,"null array destination rejected");
            if(isProgram)GlProgramRuntime.glGetProgramiv(valid,known,new int[0]);else GlProgramRuntime.glGetShaderiv(valid,known,new int[0]);error(0x501,"short array rejected");
            if(isProgram)GlProgramRuntime.glGetProgramiv(valid,known,(IntBuffer)null);else GlProgramRuntime.glGetShaderiv(valid,known,(IntBuffer)null);error(0x501,"null NIO rejected");
            if(isProgram)GlProgramRuntime.glGetProgramiv(valid,known,IntBuffer.allocate(0));else GlProgramRuntime.glGetShaderiv(valid,known,IntBuffer.allocate(0));error(0x501,"short NIO rejected");
            IntBuffer readonly=out.asReadOnlyBuffer();if(isProgram)GlProgramRuntime.glGetProgramiv(valid,known,readonly);else GlProgramRuntime.glGetShaderiv(valid,known,readonly);error(0x501,"readonly parameter output rejected");check(out.get(1)==72,"readonly failure did not modify backing buffer");
            int neutral=isProgram?GlProgramRuntime.glGetProgrami(wrong,known):GlProgramRuntime.glGetShaderi(wrong,known);check(neutral==0,"scalar error neutral zero");error(0x502,"scalar wrong-kind error recorded not thrown");
        }
        check(GlProgramRuntime.glGetShaderi(0,0)==0,"scalar shader zero name failure neutral");error(0x501,"zero shader name before pname");
        check(GlProgramRuntime.glGetProgrami(0,0)==0,"scalar program zero name failure neutral");error(0x501,"zero program name before pname");
        check(GlProgramRuntime.glGetProgrami(p,0x8B83)==0,"validation initially false until explicit validation");error(0,"validation pname is supported");
        check(GlProgramRuntime.glGetProgrami(p,0)==0,"unknown pname neutral value");error(0x500,"unknown program pname rejected");
        GlProgramRuntime.glDeleteShader(vertex);parameterQuery(false,vertex,0x8B80,1);
        GlProgramRuntime.glUseProgram(p);GlProgramRuntime.glDeleteProgram(p);parameterQuery(true,p,0x8B80,1);GlProgramRuntime.glUseProgram(0);
        check(!GlProgramRuntime.glIsShader(vertex),"parameter queries do not retain delete-marked shader");
        int bad=GlProgramRuntime.glCreateShader(0x8B30);setOriginalSource(bad,"#version 330 core\ninvalid code");GlProgramRuntime.glCompileShader(bad);
        parameterQuery(false,bad,0x8B81,0);int logLength=GlProgramRuntime.glGetShaderi(bad,0x8B84);check(logLength>0,"compile-fail log actual length");parameterQuery(false,bad,0x8B84,logLength);
        int failed=GlProgramRuntime.glCreateProgram();GlProgramRuntime.glAttachShader(failed,bad);GlProgramRuntime.glLinkProgram(failed);
        parameterQuery(true,failed,0x8B82,0);int linkLog=GlProgramRuntime.glGetProgrami(failed,0x8B84);check(linkLog>0,"link-fail log actual length");parameterQuery(true,failed,0x8B84,linkLog);parameterQuery(true,failed,0x8B85,1);
        GlProgramRuntime.glDeleteProgram(failed);GlProgramRuntime.glDeleteShader(bad);GlProgramRuntime.glDeleteShader(fragment);error(0,"parameter suite leaves no errors");
    }
    private static void creationProviderSemantics(){
        check(GlProgramRuntime.glCreateShader(0)==0,"invalid shader stage returns neutral zero");error(0x500,"invalid stage API error");
        check(GlProgramRuntime.glCreateShader(0x8DD9)==0,"geometry remains explicitly unsupported");error(0x500,"unsupported geometry stage limited error");
        int vertex=GlProgramRuntime.glCreateShader(0x8B31),fragment=GlProgramRuntime.glCreateShader(0x8B30),program=GlProgramRuntime.glCreateProgram();
        String original="#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}";setOriginalSource(vertex,original);GlProgramRuntime.glCompileShader(vertex);
        check(GlProgramRuntime.glGetShaderi(vertex,0x8B81)==1,"real creation shader compiled");error(0,"compile success no API error");
        GlProgramRuntime.nglShaderSource(Integer.MAX_VALUE,1,1,1);error(0x501,"source unknown object before metadata pointer");
        GlProgramRuntime.nglShaderSource(program,-1,1,1);error(0x502,"source wrong-kind before negative count/pointers");
        GlProgramRuntime.nglShaderSource(vertex,-1,1,1);error(0x501,"source negative count before pointer");
        GlProgramRuntime.nglShaderSource(vertex,4097,1,1);error(0x502,"source count implementation bound explicit limited refusal");
        GlProgramRuntime.nglShaderSource(vertex,1,0,1);error(0x501,"source null string array checked");
        check(GlProgramRuntime.glGetShaderSource(vertex).equals(original)&&GlProgramRuntime.glGetShaderi(vertex,0x8B81)==1,"failed source calls preserve prior source and compiled state");
        try(MemoryStack stack=MemoryStack.stackPush()){
            var nullString=stack.pointers(0L);var one=stack.ints(1);
            GlProgramRuntime.nglShaderSource(vertex,1,MemoryUtil.memAddress(nullString),MemoryUtil.memAddress(one));error(0x501,"nonempty null string rejected");
            var dummy=stack.pointers(1L);var over=stack.ints(16*1024*1024+1);
            GlProgramRuntime.nglShaderSource(vertex,1,MemoryUtil.memAddress(dummy),MemoryUtil.memAddress(over));error(0x502,"source total byte implementation bound before pointer dereference");
            check(GlProgramRuntime.glGetShaderSource(vertex).equals(original)&&GlProgramRuntime.glGetShaderi(vertex,0x8B81)==1,"pointer/limit failures preserve compiled source");
            ByteBuffer first=stack.UTF8("#version 330 core\n",true),second=stack.UTF8("void main(){gl_Position=vec4(0,0,0,1);}",true);
            var strings=stack.pointers(MemoryUtil.memAddress(first),MemoryUtil.memAddress(second));
            GlProgramRuntime.nglShaderSource(vertex,2,MemoryUtil.memAddress(strings),0);
            check(GlProgramRuntime.glGetShaderSource(vertex).equals(original),"NULL lengths concatenates NUL terminated strings");
            var lengths=stack.ints(-7,-1);GlProgramRuntime.nglShaderSource(vertex,2,MemoryUtil.memAddress(strings),MemoryUtil.memAddress(lengths));
            check(GlProgramRuntime.glGetShaderSource(vertex).equals(original),"negative lengths copy until NUL");
            GlProgramRuntime.nglShaderSource(vertex,1,MemoryUtil.memAddress(nullString),MemoryUtil.memAddress(stack.ints(0)));
            check(GlProgramRuntime.glGetShaderSource(vertex).isEmpty(),"zero explicit length can have null string without dereference");
        }
        GlProgramRuntime.nglShaderSource(vertex,0,1,1);check(GlProgramRuntime.glGetShaderSource(vertex).isEmpty(),"count zero replaces source with empty without pointer reads");error(0,"zero strings no API error");
        setOriginalSource(vertex,original);GlProgramRuntime.glCompileShader(vertex);
        setOriginalSource(fragment,"#version 330 core\nout vec4 color;void main(){color=vec4(1);}");GlProgramRuntime.glCompileShader(fragment);
        GlProgramRuntime.glCompileShader(program);error(0x502,"compile wrong-kind recorded");GlProgramRuntime.glCompileShader(Integer.MAX_VALUE);error(0x501,"compile unknown recorded");
        GlProgramRuntime.glAttachShader(vertex,fragment);error(0x502,"attach wrong program recorded");GlProgramRuntime.glAttachShader(program,program);error(0x502,"attach wrong shader recorded");
        GlProgramRuntime.glAttachShader(Integer.MAX_VALUE,vertex);error(0x501,"attach unknown program recorded");
        GlProgramRuntime.glAttachShader(program,vertex);GlProgramRuntime.glAttachShader(program,fragment);GlProgramRuntime.glAttachShader(program,vertex);error(0x502,"duplicate attach does not throw or add reference");
        check(GlProgramRuntime.getAttachedShadersChecked(program).length==2,"duplicate attach snapshot unchanged");
        GlProgramRuntime.glLinkProgram(vertex);error(0x502,"link wrong-kind recorded");GlProgramRuntime.glLinkProgram(Integer.MAX_VALUE);error(0x501,"link unknown recorded");
        GlProgramRuntime.glLinkProgram(program);check(GlProgramRuntime.glGetProgrami(program,0x8B82)==1,"real runtime link success");error(0,"link success no API error");
        Renderer.available=false;GlProgramRuntime.glUseProgram(program);check(VRenderSystem.getCompatState().program()==program,"headless valid use synchronizes current program without NPE");Renderer.available=true;
        Object sentinel=new Object();Renderer.INSTANCE.restored=sentinel;
        GlProgramRuntime.glUseProgram(vertex);error(0x502,"use wrong-kind recorded");check(VRenderSystem.getCompatState().program()==program&&Renderer.INSTANCE.restored==sentinel,"failed use keeps selected program and renderer cache");
        GlProgramRuntime.glUseProgram(Integer.MAX_VALUE);error(0x501,"use unknown recorded");check(VRenderSystem.getCompatState().program()==program,"unknown use preserves selected program");
        int unlinked=GlProgramRuntime.glCreateProgram();GlProgramRuntime.glUseProgram(unlinked);error(0x502,"use unlinked recorded");check(VRenderSystem.getCompatState().program()==program,"unlinked use preserves old selection");
        setOriginalSource(fragment,"#version 330 core\ninvalid shader");GlProgramRuntime.glCompileShader(fragment);check(GlProgramRuntime.glGetShaderi(fragment,0x8B81)==0&&GlProgramRuntime.glGetShaderi(fragment,0x8B84)>0,"real compile failure updates status and log");error(0,"compile failure is not GL API error");
        GlProgramRuntime.glLinkProgram(program);check(GlProgramRuntime.glGetProgrami(program,0x8B82)==0&&GlProgramRuntime.glGetProgrami(program,0x8B84)>0,"real link failure updates status and log");error(0,"link failure is not API error");
        GlProgramRuntime.glUseProgram(program);error(0x502,"reselect failed-link program rejected");check(VRenderSystem.getCompatState().program()==program,"failed-link use preserves old selected id");
        GlProgramRuntime.glDeleteShader(program);error(0x502,"delete wrong shader kind recorded");GlProgramRuntime.glDeleteProgram(vertex);error(0x502,"delete wrong program kind recorded");
        GlProgramRuntime.glDeleteShader(Integer.MAX_VALUE);error(0x501,"delete unknown shader recorded");GlProgramRuntime.glDeleteProgram(Integer.MAX_VALUE);error(0x501,"delete unknown program recorded");
        GlProgramRuntime.glDeleteShader(0);GlProgramRuntime.glDeleteProgram(0);error(0,"zero delete no-op");
        GlProgramRuntime.glDeleteShader(vertex);GlProgramRuntime.glDeleteShader(fragment);GlProgramRuntime.glDeleteProgram(program);check(GlProgramRuntime.glIsProgram(program),"selected deleted program retains lifecycle");GlProgramRuntime.glUseProgram(0);
        check(!GlProgramRuntime.glIsProgram(program)&&!GlProgramRuntime.glIsShader(vertex)&&!GlProgramRuntime.glIsShader(fragment),"use zero releases creation-chain resources");GlProgramRuntime.glDeleteProgram(unlinked);
        VRenderSystem.getCompatState().errors().record(0x500);GlProgramRuntime.glCreateProgram();error(0x500,"successful creation does not swallow preexisting GL error");
    }
    private static net.vulkanmod.integration.opengl.shader.GlShaderProgramStore runtimeStoreForTest(){
        try{var field=GlProgramRuntime.class.getDeclaredField("store");field.setAccessible(true);return (net.vulkanmod.integration.opengl.shader.GlShaderProgramStore)field.get(null);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private static void matrixArray(int dimension,int location,boolean transpose,float[] data){
        switch(dimension){case 2->GlProgramRuntime.glUniformMatrix2fv(location,transpose,data);case 3->GlProgramRuntime.glUniformMatrix3fv(location,transpose,data);default->GlProgramRuntime.glUniformMatrix4fv(location,transpose,data);}
    }
    private static void matrixBuffer(int dimension,int location,boolean transpose,FloatBuffer data){
        switch(dimension){case 2->GlProgramRuntime.glUniformMatrix2fv(location,transpose,data);case 3->GlProgramRuntime.glUniformMatrix3fv(location,transpose,data);default->GlProgramRuntime.glUniformMatrix4fv(location,transpose,data);}
    }
    private static void matrixPointer(int dimension,int location,int count,boolean transpose,long pointer){
        switch(dimension){case 2->GlProgramRuntime.nglUniformMatrix2fv(location,count,transpose,pointer);case 3->GlProgramRuntime.nglUniformMatrix3fv(location,count,transpose,pointer);default->GlProgramRuntime.nglUniformMatrix4fv(location,count,transpose,pointer);}
    }
    private static byte[] currentUniformBytes(){var data=runtimeStoreForTest().currentExecutable().uniformData();byte[] bytes=new byte[data.remaining()];data.get(bytes);return bytes;}
    private static void matrixData(int dimension,int element,float[] values,boolean transpose,String label){
        ByteBuffer bytes=runtimeStoreForTest().currentExecutable().uniformData();int base=element*dimension*16;
        for(int c=0;c<dimension;c++)for(int r=0;r<4;r++){
            float expected=r<dimension?values[transpose?r*dimension+c:c*dimension+r]:0;
            check(Float.floatToRawIntBits(bytes.getFloat(base+c*16+r*4))==Float.floatToRawIntBits(expected),label+" element/col/row "+element+"/"+c+"/"+r);
        }
    }
    private static void squareMatrixWrappers(){
        for(int dimension=2;dimension<=4;dimension++){
            String expression="M[0]*vec"+dimension+"(1)+M[1]*vec"+dimension+"(1)";
            String position=dimension==2?"vec4("+expression+",0,1)":dimension==3?"vec4("+expression+",1)":expression;
            int p=program("uniform mat"+dimension+" M[2];uniform float scalar;",position+"+vec4(scalar)");GlProgramRuntime.glUseProgram(p);
            int location=GlProgramRuntime.glGetUniformLocation(p,"M"),scalar=GlProgramRuntime.glGetUniformLocation(p,"scalar");
            int components=dimension*dimension;float[] both=new float[2*components+1],first=new float[components],second=new float[components];
            for(int i=0;i<components;i++){first[i]=i+0.25f;second[i]=100+i;both[i]=first[i];both[components+i]=second[i];}both[both.length-1]=999;
            matrixArray(dimension,location,false,both);error(0,"float array inferred count floors trailing value");matrixData(dimension,0,first,false,"array first");matrixData(dimension,1,second,false,"array second");
            FloatBuffer heap=FloatBuffer.allocate(components+2);heap.position(1);heap.put(first).put(888);heap.flip().position(1);
            matrixBuffer(dimension,location,true,heap);error(0,"heap matrix input transpose");check(heap.position()==1&&heap.limit()==components+2,"heap input position limit preserved");matrixData(dimension,0,first,true,"heap transposed first");matrixData(dimension,1,second,false,"heap preserves trailing matrix");
            try(MemoryStack stack=MemoryStack.stackPush()){
                ByteOrder reverse=ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN?ByteOrder.BIG_ENDIAN:ByteOrder.LITTLE_ENDIAN;
                FloatBuffer direct=stack.malloc((components+2)*4).order(reverse).asFloatBuffer();direct.position(1).limit(components+2);long address=MemoryUtil.memAddress(direct);
                for(int i=0;i<components;i++)MemoryUtil.memPutFloat(address+4L*i,first[i]);MemoryUtil.memPutFloat(address+4L*components,777);
                matrixBuffer(dimension,location,false,direct);error(0,"direct reversed matrix reads native floats");check(direct.position()==1&&direct.limit()==components+2,"direct input positions preserved");matrixData(dimension,0,first,false,"native direct first");
                matrixPointer(dimension,location,1,true,address);error(0,"raw native matrix transpose");matrixData(dimension,0,first,true,"native raw transposed");matrixData(dimension,1,second,false,"raw partial preserves matrix one");
                FloatBuffer raw=stack.mallocFloat(2*components);raw.put(first).put(second).flip();matrixPointer(dimension,location,3,false,MemoryUtil.memAddress(raw));error(0,"array count beyond declared ignores tail without reading beyond valid two matrices");matrixData(dimension,0,first,false,"raw overcount first");matrixData(dimension,1,second,false,"raw overcount second");
            }
            byte[] before=currentUniformBytes();
            matrixPointer(dimension,location,0,false,0);error(0,"raw zero count null pointer legal");matrixPointer(dimension,location,0,false,1);error(0,"raw zero count address one not read");
            matrixPointer(dimension,-1,1,false,1);error(0,"location minus one ignored without pointer read");
            matrixPointer(dimension,-1,-1,false,1);error(0x501,"negative count checked even with minus-one location");
            matrixPointer(dimension,location,-1,false,1);error(0x501,"negative count no pointer read");
            matrixPointer(dimension==2?3:2,location,1,false,1);error(0x502,"dimension mismatch before pointer access");
            matrixPointer(dimension,scalar,1,false,1);error(0x502,"scalar type mismatch before pointer access");
            matrixPointer(dimension,Integer.MAX_VALUE,1,false,1);error(0x502,"invalid location before pointer access");
            matrixPointer(dimension,location,1,false,0);error(0x501,"nonzero count null input rejected");
            matrixArray(dimension,location,false,new float[components-1]);error(0,"short implicit input count floors to zero and does not write");
            check(java.util.Arrays.equals(before,currentUniformBytes()),"all failed/noop matrix writes preserve entire packed store");
            GlProgramRuntime.glUniform1i(location,1);error(0x502,"existing integer setter type error queued not thrown");GlProgramRuntime.glUniform1f(location,1);error(0x502,"existing float setter type error queued not thrown");
            GlProgramRuntime.glUniform4f(Integer.MAX_VALUE,1,2,3,4);error(0x502,"existing scalar invalid location queued");
            GlProgramRuntime.glLinkProgram(p);check(GlProgramRuntime.glGetProgrami(p,0x8B82)==1,"matrix program successful relink");
            matrixPointer(dimension,location,1,false,1);error(0x502,"stale matrix location rejected before pointer");
            int fresh=GlProgramRuntime.glGetUniformLocation(p,"M");GlProgramRuntime.glUseProgram(0);matrixPointer(dimension,fresh,1,false,1);error(0x502,"no-current program matrix rejected before pointer");GlProgramRuntime.glDeleteProgram(p);
        }
        int scalarProgram=program("uniform mat2 M;","vec4(M*vec2(1),0,1)");GlProgramRuntime.glUseProgram(scalarProgram);int location=GlProgramRuntime.glGetUniformLocation(scalarProgram,"M");
        GlProgramRuntime.nglUniformMatrix2fv(location,2,false,1);error(0x502,"single matrix count two rejected before pointer read");GlProgramRuntime.glUseProgram(0);GlProgramRuntime.glDeleteProgram(scalarProgram);
    }
    private static void typedUniformRuntimeGuards(){
        int p=program("uniform vec2 F[2];uniform ivec2 I[2];uniform uvec2 U[2];uniform mat2x3 M[2];",
                "vec4(F[0]+F[1],0,1)+vec4(vec2(I[0]+I[1]),0,0)+vec4(vec2(U[0]+U[1]),0,0)+vec4(M[0][0][0]+M[1][1][2])");
        GlProgramRuntime.glUseProgram(p);int f=GlProgramRuntime.glGetUniformLocation(p,"F"),i=GlProgramRuntime.glGetUniformLocation(p,"I"),u=GlProgramRuntime.glGetUniformLocation(p,"U"),m=GlProgramRuntime.glGetUniformLocation(p,"M");
        GlProgramRuntime.glUniform2fv(f,new float[]{1.75f,-1.75f,4,5});GlProgramRuntime.glUniform2iv(i,new int[]{-1,2,-3,4});GlProgramRuntime.glUniform2uiv(u,new int[]{-1,Integer.MIN_VALUE,7,8});
        int[] bits=new int[2];GlProgramRuntime.glGetUniformuiv(p,u,bits);check(bits[0]==-1&&bits[1]==Integer.MIN_VALUE,"runtime uint getter preserves raw 32-bit values");
        int[] rounded=new int[2];GlProgramRuntime.glGetUniformiv(p,f,rounded);check(rounded[0]==2&&rounded[1]==-2,"runtime float to signed nearest conversion");
        GlProgramRuntime.glUniform2f(f+1,9,10);float[] element=new float[2];GlProgramRuntime.glGetUniformfv(p,f+1,element);check(java.util.Arrays.equals(element,new float[]{9,10}),"runtime scalar vector setter updates nonzero array element");
        GlProgramRuntime.glUniformMatrix2x3fv(m,true,new float[]{1,2,3,4,5,6,7,8,9,10,11,12});float[] matrix=new float[6];GlProgramRuntime.glGetUniformfv(p,m,matrix);check(java.util.Arrays.equals(matrix,new float[]{1,3,5,2,4,6}),"runtime nonsquare transpose getter column major");error(0,"typed uniform writes and reads");
        try(MemoryStack stack=MemoryStack.stackPush()){
            ByteOrder reverse=ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN?ByteOrder.BIG_ENDIAN:ByteOrder.LITTLE_ENDIAN;IntBuffer direct=stack.malloc(16).order(reverse).asIntBuffer();direct.position(1);long out=MemoryUtil.memAddress(direct);
            GlProgramRuntime.glGetUniformuiv(p,u,direct);check(MemoryUtil.memGetInt(out)==-1&&MemoryUtil.memGetInt(out+4)==Integer.MIN_VALUE&&direct.position()==1,"uniform direct output writes native bytes at position");
            float[] old=runtimeStoreForTest().getUniformFloats(p,f);GlProgramRuntime.nglUniform2iv(f,1,1);error(0x502,"wrong uniform kind rejected before raw pointer read");check(java.util.Arrays.equals(old,runtimeStoreForTest().getUniformFloats(p,f)),"failed raw setter preserves values");
            GlProgramRuntime.nglUniformMatrix3x2fv(m,1,false,1);error(0x502,"wrong nonsquare matrix shape before raw pointer read");
            GlProgramRuntime.nglGetUniformfv(Integer.MAX_VALUE,f,1);error(0x501,"getter validates program before raw output pointer");
            GlProgramRuntime.nglGetUniformiv(p,Integer.MAX_VALUE,1);error(0x502,"getter validates location before raw output pointer");
            int[] canary={77,78};GlProgramRuntime.glGetUniformuiv(p,Integer.MAX_VALUE,canary);error(0x502,"invalid typed getter location");check(canary[0]==77&&canary[1]==78,"failed typed getter leaves every output unchanged");
            IntBuffer readOnly=IntBuffer.wrap(new int[]{81,82}).asReadOnlyBuffer();GlProgramRuntime.glGetUniformuiv(p,u,readOnly);error(0x501,"readonly uniform getter output rejected");
            int bad=GlProgramRuntime.glCreateShader(0x8B30);GlProgramRuntime.glShaderSource(bad,"#version 330 core\ninvalid source");GlProgramRuntime.glCompileShader(bad);String log=GlProgramRuntime.glGetShaderInfoLog(bad);check(log!=null&&!log.isEmpty(),"full shader log convenience returns real compiler diagnostic");
            byte[] expected=log.getBytes(java.nio.charset.StandardCharsets.UTF_8);ByteBuffer logOut=stack.malloc(expected.length+1);IntBuffer length=stack.ints(0);GlProgramRuntime.glGetShaderInfoLog(bad,length,logOut);check(length.get(0)==expected.length&&logOut.get(expected.length)==0,"shader log NIO length and terminator");
            int[] arrayLength={0};GlProgramRuntime.glGetShaderInfoLog(bad,arrayLength,logOut);check(arrayLength[0]==expected.length,"shader log array length container");
            GlProgramRuntime.nglGetShaderInfoLog(bad,expected.length+1,MemoryUtil.memAddress(length),MemoryUtil.memAddress(logOut));check(MemoryUtil.memUTF8(MemoryUtil.memAddress(logOut),length.get(0)).equals(log),"shader raw log matches actual full diagnostic");
            GlProgramRuntime.nglGetShaderInfoLog(p,1,1,1);error(0x502,"wrong log object rejected before output pointers");GlProgramRuntime.glDeleteShader(bad);
        }
        GlProgramRuntime.glUseProgram(0);GlProgramRuntime.glDeleteProgram(p);error(0,"typed runtime regression completed");
    }
    /**
     * Flywheel 1.0 instancing draw shape: InternalVertex (36-byte interleaved: pos float3, color ubyte4n, tex float2,
     * overlay short2 unnormalized, light ushort2 unnormalized, normal byte3n), attribute locations pre-bound with
     * glBindAttribLocation, instance data fetched from a usamplerBuffer by gl_InstanceID, and
     * glDrawElementsInstancedBaseVertex over a GL_UNSIGNED_INT quad index buffer.
     */
    private static void flywheelShapedDraw(){
        int vertex=shader(0x8B31,"#version 460\nin vec3 _flw_aPos;in vec4 _flw_aColor;in vec2 _flw_aTexCoord;in vec2 _flw_aOverlay;in vec2 _flw_aLight;in vec3 _flw_aNormal;\n"
                +"uniform usamplerBuffer _flw_instances;uniform int _flw_baseInstance=0;\n"
                +"void main(){uint word=texelFetch(_flw_instances,_flw_baseInstance+gl_InstanceID).x;"
                +"gl_Position=vec4(_flw_aPos+_flw_aNormal+vec3(_flw_aTexCoord,uintBitsToFloat(word)),1)+_flw_aColor+vec4(ivec2(_flw_aOverlay),_flw_aLight/256.0);}\n");
        int fragment=shader(0x8B30,"#version 460\nout vec4 _flw_outputColor;\nvoid main(){_flw_outputColor=vec4(1);}\n");
        int program=GlProgramRuntime.glCreateProgram();
        GlProgramRuntime.glAttachShader(program,vertex);GlProgramRuntime.glAttachShader(program,fragment);
        String[] names={"_flw_aPos","_flw_aColor","_flw_aTexCoord","_flw_aOverlay","_flw_aLight","_flw_aNormal"};
        for(int i=0;i<names.length;i++)GlProgramRuntime.glBindAttribLocation(program,i,names[i]);
        GlProgramRuntime.glLinkProgram(program);
        check(GlProgramRuntime.glGetProgrami(program,0x8B82)==1,GlProgramRuntime.glGetProgramInfoLog(program,65536));
        for(int i=0;i<names.length;i++)check(GlProgramRuntime.glGetAttribLocation(program,names[i])==i,"Flywheel prebound attribute "+names[i]);
        GlProgramRuntime.glUseProgram(program);
        int vao=VkGlVertexArray.gen();VkGlVertexArray.bind(vao);
        int vbo=VkGlBuffer.glGenBuffers(),ebo=VkGlBuffer.glGenBuffers();
        try(MemoryStack stack=MemoryStack.stackPush()){
            ByteBuffer vertices=stack.malloc(8*36).order(ByteOrder.nativeOrder());
            for(int v=0;v<8;v++){
                int base=v*36;
                vertices.putFloat(base,v).putFloat(base+4,v+.5f).putFloat(base+8,-v);
                vertices.put(base+12,(byte)255).put(base+13,(byte)0).put(base+14,(byte)128).put(base+15,(byte)51);
                vertices.putFloat(base+16,v*.25f).putFloat(base+20,1-v*.25f);
                vertices.putShort(base+24,(short)-3).putShort(base+26,(short)(10+v));
                vertices.putShort(base+28,(short)240).putShort(base+30,(short)0xFFFF);
                vertices.put(base+32,(byte)127).put(base+33,(byte)-128).put(base+34,(byte)0).put(base+35,(byte)0);
            }
            VkGlBuffer.glBindBuffer(ARRAY,vbo);VkGlBuffer.glBufferData(ARRAY,vertices,STATIC);
            ByteBuffer quad=stack.malloc(8+6*4).order(ByteOrder.nativeOrder());
            quad.putInt(0,-1).putInt(4,-1); // leading bytes: draws start at a nonzero index offset
            int[] order={0,1,2,2,3,0};for(int i=0;i<6;i++)quad.putInt(8+i*4,order[i]);
            VkGlBuffer.glBindBuffer(ELEMENT,ebo);VkGlBuffer.glBufferData(ELEMENT,quad,STATIC);
        }
        VkGlVertexArray.pointer(0,3,0x1406,false,false,36,0);
        VkGlVertexArray.pointer(1,4,0x1401,true,false,36,12);
        VkGlVertexArray.pointer(2,2,0x1406,false,false,36,16);
        VkGlVertexArray.pointer(3,2,0x1402,false,false,36,24);
        VkGlVertexArray.pointer(4,2,0x1403,false,false,36,28);
        VkGlVertexArray.pointer(5,3,0x1400,true,false,36,32);
        for(int i=0;i<6;i++)VkGlVertexArray.enable(i,true);
        int calls=DRAWER.nativeCalls,mcCalls=DRAWER.mcCalls;
        GlProgramRuntime.drawNative(4,0,6,true,0x1405,8,3,4);
        error(0,"Flywheel-shaped instanced draw");
        check(DRAWER.nativeCalls==calls+1&&DRAWER.mcCalls==mcCalls,"Flywheel-shaped draw is one native draw");
        check(DRAWER.indexCount==6&&DRAWER.instanceCount==3&&DRAWER.vertexBinding&&!DRAWER.instanceBinding,"Flywheel instancing: 6 indices x 3 instances, no per-instance attribute stream");
        var layout=GlProgramPipelines.lastLayout;
        check(layout.attributes().size()==6,"all six Flywheel vertex attributes active: "+layout.attributes());
        int stride=layout.bindings().get(0).stride();
        // baseVertex is folded into the indices; each triangle is rotated so GL's last (provoking) vertex comes first,
        // which keeps Flywheel's `flat` flw_vertexOverlay on the vertex GL would pick.
        int[] packedIndices=new int[6];
        for(int i=0;i<6;i++)packedIndices[i]=DRAWER.indexType==VK_INDEX_TYPE_UINT16?Short.toUnsignedInt(DRAWER.indices.getShort(i*2)):DRAWER.indices.getInt(i*4);
        check(java.util.Arrays.equals(packedIndices,new int[]{6,4,5,4,6,7}),"quad indices + baseVertex 4 with provoking-last rotation: "+java.util.Arrays.toString(packedIndices));
        int glVertex=4; // baseVertex 4 + element 0
        java.util.function.IntUnaryOperator at=location->{
            for(var a:layout.attributes())if(a.location()==location)return glVertex*stride+a.offset();
            throw new AssertionError("location "+location+" missing");
        };
        ByteBuffer packed=DRAWER.vertices;
        check(packed.getFloat(at.applyAsInt(0))==glVertex&&packed.getFloat(at.applyAsInt(0)+4)==glVertex+.5f&&packed.getFloat(at.applyAsInt(0)+8)==-glVertex,"pos float3 at baseVertex");
        check(packed.getFloat(at.applyAsInt(1))==1f&&packed.getFloat(at.applyAsInt(1)+4)==0f&&Math.abs(packed.getFloat(at.applyAsInt(1)+8)-128f/255f)<1e-6&&Math.abs(packed.getFloat(at.applyAsInt(1)+12)-.2f)<1e-6,"color ubyte4 normalized");
        check(packed.getFloat(at.applyAsInt(2))==1f&&packed.getFloat(at.applyAsInt(2)+4)==0f,"tex float2");
        check(packed.getFloat(at.applyAsInt(3))==-3f&&packed.getFloat(at.applyAsInt(3)+4)==14f,"overlay short2 unnormalized keeps sign and value");
        check(packed.getFloat(at.applyAsInt(4))==240f&&packed.getFloat(at.applyAsInt(4)+4)==65535f,"light ushort2 unnormalized keeps full range");
        // GL 3.x signed-normalized rule (2c+1)/(2^b-1): 127 -> 1, -128 -> -1, but 0 -> 1/255 (GL 4.2+/Vulkan SNORM give 0).
        check(packed.getFloat(at.applyAsInt(5))==1f&&packed.getFloat(at.applyAsInt(5)+4)==-1f&&Math.abs(packed.getFloat(at.applyAsInt(5)+8)-1f/255f)<1e-7,"normal byte3 normalized per GL 3.x rule");
        for(int i=0;i<6;i++)VkGlVertexArray.enable(i,false);
        VkGlVertexArray.bind(0);VkGlVertexArray.delete(vao);VkGlBuffer.glDeleteBuffers(vbo);VkGlBuffer.glDeleteBuffers(ebo);
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        int vao=VkGlVertexArray.gen();VkGlVertexArray.bind(vao);
        rejected("program zero",()->arrays(0,3,1),0x502);
        int p=program("layout(location=0) in vec3 position;","vec4(position,1)");
        GlProgramRuntime.glUseProgram(p);
        VkGlVertexArray.bind(0);rejected("VAO zero",()->arrays(0,3,1),0x502);VkGlVertexArray.bind(vao);
        VkGlVertexArray.enable(0,true);rejected("enabled attribute missing buffer",()->arrays(0,3,1),0x502);
        int vbo=buffer(ARRAY,new float[]{10,11,12});pointer();
        rejected("vertex store too short",()->arrays(0,2,1),0x502);
        VkGlBuffer.glBufferData(ARRAY,new float[]{10,11,12,20,21,22,30,31,32,40,41,42},STATIC);
        VkGlBuffer.glMapBuffer(ARRAY,0x88B8);rejected("mapped vertex buffer",()->arrays(0,3,1),0x502);VkGlBuffer.glUnmapBuffer(ARRAY);
        int ebo=indices();VkGlBuffer.glMapBuffer(ELEMENT,0x88B8);
        rejected("mapped element buffer",()->elements(3,0,1,0),0x502);VkGlBuffer.glUnmapBuffer(ELEMENT);
        rejected("element range too short",()->elements(3,1,1,0),0x502);
        rejected("unsupported primitive",()->GlProgramRuntime.drawNative(2,0,3,false,0,0,1,0),0x500);
        rejected("missing EBO",()->{VkGlBuffer.glBindBuffer(ELEMENT,0);elements(3,0,1,0);},0x502);VkGlBuffer.glBindBuffer(ELEMENT,ebo);
        Renderer.recording=false;rejected("not recording",()->arrays(0,3,1),0x502);Renderer.recording=true;
        Renderer.INSTANCE.pass.active=false;rejected("inactive render pass",()->arrays(0,3,1),0x502);Renderer.INSTANCE.pass.active=true;
        rejected("zero count no-op",()->arrays(0,0,1),0);
        int calls=DRAWER.nativeCalls;arrays(1,3,1);
        check(DRAWER.nativeCalls==calls+1&&DRAWER.mcCalls==0,"valid arrays issue one native draw and no MC fallback");
        check(DRAWER.vertexCount==3&&DRAWER.firstVertex==1&&DRAWER.instanceCount==1,"array first/count/instances preserved");
        check(DRAWER.vertexBinding&&!DRAWER.instanceBinding&&DRAWER.indices==null,"vertex binding only, no synthetic triangle-list indices");
        check(DRAWER.vertices.remaining()==64&&DRAWER.vertices.getFloat(16)==20&&DRAWER.vertices.getFloat(28)==1,"prefix preserved, canonical vec4 slot and default w");
        check(GlProgramPipelines.lastLayout.bindings().get(0).stride()==16,"real packer stride reaches runtime pipeline boundary");
        check(GlProgramPipelines.lastExecutable.vertexSpirv().length>20,"real shaderc produced executable SPIR-V");
        error(0,"valid arrays");
        elements(3,0,2,1);
        check(DRAWER.indexCount==3&&DRAWER.instanceCount==2&&DRAWER.firstVertex==0,"indexed packet preserves instances and folds baseVertex exactly once");
        check(DRAWER.indexType==VK_INDEX_TYPE_UINT16,"unsigned-byte source indices widened to Vulkan UINT16");
        check(DRAWER.indices.getShort(0)==2&&DRAWER.indices.getShort(2)==3&&DRAWER.indices.getShort(4)==1,"element baseVertex and provoking-LAST rotation preserved");
        error(0,"valid indexed");
        backendRejection();
        int instanceProgram=program("layout(location=0) in vec3 position;\nlayout(location=4) in vec2 shift;","vec4(position+vec3(shift,0),1)");
        GlProgramRuntime.glUseProgram(instanceProgram);
        buffer(ARRAY,new float[]{2,3,8,9});VkGlVertexArray.pointer(4,2,0x1406,false,false,0,0);VkGlVertexArray.enable(4,true);VkGlVertexArray.divisor(4,2);
        arrays(0,3,3);
        check(DRAWER.vertexBinding&&DRAWER.instanceBinding&&DRAWER.instanceCount==3&&VRenderSystem.topology==999,"two real streams, native instance count, previous topology restored");
        check(GlProgramPipelines.lastLayout.bindings().size()==2&&GlProgramPipelines.lastLayout.attributes().get(1).binding()==1,"instance location 4 routed to binding1");
        check(DRAWER.instances.remaining()==48&&DRAWER.instances.getFloat(0)==2&&DRAWER.instances.getFloat(16)==2&&DRAWER.instances.getFloat(32)==8,"divisor2 expanded independently of native InstanceID");
        error(0,"valid instanced");
        VkGlVertexArray.enable(0,false);VkGlVertexArray.enable(4,false);
        int builtin=program("","vec4(float(gl_VertexID),float(gl_InstanceID),0,1)");GlProgramRuntime.glUseProgram(builtin);
        arrays(123,3,4);
        check(!DRAWER.vertexBinding&&!DRAWER.instanceBinding,"builtin-only shader has no fabricated vertex binding");
        check(DRAWER.firstVertex==123&&DRAWER.vertexCount==3&&DRAWER.instanceCount==4,"builtin native IDs retain firstVertex and instance count");
        error(0,"builtin-only draw");
        int extra=GlProgramRuntime.glCreateShader(0x8B31);GlProgramRuntime.glAttachShader(builtin,extra);GlProgramRuntime.glLinkProgram(builtin);
        check(GlProgramRuntime.glGetProgrami(builtin,0x8B82)==0,"real failed relink leaves current program unlinked");
        rejected("selected but unlinked after failed relink",()->arrays(0,3,1),0x502);
        GlProgramRuntime.glUseProgram(p);
        ByteBuffer mcVertices=ByteBuffer.allocate(36),mcIndices=ByteBuffer.allocate(6);
        VertexFormat format=new VertexFormat();
        var mcState=new BufferBuilder.DrawState(3,3,VertexFormat.Mode.TRIANGLES,format,VertexFormat.IndexType.SHORT,false,false);
        int nativeBefore=DRAWER.nativeCalls,mcBefore=DRAWER.mcCalls;
        check(GlProgramRuntime.drawIfSelected(new BufferBuilder.RenderedBuffer(mcState,mcVertices,mcIndices)),"legacy custom-owner draw consumed");
        check(DRAWER.mcCalls==mcBefore+1&&DRAWER.nativeCalls==nativeBefore,"MC drawIfSelected still routes old Drawer.draw only");
        check(DRAWER.mcVertices==mcVertices&&DRAWER.mcIndices==mcIndices&&DRAWER.mcFormat==format,"MC buffers and format identity preserved");
        GlProgramRuntime.glUseProgram(0);
        check(!GlProgramRuntime.drawIfSelected(new BufferBuilder.RenderedBuffer(mcState,mcVertices,mcIndices)),"MC ownership remains untouched without custom owner");
        flywheelShapedDraw();GlProgramRuntime.glUseProgram(p);VkGlVertexArray.bind(vao);
        objectLifecycleWrappers();
        programQueryOutputs();
        programParameterOutputs();
        creationProviderSemantics();
        squareMatrixWrappers();
        typedUniformRuntimeGuards();
        vertexConstants();
        fragmentDeviceLimits();
        GlProgramRuntime.shutdown();VkGlVertexArray.delete(vao);VkGlBuffer.glDeleteBuffers(vbo);VkGlBuffer.glDeleteBuffers(ebo);
        System.out.println("PASS real native draw runtime: "+assertions+" assertions; real shaderc/store/VAO/Buffer/packer/runtime, GPU+MC boundaries stubbed");
    }
}
