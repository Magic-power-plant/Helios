package net.vulkanmod.integration.opengl.shader;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import static org.lwjgl.util.shaderc.Shaderc.*;

/** Audited GLSL front end plus real shaderc compilation. New reflection path is not runtime validated yet. */
final class GlProgramCompiler implements AutoCloseable {
    static final class Failure extends GlUniformBlocks.Failure { Failure(String message) {super(message);} }
    record Uniform(String name,String type,int count,int offset,int stride,int components,int dimension,
                   boolean integer,boolean sampler,double[] defaults,boolean array,int columns,int rows,int matrixStride,
                   boolean rowMajor,int glType,int stages,int[] defaultBits) {
        Uniform { defaults=defaults.clone();defaultBits=defaultBits.clone(); }
        @Override public double[] defaults(){return defaults.clone();}
        @Override public int[] defaultBits(){return defaultBits.clone();}
        public long[] initialBits(){long[] bits=new long[defaultBits.length];for(int i=0;i<bits.length;i++)bits[i]=Integer.toUnsignedLong(defaultBits[i]);return bits;}
        public int arrayStride(){return array?stride:0;}
    }
    record Linked(byte[] vertex,byte[] fragment,LinkedHashMap<String,Uniform> uniforms,int size,int fragCoordOffset,
                  List<GlShaderProgramStore.Input> inputs,List<GlShaderProgramStore.Sampler> samplers,
                  List<GlShaderProgramStore.UniformBlock> blocks,List<Integer> blockBindings,
                  List<GlShaderProgramStore.FragmentOutput> fragmentOutputs,String log,GlProgramReflection.Result reflection,
                  List<GlShaderProgramStore.FeedbackOutput> feedback) { }
    private record Declaration(String qualifier,String storage,String type,String name,int count,boolean array,Integer location,Integer index,String initial,int start,int end) { }
    /** One layout qualifier of a global in/out: location, or a fragment output's dual-source index. */
    private static final Pattern LAYOUT_PART=Pattern.compile("(location|index)\\s*=\\s*(\\d+)");
    private static final Pattern PROTOTYPE=Pattern.compile("(?:(?:highp|mediump|lowp|precise)\\s+)*[A-Za-z_]\\w*\\s+[A-Za-z_]\\w*\\s*\\([^;{}]*\\)\\s*;",Pattern.DOTALL);
    private static final Pattern DECL=Pattern.compile("(?m)^[ \\t]*(?:layout\\s*\\(\\s*([^)]*?)\\s*\\)\\s*)?(?:(flat|smooth|noperspective)\\s+)?(uniform|in|out)\\s+(\\w+)\\s+(\\w+)\\s*(?:\\[\\s*(\\d+)\\s*])?\\s*(?:=\\s*([^;]+))?;");
    private long compiler;
    private String lastLog="";
    record Validation(String source,String log,boolean versionRaised) { }
    GlProgramCompiler() { }
    private long compiler() {
        if(compiler==0) {compiler=shaderc_compiler_initialize();if(compiler==0)throw new Failure("shaderc compiler unavailable");}
        return compiler;
    }
    Validation validate(int type,String source) {
        try {return validateVersion(type,source,false,"");}
        catch(GlUniformBlocks.Failure original) {
            // OpenGL SPIR-V ingestion has a >=330 version floor. This is a recorded compatibility policy,
            // not a claim that all GLSL150 and GLSL330 semantics are interchangeable.
            if(!Pattern.compile("(?m)^\\s*#version\\s+150\\b").matcher(source).find()
                    || !(original.getMessage().contains("330") || original.getMessage().contains("version 150"))) throw original;
            String raised=source.replaceFirst("(?m)^\\s*#version\\s+150\\b[^\\n]*", "#version 330 core");
            return validateVersion(type,raised,true,"GLSL150 OpenGL-SPIR-V version-floor retry as GLSL330; original diagnostic: "+original.getMessage()+"\n");
        }
    }
    private Validation validateVersion(int type,String source,boolean raised,String policy) {
        long options=options(false);
        try {
            long result=shaderc_compile_into_preprocessed_text(compiler(),source,kind(type),"generic-stage.glsl","main",options);
            String preprocessed,preprocessLog;
            try {check(result,"OpenGL preprocess");preprocessLog=shaderc_result_get_error_message(result);ByteBuffer bytes=shaderc_result_get_bytes(result);byte[] copy=new byte[bytes.remaining()];bytes.get(copy);preprocessed=new String(copy,StandardCharsets.UTF_8);}
            finally {if(result!=0)shaderc_result_release(result);}
            if(type==0x8B31&&GlUniformBlocks.word(preprocessed,"gl_PointSize"))
                throw new Failure("user gl_PointSize is unsupported; fixed-size points only (1.0), GL_PROGRAM_POINT_SIZE is not supported");
            var audited=declarations(preprocessed); // Audit block layouts before native validation; no guessed layouts.
            for(var d:audited.ordinary())if(d.location!=null) {
                boolean vertexInput=type==0x8B31&&d.storage.equals("in");
                boolean fragmentOutput=type==0x8B30&&d.storage.equals("out");
                if(!vertexInput&&!fragmentOutput)throw new Failure("explicit location is supported only for vertex inputs and fragment outputs");
                if(d.index!=null&&(!fragmentOutput||d.index>1))throw new Failure("layout index is 0 or 1 and only on fragment outputs: "+d.name);
                if(fragmentOutput) {
                    Matcher version=Pattern.compile("(?m)^\\s*#version\\s+(\\d+)").matcher(preprocessed);
                    if(raised||!version.find()||Integer.parseInt(version.group(1))<330)
                        throw new Failure("fragment output explicit location requires GLSL 330 or later");
                }
            }
            compile(preprocessed,type,false);
            return new Validation(preprocessed,policy+preprocessLog+lastLog,raised);
        } finally {shaderc_compile_options_release(options);}
    }
    private static int kind(int type) {return type==0x8B31?shaderc_glsl_vertex_shader:shaderc_glsl_fragment_shader;}
    private long options(boolean vulkan) {
        long options=shaderc_compile_options_initialize();if(options==0)throw new Failure("shaderc options unavailable");
        shaderc_compile_options_set_target_env(options,vulkan?shaderc_target_env_vulkan:shaderc_target_env_opengl,
                vulkan?((1<<22)|(2<<12)):shaderc_env_version_opengl_4_5);
        shaderc_compile_options_set_auto_map_locations(options,true);
        shaderc_compile_options_set_auto_bind_uniforms(options,true);
        return options;
    }
    private byte[] compile(String source,int type,boolean vulkan) { return compile(source,type,vulkan,false); }
    private byte[] compile(String source,int type,boolean vulkan,boolean optimize) {
        long options=options(vulkan),result=0;
        if(optimize)shaderc_compile_options_set_optimization_level(options,shaderc_optimization_level_performance);
        try {
            result=shaderc_compile_into_spv(compiler(),source,kind(type),vulkan?"generic-linked.glsl":"generic-validation.glsl","main",options);
            check(result,vulkan?"Vulkan compile":"OpenGL compile");
            lastLog=shaderc_result_get_error_message(result);
            ByteBuffer bytes=shaderc_result_get_bytes(result);byte[] copy=new byte[bytes.remaining()];bytes.get(copy);return copy;
        } finally {if(result!=0)shaderc_result_release(result);shaderc_compile_options_release(options);}
    }
    private static void check(long result,String stage) {
        if(result==0)throw new Failure(stage+": shaderc null result");
        if(shaderc_result_get_compilation_status(result)!=shaderc_compilation_status_success)
            throw new Failure(stage+": "+shaderc_result_get_error_message(result));
    }
    /** Reflect optimized native SPIR-V: OpVariable Input plus OpDecorate Location. */
    private static Set<Integer> activeInputLocations(byte[] bytes) {
        IntBuffer words=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        Set<Integer> variables=new HashSet<>();Map<Integer,Integer> locations=new HashMap<>();
        for(int i=5;i<words.limit();) {
            int header=words.get(i),size=header>>>16,op=header&65535;
            if(size==0||i+size>words.limit())throw new Failure("malformed native SPIR-V");
            if(op==59&&size>=4&&words.get(i+3)==1)variables.add(words.get(i+2)); // Input storage class
            if(op==71&&size>=4&&words.get(i+2)==30)locations.put(words.get(i+1),words.get(i+3));
            i+=size;
        }
        Set<Integer> active=new HashSet<>();for(int id:variables)if(locations.containsKey(id))active.add(locations.get(id));
        return active;
    }
    private static List<GlShaderProgramStore.Input> allocateInputs(List<Declaration> declarations,
            List<GlShaderProgramStore.Input> provisional,Set<Integer> active,Map<String,Integer> bindings) {
        List<Declaration> inputs=declarations.stream().filter(d->d.storage.equals("in")).toList();
        Map<String,Integer> assigned=new HashMap<>();boolean[] used=new boolean[GlShaderProgramStore.MAX_VERTEX_ATTRIBS];
        for(int priority=0;priority<3;priority++)for(int i=0;i<inputs.size();i++) {
            var d=inputs.get(i);if(!active.contains(provisional.get(i).location()))continue;
            int mode=d.location!=null?0:bindings.containsKey(d.name)?1:2;if(mode!=priority)continue;
            int width=locationWidth(d),location=mode==0?d.location:mode==1?bindings.get(d.name):0;
            if(mode==2) {
                while(location+width<=used.length&&!free(used,location,width))location++;
            }
            if(location<0||width>used.length||location>used.length-width)
                throw new Failure("vertex input exceeds 16 attribute locations: "+d.name);
            if(!free(used,location,width))throw new Failure("vertex input location overlap: "+d.name);
            Arrays.fill(used,location,location+width,true);assigned.put(d.name,location);
        }
        List<GlShaderProgramStore.Input> result=new ArrayList<>();
        for(var d:inputs)if(assigned.containsKey(d.name))result.add(new GlShaderProgramStore.Input(assigned.get(d.name),d.name,d.type,d.count,d.array));
        return result;
    }
    private static boolean free(boolean[] used,int location,int width) {
        for(int i=location;i<location+width;i++)if(used[i])return false;return true;
    }
    Linked link(String vertex,String fragment,Map<String,Integer> attributeBindings,Map<String,Integer> fragmentBindings) {
        return link(vertex,fragment,attributeBindings,fragmentBindings,Map.of());
    }
    /** {@code fragmentIndices}: dual-source index per BindFragDataLocationIndexed name (absent = 0). */
    Linked link(String vertex,String fragment,Map<String,Integer> attributeBindings,Map<String,Integer> fragmentBindings,
                Map<String,Integer> fragmentIndices) {
        return link(vertex, fragment, attributeBindings, fragmentBindings, fragmentIndices, List.of(), 0x8C8C);
    }

