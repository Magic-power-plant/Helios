package test.glprogram;

import net.vulkanmod.integration.opengl.shader.GlShaderProgramStore;
import net.vulkanmod.gl.GlObjectNames;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class GlProgramNativeTest {
    private static int assertions;
    private static void check(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
    private static int shader(GlShaderProgramStore store,int type,String source){int id=store.createShader(type);store.shaderSource(id,source);store.compileShader(id);check(store.getShaderi(id,0x8B81)==1,store.getShaderInfoLog(id,65536));return id;}
    private static int program(GlShaderProgramStore store,int vertex,int fragment){int id=store.createProgram();store.attachShader(id,vertex);store.attachShader(id,fragment);store.linkProgram(id);check(store.getProgrami(id,0x8B82)==1,store.getProgramInfoLog(id,65536));return id;}
    private static void apiError(int code,Runnable action,String message) {
        try {action.run();throw new AssertionError("missing API error: "+message);}
        catch(GlShaderProgramStore.ApiException actual){check(actual.errorCode()==code,message+" code="+actual.errorCode());}
    }
    private static void rejectsBlock(GlShaderProgramStore store,String declaration,String diagnostic) {
        int id=store.createShader(0x8B30);
        store.shaderSource(id,"#version 450\nout vec4 color; "+declaration+" void main(){color=vec4(1);}");store.compileShader(id);
        check(store.getShaderi(id,0x8B81)==0,"unsupported declaration must fail: "+declaration);
        String log=store.getShaderInfoLog(id,65536);
        check(!log.isBlank()&&log.toLowerCase(Locale.ROOT).contains(diagnostic.toLowerCase(Locale.ROOT)),"explicit diagnostic expected: "+log);
    }
    private static int blockProgram(GlShaderProgramStore store,String vb,String fb,boolean success,String diagnostic) {
        int v=shader(store,0x8B31,"#version 450\n"+vb+" void main(){gl_Position=vec4(0,0,0,1);}");
        int f=shader(store,0x8B30,"#version 450\nout vec4 color; "+fb+" void main(){color=vec4(1);}");
        int p=store.createProgram();store.attachShader(p,v);store.attachShader(p,f);store.linkProgram(p);
        check(store.getProgrami(p,0x8B82)==(success?1:0),"block link outcome: "+store.getProgramInfoLog(p,65536));
        if(!success)check(store.getProgramInfoLog(p,65536).contains(diagnostic),store.getProgramInfoLog(p,65536));
        return p;
    }
    private record Decoration(int target,int member,int kind,int value) { }
    private static List<Decoration> decorations(byte[] spirv) {
        IntBuffer words=ByteBuffer.wrap(spirv).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();List<Decoration> result=new ArrayList<>();
        for(int i=5;i<words.limit();) {
            int header=words.get(i),count=header>>>16,op=header&65535;
            if(count==0)throw new AssertionError("invalid SPIR-V instruction");
            if(op==72&&count>=5)result.add(new Decoration(words.get(i+1),words.get(i+2),words.get(i+3),words.get(i+4)));
            if(op==71&&count>=4)result.add(new Decoration(words.get(i+1),-1,words.get(i+2),words.get(i+3)));
            i+=count;
        }
        return result;
    }
    private static void testUniformBlocks(GlShaderProgramStore store) {
        String layout="vec3 tint; float alpha; float weights[2]; mat3 transform; vec2 single[1]; mat2 matrices[2];";
        String block="layout(std140,binding=5) uniform Audit { "+layout+" } audit;";
        // Multiple declarations on a line and blocks after functions must never be missed.
        int v=shader(store,0x8B31,"#version 450\nuniform float scale; uniform sampler2D image; "+block+
                " void main(){gl_Position=vec4(audit.tint*scale,audit.alpha)+vec4(audit.weights[1]+audit.transform[1][1]+audit.single[0].x+audit.matrices[1][1][1]);}");
        int f=shader(store,0x8B30,"#version 450\nout vec4 color; layout(std140) uniform Audit { "+layout+" } other; "+
                "layout(std140) uniform Second { ivec2 pair; bool flag; uint value; }; "+
                "void main(){color=vec4(other.tint,other.alpha)+vec4(pair.x+int(flag)+int(value));}");
        int p=program(store,v,f);store.useProgram(p);var exe=store.currentExecutable();
        check(exe.uniformBlocks().size()==2,"cross-stage blocks merged by block name");
        var audit=exe.uniformBlocks().get(0);var second=exe.uniformBlocks().get(1);
        check(audit.index()==0&&audit.name().equals("Audit")&&audit.size()==176,"std140 block index/name/size: "+audit);
        int[] offsets={0,12,16,48,96,112},strides={12,4,16,48,16,32};
        for(int i=0;i<offsets.length;i++){var m=audit.members().get(i);check(m.offset()==offsets[i]&&m.stride()==strides[i],"audited offset/stride "+m);}
        check(audit.members().get(4).array()&&audit.members().get(4).count()==1,"array[1] still uses std140 array alignment");
        check(audit.binding()==2&&second.binding()==3&&exe.samplers().isEmpty(),"external descriptor bindings stable while native optimizer removes unused sampler");
        check(store.getUniformLocation(p,"image")==-1,"inactive sampler has no uniform location");
        check(exe.uniformSize()==16,"ordinary uniforms remain in independent GenericUniforms block");
        check(exe.uniformBlockBinding(0)==5&&exe.uniformBlockBinding(1)==0,"one-stage explicit binding and default zero binding");
        check(store.getUniformBlockIndex(p,"Audit")==0&&store.getUniformBlockIndex(p,"Second")==1,"name to index lookup");
        check(store.getUniformBlockIndex(p,"audit")==-1&&store.getUniformBlockIndex(p,"missing")==-1,"instance/unknown block returns INVALID_INDEX");
        check(store.getUniformLocation(p,"audit.tint")==-1&&store.getUniformLocation(p,"pair")==-1,"block members never become ordinary uniform locations");
        store.uniformBlockBinding(p,0,31);check(exe.uniformBlockBinding(0)==31&&audit.binding()==2,"mutable GL binding independent from descriptor");
        apiError(0x501,()->store.uniformBlockBinding(p,-1,0),"negative block index");
        apiError(0x501,()->store.uniformBlockBinding(p,2,0),"unknown block index");
        apiError(0x501,()->store.uniformBlockBinding(p,0,net.vulkanmod.gl.GlBufferLimits.UNIFORM_BUFFER_BINDINGS),"binding upper bound");
        apiError(0x501,()->store.uniformBlockBinding(p,0,-1),"negative binding");
        apiError(0x501,()->store.getUniformBlockIndex(p,null),"null name");
        apiError(0x501,()->store.getUniformBlockIndex(Integer.MAX_VALUE,"Audit"),"unknown program");
        apiError(0x502,()->store.getUniformBlockIndex(v,"Audit"),"shader is not a program");
        int unlinked=store.createProgram();apiError(0x502,()->store.getUniformBlockIndex(unlinked,"Audit"),"unlinked lookup");
        apiError(0x502,()->store.uniformBlockBinding(unlinked,0,0),"unlinked block binding");
        List<Decoration> nativeLayout=decorations(exe.vertexSpirv());boolean matchingOffsets=false;
        for(var decoration:nativeLayout)if(decoration.member==0&&decoration.kind==35&&decoration.value==0) {
            int struct=decoration.target;boolean matches=true;
            for(int i=0;i<offsets.length;i++)matches&=nativeLayout.contains(new Decoration(struct,i,35,offsets[i]));
            if(matches){matchingOffsets=true;check(nativeLayout.contains(new Decoration(struct,3,7,16)),"real shaderc mat3 matrix stride 16");}
        }
        check(matchingOffsets,"real shaderc SPIR-V agrees with all std140 offsets");
        check(nativeLayout.stream().anyMatch(d->d.kind==6&&d.value==16),"real shaderc scalar/vec2 array stride 16");
        check(nativeLayout.stream().anyMatch(d->d.kind==6&&d.value==32),"real shaderc mat2 array stride 32");
        check(nativeLayout.stream().anyMatch(d->d.kind==33&&d.value==2),"real shaderc external descriptor binding 2");
        store.linkProgram(p);check(store.getProgrami(p,0x8B82)==1,store.getProgramInfoLog(p,65536));
        var relinked=store.currentExecutable();check(!store.isExecutableLive(exe)&&relinked.generation()>exe.generation(),"successful relink retires prior executable");
        check(relinked.uniformBlockBinding(0)==5&&relinked.uniformBlockBinding(1)==0,"relink restores explicit/default points");
        store.uniformBlockBinding(p,0,9);store.shaderSource(f,"#version 450\nnot valid GLSL");store.compileShader(f);store.linkProgram(p);
        check(store.getProgrami(p,0x8B82)==0&&store.currentExecutable()==relinked&&store.isExecutableLive(relinked),"failed relink retains current old executable like existing store");
        check(relinked.uniformBlockBinding(0)==9,"failed relink retains executable binding data");
        check(store.getUniformBlockIndex(p,"Audit")==-1&&store.getProgrami(p,0x8A36)==0,"early failed-link reflection is empty rather than borrowed from old executable");
        int defaults=blockProgram(store,"layout(std140) uniform Plain { mat4 model; };","",true,"");store.useProgram(defaults);
        check(store.currentExecutable().uniformBlocks().get(0).binding()==1&&store.currentExecutable().uniformBlockBinding(0)==0,"no samplers still reserves GenericUniforms zero");
        int same=blockProgram(store,"layout(std140,binding=7) uniform Shared { vec4 value; };","layout(binding=7,std140) uniform Shared { vec4 value; };",true,"");
        store.useProgram(same);check(store.currentExecutable().uniformBlockBinding(0)==7,"matching explicit bindings accepted");
        int reverse=blockProgram(store,"layout(std140) uniform Reverse { mat2x2 value; };","layout(std140,binding=3) uniform Reverse { mat2x2 value; };",true,"");
        store.useProgram(reverse);check(store.currentExecutable().uniformBlockBinding(0)==3,"fragment-only explicit binding accepted");
        int afterFunction=blockProgram(store,"void helper(){} layout(std140) uniform After { vec4 value; };","",true,"");
        check(store.getUniformBlockIndex(afterFunction,"After")==0,"block after a function on same line is not missed");
        blockProgram(store,"layout(std140) uniform Clash { vec3 v; float f; };","layout(std140) uniform Clash { vec4 v; float f; };",false,"stage layout mismatch");
        blockProgram(store,"layout(std140) uniform Clash { float v[1]; };","layout(std140) uniform Clash { float v; };",false,"stage layout mismatch");
        blockProgram(store,"layout(std140,binding=1) uniform Clash { vec4 v; };","layout(std140,binding=2) uniform Clash { vec4 v; };",false,"stage binding mismatch");
        blockProgram(store,"layout(std140) uniform Named { vec4 v; } named;","layout(std140) uniform Named { vec4 v; };",false,"stage layout mismatch");
        int alias=blockProgram(store,"layout(std140) uniform Alias { mat3 v; };","layout(std140) uniform Alias { mat3x3 v; };",true,"");
        check(store.getUniformBlockIndex(alias,"Alias")==0,"square matrix aliases have matching block types");
        for(String bad:List.of("layout(shared) uniform Bad { vec4 v; };","layout(packed) uniform Bad { vec4 v; };","uniform Bad { vec4 v; };",
                "layout(std140,column_major) uniform Bad { mat3 v; };", "layout(std140,row_major) uniform Bad { mat3 v; };","layout(std140) uniform Bad { layout(offset=16) vec4 v; };",
                "layout(std140) uniform Bad { vec4 v[]; };","layout(std140) uniform Bad { vec4 v; } instances[2];",
                "layout(std140) uniform Bad { double v; };",
                "layout(std140) uniform Bad { vec4 a,b; };"))rejectsBlock(store,bad,"unsupported");
        rejectsBlock(store,"layout(std430) buffer Bad { vec4 v; };","SSBO");
        // std140 struct members: struct aligned to 16 and padded to 16; GL names leaves as member.field.
        String structBlock="struct S { vec3 p; float q; vec2 r; }; layout(std140) uniform Structs { float a; S s; float after; };";
        int structs=blockProgram(store,structBlock,structBlock,true,"");store.useProgram(structs);
        var structLayout=store.currentExecutable().uniformBlocks().get(0);
        check(structLayout.size()==64,"std140 struct block size "+structLayout.size());
        var leaves=new java.util.LinkedHashMap<String,Integer>();for(var member:structLayout.members())leaves.put(member.name(),member.offset());
        check(leaves.equals(Map.of("a",0,"s.p",16,"s.q",28,"s.r",32,"after",48))&&new ArrayList<>(leaves.keySet()).equals(List.of("a","s.p","s.q","s.r","after")),"std140 struct leaves "+leaves);
        int structOnlyLocal=blockProgram(store,"struct L { vec4 v; int i; }; L make(){L l;l.v=vec4(1);l.i=2;return l;}","",true,"");
        check(store.getProgrami(structOnlyLocal,0x8B82)==1,"shader-private struct types accepted");
        rejectsBlock(store,"struct S { vec4 v; }; layout(std140) uniform Bad { S v[2]; };","arrays of structs");
        rejectsBlock(store,"struct S { vec4 v; }; uniform S bad;","struct-typed");
        rejectsBlock(store,"struct S { vec4 v; } bad;","declarators");
        rejectsBlock(store,"layout(std140,binding="+net.vulkanmod.gl.GlBufferLimits.UNIFORM_BUFFER_BINDINGS+") uniform Bad { vec4 v; };","binding");
        rejectsBlock(store,"layout(std140) uniform Bad { vec4 v[4097]; };","64KiB");
        int max=blockProgram(store,"layout(std140,binding=31) uniform Max { vec4 v[4096]; };","",true,"");store.useProgram(max);
        check(store.currentExecutable().uniformBlocks().get(0).size()==65536,"64KiB block boundary accepted");
        int stageBlocks=net.vulkanmod.gl.GlBufferLimits.MAX_STAGE_UNIFORM_BLOCKS;
        StringBuilder many=new StringBuilder();for(int i=0;i<stageBlocks+1;i++)many.append("layout(std140) uniform B").append(i).append(" { vec4 v; } b").append(i).append("; ");
        blockProgram(store,many.toString(),"",false,"block");
        int last=many.lastIndexOf("layout(std140)");
        int boundary=blockProgram(store,many.substring(0,last),"",true,"");store.useProgram(boundary);
        check(store.currentExecutable().uniformBlocks().size()==stageBlocks,"std140 stage block minimum capacity including unused blocks");
        blockProgram(store,"layout(std140) uniform GenericUniforms { vec4 v; };","",false,"reserved");
        System.out.println("PASS real shaderc UBO declarations, layouts, reflection, binding APIs and relink semantics");
    }
    private static void testAttributes(GlShaderProgramStore store) {
        int f=shader(store,0x8B30,"#version 450\nout vec4 color; void main(){color=vec4(1);}");
        int v=shader(store,0x8B31,"#version 450\n"+
                "in vec4 automatic; layout(location=3) in mat2x3 explicitMatrix; in vec4 bound; "+
                "in mat2 transforms[2]; in vec2 singles[1]; in vec4 unused; in vec4 dead; "+
                "void main(){vec4 ignored=dead; gl_Position=automatic+bound+vec4(explicitMatrix[0]+explicitMatrix[1],1)+"+
                "vec4(transforms[0][0]+transforms[0][1]+transforms[1][0]+transforms[1][1]+singles[0],0,1);}");
        int p=store.createProgram();store.attachShader(p,v);store.attachShader(p,f);
        apiError(0x502,()->store.getAttribLocation(p,"bound"),"unlinked attribute query");
        apiError(0x501,()->store.bindAttribLocation(p,-1,"bound"),"negative attribute index");
        apiError(0x501,()->store.bindAttribLocation(p,16,"bound"),"attribute limit 16");
        apiError(0x501,()->store.bindAttribLocation(p,0,null),"null attribute binding");
        apiError(0x502,()->store.bindAttribLocation(p,0,"gl_Position"),"reserved attribute binding");
        apiError(0x501,()->store.bindAttribLocation(Integer.MAX_VALUE,0,"bound"),"unknown program binding");
        apiError(0x502,()->store.bindAttribLocation(v,0,"bound"),"shader object attribute binding");
        store.bindAttribLocation(p,0,"explicitMatrix");store.bindAttribLocation(p,2,"bound");
        store.bindAttribLocation(p,3,"unused");store.bindAttribLocation(p,3,"dead");
        store.linkProgram(p);check(store.getProgrami(p,0x8B82)==1,store.getProgramInfoLog(p,65536));store.useProgram(p);
        var exe=store.currentExecutable();
        check(store.getAttribLocation(p,"explicitMatrix")==3,"explicit location wins over prebinding");
        check(store.getAttribLocation(p,"bound")==2&&store.getAttribLocation(p,"automatic")==0,"prebinding wins over auto assignment");
        check(store.getAttribLocation(p,"transforms")==5&&store.getAttribLocation(p,"singles")==1,"auto allocation finds free contiguous matrix/array ranges");
        check(store.getAttribLocation(p,"transforms[0]")==5&&store.getAttribLocation(p,"transforms[1]")==7,"matrix array element locations");
        check(store.getAttribLocation(p,"transforms[2]")==-1&&store.getAttribLocation(p,"transforms[-1]")==-1&&store.getAttribLocation(p,"transforms[999999999999999]")==-1,"invalid array locations");
        check(store.getAttribLocation(p,"singles[0]")==1,"array of one preserved");
        check(store.getAttribLocation(p,"automatic[0]")==-1&&store.getAttribLocation(p,"explicitMatrix[0]")==-1,"non-array scalar/vector/matrix inputs reject element query");
        var single=exe.inputs().stream().filter(i->i.name().equals("singles")).findFirst().orElseThrow();
        check(single.array()&&single.count()==1,"single-element input array preserves shape metadata");
        check(!new GlShaderProgramStore.Input(0,"legacy","float").array()&&new GlShaderProgramStore.Input(0,"legacyArray","vec2",2).array(),"three/four argument Input constructors retained");
        check(store.getAttribLocation(p,"unused")==-1&&store.getAttribLocation(p,"dead")==-1&&store.getAttribLocation(p,"missing")==-1&&store.getAttribLocation(p,"gl_VertexID")==-1,"native reflection removes unused/dead inputs");
        check(exe.inputs().size()==5,"active metadata excludes dead attributes");
        var transforms=exe.inputs().stream().filter(i->i.name().equals("transforms")).findFirst().orElseThrow();
        check(transforms.count()==2&&transforms.columns()==2&&transforms.componentsPerColumn()==2&&transforms.locationWidth()==4,"matrix array draw metadata");
        var matrix=exe.inputs().stream().filter(i->i.name().equals("explicitMatrix")).findFirst().orElseThrow();
        check(matrix.columns()==2&&matrix.componentsPerColumn()==3&&matrix.locationWidth()==2,"non-square matrix draw metadata");
        check(new GlShaderProgramStore.Input(0,"legacy","vec3").count()==1,"three-argument Input constructor retained");
        Set<Integer> nativeLocations=new HashSet<>();for(var d:decorations(exe.vertexSpirv()))if(d.kind==30)nativeLocations.add(d.value);
        check(nativeLocations.equals(Set.of(0,1,2,3,5)),"real vertex SPIR-V location decorations agree with metadata: "+nativeLocations);
        check(decorations(exe.vertexSpirv()).stream().anyMatch(d->d.kind==11&&d.value==1),"real vertex SPIR-V has PointSize builtin member");
        apiError(0x501,()->store.getAttribLocation(p,null),"null attribute query");
        apiError(0x502,()->store.getAttribLocation(v,"bound"),"shader object attribute query");
        store.bindAttribLocation(p,10,"bound");check(store.getAttribLocation(p,"bound")==2&&store.currentExecutable()==exe,"binding change deferred until link");
        store.linkProgram(p);check(store.getProgrami(p,0x8B82)==1,store.getProgramInfoLog(p,65536));
        check(store.getAttribLocation(p,"bound")==10&&store.getAttribLocation(p,"explicitMatrix")==3&&!store.isExecutableLive(exe),"successful relink applies bindings and preserves explicit layout");
        var relinked=store.currentExecutable();store.bindAttribLocation(p,3,"bound");store.linkProgram(p);
        check(store.getProgrami(p,0x8B82)==0&&store.getProgramInfoLog(p,65536).contains("overlap"),"active prebind overlap fails link");
        check(store.currentExecutable()==relinked&&store.isExecutableLive(relinked),"failed attribute link preserves old executable");
        apiError(0x502,()->store.getAttribLocation(p,"bound"),"failed-link attribute query");
        int edge=shader(store,0x8B31,"#version 450\nin mat4 matrices[4]; void main(){gl_Position=matrices[0]*matrices[1]*matrices[2]*matrices[3]*vec4(1);}");
        int q=program(store,edge,f);store.useProgram(q);check(store.currentExecutable().inputs().get(0).locationWidth()==16,"exactly 16 matrix-array locations accepted");
        store.bindAttribLocation(q,1,"matrices");store.linkProgram(q);check(store.getProgrami(q,0x8B82)==0&&store.getProgramInfoLog(q,65536).contains("16"),"matrix-array range overflow fails link");
        int overflow=shader(store,0x8B31,"#version 450\nlayout(location=15) in mat2 m; void main(){gl_Position=vec4(m[0]+m[1],0,1);}");
        int r=store.createProgram();store.attachShader(r,overflow);store.attachShader(r,f);store.linkProgram(r);
        check(store.getProgrami(r,0x8B82)==0&&store.getProgramInfoLog(r,65536).contains("16"),"explicit matrix range overflow fails link");
        String[] unsupportedDeclarations={"layout(location=1) out vec4 value;","layout(location=1) uniform vec4 value;"};
        for(int i=0;i<unsupportedDeclarations.length;i++) {
            int unsupported=store.createShader(0x8B31);
            store.shaderSource(unsupported,"#version 450\n"+unsupportedDeclarations[i]+" void main(){} ");store.compileShader(unsupported);
            check(store.getShaderi(unsupported,0x8B81)==0&&store.getShaderInfoLog(unsupported,65536).contains("only for vertex inputs"),"unsupported explicit IO/uniform location rejected clearly: "+unsupportedDeclarations[i]);
        }
        store.bindAttribLocation(q,0,"matrices[0]");store.linkProgram(q);
        check(store.getProgrami(q,0x8B82)==1&&store.getAttribLocation(q,"matrices")==0&&store.getAttribLocation(q,"matrices[3]")==12,"array first-element prebinding canonicalizes to base name");
        int scalar=shader(store,0x8B31,"#version 450\nin float scalar; void main(){gl_Position=vec4(scalar);}");
        int scalarProgram=program(store,scalar,f);
        check(store.getAttribLocation(scalarProgram,"scalar")==0&&store.getAttribLocation(scalarProgram,"scalar[0]")==-1,"real scalar input has no array element zero");
        for(String body:List.of("gl_Position=vec4(0);gl_PointSize=3.0;","gl_Position=vec4(gl_PointSize);")) {
            int pointSize=store.createShader(0x8B31);store.shaderSource(pointSize,"#version 450\nvoid main(){"+body+"}");store.compileShader(pointSize);
            check(store.getShaderi(pointSize,0x8B81)==0&&store.getShaderInfoLog(pointSize,65536).contains("fixed-size points only"),"user programmable point size must be rejected explicitly");
        }
        System.out.println("PASS native active vertex attributes, explicit/prebind/auto priority, contiguous ranges, matrix/array metadata and relink APIs");
    }
    private static void testSamplerTypes(GlShaderProgramStore store) {
        int vertex=shader(store,0x8B31,"#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}");
        for(var type:net.vulkanmod.integration.opengl.shader.GlSamplerType.values()) {
            String coordinate=switch(type.target()) {
                case 0x0DE0 -> type.shadow()?"vec3(0.25,0,0.75)":"0.25";
                case 0x0DE1 -> type.shadow()?"vec3(0.25,0.5,0.75)":"vec2(0.25,0.5)";
                case 0x8C1A -> type.shadow()?"vec4(0.25,0.5,0,0.75)":"vec3(0.25,0.5,0)";
                case 0x8513 -> type.shadow()?"vec4(1,0.25,0.5,0.75)":"vec3(1,0.25,0.5)";
                default -> "vec3(0.25,0.5,0.75)";
            };
            // Buffer textures have no filtered lookup: texelFetch is their only access.
            boolean ms = type.target() == 0x9100 || type.target() == 0x9102;
            String lookup = switch (type.target()) {
                case 0x9100 -> "texelFetch(image,ivec2(1),0)";
                case 0x9102 -> "texelFetch(image,ivec3(1),0)";
                default -> type.buffer() ? "texelFetch(image,3)" : "texture(image," + coordinate + ")";
            };
            int fragment=shader(store,0x8B30,"#version 330 core\nuniform "+type.glsl()+" image; out vec4 color; void main(){color=vec4("+lookup+");}");
            int p=program(store,vertex,fragment);store.useProgram(p);var exe=store.currentExecutable();
            check(exe.samplers().size()==1,"one native active sampler "+type);
            var sampler=exe.samplers().get(0);
            check(sampler.type().equals(type.glsl())&&sampler.target()==type.target()&&sampler.typeInfo()==type,"real sampler type/target "+sampler);
            check(sampler.integer()==type.integer()&&sampler.unsigned()==type.unsigned()&&sampler.shadow()==type.shadow(),"numeric/shadow metadata "+type);
            check(sampler.image().dim()==type.dim()&&sampler.image().arrayed()==type.arrayed()&&sampler.image().depth()==(type.shadow()?1:0),"actual OpTypeImage dimensions "+type);
            check(sampler.image().numericType()==type.numericType()&&sampler.image().width()==32&&sampler.image().multisampled()==ms,"actual sampled scalar type "+type);
            check(sampler.stages()==16,"optimized unused vertex prefix absent "+type);
            var reflected=net.vulkanmod.integration.opengl.shader.GlSamplerReflection.reflect(exe.fragmentSpirv());
            check(reflected.get(sampler.binding()).equals(sampler.image()),"metadata comes from emitted SPIRV "+type);
            check(net.vulkanmod.integration.opengl.shader.GlSamplerReflection.reflect(exe.vertexSpirv()).isEmpty(),"unused stage descriptors removed "+type);
            int location=store.getUniformLocation(p,"image");check(location!=-1,"active sampler location "+type);
            store.uniformInts(location,7);check(exe.samplerUnit("image")==7&&exe.samplerUnitsCompatible(),"sampler type-independent unit setting "+type);
            store.linkProgram(p);check(store.getProgrami(p,0x8B82)==1,store.getProgramInfoLog(p,65536));
            check(store.currentExecutable().samplerUnit("image")==0,"sampler relink resets unit "+type);
        }
        int crossVertex=shader(store,0x8B31,"#version 330 core\nuniform sampler2DArray sharedImage;void main(){gl_Position=texture(sharedImage,vec3(.5,.5,0));}");
        int crossFragment=shader(store,0x8B30,"#version 330 core\nuniform sampler2DArray sharedImage;out vec4 color;void main(){color=texture(sharedImage,vec3(.5,.5,0));}");
        int crossProgram=program(store,crossVertex,crossFragment);store.useProgram(crossProgram);
        var shared=store.currentExecutable().samplers().get(0);
        check(store.currentExecutable().samplers().size()==1&&shared.stages()==17,"same sampler merges actual vertex/fragment evidence");
        check(net.vulkanmod.integration.opengl.shader.GlSamplerReflection.reflect(store.currentExecutable().vertexSpirv()).get(shared.binding()).equals(shared.image())&&
                net.vulkanmod.integration.opengl.shader.GlSamplerReflection.reflect(store.currentExecutable().fragmentSpirv()).get(shared.binding()).equals(shared.image()),"both real stage image types prove merged sampler");
        int conditional=shader(store,0x8B30,"#version 330 core\n#define ACTIVE_TYPE sampler3D\n#if 0\nuniform samplerCube ignored;\n#endif\nuniform ACTIVE_TYPE actual;out vec4 color;void main(){color=texture(actual,vec3(.5));}");
        int conditionalProgram=program(store,vertex,conditional);store.useProgram(conditionalProgram);
        check(store.currentExecutable().samplers().size()==1&&store.currentExecutable().samplers().get(0).type().equals("sampler3D"),"preprocessed macro type reflected from real SPIRV");
        check(store.getUniformLocation(conditionalProgram,"ignored")==-1,"disabled source branch not reflected");
        int conflictV=shader(store,0x8B31,"#version 330 core\nuniform sampler3D sharedImage;void main(){gl_Position=texture(sharedImage,vec3(.5));}");
        int conflict=store.createProgram();store.attachShader(conflict,conflictV);store.attachShader(conflict,crossFragment);store.linkProgram(conflict);
        check(store.getProgrami(conflict,0x8B82)==0&&store.getProgramInfoLog(conflict,65536).contains("uniform stage type mismatch"),"cross-stage sampler type conflict fails link");
        byte[] nativeBytes=store.currentExecutable().fragmentSpirv();
        for(byte[] malformed:List.of(new byte[0],new byte[19],java.util.Arrays.copyOf(nativeBytes,nativeBytes.length-1))) {
            try{net.vulkanmod.integration.opengl.shader.GlSamplerReflection.reflect(malformed);throw new AssertionError("bad SPIRV accepted");}
            catch(IllegalArgumentException expected){check(expected.getMessage().contains("SPIR-V"),"malformed native reflection rejected");}
        }
        byte[] invalidInstruction=nativeBytes.clone();ByteBuffer.wrap(invalidInstruction).order(ByteOrder.LITTLE_ENDIAN).putInt(20,0);
        try{net.vulkanmod.integration.opengl.shader.GlSamplerReflection.reflect(invalidInstruction);throw new AssertionError("zero instruction accepted");}
        catch(IllegalArgumentException expected){check(true,"zero instruction length rejected");}
        int dead=shader(store,0x8B30,"#version 330 core\nuniform sampler2D image; uniform sampler3D unused; out vec4 color;void main(){vec4 ignored=texture(image,vec2(0));color=vec4(1);}");
        int dp=program(store,vertex,dead);store.useProgram(dp);
        check(store.currentExecutable().samplers().isEmpty(),"optimized real SPIRV removes dead sampling and unused declarations");
        check(store.getUniformLocation(dp,"image")==-1&&store.getUniformLocation(dp,"unused")==-1,"dead sampler locations absent");
        int mixed=shader(store,0x8B30,"#version 330 core\nuniform sampler2D first;uniform sampler3D second;out vec4 color;void main(){color=texture(first,vec2(.5))+texture(second,vec3(.5));}");
        int mp=program(store,vertex,mixed);store.useProgram(mp);var me=store.currentExecutable();
        check(!me.samplerUnitsCompatible(),"different sampler types conflict at default shared unit");
        store.uniformInts(store.getUniformLocation(mp,"second"),1);check(me.samplerUnitsCompatible(),"different units resolve type conflict");
        int same=shader(store,0x8B30,"#version 330 core\nuniform samplerCube first;uniform samplerCube second;out vec4 color;void main(){color=texture(first,vec3(1))+texture(second,vec3(1));}");
        int sp=program(store,vertex,same);store.useProgram(sp);check(store.currentExecutable().samplerUnitsCompatible(),"same sampler type may share unit");
        for(String type:List.of("sampler1DArray","sampler2DRect")) {
            int f=shader(store,0x8B30,"#version 330 core\nuniform "+type+" image;out vec4 color;void main(){color=vec4(1);}");
            int p=store.createProgram();store.attachShader(p,vertex);store.attachShader(p,f);store.linkProgram(p);
            check(store.getProgrami(p,0x8B82)==0&&store.getProgramInfoLog(p,65536).contains("unsupported sampler"),"phase two sampler rejected "+type);
        }
        for(String array:List.of("[1]","[2]")) {
            int f=shader(store,0x8B30,"#version 330 core\nuniform sampler2D image"+array+";out vec4 color;void main(){color=texture(image[0],vec2(.5));}");
            int p=store.createProgram();store.attachShader(p,vertex);store.attachShader(p,f);store.linkProgram(p);
            check(store.getProgrami(p,0x8B82)==0&&store.getProgramInfoLog(p,65536).contains("sampler arrays"),"sampler array explicitly limited "+array);
        }
        int impossible=store.createShader(0x8B30);store.shaderSource(impossible,"#version 330 core\nuniform sampler3DShadow nonexistent;out vec4 color;void main(){color=vec4(1);}");store.compileShader(impossible);
        check(store.getShaderi(impossible,0x8B81)==0,"GLSL has no sampler3DShadow");
        check(net.vulkanmod.integration.opengl.shader.GlSamplerType.fromGlsl("sampler3DShadow")==null,"no invented sampler type metadata");
        System.out.println("PASS real shaderc sampler target types, optimized activity, SPIR-V image evidence and unit conflicts");
    }
    private static void testFragmentOutputs(GlShaderProgramStore store) {
        int v=shader(store,0x8B31,"#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}");
        int f=shader(store,0x8B30,"#version 330 core\nout vec4 automatic;layout(location=3) out ivec4 explicitColor;out uvec2 bound;out float unused;void main(){automatic=vec4(1);explicitColor=ivec4(2);bound=uvec2(3);}");
        int p=store.createProgram();
        apiError(0x502,()->store.getFragDataLocation(p,"bound"),"unlinked fragment query");
        apiError(0x501,()->store.bindFragDataLocation(p,-1,"bound"),"negative color number");
        apiError(0x501,()->store.bindFragDataLocation(p,8,"bound"),"color minimum limit boundary");
        apiError(0x501,()->store.bindFragDataLocation(p,0,null),"null fragment prebinding");
        apiError(0x502,()->store.bindFragDataLocation(p,0,"gl_FragColor"),"reserved fragment name");
        apiError(0x502,()->store.bindFragDataLocation(v,0,"bound"),"shader is not fragment program");
        apiError(0x502,()->store.bindFragDataLocation(Integer.MAX_VALUE,0,"bound"),"unknown program prebinding");
        apiError(0x502,()->store.getFragDataLocation(Integer.MAX_VALUE,"bound"),"unknown program query");
        store.bindFragDataLocation(p,1,"explicitColor");store.bindFragDataLocation(p,5,"bound");
        store.bindFragDataLocation(p,5,"unused");store.bindFragDataLocation(p,5,"neverDeclared");
        store.attachShader(p,v);store.attachShader(p,f);store.linkProgram(p);
        check(store.getProgrami(p,0x8B82)==1,store.getProgramInfoLog(p,65536));store.useProgram(p);
        var exe=store.currentExecutable();
        check(store.getFragDataLocation(p,"explicitColor")==3,"explicit fragment location overrides API");
        check(store.getFragDataLocation(p,"bound")==5,"prebinding overrides automatic assignment");
        check(store.getFragDataLocation(p,"automatic")==0,"automatic finds first unused output");
        check(store.getFragDataLocation(p,"unused")==-1&&store.getFragDataLocation(p,"neverDeclared")==-1,"inactive same binding does not cause overlap");
        check(store.getFragDataLocation(p,"automatic[0]")==-1&&store.getFragDataLocation(p,"gl_FragDepth")==-1,"nonarray and builtin output lookup");
        apiError(0x501,()->store.getFragDataLocation(p,null),"null fragment query");
        apiError(0x502,()->store.getFragDataLocation(v,"bound"),"shader fragment query");
        check(exe.fragmentOutputs().size()==3,"actual optimized output count");
        var actual=net.vulkanmod.integration.opengl.shader.GlFragmentOutputReflection.reflect(exe.fragmentSpirv());
        for(var output:exe.fragmentOutputs()) {
            var reflected=actual.get(output.location());
            check(reflected!=null&&reflected.index()==output.index()&&reflected.type().equals(output.type())&&reflected.count()==output.count(),"metadata matches actual final SPIRV "+output);
            check(output.index()==0,"dual source not silently accepted");
            check(output.numericType()==(output.name().equals("automatic")?0:output.name().equals("explicitColor")?1:2),"float/signed/unsigned output metadata");
        }
        store.bindFragDataLocation(p,6,"bound");
        check(store.getFragDataLocation(p,"bound")==5&&store.currentExecutable()==exe,"binding changes deferred until relink");
        store.linkProgram(p);check(store.getProgrami(p,0x8B82)==1,store.getProgramInfoLog(p,65536));
        check(store.getFragDataLocation(p,"bound")==6&&store.currentExecutable().generation()>exe.generation(),"successful relink applies output binding");
        var retained=store.currentExecutable();
        store.bindFragDataLocation(p,0,"bound");store.bindFragDataLocation(p,0,"automatic");store.linkProgram(p);
        check(store.getProgrami(p,0x8B82)==0&&store.getProgramInfoLog(p,65536).contains("overlap"),"active output aliases fail link");
        check(store.currentExecutable()==retained&&store.isExecutableLive(retained),"failed relink retains selected old executable");
        apiError(0x502,()->store.getFragDataLocation(p,"bound"),"failed-link fragment query rejected");
        int arrayF=shader(store,0x8B30,"#version 330 core\nout vec4 colors[2];out uint scalar;void main(){colors[0]=vec4(1);colors[1]=vec4(2);scalar=3u;}");
        int arrayP=store.createProgram();store.attachShader(arrayP,v);store.attachShader(arrayP,arrayF);store.bindFragDataLocation(arrayP,4,"colors[0]");store.linkProgram(arrayP);
        check(store.getProgrami(arrayP,0x8B82)==1,store.getProgramInfoLog(arrayP,65536));store.useProgram(arrayP);
        check(store.getFragDataLocation(arrayP,"colors")==4&&store.getFragDataLocation(arrayP,"colors[0]")==4&&store.getFragDataLocation(arrayP,"colors[1]")==5,"array fragment locations consecutive");
        check(store.getFragDataLocation(arrayP,"colors[2]")==-1&&store.getFragDataLocation(arrayP,"colors[-1]")==-1&&store.getFragDataLocation(arrayP,"colors[999999999999999]")==-1,"array output invalid elements absent");
        var colors=store.currentExecutable().fragmentOutputs().stream().filter(x->x.name().equals("colors")).findFirst().orElseThrow();
        check(colors.array()&&colors.count()==2&&colors.type().equals("vec4")&&colors.components()==4,"actual SPIRV output array type");
        store.bindFragDataLocation(arrayP,7,"colors");store.linkProgram(arrayP);
        check(store.getProgrami(arrayP,0x8B82)==0&&store.getProgramInfoLog(arrayP,65536).contains("8 draw-buffer"),"array binding range overflow link failure");
        int one=shader(store,0x8B30,"#version 330 core\nlayout(location=7) out vec2 only[1];void main(){only[0]=vec2(1);}");
        int oneP=program(store,v,one);store.useProgram(oneP);
        check(store.getFragDataLocation(oneP,"only[0]")==7&&store.currentExecutable().fragmentOutputs().get(0).array(),"single-element output array shape retained");
        int version150=store.createShader(0x8B30);store.shaderSource(version150,"#version 150\nlayout(location=1) out vec4 color;void main(){color=vec4(1);}");store.compileShader(version150);
        check(store.getShaderi(version150,0x8B81)==0&&store.getShaderInfoLog(version150,65536).contains("GLSL 330"),"GLSL150 retry cannot authorize explicit fragment locations");
        {   // GL 3.3 dual-source blending: index 1 is the second source of location 0, in real shaderc SPIR-V.
            int dual=shader(store,0x8B30,"#version 330 core\nlayout(location=0) out vec4 primary;\nlayout(location=0,index=1) out vec4 secondary;\n"
                    +"void main(){primary=vec4(1);secondary=vec4(0.5);}");
            int dp=program(store,v,dual);store.useProgram(dp);var de=store.currentExecutable();
            check(de.fragmentOutputs().size()==2,"both blend sources active: "+de.fragmentOutputs());
            check(store.getFragDataLocation(dp,"secondary")==0&&store.getFragDataIndex(dp,"secondary")==1
                    &&store.getFragDataIndex(dp,"primary")==0&&store.getFragDataIndex(dp,"missing")==-1,"layout index reflected by GetFragDataIndex");
            var reflected=net.vulkanmod.integration.opengl.shader.GlFragmentOutputReflection.reflect(de.fragmentSpirv());
            var second=reflected.get(net.vulkanmod.integration.opengl.shader.GlFragmentOutputReflection.key(0,1));
            check(second!=null&&second.location()==0&&second.index()==1&&reflected.get(0).index()==0,"final SPIR-V carries Index 1 at location 0: "+reflected);
            check(net.vulkanmod.integration.opengl.shader.GlFragmentOutputLimits.validateOutputLimit(de,1),"dual-source program fits one draw buffer");
            // API binding path: BindFragDataLocationIndexed before link.
            int plain=shader(store,0x8B30,"#version 330 core\nout vec4 a;\nout vec4 b;\nvoid main(){a=vec4(1);b=vec4(0);}");
            int ap=store.createProgram();store.attachShader(ap,v);store.attachShader(ap,plain);
            store.bindFragDataLocationIndexed(ap,0,0,"a");store.bindFragDataLocationIndexed(ap,0,1,"b");
            apiError(0x501,()->store.bindFragDataLocationIndexed(ap,1,1,"b"),"index 1 color beyond MAX_DUAL_SOURCE_DRAW_BUFFERS");
            apiError(0x501,()->store.bindFragDataLocationIndexed(ap,0,2,"b"),"index above 1");
            store.linkProgram(ap);check(store.getProgrami(ap,0x8B82)==1,store.getProgramInfoLog(ap,65536));
            check(store.getFragDataLocation(ap,"b")==0&&store.getFragDataIndex(ap,"b")==1&&store.getFragDataIndex(ap,"a")==0,"API indexed binding applied at link");
            // Index 1 beyond the dual-source draw buffer count is a link error, never a silent remap.
            int far=shader(store,0x8B30,"#version 330 core\nlayout(location=1,index=1) out vec4 s;\nlayout(location=0) out vec4 c;\nvoid main(){c=vec4(1);s=vec4(1);}");
            int fp=store.createProgram();store.attachShader(fp,v);store.attachShader(fp,far);store.linkProgram(fp);
            check(store.getProgrami(fp,0x8B82)==0&&store.getProgramInfoLog(fp,65536).contains("MAX_DUAL_SOURCE_DRAW_BUFFERS"),"index 1 at location 1 rejected");
        }
        StringBuilder declarations=new StringBuilder("#version 330 core\n"),writes=new StringBuilder();
        for(int i=0;i<8;i++){declarations.append("out vec4 color").append(i).append("; ");writes.append("color").append(i).append("=vec4(").append(i).append(");");}
        int eight=shader(store,0x8B30,declarations+"void main(){"+writes+"}");int eightP=program(store,v,eight);store.useProgram(eightP);
        check(store.currentExecutable().fragmentOutputs().size()==8,"eight real fragment outputs supported");
        for(int i=0;i<8;i++)check(store.getFragDataLocation(eightP,"color"+i)==i,"automatic eight output location "+i);
        System.out.println("PASS real shaderc MRT output reflection, explicit/prebind/auto locations, integer types, arrays and relink semantics");
    }
    private static void testObjectIdentificationAndDetach() {
        try(var store=new GlShaderProgramStore()) {
            check(!store.isShader(0)&&!store.isProgram(0),"zero identifies neither object type");
            check(!store.isShader(Integer.MAX_VALUE)&&!store.isProgram(Integer.MAX_VALUE),"unknown names return false");
            int vertex=shader(store,0x8B31,"#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}");
            int fragment=shader(store,0x8B30,"#version 330 core\nout vec4 color;void main(){color=vec4(1);}");
            int first=program(store,vertex,fragment),second=program(store,vertex,fragment);
            check(store.isShader(vertex)&&store.isShader(fragment),"created compiled shader objects identified");
            check(store.isProgram(first)&&store.isProgram(second),"created linked program objects identified");
            check(!store.isProgram(vertex)&&!store.isShader(first),"wrong object type returns false without error");
            int neverAttached=store.createShader(0x8B30);
            apiError(0x501,()->store.detachShader(Integer.MAX_VALUE,vertex),"unknown detach program");
            apiError(0x501,()->store.detachShader(first,Integer.MAX_VALUE),"unknown detach shader");
            apiError(0x501,()->store.detachShader(0,vertex),"zero detach program");
            apiError(0x501,()->store.detachShader(first,0),"zero detach shader");
            apiError(0x502,()->store.detachShader(vertex,fragment),"detach program is shader object");
            apiError(0x502,()->store.detachShader(first,second),"detach shader is program object");
            apiError(0x502,()->store.detachShader(first,neverAttached),"detach unattached valid shader");
            check(store.getProgrami(first,0x8B85)==2&&store.getProgrami(second,0x8B85)==2,"failed detaches preserve attachments");
            store.useProgram(first);var executable=store.currentExecutable();long generation=executable.generation();
            store.deleteShader(vertex);
            check(store.isShader(vertex)&&store.getShaderi(vertex,0x8B80)==1,"delete-marked attached shader remains an object");
            store.detachShader(first,vertex);
            check(store.isShader(vertex),"other program retains shared delete-marked shader");
            check(store.getProgrami(first,0x8B85)==1&&store.getProgrami(second,0x8B85)==2,"only selected attachment removed");
            check(store.getProgrami(first,0x8B82)==1&&store.currentExecutable()==executable&&executable.generation()==generation,
                    "detach preserves linked status executable and generation");
            store.detachShader(second,vertex);
            check(!store.isShader(vertex),"last detach releases delete-marked shader name");
            check(store.getProgrami(second,0x8B85)==1,"second shared attachment removed");
            apiError(0x501,()->store.detachShader(second,vertex),"freed shader cannot be detached again");
            store.detachShader(first,fragment);
            check(store.isShader(fragment)&&store.getProgrami(first,0x8B85)==0,"unmarked detached shader remains object");
            check(store.getProgrami(first,0x8B82)==1&&store.currentExecutable()==executable,"detaching every shader leaves old linked executable usable");
            store.linkProgram(first);
            check(store.getProgrami(first,0x8B82)==0,"next link uses new empty attachment set and fails");
            check(store.currentExecutable()==executable&&store.isExecutableLive(executable)&&executable.generation()==generation,
                    "failed relink retains selected old executable identity");
            apiError(0x502,()->store.useProgram(first),"cannot newly select failed-link program");
            store.useProgram(second);var secondExecutable=store.currentExecutable();
            store.deleteProgram(second);
            check(store.isProgram(second)&&store.getProgrami(second,0x8B80)==1,"selected delete-marked program remains object");
            store.deleteShader(fragment);
            check(store.isShader(fragment),"selected deleted program keeps its attached shader reference");
            store.detachShader(second,fragment);
            check(!store.isShader(fragment)&&store.isProgram(second),"last detach frees shader without retiring selected program");
            check(store.currentExecutable()==secondExecutable&&store.getProgrami(second,0x8B82)==1,"selected program executable survives detach");
            store.useProgram(0);
            check(!store.isProgram(second)&&!store.isExecutableLive(secondExecutable),"use zero retires selected deleted program");
            store.deleteProgram(first);store.deleteShader(neverAttached);
            check(!store.isProgram(first)&&!store.isShader(neverAttached),"unselected program and unattached shader delete immediately");
        }
        System.out.println("PASS shader/program identification and detach reference lifetime semantics");
    }
    private static void testSourceAndAttachmentQueries(){
        try(var store=new GlShaderProgramStore()){
            int shader=store.createShader(0x8B31),program=store.createProgram(),other=store.createProgram();
            check(store.getShaderSource(shader).isEmpty()&&store.getShaderi(shader,0x8B88)==0,"new shader has empty source and zero source length");
            store.shaderSource(shader,"");check(store.getShaderSource(shader).isEmpty()&&store.getShaderi(shader,0x8B88)==0,"explicit empty source remains zero length");
            String original="#version 150\n// 中文😀\nvoid main(){gl_Position=vec4(0,0,0,1);}";
            store.shaderSource(shader,original);check(store.getShaderSource(shader).equals(original),"original source before compile");
            store.compileShader(shader);check(store.getShaderi(shader,0x8B81)==1,store.getShaderInfoLog(shader,65536));
            check(store.getShaderSource(shader).equals(original)&&store.getShaderSource(shader).startsWith("#version 150"),"source query does not expose translated GLSL330 after version-floor retry");
            check(store.getShaderi(shader,0x8B88)==original.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+1,"source length counts UTF8 bytes including terminator");
            apiError(0x501,()->store.getShaderSource(Integer.MAX_VALUE),"source unknown shader");
            apiError(0x502,()->store.getShaderSource(program),"source wrong object type");
            apiError(0x501,()->store.getAttachedShaders(Integer.MAX_VALUE),"attached unknown program");
            apiError(0x502,()->store.getAttachedShaders(shader),"attached wrong object type");
            check(store.getAttachedShaders(program).length==0,"new program snapshot empty");
            int fragment=store.createShader(0x8B30);store.attachShader(program,shader);store.attachShader(program,fragment);store.attachShader(other,shader);
            int[] snapshot=store.getAttachedShaders(program);check(Arrays.equals(snapshot,new int[]{shader,fragment}),"snapshot contains actual attached ids");
            snapshot[0]=-7;check(store.getAttachedShaders(program)[0]==shader,"snapshot is detached from live attachment store");
            store.deleteShader(shader);check(Arrays.equals(store.getAttachedShaders(program),new int[]{shader,fragment}),"delete-marked attached shader remains in snapshot");
            store.detachShader(program,shader);check(Arrays.equals(store.getAttachedShaders(program),new int[]{fragment})&&Arrays.equals(store.getAttachedShaders(other),new int[]{shader}),"detach updates only target program snapshot");
            store.detachShader(other,shader);check(!store.isShader(shader)&&store.getAttachedShaders(other).length==0,"last detach frees marked shader and snapshot updates");
            store.shaderSource(fragment,"A\0B");check(store.getShaderSource(fragment).equals("A\0B")&&store.getShaderi(fragment,0x8B88)==4,"explicit source NUL preserved in stored bytes");
        }
        System.out.println("PASS original shader source and real attachment snapshot queries");
    }
    private static void testCanonicalParameterValues(){
        try(var store=new GlShaderProgramStore()){
            int shader=store.createShader(0x8B31),program=store.createProgram();
            int[] shaderNames={0x8B81,0x8B80,0x8B84,0x8B88,0x8B4F};
            for(int pname:shaderNames)check(store.getShaderParameter(shader,pname)==store.getShaderi(shader,pname),"shader canonical existing pname "+pname);
            int[] programNames={0x8B82,0x8B80,0x8B84,0x8B85,0x8B86};
            for(int pname:programNames)check(store.getProgramParameter(program,pname)==store.getProgrami(program,pname),"program canonical existing pname "+pname);
            apiError(0x502,()->store.getShaderParameter(program,0x8B81),"shader query wrong object kind");
            apiError(0x502,()->store.getProgramParameter(shader,0x8B82),"program query wrong object kind");
            apiError(0x501,()->store.getShaderParameter(Integer.MAX_VALUE,0),"shader name before pname");
            apiError(0x501,()->store.getProgramParameter(Integer.MAX_VALUE,0),"program name before pname");
            apiError(0x500,()->store.getShaderParameter(shader,0),"shader unknown pname");
            check(store.getProgramParameter(program,0x8B83)==0,"validation status starts false until validation");
            apiError(0x500,()->store.getProgramParameter(program,0),"unknown program pname rejected");
            store.shaderSource(shader,"#version 330 core\ninvalid shader");store.compileShader(shader);
            check(store.getShaderParameter(shader,0x8B81)==0&&store.getShaderParameter(shader,0x8B84)>0,"compile failure actual parameter values");
            store.attachShader(program,shader);store.linkProgram(program);
            check(store.getProgramParameter(program,0x8B82)==0&&store.getProgramParameter(program,0x8B84)>0&&store.getProgramParameter(program,0x8B85)==1,"failed link actual status log attachment parameters");
            store.deleteShader(shader);check(store.getShaderParameter(shader,0x8B80)==1,"pending shader delete parameter");
            store.deleteProgram(program);check(!store.isShader(shader),"parameter queries do not retain shader lifetime");
        }
        System.out.println("PASS canonical shader/program supported parameter source and errors");
    }
    private static void testCheckedCreationChain(){
        try(var store=new GlShaderProgramStore()){
            int vertex=store.createShader(0x8B31),fragment=store.createShader(0x8B30),program=store.createProgram();
            apiError(0x502,()->store.validateShaderObject(program),"creation shader validation wrong-kind");
            apiError(0x501,()->store.validateShaderObject(Integer.MAX_VALUE),"creation shader validation unknown");
            apiError(0x502,()->store.compileShaderChecked(program),"checked compile wrong-kind");
            apiError(0x502,()->store.linkProgramChecked(vertex),"checked link wrong-kind");
            apiError(0x502,()->store.attachShaderChecked(vertex,fragment),"checked attach program wrong-kind");
            apiError(0x502,()->store.attachShaderChecked(program,program),"checked attach shader wrong-kind");
            store.shaderSource(vertex,"#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}");store.compileShaderChecked(vertex);
            store.shaderSource(fragment,"#version 330 core\nout vec4 color;void main(){color=vec4(1);}");store.compileShaderChecked(fragment);
            store.attachShaderChecked(program,vertex);store.attachShaderChecked(program,fragment);store.linkProgramChecked(program);store.useProgramChecked(program);
            check(store.getProgrami(program,0x8B82)==1&&store.currentProgram()==program,"checked creation chain links and selects actual shaderc executable");
            var executable=store.currentExecutable();
            apiError(0x502,()->store.useProgramChecked(vertex),"checked use shader wrong-kind");
            apiError(0x501,()->store.useProgramChecked(Integer.MAX_VALUE),"checked use unknown program");
            check(store.currentProgram()==program&&store.currentExecutable()==executable,"failed checked use preserves selected executable");
            apiError(0x502,()->store.attachShaderChecked(program,vertex),"checked attach duplicate");
            check(store.getProgrami(program,0x8B85)==2,"failed attach preserves references");
            store.shaderSource(fragment,"#version 330 core\ninvalid code");store.compileShaderChecked(fragment);
            check(store.getShaderi(fragment,0x8B81)==0,"real compile failure is status, not API exception");
            store.linkProgramChecked(program);check(store.getProgrami(program,0x8B82)==0&&store.currentExecutable()==executable,"real failed link status retains old selected executable");
            store.useProgramChecked(0);store.deleteProgramChecked(program);store.deleteShaderChecked(vertex);store.deleteShaderChecked(fragment);
            apiError(0x502,()->store.deleteShaderChecked(store.createProgram()),"checked delete shader wrong-kind");
        }
        System.out.println("PASS checked shader program creation chain and failed-state preservation");
    }
    private static void checkSquareData(ByteBuffer data,int dimension,int element,float[] values,boolean transpose,String label){
        int base=element*dimension*16;
        for(int column=0;column<dimension;column++)for(int row=0;row<4;row++) {
            float expected=row<dimension?values[transpose?row*dimension+column:column*dimension+row]:0;
            check(Float.floatToRawIntBits(data.getFloat(base+column*16+row*4))==Float.floatToRawIntBits(expected),label+" std140 element/column/row "+element+"/"+column+"/"+row);
        }
    }
    private static void testSquareMatrixSetters(){
        try(var store=new GlShaderProgramStore()){
            int fragment=shader(store,0x8B30,"#version 330 core\nout vec4 color;void main(){color=vec4(1);}");
            for(int dimension=2;dimension<=4;dimension++){
                String vector="vec"+dimension+"(1)";
                String expression="M[0]*"+vector+"+M[1]*"+vector;
                String position=dimension==2?"vec4("+expression+",0,1)":dimension==3?"vec4("+expression+",1)":expression;
                int vertex=shader(store,0x8B31,"#version 330 core\nuniform mat"+dimension+" M[2];void main(){gl_Position="+position+";}");
                int program=program(store,vertex,fragment);store.useProgram(program);var executable=store.currentExecutable();int location=store.getUniformLocation(program,"M");
                check(location>=0&&store.getUniformLocation(program,"M[0]")==location,"matrix array base location");
                check(store.getUniformLocation(program,"M[1]")==location+1,"matrix array element positions are contiguous");
                int components=dimension*dimension;float[] first=new float[components],second=new float[components],both=new float[2*components];
                for(int i=0;i<components;i++){first[i]=i+1;second[i]=100+i;both[i]=first[i];both[components+i]=second[i];}
                store.uniformMatrix(location,dimension,2,false,both);
                checkSquareData(executable.uniformData(),dimension,0,first,false,"initial first");checkSquareData(executable.uniformData(),dimension,1,second,false,"initial second");
                float[] replacement=new float[components];for(int i=0;i<components;i++)replacement[i]=200+i;
                store.uniformMatrix(location,dimension,1,true,replacement);
                checkSquareData(executable.uniformData(),dimension,0,replacement,true,"partial transpose first");checkSquareData(executable.uniformData(),dimension,1,second,false,"partial preserves trailing element");
                store.uniformMatrix(location,dimension,3,false,both); // GL ignores values beyond declared array end.
                checkSquareData(executable.uniformData(),dimension,0,first,false,"overcount first");checkSquareData(executable.uniformData(),dimension,1,second,false,"overcount clipped second");
                byte[] snapshot=new byte[executable.uniformSize()];executable.uniformData().get(snapshot);
                store.uniformMatrix(location,dimension,0,false,(float[])null);
                store.uniformMatrix(-1,dimension,1,false,(float[])null);
                byte[] after=new byte[snapshot.length];executable.uniformData().get(after);check(Arrays.equals(snapshot,after),"count zero and location minus one leave all bytes unchanged");
                final int d=dimension;
                apiError(0x501,()->store.uniformMatrix(-1,d,-1,false,(float[])null),"negative count validated even at ignored location");
                apiError(0x502,()->store.uniformMatrix(location,d==2?3:2,1,false,first),"wrong matrix dimension rejected");
                apiError(0x501,()->store.uniformMatrix(location,d,1,false,new float[1]),"short explicit matrix input rejected");
                executable.uniformData().get(after);check(Arrays.equals(snapshot,after),"failed matrix writes preserve whole store");
                FloatBuffer input=FloatBuffer.allocate(components+2);input.position(1);input.put(first).put(999);input.flip().position(1);
                store.uniformMatrix(location,dimension,false,input);check(input.position()==1&&input.limit()==components+2,"heap matrix input position and trailing remainder preserved");
                checkSquareData(executable.uniformData(),dimension,0,first,false,"heap floor-count first");
                store.linkProgram(program);check(store.getProgrami(program,0x8B82)==1,store.getProgramInfoLog(program,65536));
                apiError(0x502,()->store.uniformMatrix(location,d,1,false,first),"successful relink invalidates matrix locations");
                int newLocation=store.getUniformLocation(program,"M");store.useProgram(0);
                apiError(0x502,()->store.uniformMatrix(newLocation,d,1,false,first),"no current program matrix update rejected");
            }
            int scalarVertex=shader(store,0x8B31,"#version 330 core\nuniform mat2 M;void main(){gl_Position=vec4(M*vec2(1),0,1);}");
            int scalarProgram=program(store,scalarVertex,fragment);store.useProgram(scalarProgram);int scalar=store.getUniformLocation(scalarProgram,"M");
            apiError(0x502,()->store.uniformMatrix(scalar,2,2,false,new float[8]),"non-array matrix count two is an error rather than clipped");
        }
        System.out.println("PASS square matrix counts, transpose, std140 padding and partial array writes");
    }
    private static void testTypedUniformClosure(){
        try(var store=new GlShaderProgramStore()){
            int vertex=shader(store,0x8B31,"#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}");
            for(int components=1;components<=4;components++){
                String f=components==1?"float":"vec"+components,i=components==1?"int":"ivec"+components,u=components==1?"uint":"uvec"+components;
                String suffix=components==1?"":".x";
                int fragment=shader(store,0x8B30,"#version 330 core\nuniform "+f+" F[2];uniform "+i+" I[2];uniform "+u+" U[2];out vec4 color;void main(){color=vec4(F[0]"+suffix+"+F[1]"+suffix+"+float(I[0]"+suffix+"+I[1]"+suffix+")+float(U[0]"+suffix+"+U[1]"+suffix+"));}");
                int p=program(store,vertex,fragment);store.useProgram(p);int lf=store.getUniformLocation(p,"F"),li=store.getUniformLocation(p,"I"),lu=store.getUniformLocation(p,"U");
                float[] fv=new float[components*2];int[] iv=new int[components*2],uv=new int[components*2];
                for(int n=0;n<fv.length;n++){fv[n]=n%2==0?1.75f:-1.75f;iv[n]=-30-n;uv[n]=n%2==0?-1:Integer.MIN_VALUE;}
                store.uniformFloatVector(lf,components,2,fv);store.uniformIntVector(li,components,2,iv);store.uniformUIntVector(lu,components,2,uv);
                check(Arrays.equals(store.getUniformFloats(p,store.getUniformLocation(p,"F[1]")),Arrays.copyOfRange(fv,components,2*components)),"float vector array element round trip "+components);
                check(Arrays.equals(store.getUniformInts(p,store.getUniformLocation(p,"I[1]")),Arrays.copyOfRange(iv,components,2*components)),"signed vector array element round trip "+components);
                check(Arrays.equals(store.getUniformUInts(p,store.getUniformLocation(p,"U[1]")),Arrays.copyOfRange(uv,components,2*components)),"uint high bits preserved "+components);
                check(store.getUniformInts(p,lf)[0]==2,"float-to-int nearest conversion "+components);
                if(components>1)check(store.getUniformInts(p,lf)[1]==-2,"negative float-to-int nearest conversion");
                float[] replacement=new float[components];Arrays.fill(replacement,9);store.uniformFloatVector(lf+1,components,1,replacement);
                check(Arrays.equals(store.getUniformFloats(p,lf),Arrays.copyOf(fv,components)),"element write preserves previous element");
                check(Arrays.equals(store.getUniformFloats(p,lf+1),replacement),"contiguous array location writes selected element");
                int index=store.uniformIndices(p,List.of("F[0]"))[0];var active=store.activeUniform(p,index);
                check(active.blockIndex()==-1&&active.offset()==-1&&active.arrayStride()==-1&&active.matrixStride()==-1,"default uniform hides synthetic UBO layout");
                final int c=components;apiError(0x502,()->store.uniformIntVector(lu,c,1,new int[c]),"signed setter cannot write unsigned uniform");
            }
            for(int[] shape:new int[][]{{2,3},{3,2},{4,3},{3,4}}){
                int cols=shape[0],rows=shape[1];int fragment=shader(store,0x8B30,"#version 330 core\nuniform mat"+cols+"x"+rows+" M[2];out vec4 color;void main(){color=vec4(M[0][0][0]+M[1]["+(cols-1)+"]["+(rows-1)+"]);}");
                int p=program(store,vertex,fragment);store.useProgram(p);int l=store.getUniformLocation(p,"M");float[] input=new float[cols*rows*2];for(int n=0;n<input.length;n++)input[n]=n+1;
                store.uniformMatrix(l,cols,rows,2,true,input);float[] expected=new float[cols*rows];for(int c=0;c<cols;c++)for(int r=0;r<rows;r++)expected[c*rows+r]=input[r*cols+c];
                check(Arrays.equals(store.getUniformFloats(p,l),expected),"nonsquare transpose column-major getter "+cols+"x"+rows);
                ByteBuffer packed=store.currentExecutable().uniformData();check(packed.getFloat(16)==expected[rows],"nonsquare actual std140 column stride");
                check(decorations(store.currentExecutable().fragmentSpirv()).stream().anyMatch(d->d.kind==7&&d.value==16),"native SPIRV confirms nonsquare matrix stride");
            }
            int initialized=shader(store,0x8B30,"#version 330 core\nuniform int divided=(3/2)*2;uniform uint wrapped=4294967295u*4294967295u;uniform mat2x3 A=mat2x3(1.0);uniform mat3x2 B=mat3x2(1.0);out vec4 color;void main(){color=vec4(float(divided)+float(wrapped)+A[0][0]+B[2][1]);}");
            int initP=program(store,vertex,initialized);store.useProgram(initP);
            check(store.getUniformInts(initP,store.getUniformLocation(initP,"divided"))[0]==2,"native initializer integer division is typed");
            check(store.getUniformUInts(initP,store.getUniformLocation(initP,"wrapped"))[0]==1,"native initializer uint multiplication wraps to 32 bits");
            check(Arrays.equals(store.getUniformFloats(initP,store.getUniformLocation(initP,"A")),new float[]{1,0,0,0,1,0}),"mat2x3 scalar constructor diagonal");
            check(Arrays.equals(store.getUniformFloats(initP,store.getUniformLocation(initP,"B")),new float[]{1,0,0,1,0,0}),"mat3x2 scalar constructor diagonal without out of bounds");
            int reflectionF=shader(store,0x8B30,"#version 330 core\nuniform vec2 one[1];uniform float inactive;layout(std140) uniform Audit {vec4 used;float unused;};out vec4 color;void main(){color=used+vec4(one[0],0,1);}");
            int rp=program(store,vertex,reflectionF);store.useProgram(rp);var old=store.currentExecutable();
            check(store.getUniformLocation(rp,"one[0]")==store.getUniformLocation(rp,"one")&&store.getUniformLocation(rp,"one[1]")==-1,"array of one preserves array shape");
            check(store.getUniformLocation(rp,"inactive")==-1&&store.uniformIndices(rp,List.of("inactive"))[0]==-1,"ordinary inactive uniform filtered by actual native loads");
            int block=store.getUniformBlockIndex(rp,"Audit");int[] members=store.activeUniformBlockProperty(rp,block,0x8A43);check(members.length==2,"std140 unused member remains active");
            boolean unused=false;for(int member:members){var a=store.activeUniform(rp,member);unused|=a.name().endsWith("unused");check(a.blockIndex()==block&&a.offset()>=0,"external std140 actual offset and block index");}check(unused,"std140 unused member appears in native reflection");
            store.shaderSource(reflectionF,"#version 330 core\ninvalid shader");store.compileShader(reflectionF);store.linkProgram(rp);
            check(store.currentExecutable()==old&&store.getProgrami(rp,0x8B82)==0,"failed relink keeps old executable separate");
            check(store.getProgrami(rp,0x8B86)==0&&store.getUniformBlockIndex(rp,"Audit")==-1,"failed-link query database does not borrow old uniforms");
        }
        System.out.println("PASS typed vectors arrays nonsquare matrices native initializers and real uniform reflection");
    }
    private static void testFragmentCoordinates(GlShaderProgramStore store) {
        int vertex = shader(store, 0x8B31, "#version 330 core\nvoid main(){gl_Position=vec4(0,0,0,1);}");
        int fragment = shader(store, 0x8B30, """
                #version 330 core
                #define PIXEL gl_FragCoord
                out vec4 color;
                void main() { color = PIXEL; }
                """);
        int p = program(store, vertex, fragment);
        store.useProgram(p);
        var executable = store.currentExecutable();
        check(executable.fragCoordOffset() == 0 && executable.packedUniformStages() == 0x10,
                "coordinates alone require a fragment UBO");
        check(store.getProgrami(p, 0x8B86) == 0 && store.getUniformLocation(p, "vulkanmod_FragCoordTransform") == -1,
                "internal transform is private");

        fragment = shader(store, 0x8B30, """
                #version 330 core
                uniform vec3 iResolution;
                uniform vec2 vulkanmod_FragCoordTransform;
                out vec4 color;
                void main() {
                    vec2 xy = gl_FragCoord.xy - vulkanmod_FragCoordTransform;
                    color = vec4(xy / iResolution.xy, gl_FragCoord.zw);
                }
                """);
        p = program(store, vertex, fragment);
        store.useProgram(p);
        executable = store.currentExecutable();
        check(executable.fragCoordOffset() == 24 && executable.uniformSize() == 32,
                "transform follows user fields at std140 alignment");
        check(store.getProgrami(p, 0x8B86) == 2 && store.getUniformLocation(p, "vulkanmod_FragCoordTransform") >= 0,
                "user transform name remains available");
    }

    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        java.nio.file.Path jar = java.nio.file.Path.of(System.getProperty("vulkanmod.test.ldlibJar"));
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isRegularFile(jar), "LDLib fixture is not available");
        main(new String[]{jar.toString()});
    }

    public static void main(String[] args)throws Exception{
        try(var store=new GlShaderProgramStore();var jar=new ZipFile(args[0])){
            var ids=new LinkedHashMap<String,Integer>();
            for(String resource:List.of("image.fsh","image.vsh","gui_image.vsh","screen.vsh","round.fsh","panel_bg.fsh","round_box.fsh","progress_round_box.fsh","frame_round_box.fsh","filled_frame_round_box.fsh","round_line.fsh")){
                String path="assets/ldlib/shaders/"+resource;String source=new String(jar.getInputStream(jar.getEntry(path)).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                ids.put(resource,shader(store,resource.endsWith("vsh")?0x8B31:0x8B30,source));System.out.println("PASS native stage "+resource);
            }
            for(String fragment:List.of("round.fsh","panel_bg.fsh","round_box.fsh","progress_round_box.fsh","frame_round_box.fsh","filled_frame_round_box.fsh","round_line.fsh")){
                int p=program(store,ids.get("screen.vsh"),ids.get(fragment));store.useProgram(p);var exe=store.currentExecutable();
                check(exe.vertexSpirv().length>20&&exe.fragmentSpirv().length>20,"real SPIR-V required");
                check(exe.inputs().size()==1&&exe.inputs().get(0).type().equals("vec3")&&exe.inputs().get(0).location()==0,"POSITION input");
                check(exe.uniformData().isDirect()&&exe.uniformData().order()==ByteOrder.nativeOrder()&&exe.uniformSize()%16==0,"native std140 data");
                store.uniformFloats(store.getUniformLocation(p,"GuiScale"),2f);store.uniformFloats(store.getUniformLocation(p,"ScreenSize"),1920,1080);
                System.out.println("PASS native linked pair screen.vsh + "+fragment+" ubo="+exe.uniformSize());
            }
            int bad=store.createShader(0x8B30);store.shaderSource(bad,"#version 150\nout vec4 color;void main(){this is not glsl;}");store.compileShader(bad);
            check(store.getShaderi(bad,0x8B81)==0,"syntax error must fail");check(!store.getShaderInfoLog(bad,65536).isBlank(),"real diagnostic required");
            int v=shader(store,0x8B31,"#version 150\nin vec3 Position;\nout vec2 uv;\nuniform mat3 M=mat3(2.0);\nvoid main(){uv=Position.xy;gl_Position=vec4(M*Position,1);}");
            int f=shader(store,0x8B30,"#version 150\nin vec2 uv;\nout vec4 color;\nuniform vec3 tint=vec3(0.1,0.2,0.3);\nuniform float alpha=0.75;\nuniform sampler2D image;\nvoid main(){color=texture(image,uv)*vec4(tint,alpha);}");
            int p=program(store,v,f);store.useProgram(p);var first=store.currentExecutable();
            check(first.samplers().size()==1&&first.samplers().get(0).binding()==1&&first.samplers().get(0).slot()==0,"stable sampler layout");
            int sampler=store.getUniformLocation(p,"image");store.uniformInts(sampler,7);check(first.samplerUnit("image")==7,"texture unit independent from slot");
            {   // GL 3.1 buffer textures: real shaderc SPIR-V for [iu]samplerBuffer must reflect and link as texel buffers.
                int bv=shader(store,0x8B31,"#version 330 core\nin vec3 Position;\nuniform usamplerBuffer instances;\nflat out uvec4 inst;\n"
                        +"void main(){inst=texelFetch(instances,gl_VertexID)+uvec4(textureSize(instances));gl_Position=vec4(Position,1);}");
                int bf=shader(store,0x8B30,"#version 330 core\nflat in uvec4 inst;\nuniform samplerBuffer light;\nuniform isamplerBuffer ids;\nout vec4 color;\n"
                        +"void main(){color=texelFetch(light,int(inst.x))+vec4(texelFetch(ids,0));}");
                int bp=program(store,bv,bf);store.useProgram(bp);var buffers=store.currentExecutable();
                check(buffers.samplers().size()==3,"three active buffer samplers: "+buffers.samplers());
                for(var s:buffers.samplers())check(s.typeInfo().buffer()&&s.target()==0x8C2A&&s.image().dim()==5&&!s.image().multisampled(),"buffer sampler reflected as texel buffer: "+s);
                var instances=buffers.samplers().stream().filter(s->s.name().equals("instances")).findFirst().orElseThrow();
                check(instances.typeInfo()==net.vulkanmod.integration.opengl.shader.GlSamplerType.UINT_BUFFER&&instances.stages()==1,"vertex-stage usamplerBuffer: "+instances);
                var signedIds=buffers.samplers().stream().filter(s->s.name().equals("ids")).findFirst().orElseThrow();
                check(signedIds.typeInfo()==net.vulkanmod.integration.opengl.shader.GlSamplerType.INT_BUFFER&&signedIds.stages()==16,"fragment-stage isamplerBuffer: "+signedIds);
                int light=store.getUniformLocation(bp,"light");check(light>=0,"buffer sampler has a uniform location");
                store.uniformInts(light,3);check(buffers.samplerUnit("light")==3,"buffer sampler texture unit");
                store.useProgram(p);System.out.println("PASS native samplerBuffer link");
            }
            int matrix=store.getUniformLocation(p,"M");FloatBuffer data=FloatBuffer.wrap(new float[]{1,2,3,4,5,6,7,8,9});store.uniformMatrix(matrix,3,true,data);
            check(data.position()==0,"matrix input position preserved");ByteBuffer bytes=first.uniformData();check(bytes.getFloat(0)==1&&bytes.getFloat(4)==4&&bytes.getFloat(16)==2,"mat3 std140 transpose");
            check(Math.abs(bytes.getFloat(48)-.1)<.00001&&bytes.getFloat(60)==.75f,"vec3 plus float std140 packing/defaults actual="+bytes.getFloat(48)+","+bytes.getFloat(60)+" size="+first.uniformSize());
            boolean wrong=false;try{store.uniformInts(matrix,1);}catch(GlShaderProgramStore.ApiException expected){wrong=expected.errorCode()==0x502;}check(wrong,"typed setters reject mismatch");
            store.linkProgram(p);check(!store.isExecutableLive(first),"old executable invalid after successful relink");
            boolean stale=false;try{store.uniformMatrix(matrix,3,false,data);}catch(GlShaderProgramStore.ApiException expected){stale=true;}check(stale,"old locations stale");
            store.useProgram(p);var second=store.currentExecutable();check(second.generation()>first.generation()&&second.samplerUnit("image")==0,"relink resets defaults");
            store.deleteShader(v);check(store.getShaderi(v,0x8B80)==1,"attached shader pending delete");
            store.deleteProgram(p);check(store.currentExecutable()==second,"current deleted program retained until unbind");store.useProgram(0);check(!store.isExecutableLive(second),"deleted program retired on unbind");
            boolean removed=false;try{store.getShaderi(v,0x8B81);}catch(GlShaderProgramStore.ApiException expected){removed=true;}check(removed,"pending shader freed with program");
            int incompatible=shader(store,0x8B30,"#version 150\nin vec3 uv;\nout vec4 color;void main(){color=vec4(uv,1);}");
            int invalid=store.createProgram();store.attachShader(invalid,ids.get("screen.vsh"));store.attachShader(invalid,incompatible);store.linkProgram(invalid);check(store.getProgrami(invalid,0x8B82)==0,"IO mismatch fails actual link");
            store.uniformFloats(-1,1);check(GlObjectNames.allocate()!=store.createProgram(),"allocator never reuses names");
            int unicode=store.createShader(0x8B30);String unicodeSource="#version 150\n// 中文😀\nout vec4 color;void main(){color=vec4(1);}";
            store.shaderSource(unicode,unicodeSource);check(store.getShaderi(unicode,0x8B88)==unicodeSource.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+1,"source length is UTF8 bytes");
            store.compileShader(unicode);check(store.getShaderi(unicode,0x8B81)==1,"comment/unicode valid shader compiles");
            String compileLog=store.getShaderInfoLog(unicode,65536);check(compileLog.contains("version-floor retry"),"version compatibility policy is explicit");
            check(store.getShaderi(unicode,0x8B84)==compileLog.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+1,"log byte length");
            check(store.getShaderInfoLog(unicode,0).isEmpty()&&store.getShaderInfoLog(unicode,1).isEmpty(),"zero/terminator-only maxLog");
            int commentV=shader(store,0x8B31,"#version 150\n/* uniform vec4 bogus; */\nin vec3 Position;\nvoid main(){gl_Position=vec4(Position,1);}");
            int commentF=shader(store,0x8B30,"#version 150\nout vec4 color;\nuniform vec4 tint=vec4(30.0)/255.0; // real initializer\nvoid main(){color=tint;}");
            int comments=program(store,commentV,commentF);store.useProgram(comments);check(store.getUniformLocation(comments,"bogus")==-1,"comments are not declarations");check(Math.abs(store.currentExecutable().uniformData().getFloat(0)-30f/255f)<.00001,"constructor arithmetic defaults");
            testFragmentCoordinates(store);
            testUniformBlocks(store);
            testAttributes(store);
            testSamplerTypes(store);
            testFragmentOutputs(store);
            testObjectIdentificationAndDetach();
            testSourceAndAttachmentQueries();
            testCanonicalParameterValues();
            testCheckedCreationChain();
            testSquareMatrixSetters();
            testTypedUniformClosure();
            System.out.println("PASS assertions="+assertions+" statistics="+store.statistics());
        }
    }
}
