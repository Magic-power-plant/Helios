package net.vulkanmod.integration.opengl;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.libffi.LibFFI;
import java.nio.ByteBuffer;
import java.util.Map;
import static org.lwjgl.opengl.GL20.*;

/** Actual registry -> libffi trampoline -> Runtime/store -> real shaderc. MC/GPU boundaries alone are stubs. */
public final class ProgramProviderRegressionTest {
    private static int assertions;
    private static void check(boolean value,String why){assertions++;if(!value)throw new AssertionError(why);}
    private static long call(GlFunctionRegistry registry,String name,long... values){
        var contract=registry.contract(name);
        check(contract!=null&&contract.advertised(),"actual contract advertised: "+name);
        long address=registry.getFunctionAddress(name);check(address!=0,"actual trampoline address: "+name);
        check(address==registry.getFunctionAddress(name),"registry address cache: "+name);
        var kinds=contract.signature().argumentKinds();check(kinds.length==values.length,"actual ABI argument count: "+name);
        try(var cif=contract.signature().createCif();var stack=MemoryStack.stackPush()){
            PointerBuffer args=stack.mallocPointer(values.length);
            for(int i=0;i<values.length;i++){
                ByteBuffer arg=stack.calloc(8);long p=MemoryUtil.memAddress(arg);
                switch(kinds[i]){
                    case SINT32->MemoryUtil.memPutInt(p,(int)values[i]);
                    case UINT8->MemoryUtil.memPutByte(p,(byte)values[i]);
                    case POINTER,POINTER_SIZED->MemoryUtil.memPutAddress(p,values[i]);
                    default->throw new AssertionError("unexpected program argument type "+kinds[i]);
                }
                args.put(i,p);
            }
            ByteBuffer out=stack.calloc(16);
            LibFFI.ffi_call(cif,address,out,args);
            return switch(contract.signature().returnKind()){
                case SINT32->out.getInt(0);
                case UINT8->Byte.toUnsignedInt(out.get(0));
                case VOID->0;
                default->throw new AssertionError("unexpected program return ABI");
            };
        }
    }
    private static int error(GlFunctionRegistry r){return (int)call(r,"glGetError");}
    private static int status(GlFunctionRegistry r,boolean program,int id,int pname){
        try(var stack=MemoryStack.stackPush()){
            var out=stack.ints(0x71717171);
            call(r,program?"glGetProgramiv":"glGetShaderiv",id,pname,MemoryUtil.memAddress(out));
            return out.get(0);
        }
    }
    private static void source(GlFunctionRegistry r,int shader,String text){
        ByteBuffer utf=MemoryUtil.memUTF8(text);
        try(var stack=MemoryStack.stackPush()){
            var strings=stack.pointers(MemoryUtil.memAddress(utf));
            call(r,"glShaderSource",shader,1,MemoryUtil.memAddress(strings),0);
        }finally{MemoryUtil.memFree(utf);}
    }
    private static void contracts(GlFunctionRegistry r){
        Map<String,GlNativeSignature> expected=Map.of(
            "glCreateShader",GlNativeSignature.of(GlNativeKind.SINT32,GlNativeKind.SINT32),
            "glShaderSource",GlNativeSignature.of(GlNativeKind.VOID,GlNativeKind.SINT32,GlNativeKind.SINT32,GlNativeKind.POINTER,GlNativeKind.POINTER),
            "glCompileShader",GlNativeSignature.of(GlNativeKind.VOID,GlNativeKind.SINT32),
            "glCreateProgram",GlNativeSignature.of(GlNativeKind.SINT32),
            "glAttachShader",GlNativeSignature.of(GlNativeKind.VOID,GlNativeKind.SINT32,GlNativeKind.SINT32),
            "glLinkProgram",GlNativeSignature.of(GlNativeKind.VOID,GlNativeKind.SINT32),
            "glUseProgram",GlNativeSignature.of(GlNativeKind.VOID,GlNativeKind.SINT32),
            "glDeleteShader",GlNativeSignature.of(GlNativeKind.VOID,GlNativeKind.SINT32),
            "glDeleteProgram",GlNativeSignature.of(GlNativeKind.VOID,GlNativeKind.SINT32));
        expected.forEach((n,s)->check(r.contract(n)!=null&&r.contract(n).advertised()&&r.contract(n).signature().equals(s),"exact real lifecycle contract: "+n));
    }
    private static byte[] dataBytes(net.vulkanmod.integration.opengl.shader.GlShaderProgramStore.Executable executable){
        ByteBuffer data=executable.uniformData();byte[] bytes=new byte[data.remaining()];data.get(bytes);return bytes;
    }
    private static void matrices(GlFunctionRegistry registry,int program){
        try {
            var storeField=GlProgramRuntime.class.getDeclaredField("store");storeField.setAccessible(true);
            var store=(net.vulkanmod.integration.opengl.shader.GlShaderProgramStore)storeField.get(null);
            var executable=store.currentExecutable();
            check(executable!=null&&executable.vertexSpirv().length>20,"real linked executable available for native matrix inspection");
            var uniformsField=executable.getClass().getDeclaredField("uniforms");uniformsField.setAccessible(true);
            var uniforms=(Map<?,?>)uniformsField.get(executable);
            GlNativeSignature expected=GlNativeSignature.of(GlNativeKind.VOID,GlNativeKind.SINT32,GlNativeKind.SINT32,GlNativeKind.UINT8,GlNativeKind.POINTER);
            for(int dim=2;dim<=4;dim++) {
                String function="glUniformMatrix"+dim+"fv",name="m"+dim;
                check(registry.contract(function).signature().equals(expected),"exact matrix native ABI "+dim);
                int location=store.getUniformLocation(program,name);check(location>=0,"real active uniform location "+dim);
                Object uniform=uniforms.get(name);check(uniform!=null,"actual linked uniform metadata "+dim);
                var offsetMethod=uniform.getClass().getDeclaredMethod("offset");offsetMethod.setAccessible(true);int offset=(int)offsetMethod.invoke(uniform);
                try(var stack=MemoryStack.stackPush()) {
                    var input=stack.mallocFloat(dim*dim);
                    for(int i=0;i<dim*dim;i++)input.put(i,dim*100+i+0.25f);
                    for(int transpose=0;transpose<=1;transpose++) {
                        call(registry,function,location,1,transpose,MemoryUtil.memAddress(input));
                        ByteBuffer actual=executable.uniformData();
                        for(int col=0;col<dim;col++)for(int row=0;row<dim;row++) {
                            int source=transpose==0?col*dim+row:row*dim+col;
                            check(actual.getFloat(offset+col*16+row*4)==input.get(source),"actual std140 native matrix data dim="+dim+" transpose="+transpose+" col="+col+" row="+row);
                        }
                        check(error(registry)==0,"valid native matrix upload has no error "+dim);
                    }
                    byte[] before=dataBytes(executable);
                    call(registry,function,location,0,0,1);check(error(registry)==0,"count zero does not read invalid pointer "+dim);
                    call(registry,function,-1,1,0,1);check(error(registry)==0,"location minus one ignored without reading pointer "+dim);
                    call(registry,function,location,-1,0,1);check(error(registry)==0x501,"negative matrix count "+dim);
                    call(registry,function,location,2,0,1);check(error(registry)==0x502,"nonarray excess count rejected before pointer "+dim);
                    call(registry,function,0x7ffffffe,1,0,1);check(error(registry)==0x502,"invalid location rejected before pointer "+dim);
                    check(java.util.Arrays.equals(before,dataBytes(executable)),"failed native matrix uploads preserve actual UBO "+dim);
                }
            }
            int matrix2=store.getUniformLocation(program,"m2");byte[] before=dataBytes(executable);
            call(registry,"glUniformMatrix3fv",matrix2,1,0,1);check(error(registry)==0x502,"wrong matrix type rejected before invalid pointer");
            check(java.util.Arrays.equals(before,dataBytes(executable)),"wrong matrix type preserves UBO bytes");
        } catch(ReflectiveOperationException failure){throw new AssertionError("test-only inspection of real linked data",failure);}
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] ignored){
        var diagnostics=new GlProviderDiagnostics();var registry=new GlFunctionRegistry(diagnostics);
        try{
            contracts(registry);
            check(registry.getFunctionAddress("glNotARealFunction")==0,"unknown address stays absent");
            check(call(registry,"glCreateShader",0xdead)==0,"invalid shader stage returns zero");check(error(registry)==0x500,"invalid stage records enum error");
            int vertex=(int)call(registry,"glCreateShader",GL_VERTEX_SHADER),fragment=(int)call(registry,"glCreateShader",GL_FRAGMENT_SHADER);
            check(vertex!=0&&fragment!=0&&vertex!=fragment,"native shader names created");
            check(call(registry,"glIsShader",vertex)==1,"native shader identity");
            source(registry,vertex,"#version 330 core\nlayout(location=0) in vec3 p;\nuniform mat2 m2;\nuniform mat3 m3;\nuniform mat4 m4;\nvoid main(){vec2 a=m2*p.xy;vec3 b=m3*p;gl_Position=m4*vec4(a+b.xy,b.z,1.0);}\n");
            source(registry,fragment,"#version 330 core\nout vec4 c; void main(){c=vec4(1.0);}\n");
            call(registry,"glCompileShader",vertex);call(registry,"glCompileShader",fragment);
            check(status(registry,false,vertex,GL_COMPILE_STATUS)==1,"actual native vertex compile with shaderc");
            check(status(registry,false,fragment,GL_COMPILE_STATUS)==1,"actual native fragment compile with shaderc");
            int program=(int)call(registry,"glCreateProgram");check(program!=0,"native program creation");
            call(registry,"glAttachShader",program,vertex);call(registry,"glAttachShader",program,fragment);
            check(status(registry,true,program,GL_ATTACHED_SHADERS)==2,"actual attachments queried through provider");
            call(registry,"glLinkProgram",program);
            check(status(registry,true,program,GL_LINK_STATUS)==1,"real native link/SPIR-V executable");
            call(registry,"glUseProgram",program);
            check(net.vulkanmod.vulkan.VRenderSystem.getCompatState().currentProgram()==program,"native use updates same context");
            matrices(registry,program);
            call(registry,"glUseProgram",0x7ffffffe);
            check(net.vulkanmod.vulkan.VRenderSystem.getCompatState().currentProgram()==program,"invalid use preserves current program");check(error(registry)!=0,"invalid use records GL error");
            call(registry,"glShaderSource",0x7ffffffe,1,1,1);check(error(registry)!=0,"unknown shader rejects invalid pointers before reads");
            call(registry,"glShaderSource",vertex,-1,1,1);check(error(registry)==0x501,"negative count precedes pointer reads");
            check(status(registry,false,vertex,GL_COMPILE_STATUS)==1,"failed source mutation preserves compiled shader");
            call(registry,"glCompileShader",program);check(error(registry)!=0,"wrong-kind compile reported without native exception");
            call(registry,"glAttachShader",program,0x7ffffffe);check(error(registry)!=0,"invalid attach recorded");
            call(registry,"glLinkProgram",0x7ffffffe);check(error(registry)!=0,"invalid link recorded");
            call(registry,"glDeleteShader",vertex);call(registry,"glDeleteShader",fragment);
            check(call(registry,"glIsShader",vertex)==1,"attached delete-pending shader remains alive");
            call(registry,"glUseProgram",0);call(registry,"glDeleteProgram",program);
            check(call(registry,"glIsProgram",program)==0,"program released via native delete");
            check(call(registry,"glIsShader",vertex)==0&&call(registry,"glIsShader",fragment)==0,"delete-pending shaders released with program");
            com.mojang.blaze3d.systems.RenderSystem.renderThread=false;
            check(call(registry,"glCreateShader",GL_VERTEX_SHADER)==0,"wrong-thread native return default");
            check(error(registry)==0x502,"wrong-thread error follows thread ledger");
            com.mojang.blaze3d.systems.RenderSystem.renderThread=true;
            check(diagnostics.wrongThreadCalls()==1,"real trampoline thread gate observed");
            check(diagnostics.callbackFaults()==0,"all expected GL errors avoid callback faults");
            check(diagnostics.callbackCalls()>20,"real callback path exercised");
            registry.shutdown();check(registry.liveTrampolineCount()==0&&registry.getFunctionAddress("glCreateShader")==0,"shutdown releases callbacks and address lookup");
            System.out.println("PASS real native program provider assertions="+assertions+" callbacks="+diagnostics.callbackCalls()+" faults="+diagnostics.callbackFaults());
        }finally{com.mojang.blaze3d.systems.RenderSystem.renderThread=true;registry.shutdown();}
    }
}