    Linked link(String vertex, String fragment, Map<String,Integer> attributeBindings, Map<String,Integer> fragmentBindings,
                Map<String,Integer> fragmentIndices, List<String> names, int mode) {
        // Real unoptimized OpenGL artifacts retain GLSL initializer constant bits. Never evaluate GLSL arithmetic in Java.
        var vertexInitial=GlProgramReflection.initializers(compile(vertex,0x8B31,false));
        var fragmentInitial=GlProgramReflection.initializers(compile(fragment,0x8B30,false));
        // shaderc has already expanded macros and removed comments. Rewrite before scanning
        // declaration offsets so both the output probe and the final shader use the same source.
        String transform = null;
        if (GlUniformBlocks.word(fragment, "gl_FragCoord")) {
            transform = "vulkanmod_FragCoordTransform";
            while (vertex.contains(transform) || fragment.contains(transform)) transform += "_";
            fragment = fragment.replaceAll("\\bgl_FragCoord\\b", "(vec4(gl_FragCoord.x, " + transform
                    + ".x + " + transform + ".y * gl_FragCoord.y, gl_FragCoord.zw))");
        }
        var vertexDeclarations=declarations(vertex);var fragmentDeclarations=declarations(fragment);
        var vd=vertexDeclarations.ordinary();var fd=fragmentDeclarations.ordinary();
        LinkedHashMap<String,GlUniformBlocks.Block> mergedBlocks=new LinkedHashMap<>();
        for(var stage:List.of(vertexDeclarations,fragmentDeclarations))for(var b:stage.blocks()) {
            var prior=mergedBlocks.putIfAbsent(b.name(),b);
            if(prior!=null) {
                if(!prior.sameLayout(b)||(prior.instance()==null)!=(b.instance()==null))throw new Failure("uniform block stage layout mismatch: "+b.name());
                if(prior.initialBinding()!=null&&b.initialBinding()!=null&&!prior.initialBinding().equals(b.initialBinding()))
                    throw new Failure("uniform block stage binding mismatch: "+b.name());
                // A binding qualifier on either stage supplies the linked program's initial GL binding.
                if(prior.initialBinding()==null&&b.initialBinding()!=null)mergedBlocks.put(b.name(),b);
            }
        }
        int stageLimit=net.vulkanmod.gl.GlBufferLimits.MAX_STAGE_UNIFORM_BLOCKS;
        if(vertexDeclarations.blocks().size()>stageLimit||fragmentDeclarations.blocks().size()>stageLimit)
            throw new Failure("uniform blocks exceed per-stage bound "+stageLimit);
        int combinedLimit=net.vulkanmod.gl.GlBufferLimits.MAX_COMBINED_UNIFORM_BLOCKS;
        if(mergedBlocks.size()>combinedLimit)throw new Failure("uniform blocks exceed aggregate bound "+combinedLimit);
        if(vertexDeclarations.blocks().size()+fragmentDeclarations.blocks().size()>combinedLimit)
            throw new Failure("combined shader-stage uniform block uses exceed bound "+combinedLimit);
        if(mergedBlocks.containsKey("GenericUniforms"))throw new Failure("uniform block name GenericUniforms is reserved by compatibility packing");
        LinkedHashMap<String,Declaration> merged=new LinkedHashMap<>();
        for(var list:List.of(vd,fd))for(var d:list)if(d.storage.equals("uniform")) {
            var prior=merged.putIfAbsent(d.name,d);
            if(prior!=null && (!canonicalType(prior.type).equals(canonicalType(d.type))||prior.count!=d.count||prior.array!=d.array))throw new Failure("uniform stage type mismatch: "+d.name);
            if(prior!=null && prior.initial!=null && d.initial!=null) {
                var vi=vertexInitial.get(d.name);var fi=fragmentInitial.get(d.name);
                if(vi==null||fi==null||!vi.initialized()||!fi.initialized()||!Arrays.equals(vi.bits(),fi.bits()))throw new Failure("native uniform initializer mismatch: "+d.name);
            }
            if(prior!=null&&prior.initial==null&&d.initial!=null)merged.put(d.name,d);
        }
        LinkedHashMap<String,Integer> varyingLocations=new LinkedHashMap<>();
        Map<String,Declaration> vertexOutputs=new LinkedHashMap<>();int varying=0;
        for(var d:vd)if(d.storage.equals("out")) {if(vertexOutputs.put(d.name,d)!=null)throw new Failure("duplicate output "+d.name);varyingLocations.put(d.name,varying);varying+=locationWidth(d);}
        for(var d:fd)if(d.storage.equals("in")) {
            var output=vertexOutputs.get(d.name);
            if(output==null||!output.type.equals(d.type)||output.count!=d.count||!Objects.equals(output.qualifier,d.qualifier))
                throw new Failure("vertex/fragment IO mismatch: "+d.name);
        }
        LinkedHashMap<String,Uniform> uniforms=new LinkedHashMap<>();
        List<GlShaderProgramStore.Sampler> samplers=new ArrayList<>();
        int size=0;
        StringBuilder block=new StringBuilder("layout(std140,set=0,binding=0) uniform GenericUniforms {\n");
        for(var d:merged.values()) {
            GlSamplerType samplerType=GlSamplerType.fromGlsl(d.type);
            boolean sampler=samplerType!=null;
            if(d.type.matches("[iu]?sampler.*")&&!sampler)throw new Failure("unsupported sampler type "+d.type);
            int cols=columns(d.type),rows=rows(d.type),dim=dimension(d.type),components=components(d.type),alignment=alignment(d.type);
            int stride=cols>0?cols*16:components*4;
            if(d.array) {alignment=Math.max(16,alignment);stride=align(stride,16);}
            int offset=sampler?0:align(size,alignment);
            if(sampler&&d.array)throw new Failure("sampler arrays not yet supported (including arrays of one)");
            int[] initial=sampler?new int[1]:nativeDefaults(d,vertexInitial,fragmentInitial);
            var u=new Uniform(d.name,d.type,d.count,offset,stride,components,dim,integer(d.type),sampler,
                    decodeDefaults(d.type,initial),d.array,cols,rows,cols>0?16:0,false,GlProgramReflection.glType(d.type),0,initial);
            uniforms.put(d.name,u);
            if(sampler) {int slot=samplers.size();samplers.add(new GlShaderProgramStore.Sampler(slot+1,slot,d.name,samplerType,null,0));}
            else {block.append("layout(offset=").append(offset).append(") ").append(d.type).append(' ').append(d.name);if(d.array)block.append('[').append(d.count).append(']');block.append(";\n");size=offset+stride*d.count;}
        }
        // Keep driver state out of GL uniform locations and reflection.
        int fragCoordOffset = -1;
        if (transform != null) {
            fragCoordOffset = align(size, 8);
            block.append("layout(offset=").append(fragCoordOffset).append(") vec2 ").append(transform).append(";\n");
            size = fragCoordOffset + 2 * Float.BYTES;
        }
        size=align(size,16);block.append("};\n");
        List<GlShaderProgramStore.Input> inputs=new ArrayList<>();int location=0;
        for(var d:vd)if(d.storage.equals("in")) {
            if(!d.type.matches("(?:float|int|uint|[iu]?vec[234]|mat[234](?:x[234])?)"))
                throw new Failure("unsupported vertex input type: "+d.type);
            inputs.add(new GlShaderProgramStore.Input(location,d.name,d.type,d.count,d.array));location+=locationWidth(d);
        }
        String prefix= size>0?block.toString():"";
        for(var sampler:samplers)prefix+="layout(set=0,binding="+sampler.binding()+") uniform "+sampler.type()+" "+sampler.name()+";\n";
        List<GlShaderProgramStore.UniformBlock> blocks=new ArrayList<>();List<Integer> blockBindings=new ArrayList<>();
        Map<String,Integer> descriptors=new LinkedHashMap<>();
        for(var b:mergedBlocks.values()) {
            int index=blocks.size(),binding=samplers.size()+1+index;descriptors.put(b.name(),binding);
            List<GlShaderProgramStore.UniformBlockMember> members=b.members().stream().map(m->
                    new GlShaderProgramStore.UniformBlockMember(m.name(),m.type(),m.count(),m.array(),m.offset(),m.stride())).toList();
            blocks.add(new GlShaderProgramStore.UniformBlock(index,b.name(),b.size(),binding,members));
            blockBindings.add(b.initialBinding()==null?0:b.initialBinding());
        }
        List<GlShaderProgramStore.FeedbackOutput> feedback = new ArrayList<>();
        int[] strides = new int[4];
        Set<String> captured = new HashSet<>();
        StringBuilder outputs = new StringBuilder(), assignments = new StringBuilder();
        for (String name : names) {
            String base = name.replaceFirst("\\[\\d+\\]$", "");
            var output = vertexOutputs.get(base);
            boolean position = base.equals("gl_Position"), pointSize = base.equals("gl_PointSize");
            if (output == null && !position && !pointSize) throw new Failure("missing feedback output " + name);
            String type = position ? "vec4" : pointSize ? "float" : output.type;
            boolean element = !base.equals(name);
            int first = 0;
            if (element) {
                try { first = Integer.parseInt(name.substring(base.length() + 1, name.length() - 1)); }
                catch (NumberFormatException ex) { throw new Failure("feedback array index " + name); }
                if (output == null || !output.array || first >= output.count) throw new Failure("feedback array index " + name);
            }
            int count = element || output == null ? 1 : output.count;
            int buffer = mode == 0x8C8C ? 0 : feedback.size();
            int bytes = 4 * components(type) * count;
            if (bytes <= 0 || bytes > (mode == 0x8C8C ? 256 : 16) - strides[buffer])
                throw new Failure("feedback component limit exceeded by " + name);
            for (int i = 0; i < count; i++) {
                if (!captured.add(base + "[" + (first + i) + "]")) throw new Failure("duplicate feedback output " + name);
            }
            feedback.add(new GlShaderProgramStore.FeedbackOutput(name, GlProgramReflection.glType(type),
                    count, buffer, strides[buffer], bytes));
            strides[buffer] += bytes;
        }
        // Dedicated outputs preserve the original stage interface, including array elements and built-ins.
        for (int i = 0; i < feedback.size(); i++) {
            var field = feedback.get(i);
            String base = field.name().split("\\[")[0];
            var source = vertexOutputs.get(base);
            String type = source == null ? (base.equals("gl_Position") ? "vec4" : "float") : source.type;
            String variable = "vulkanmodFeedback" + i;
            outputs.append("layout(location=").append(varying).append(",xfb_buffer=").append(field.buffer())
                    .append(",xfb_offset=").append(field.offset()).append(",xfb_stride=").append(strides[field.buffer()])
                    .append(") out ").append(type).append(' ').append(variable);
            if (source != null && source.array && base.equals(field.name())) outputs.append('[').append(field.size()).append(']');
            outputs.append(";\n");
            assignments.append(variable).append('=').append(field.name()).append(";\n");
            varying += Math.max(1, columns(type)) * field.size();
        }
        String probe=translate(vertex,vertexDeclarations,prefix,varyingLocations,inputs,true,descriptors);
        Set<Integer> active=activeInputLocations(compile(probe,0x8B31,true,true));
        List<GlShaderProgramStore.Input> activeInputs=allocateInputs(vd,inputs,active,attributeBindings);
        List<GlShaderProgramStore.Input> translatedInputs=new ArrayList<>(activeInputs);
        int unusedLocation=GlShaderProgramStore.MAX_VERTEX_ATTRIBS;
        for(var input:inputs)if(!active.contains(input.location())) {
            translatedInputs.add(new GlShaderProgramStore.Input(unusedLocation,input.name(),input.type(),input.count(),input.array()));
            unusedLocation+=input.locationWidth();
        }
        String vs=translate(vertex,vertexDeclarations,prefix,varyingLocations,translatedInputs,true,descriptors);
        if (!feedback.isEmpty()) {
            vs = vs.replaceFirst("\\bvoid\\s+main\\s*\\(", "void vulkanmodVertex(")
                    + "\n" + outputs + "void main(){ vulkanmodVertex();\n" + assignments + "}\n";
        }
        Map<String,Integer> probeOutputLocations=new LinkedHashMap<>();int probeLocation=0;
        for(var declaration:fd)if(declaration.storage.equals("out")) {
            if(!declaration.type.matches("(?:float|int|uint|[iu]?vec[234])"))
                throw new Failure("unsupported fragment output type: "+declaration.type);
            probeOutputLocations.put(declaration.name,probeLocation);probeLocation+=declaration.count;
        }
        String outputProbe=translate(fragment,fragmentDeclarations,prefix,varyingLocations,translatedInputs,false,descriptors,probeOutputLocations);
        Map<Integer,GlFragmentOutputReflection.Output> nativeOutputs=reflectOutputs(compile(outputProbe,0x8B30,true,true));
        List<GlShaderProgramStore.FragmentOutput> fragmentOutputs=allocateOutputs(fd,probeOutputLocations,nativeOutputs,fragmentBindings,fragmentIndices);
        Map<String,Integer> outputLocations=new LinkedHashMap<>(),outputIndices=new LinkedHashMap<>();
        for(var output:fragmentOutputs){outputLocations.put(output.name(),output.location());outputIndices.put(output.name(),output.index());}
        for(var declaration:fd)if(declaration.storage.equals("out")&&!outputLocations.containsKey(declaration.name)) {
            outputLocations.put(declaration.name,-1); // Preserve references as a private temporary, not an output.
        }
        String fs=translate(fragment,fragmentDeclarations,prefix,varyingLocations,translatedInputs,false,descriptors,outputLocations,outputIndices);
        if(size>65536)throw new Failure("generic uniform block exceeds audited 64KiB bound");
        byte[] vertexLayout=compile(vs,0x8B31,true,false);
        byte[] fragmentLayout=compile(fs,0x8B30,true,false);
        byte[] vertexBytes=compile(vs,0x8B31,true,true);String vertexLog=lastLog;
        byte[] fragmentBytes=compile(fs,0x8B30,true,true);String fragmentLog=lastLog;
        samplers=activeSamplers(samplers,uniforms,vertexBytes,fragmentBytes);
        fragmentOutputs=verifyFinalOutputs(fragmentOutputs,reflectOutputs(fragmentBytes));
        var reflected=reflectLinked(uniforms,samplers,blocks,blockBindings,mergedBlocks,vertexLayout,fragmentLayout,vertexBytes,fragmentBytes);
        return new Linked(vertexBytes,fragmentBytes,uniforms,size,fragCoordOffset,activeInputs,samplers,reflected.blocks,reflected.bindings,
                fragmentOutputs,vertexLog+fragmentLog,reflected.reflection,feedback);
    }
    private static Map<Integer,GlFragmentOutputReflection.Output> reflectOutputs(byte[] bytes) {
        try {return GlFragmentOutputReflection.reflect(bytes);}
        catch(IllegalArgumentException failure){throw new Failure(failure.getMessage());}
    }
    private static List<GlShaderProgramStore.FragmentOutput> allocateOutputs(List<Declaration> declarations,
            Map<String,Integer> provisional,Map<Integer,GlFragmentOutputReflection.Output> active,Map<String,Integer> bindings,
            Map<String,Integer> indices) {
        Map<String,Integer> assigned=new LinkedHashMap<>(),assignedIndex=new LinkedHashMap<>();
        boolean[][] usedByIndex={new boolean[GlShaderProgramStore.MAX_DRAW_BUFFERS],new boolean[GlShaderProgramStore.MAX_DRAW_BUFFERS]};
        for(int priority=0;priority<3;priority++)for(var d:declarations)if(d.storage.equals("out")) {
            var nativeOutput=active.get(provisional.get(d.name));if(nativeOutput==null)continue;
            if(!nativeOutput.type().equals(d.type)||nativeOutput.count()!=d.count||nativeOutput.array()!=d.array)
                throw new Failure("native fragment output type mismatch: "+d.name);
            int mode=d.location!=null?0:bindings.containsKey(d.name)?1:2;if(mode!=priority)continue;
            int count=nativeOutput.count(),location=mode==0?d.location:mode==1?bindings.get(d.name):0;
            // A layout location without index means index 0; the API index applies only to API-bound locations.
            int index=mode==0?(d.index==null?0:d.index):mode==1?indices.getOrDefault(d.name,0):0;
            boolean[] used=usedByIndex[index];
            if(mode==2)while(location+count<=used.length&&!free(used,location,count))location++;
            if(location<0||count>used.length||location>used.length-count)throw new Failure("fragment outputs exceed 8 draw-buffer locations: "+d.name);
            // Index 1 is the second source of a dual-source blend; GL 3.3 guarantees one such draw buffer.
            if(index==1&&location+count>GlShaderProgramStore.MAX_DUAL_SOURCE_DRAW_BUFFERS)
                throw new Failure("dual-source fragment output exceeds MAX_DUAL_SOURCE_DRAW_BUFFERS: "+d.name);
            if(!free(used,location,count))throw new Failure("fragment output location overlap: "+d.name);
            Arrays.fill(used,location,location+count,true);assigned.put(d.name,location);assignedIndex.put(d.name,index);
        }
        List<GlShaderProgramStore.FragmentOutput> result=new ArrayList<>();
        for(var d:declarations)if(assigned.containsKey(d.name)) {
            var actual=active.get(provisional.get(d.name));
            result.add(new GlShaderProgramStore.FragmentOutput(assigned.get(d.name),assignedIndex.get(d.name),d.name,
                    actual.type(),actual.count(),actual.array(),actual.numericType(),actual.components()));
        }
        return result;
    }
    private static List<GlShaderProgramStore.FragmentOutput> verifyFinalOutputs(List<GlShaderProgramStore.FragmentOutput> planned,
            Map<Integer,GlFragmentOutputReflection.Output> actual) {
        if(planned.size()!=actual.size())throw new Failure("fragment output activity changed after assignment");
        List<GlShaderProgramStore.FragmentOutput> result=new ArrayList<>();
        for(var expected:planned) {
            var output=actual.get(GlFragmentOutputReflection.key(expected.location(),expected.index()));
            if(output==null||output.index()!=expected.index()||!output.type().equals(expected.type())||
                    output.count()!=expected.count()||output.array()!=expected.array())throw new Failure("final native fragment output mismatch: "+expected.name());
            result.add(new GlShaderProgramStore.FragmentOutput(output.location(),output.index(),expected.name(),
                    output.type(),output.count(),output.array(),output.numericType(),output.components()));
        }
        return List.copyOf(result);
    }
    private static List<GlShaderProgramStore.Sampler> activeSamplers(List<GlShaderProgramStore.Sampler> declared,
            LinkedHashMap<String,Uniform> uniforms,byte[] vertex,byte[] fragment) {
        final Map<Integer,GlSamplerReflection.Image> v,f;
        try {v=GlSamplerReflection.reflect(vertex);f=GlSamplerReflection.reflect(fragment);}
        catch(IllegalArgumentException invalid) {throw new Failure(invalid.getMessage());}
        List<GlShaderProgramStore.Sampler> active=new ArrayList<>();
        Set<Integer> expected=new HashSet<>();
        for(var sampler:declared) {
            expected.add(sampler.binding());
            var vi=v.get(sampler.binding());var fi=f.get(sampler.binding());
            if(vi==null&&fi==null) {uniforms.remove(sampler.name());continue;}
            if(vi!=null&&fi!=null&&!vi.equals(fi))throw new Failure("native sampler stage type mismatch: "+sampler.name());
            var image=vi!=null?vi:fi;
            GlSamplerType type=GlSamplerType.fromImage(image);
            if(type==null||type!=sampler.typeInfo())throw new Failure("native sampler image type mismatch: "+sampler.name()+" "+image);
            active.add(new GlShaderProgramStore.Sampler(sampler.binding(),sampler.slot(),sampler.name(),type,image,
                    (vi!=null?1:0)|(fi!=null?16:0)));
        }
        if(!expected.containsAll(v.keySet())||!expected.containsAll(f.keySet()))throw new Failure("unmapped native sampler binding");
        return active;
    }
    private record StageDeclarations(List<Declaration> ordinary,List<GlUniformBlocks.Block> blocks) { }
    private static StageDeclarations declarations(String source) {
        List<Declaration> result=new ArrayList<>();List<GlUniformBlocks.Block> blocks=new ArrayList<>();
        Set<String> names=new HashSet<>(),blockNames=new HashSet<>();
        Map<String,GlUniformBlocks.StructType> structs=new HashMap<>();
        for(var segment:GlUniformBlocks.segments(source)) {
            String text=segment.text();
            if(GlUniformBlocks.word(text,"buffer"))throw new Failure("SSBO buffer blocks are unsupported");
            if(text.startsWith("struct")&&GlUniformBlocks.word(text,"struct")) {
                // Struct types are private to the shader unless a uniform block member uses one (laid out there).
                var struct=GlUniformBlocks.parseStruct(segment);
                if(structs.put(struct.name(),struct)!=null)throw new Failure("duplicate struct definition: "+struct.name());
                continue;
            }
            if(GlUniformBlocks.word(text,"struct"))throw new Failure("unsupported struct declaration shape: "+text);
            if(GlUniformBlocks.word(text,"uniform")&&text.contains("{")) {
                var block=GlUniformBlocks.parse(segment,structs);
                if(!blockNames.add(block.name()))throw new Failure("duplicate uniform block: "+block.name());
                blocks.add(block);continue;
            }
            // Function prototypes (`bool f(vec3 a, out S s);`) declare no interface; their in/out are parameter qualifiers.
            if(PROTOTYPE.matcher(text).matches())continue;
            Matcher matcher=DECL.matcher(text);
            if(matcher.matches()) {
                String name=matcher.group(5);if(!names.add(name))throw new Failure("duplicate global declaration: "+name);
                if(structs.containsKey(matcher.group(4)))
                    throw new Failure("struct-typed "+matcher.group(3)+" declarations are unsupported: "+name);
                int count;Integer location=null,index=null;
                try {
                    count=matcher.group(6)==null?1:Integer.parseInt(matcher.group(6));
                    if(matcher.group(1)!=null) {
                        for(String part:matcher.group(1).split(",")) {
                            Matcher qualifier=LAYOUT_PART.matcher(part.trim());
                            if(!qualifier.matches())throw new Failure("unsupported global declaration layout/shape: "+text);
                            int value=Integer.parseInt(qualifier.group(2));
                            if(qualifier.group(1).equals("location")) {if(location!=null)throw new Failure("duplicate layout location: "+name);location=value;}
                            else {if(index!=null)throw new Failure("duplicate layout index: "+name);index=value;}
                        }
                        if(location==null)throw new Failure("layout index requires an explicit location: "+name);
                    }
                } catch(NumberFormatException e){throw new Failure("array bound or input location out of range");}
                if(count<1||count>256)throw new Failure("uniform array bound unsupported");
                result.add(new Declaration(matcher.group(2),matcher.group(3),matcher.group(4),name,count,matcher.group(6)!=null,location,index,matcher.group(7),segment.start(),segment.end()));
            } else if(GlUniformBlocks.word(text,"uniform")||GlUniformBlocks.word(text,"in")||GlUniformBlocks.word(text,"out"))
                throw new Failure("unsupported global declaration layout/shape: "+text);
        }
        return new StageDeclarations(List.copyOf(result),List.copyOf(blocks));
    }
    private static String translate(String source,StageDeclarations stage,String prefix,Map<String,Integer> varyings,
                                    List<GlShaderProgramStore.Input> inputs,boolean vertex,Map<String,Integer> descriptors) {
        return translate(source,stage,prefix,varyings,inputs,vertex,descriptors,null);
    }
    private static String translate(String source,StageDeclarations stage,String prefix,Map<String,Integer> varyings,
                                    List<GlShaderProgramStore.Input> inputs,boolean vertex,Map<String,Integer> descriptors,
                                    Map<String,Integer> outputLocations) {
        return translate(source,stage,prefix,varyings,inputs,vertex,descriptors,outputLocations,null);
    }
    private static String translate(String source,StageDeclarations stage,String prefix,Map<String,Integer> varyings,
                                    List<GlShaderProgramStore.Input> inputs,boolean vertex,Map<String,Integer> descriptors,
                                    Map<String,Integer> outputLocations,Map<String,Integer> outputIndices) {
        StringBuilder result=new StringBuilder();int cursor=0,output=0;
        for(var d:stage.ordinary()) {
            result.append(source,cursor,d.start);cursor=d.end;
            if(d.storage.equals("uniform"))continue;
            int location;
            if(vertex&&d.storage.equals("in"))location=inputs.stream().filter(x->x.name().equals(d.name)).findFirst().orElseThrow().location();
            else if((vertex&&d.storage.equals("out"))||(!vertex&&d.storage.equals("in")))location=varyings.get(d.name);
            else if(outputLocations!=null)location=outputLocations.get(d.name);
            else {location=output;output+=locationWidth(d);}
            boolean privateInactive=!vertex&&d.storage.equals("out")&&location<0;
            if(!privateInactive) {
                Integer index=outputIndices==null||vertex?null:outputIndices.get(d.name);
                result.append("layout(location=").append(location);
                if(index!=null&&index!=0)result.append(",index=").append(index);
                result.append(") ");
                if(d.qualifier!=null)result.append(d.qualifier).append(' ');
                result.append(d.storage).append(' ');
            }
            result.append(d.type).append(' ').append(d.name);
            if(d.array)result.append('[').append(d.count).append(']');result.append(';');
        }
        result.append(source,cursor,source.length());
        String translated=result.toString();
        // Ordinary declarations have already changed offsets; replace block source by exact segment text.
        for(var b:stage.blocks()) {
            String original=source.substring(b.start(),b.end());
            translated=translated.replace(original,b.vulkan(descriptors.get(b.name())));
        }
        String body=translated.replaceAll("(?m)^\\s*#version[^\\n]*","").replaceAll("(?m)^\\s*#line[^\\n]*","");
        body=body.replaceAll("\\bgl_VertexID\\b","gl_VertexIndex").replaceAll("\\bgl_InstanceID\\b","gl_InstanceIndex");
        if(vertex) {
            Matcher main=Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)\\s*\\{").matcher(body);
            if(!main.find())throw new Failure("unsupported vertex main signature");
            body=body.substring(0,main.end())+"\ngl_PointSize=1.0;\n"+body.substring(main.end());
        }
        return "#version 450\n"+prefix+body;
    }
    private static int align(int value,int alignment) {return (value+alignment-1)/alignment*alignment;}
    private static int columns(String type){return type.matches("mat[234](?:x[234])?")?type.charAt(3)-'0':0;}
    private static int rows(String type){int c=columns(type);return c==0?(type.matches("[biu]?vec[234]")?type.charAt(type.length()-1)-'0':1):type.length()>4?type.charAt(5)-'0':c;}
    private static int dimension(String type){int c=columns(type);return c==rows(type)?c:0;}
    private static int components(String type) {
        int c=columns(type);if(c>0)return c*rows(type);
        if(type.matches("[biu]?vec[234]"))return type.charAt(type.length()-1)-'0';
        if(Set.of("float","int","uint","bool").contains(type)||GlSamplerType.fromGlsl(type)!=null)return 1;
        throw new Failure("unsupported uniform/interface type: "+type);
    }
    private static boolean integer(String type){return type.equals("int")||type.equals("uint")||type.equals("bool")||type.startsWith("ivec")||type.startsWith("uvec")||type.startsWith("bvec");}
    private static int alignment(String type){int c=columns(type),n=components(type);return c>0||n>=3?16:n==2?8:4;}
    private static int locationWidth(Declaration d){return (columns(d.type)>0?columns(d.type):1)*d.count;}
    private static int[] nativeDefaults(Declaration d,Map<String,GlProgramReflection.Initial> vertex,Map<String,GlProgramReflection.Initial> fragment) {
        var vi=vertex.get(d.name);var fi=fragment.get(d.name);
        var initial=vi!=null&&vi.initialized()?vi:fi!=null&&fi.initialized()?fi:null;
        // A declaration with no initializer has the GL-defined zero initial value. Initialized values must be emitted by shaderc.
        if(d.initial==null)return new int[components(d.type)*d.count];
        if(initial==null)throw new Failure("native initializer was not emitted for "+d.name);
        if(initial.count()!=d.count||initial.array()!=d.array||!initial.type().equals(canonicalType(d.type)))
            throw new Failure("native initializer type mismatch: "+d.name);
        int[] bits=initial.bits();if(bits.length!=components(d.type)*d.count)throw new Failure("native initializer size mismatch: "+d.name);
        return bits;
    }
    private static String canonicalType(String type){return type.matches("mat([234])x\\1")?type.substring(0,4):type;}
    private static double[] decodeDefaults(String type,int[] bits) {
        double[] result=new double[bits.length];boolean unsigned=type.equals("uint")||type.startsWith("uvec");
        boolean signed=integer(type);
        for(int i=0;i<bits.length;i++)result[i]=unsigned?Integer.toUnsignedLong(bits[i]):signed?bits[i]:Float.intBitsToFloat(bits[i]);
        return result;
    }
    private record Reflected(List<GlShaderProgramStore.UniformBlock> blocks,List<Integer> bindings,GlProgramReflection.Result reflection) { }
    private static Reflected reflectLinked(LinkedHashMap<String,Uniform> uniforms,List<GlShaderProgramStore.Sampler> samplers,
            List<GlShaderProgramStore.UniformBlock> planned,List<Integer> bindings,Map<String,GlUniformBlocks.Block> declarations,
            byte[] vertexLayout,byte[] fragmentLayout,byte[] vertex,byte[] fragment) {
        var vl=GlProgramReflection.nativeBlocks(vertexLayout);var fl=GlProgramReflection.nativeBlocks(fragmentLayout);
        Map<Integer,Integer> va=GlProgramReflection.activeCounts(vertex,0),fa=GlProgramReflection.activeCounts(fragment,0);
        List<GlProgramReflection.ActiveUniform> reflected=new ArrayList<>();
        Map<String,GlShaderProgramStore.Sampler> samplerByName=new HashMap<>();for(var sampler:samplers)samplerByName.put(sampler.name(),sampler);
        for(var iterator=uniforms.entrySet().iterator();iterator.hasNext();) {
            var entry=iterator.next();Uniform u=entry.getValue();int stages;
            if(u.sampler()) {var sampler=samplerByName.get(u.name());stages=sampler==null?0:sampler.stages();}
            else {
                stages=(va.containsKey(u.offset())?1:0)|(fa.containsKey(u.offset())?16:0);
                var vm=memberAt(vl.get(0),u.offset());var fm=memberAt(fl.get(0),u.offset());
                if((stages&1)!=0&&vm==null||(stages&16)!=0&&fm==null)throw new Failure("native synthetic uniform layout missing: "+u.name());
                if(vm!=null)verifyMember(vm,u.type(),u.count(),u.array(),u.offset(),u.stride(),u.columns()>0?16:0);
                if(fm!=null)verifyMember(fm,u.type(),u.count(),u.array(),u.offset(),u.stride(),u.columns()>0?16:0);
            }
            if(stages==0){iterator.remove();continue;}
            int activeCount=u.array()?Math.max(va.getOrDefault(u.offset(),0),fa.getOrDefault(u.offset(),0)):u.count();
            if(activeCount<1||activeCount>u.count())throw new Failure("native active uniform array length mismatch: "+u.name());
            u=new Uniform(u.name(),u.type(),activeCount,u.offset(),u.stride(),u.components(),u.dimension(),u.integer(),u.sampler(),
                    Arrays.copyOf(u.defaults(),activeCount*u.components()),u.array(),u.columns(),u.rows(),u.matrixStride(),u.rowMajor(),u.glType(),stages,
                    Arrays.copyOf(u.defaultBits(),activeCount*u.components()));entry.setValue(u);
            reflected.add(new GlProgramReflection.ActiveUniform(u.array()?u.name()+"[0]":u.name(),u.type(),u.glType(),u.count(),u.array(),-1,-1,-1,-1,false,stages));
        }
        List<GlShaderProgramStore.UniformBlock> activeBlocks=new ArrayList<>();List<Integer> activeBindings=new ArrayList<>();
        List<GlProgramReflection.Block> reflectedBlocks=new ArrayList<>();
        for(var block:planned) {
            // std140 guarantees all block members remain active. The unoptimized native Block variables
            // prove stage presence and layout even where the executable optimizer removed every read.
            int stages=(vl.containsKey(block.binding())?1:0)|(fl.containsKey(block.binding())?16:0);
            var layout=vl.get(block.binding());if(layout==null)layout=fl.get(block.binding());
            if(layout==null||layout.size()!=block.size())throw new Failure("native external uniform block size mismatch: "+block.name());
            var expected=declarations.get(block.name());int index=activeBlocks.size();List<Integer> indices=new ArrayList<>();
            for(var declared:expected.members()) {
                var actual=memberAt(layout,declared.offset());if(actual==null)throw new Failure("native external member missing: "+declared.name());
                int matrix=columns(declared.type())>0?16:0;
                verifyMember(actual,declared.type(),declared.count(),declared.array(),declared.offset(),declared.stride(),matrix);
                var other=vl.get(block.binding())!=null&&fl.get(block.binding())!=null?memberAt(fl.get(block.binding()),declared.offset()):null;
                if(other!=null)verifyMember(other,declared.type(),declared.count(),declared.array(),declared.offset(),declared.stride(),matrix);
                // Explicit std140 retains every declared member when the block is active, including unused members.
                String name=block.name()+"."+actual.name()+(actual.shape().array()?"[0]":"");indices.add(reflected.size());
                reflected.add(new GlProgramReflection.ActiveUniform(name,declared.type(),GlProgramReflection.glType(declared.type()),actual.shape().count(),actual.shape().array(),
                        index,actual.offset(),actual.arrayStride(),actual.matrixStride(),actual.rowMajor(),stages));
            }
            activeBlocks.add(new GlShaderProgramStore.UniformBlock(index,block.name(),layout.size(),block.binding(),block.members()));
            activeBindings.add(bindings.get(block.index()));
            reflectedBlocks.add(new GlProgramReflection.Block(index,block.name(),layout.size(),block.binding(),stages,indices));
        }
        return new Reflected(List.copyOf(activeBlocks),List.copyOf(activeBindings),new GlProgramReflection.Result(reflected,reflectedBlocks));
    }
    private static GlProgramReflection.Member memberAt(GlProgramReflection.NativeBlock block,int offset) {
        if(block==null)return null;return block.members().stream().filter(m->m.offset()==offset).findFirst().orElse(null);
    }
    private static void verifyMember(GlProgramReflection.Member actual,String type,int count,boolean array,int offset,int stride,int matrixStride) {
        if(!GlProgramReflection.equivalent(actual.shape(),GlProgramReflection.declaredShape(type,count,array))||actual.offset()!=offset||
                array&&actual.arrayStride()!=stride||actual.matrixStride()!=matrixStride||actual.rowMajor())
            throw new Failure("native std140 member layout/type mismatch: "+actual.name());
    }
    @Override public void close(){if(compiler!=0){shaderc_compiler_release(compiler);compiler=0;}}
}
