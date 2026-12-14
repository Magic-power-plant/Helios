package net.vulkanmod.integration.opengl.shader;

import net.vulkanmod.gl.GlObjectNames;
import java.nio.*;
import java.util.*;

/** Render-thread-owned GL object semantics; independent from Minecraft, a GL context and GPU pipelines. */
public final class GlShaderProgramStore implements AutoCloseable {
    public static final int MAX_UNIFORM_BUFFER_BINDINGS=net.vulkanmod.gl.GlBufferLimits.UNIFORM_BUFFER_BINDINGS,
            MAX_UNIFORM_BLOCKS=net.vulkanmod.gl.GlBufferLimits.MAX_EXTERNAL_UNIFORM_BLOCKS,
            MAX_UNIFORM_BLOCK_SIZE=net.vulkanmod.gl.GlBufferLimits.MAX_UNIFORM_BLOCK_SIZE;
    static final int INVALID_ENUM=0x500, INVALID_VALUE=0x501, INVALID_OPERATION=0x502;
    private final Map<Integer,Shader> shaders=new LinkedHashMap<>();
    private final Map<Integer,Program> programs=new LinkedHashMap<>();
    private final Map<Integer,Location> locations=new HashMap<>();
    private final Map<String,Long> stats=new LinkedHashMap<>();
    private GlProgramCompiler compiler;
    private int current, nextLocation=1;
    private long generation;
    private boolean closed;

    public GlShaderProgramStore() { }
    public static final class ApiException extends RuntimeException {
        private final int errorCode;
        public ApiException(int errorCode,String message) { super(message); this.errorCode=errorCode; }
        public int errorCode() { return errorCode; }
    }
    public static final int MAX_VERTEX_ATTRIBS=16, MAX_DRAW_BUFFERS=8, MAX_SAMPLER_UNITS=48;
    /** GL 3.3 minimum; the second blend source of location zero only. */
    public static final int MAX_DUAL_SOURCE_DRAW_BUFFERS=1;
    /** One active attribute: matrices occupy columns() locations per array element. */
    public record Input(int location,String name,String type,int count,boolean array) {
        public Input(int location,String name,String type) { this(location,name,type,1,false); }
        public Input(int location,String name,String type,int count) { this(location,name,type,count,count>1); }
        public int columns() { return type.matches("mat[234](?:x[234])?")?type.charAt(3)-'0':1; }
        public int componentsPerColumn() {
            if(type.matches("mat[234](?:x[234])?"))return type.charAt(type.length()-1)-'0';
            return type.matches("[iu]?vec[234]")?type.charAt(type.length()-1)-'0':1;
        }
        public int locationWidth() { return columns()*count; }
    }
    public record Sampler(int binding,int slot,String name,GlSamplerType typeInfo,
                          GlSamplerReflection.Image image,int stages) {
        public String type(){return typeInfo.glsl();}
        public int target(){return typeInfo.target();}
        public boolean integer(){return typeInfo.integer();}
        public boolean unsigned(){return typeInfo.unsigned();}
        public boolean shadow(){return typeInfo.shadow();}
    }
    /** Final native fragment output. Numeric type: 0=float, 1=signed, 2=unsigned. */
    public record FragmentOutput(int location,int index,String name,String type,int count,boolean array,
                                 int numericType,int components) { }
    /** Descriptor binding is deliberately independent of the mutable GL binding point. */
    public record UniformBlock(int index,String name,int size,int binding,List<UniformBlockMember> members) {
        public UniformBlock { members=List.copyOf(members); }
    }
    public record ActiveVariable(String name,int size,int type) { }
    public record ActiveUniform(int index,String name,int size,int type,int blockIndex,int offset,int arrayStride,int matrixStride,boolean rowMajor,int stages) { }
    public record UniformShape(int components,int columns,int rows,int count,boolean array,GlUniformData.Kind kind,boolean sampler) { }
    public record UniformBlockMember(String name,String type,int count,boolean array,int offset,int stride) { }
    public record FeedbackOutput(String name, int type, int size, int buffer, int offset, int bytes) {}

    public static final class Executable {
        private final List<FeedbackOutput> feedback;
        public List<FeedbackOutput> feedback() { return feedback; }
        private final int program;
        private final long generation;
        private final byte[] vertex,fragment;
        private final int fragCoordOffset;
        final ByteBuffer data;
        final LinkedHashMap<String,GlProgramCompiler.Uniform> uniforms;
        final Map<String,Integer> units=new HashMap<>();
        private final List<Input> inputs;
        private final List<Sampler> samplers;
        private final List<FragmentOutput> fragmentOutputs;
        private final List<UniformBlock> blocks;
        private final int[] blockBindings;
        private final GlProgramReflection.Result reflection;
        private final Map<String,int[]> samplerUnits=new HashMap<>();
        Executable(int program,long generation,GlProgramCompiler.Linked linked) {
            feedback = List.copyOf(linked.feedback());
            this.program=program; this.generation=generation; vertex=linked.vertex(); fragment=linked.fragment();
            uniforms=linked.uniforms(); inputs=List.copyOf(linked.inputs()); samplers=List.copyOf(linked.samplers());
            fragmentOutputs=List.copyOf(linked.fragmentOutputs());
            blocks=List.copyOf(linked.blocks());blockBindings=linked.blockBindings().stream().mapToInt(Integer::intValue).toArray();
            reflection=linked.reflection();
            fragCoordOffset = linked.fragCoordOffset();
            data=ByteBuffer.allocateDirect(linked.size()).order(ByteOrder.nativeOrder());
            for(var u:uniforms.values()) {
                int[] bits=u.defaultBits();
                if(u.sampler()) {
                    int[] values=new int[u.count()];if(bits!=null)System.arraycopy(bits,0,values,0,Math.min(values.length,bits.length));
                    samplerUnits.put(u.name(),values);units.put(u.name(),values[0]);
                } else {
                    if(bits==null||(long)u.count()*u.components()>bits.length)
                        throw new GlProgramCompiler.Failure("native initializer unavailable: "+u.name());
                    GlUniformData.writeBits(data,u.offset(),u.stride(),0,u.count(),storageColumns(u),u.rows(),u.matrixStride(),u.rowMajor(),bits,false);
                }
            }
        }
        public int program() { return program; }
        public long generation() { return generation; }
        public byte[] vertexSpirv() { return vertex.clone(); }
        public byte[] fragmentSpirv() { return fragment.clone(); }
        public ByteBuffer uniformData() { return data.asReadOnlyBuffer().order(ByteOrder.nativeOrder()); }
        public int uniformSize() { return data.capacity(); }
        public int fragCoordOffset() { return fragCoordOffset; }
        public List<Input> inputs() { return inputs; }
        public List<Sampler> samplers() { return samplers; }
        public List<FragmentOutput> fragmentOutputs() { return fragmentOutputs; }
        public List<UniformBlock> uniformBlocks() { return blocks; }
        /** Compiler builds both block lists with the same stable active index. */
        public int uniformBlockStages(int index) {
            if(index<0||index>=blocks.size()||index>=reflection.blocks().size())throw new ApiException(INVALID_VALUE,"uniform block index out of range");
            return reflection.blocks().get(index).stages();
        }
        /** The internal coordinate transform also needs binding zero in otherwise uniform-free programs. */
        public int packedUniformStages() {
            int stages = fragCoordOffset >= 0 ? 0x10 : 0;
            for (var uniform : uniforms.values()) {
                if (!uniform.sampler()) stages |= uniform.stages();
            }
            return stages;
        }
        public int uniformBlockBinding(int index) {
            if(index<0||index>=blocks.size())throw new ApiException(INVALID_VALUE,"uniform block index out of range");
            return blockBindings[index];
        }
        public int samplerUnit(String name) { return units.getOrDefault(name,0); }
        /** GL draw validation: distinct active sampler types cannot share a unit. */
        public boolean samplerUnitsCompatible() {
            Map<Integer,GlSamplerType> used=new HashMap<>();
            for(var sampler:samplers) {
                GlSamplerType previous=used.putIfAbsent(samplerUnit(sampler.name()),sampler.typeInfo());
                if(previous!=null && previous!=sampler.typeInfo())return false;
            }
            return true;
        }
        public GlProgramReflection.Result reflection() { return reflection; }
    }
    private static final class Shader {
        final int id,type; String source="",log="",compiledSource; boolean compiled,deleted; int references;
        Shader(int id,int type) { this.id=id;this.type=type; }
    }
    private static final class Program {
        final int id; final LinkedHashSet<Shader> attached=new LinkedHashSet<>();
        String log="";boolean linked,deleted,linkAttempted,validated;Executable executable;
        GlProgramReflection.Result lastReflection;
        List<Input> lastInputs=List.of();
        int[] lastBlockBindings=new int[0];
        final Map<String,Integer> locations=new HashMap<>();
        final Map<String,Integer> attributeBindings=new LinkedHashMap<>();
        final Map<String,Integer> fragmentBindings=new LinkedHashMap<>();
        final Map<String,Integer> fragmentIndices=new LinkedHashMap<>();
        List<String> feedbackNames = List.of();
        int feedbackMode = 0x8C8C;
        int linkedFeedbackMode = 0x8C8C;
        Program(int id) { this.id=id; }
    }
    private record Location(Executable executable,GlProgramCompiler.Uniform uniform,int element) { }
    private static int storageColumns(GlProgramCompiler.Uniform u){return u.columns()>0?u.columns():1;}
    private void count(String name) { stats.merge(name,1L,Long::sum); }
    private void live() { if(closed) throw new ApiException(INVALID_OPERATION,"store closed"); }
    private Shader shader(int id) { live();Shader s=shaders.get(id);if(s==null) throw new ApiException(INVALID_VALUE,"unknown shader "+id);return s; }
    private Program program(int id) { live();Program p=programs.get(id);if(p==null) throw new ApiException(INVALID_VALUE,"unknown program "+id);return p; }
    private GlProgramCompiler compiler() { if(compiler==null) compiler=new GlProgramCompiler();return compiler; }
    public int createShader(int type) {
        live();if(type!=0x8B31 && type!=0x8B30) throw new ApiException(INVALID_ENUM,"only vertex/fragment shaders supported");
        int id=GlObjectNames.allocate();shaders.put(id,new Shader(id,type));count("shaderCreated");return id;
    }
    public void shaderSource(int id,String source) { var s=shader(id);if(source==null) throw new ApiException(INVALID_VALUE,"null source");s.source=source;s.compiled=false;s.compiledSource=null;s.log=""; }
    public void compileShader(int id) {
        var s=shader(id);s.compiled=false;s.compiledSource=null;s.log="";count("shaderCompileAttempts");
        try { var result=compiler().validate(s.type,s.source);s.compiledSource=result.source();s.log=result.log();s.compiled=true;count("shaderCompileSuccess");if(result.versionRaised())count("glsl150VersionFloorRetries"); }
        catch(GlUniformBlocks.Failure failure) { s.log=failure.getMessage();count("shaderCompileFailure"); }
    }
    public int getShaderi(int id,int pname) {
        validateShaderObject(id);var s=shader(id);return switch(pname) {
            case 0x8B81->s.compiled?1:0;case 0x8B80->s.deleted?1:0;case 0x8B84->s.log.isEmpty()?0:utf8Length(s.log)+1;
            case 0x8B88->s.source.isEmpty()?0:utf8Length(s.source)+1;case 0x8B4F->s.type;default->throw new ApiException(INVALID_ENUM,"unknown shader query");};
    }
    public String getShaderInfoLog(int id,int maxLength) { return log(shader(id).log,maxLength); }
    public void deleteShader(int id) { if(id==0)return;var s=shader(id);s.deleted=true;if(s.references==0)shaders.remove(id);count("shaderDeleted"); }
    public int createProgram() { live();int id=GlObjectNames.allocate();programs.put(id,new Program(id));count("programCreated");return id; }
    public void attachShader(int program,int shader) {
        var p=program(program);var s=shader(shader);
        if(!p.attached.add(s))throw new ApiException(INVALID_OPERATION,"shader already attached");s.references++;
    }
    public void validateShaderObject(int id) {
        live();if(programs.containsKey(id))throw new ApiException(INVALID_OPERATION,"shader name refers to a program");
        shader(id);
    }
    public void validateProgramObject(int id) {
        live();if(shaders.containsKey(id))throw new ApiException(INVALID_OPERATION,"program name refers to a shader");
        program(id);
    }
    public void compileShaderChecked(int id){validateShaderObject(id);compileShader(id);}
    public void attachShaderChecked(int program,int shader){validateProgramObject(program);validateShaderObject(shader);attachShader(program,shader);}
    public void linkProgramChecked(int id){validateProgramObject(id);linkProgram(id);}
    public void useProgramChecked(int id){if(id!=0)validateProgramObject(id);useProgram(id);}
    public void deleteShaderChecked(int id){if(id!=0)validateShaderObject(id);deleteShader(id);}
    public void deleteProgramChecked(int id){if(id!=0)validateProgramObject(id);deleteProgram(id);}
    public int getShaderParameter(int id,int pname) {
        live();if(programs.containsKey(id))throw new ApiException(INVALID_OPERATION,"shader parameter name refers to a program");
        return getShaderi(id,pname);
    }
    public int getProgramParameter(int id,int pname) {
        live();if(shaders.containsKey(id))throw new ApiException(INVALID_OPERATION,"program parameter name refers to a shader");
        return getProgrami(id,pname);
    }
    public String getShaderSource(int id) {
        live();if(programs.containsKey(id))throw new ApiException(INVALID_OPERATION,"source query name refers to a program");
        return shader(id).source;
    }
    public int[] getAttachedShaders(int id) {
        live();if(shaders.containsKey(id))throw new ApiException(INVALID_OPERATION,"attachment query name refers to a shader");
        return program(id).attached.stream().mapToInt(s -> s.id).toArray();
    }
    public boolean isShader(int id) { live(); return id!=0&&shaders.containsKey(id); }
    public boolean isProgram(int id) { live(); return id!=0&&programs.containsKey(id); }
    public void detachShader(int program,int shader) {
        live();
        if(shaders.containsKey(program))throw new ApiException(INVALID_OPERATION,"program name refers to a shader");
        if(programs.containsKey(shader))throw new ApiException(INVALID_OPERATION,"shader name refers to a program");
        var p=program(program);var s=shader(shader);
        if(!p.attached.remove(s))throw new ApiException(INVALID_OPERATION,"shader not attached to program");
        s.references--;
        if(s.deleted&&s.references==0)shaders.remove(s.id);
    }
    /** Records a binding for the next link; explicit shader locations take precedence. */
    public void bindAttribLocation(int program,int index,CharSequence name) {
        var p=attributeProgram(program);
        if(index<0||index>=MAX_VERTEX_ATTRIBS)throw new ApiException(INVALID_VALUE,"attribute index out of range");
        if(name==null)throw new ApiException(INVALID_VALUE,"null attribute name");
        String key=name.toString();
        if(key.startsWith("gl_"))throw new ApiException(INVALID_OPERATION,"reserved attribute name");
        if(key.endsWith("[0]"))key=key.substring(0,key.length()-3);
        p.attributeBindings.put(key,index);
    }
    public int getAttribLocation(int program,CharSequence name) {
        var p=attributeProgram(program);
        if(!p.linked||p.executable==null)throw new ApiException(INVALID_OPERATION,"attribute lookup requires linked program");
        if(name==null)throw new ApiException(INVALID_VALUE,"null attribute name");
        String key=name.toString();if(key.startsWith("gl_"))return -1;
        for(var input:p.executable.inputs) {
            if(input.name().equals(key))return input.location();
            String prefix=input.name()+"[";
            if(input.array()&&key.startsWith(prefix)&&key.endsWith("]")) {
                String element=key.substring(prefix.length(),key.length()-1);
                if(!element.matches("0|[1-9][0-9]*"))return -1;
                try {int index=Integer.parseInt(element);return index<input.count()?input.location()+index*input.columns():-1;}
                catch(NumberFormatException ignored) {return -1;}
            }
        }
        return -1;
    }
    /** API binding takes effect only on the next successful link. */
    public void bindFragDataLocation(int program,int color,CharSequence name) {
        bindFragDataLocationIndexed(program,color,0,name);
    }
    /** BindFragDataLocationIndexed: index 1 names the second source of dual-source blending. */
    public void bindFragDataLocationIndexed(int program,int color,int index,CharSequence name) {
        var p=fragmentProgram(program);
        if(index<0||index>1)throw new ApiException(INVALID_VALUE,"fragment output index must be 0 or 1");
        if(color<0||color>=(index==0?MAX_DRAW_BUFFERS:MAX_DUAL_SOURCE_DRAW_BUFFERS))throw new ApiException(INVALID_VALUE,"fragment color number out of range");
        if(name==null)throw new ApiException(INVALID_VALUE,"null fragment output name");
        String key=name.toString();
        if(key.startsWith("gl_"))throw new ApiException(INVALID_OPERATION,"reserved fragment output name");
        if(key.endsWith("[0]"))key=key.substring(0,key.length()-3);
        p.fragmentBindings.put(key,color);
        p.fragmentIndices.put(key,index);
    }
    /** GetFragDataIndex: the index of a linked active output, -1 when the name is not one. */
    public int getFragDataIndex(int program,CharSequence name) {
        var p=fragmentProgram(program);
        if(!p.linked||p.executable==null)throw new ApiException(INVALID_OPERATION,"fragment lookup requires linked program");
        if(name==null)throw new ApiException(INVALID_VALUE,"null fragment output name");
        String key=name.toString();if(key.startsWith("gl_"))return -1;
        for(var output:p.executable.fragmentOutputs) {
            if(output.name().equals(key))return output.index();
            String prefix=output.name()+"[";
            if(output.array()&&key.startsWith(prefix)&&key.endsWith("]")) {
                String element=key.substring(prefix.length(),key.length()-1);
                if(!element.matches("0|[1-9][0-9]*"))return -1;
                try{return Integer.parseInt(element)<output.count()?output.index():-1;}
                catch(NumberFormatException ignored){return -1;}
            }
        }
        return -1;
    }
    public int getFragDataLocation(int program,CharSequence name) {
        var p=fragmentProgram(program);
        if(!p.linked||p.executable==null)throw new ApiException(INVALID_OPERATION,"fragment lookup requires linked program");
        if(name==null)throw new ApiException(INVALID_VALUE,"null fragment output name");
        String key=name.toString();if(key.startsWith("gl_"))return -1;
        for(var output:p.executable.fragmentOutputs) {
            if(output.name().equals(key))return output.location();
            String prefix=output.name()+"[";
            if(output.array()&&key.startsWith(prefix)&&key.endsWith("]")) {
                String element=key.substring(prefix.length(),key.length()-1);
                if(!element.matches("0|[1-9][0-9]*"))return -1;
                try{int index=Integer.parseInt(element);return index<output.count()?output.location()+index:-1;}
                catch(NumberFormatException ignored){return -1;}
            }
        }
        return -1;
    }
    private Program fragmentProgram(int id) {
        live();var program=programs.get(id);
        if(program==null)throw new ApiException(INVALID_OPERATION,"object is not a program: "+id);
        return program;
    }
    private Program attributeProgram(int id) {
        live();if(shaders.containsKey(id))throw new ApiException(INVALID_OPERATION,"object is not a program: "+id);
        return program(id);
    }
    public void feedbackVaryings(int id, List<String> names, int mode) {
        validateProgramObject(id);
        if (mode != 0x8C8C && mode != 0x8C8D) throw new ApiException(INVALID_ENUM, "feedback layout");
        if (mode == 0x8C8D && names.size() > 4) throw new ApiException(INVALID_VALUE, "too many feedback buffers");
        Program p = program(id);
        p.feedbackNames = List.copyOf(names);
        p.feedbackMode = mode;
    }

    public FeedbackOutput feedbackOutput(int id, int index) {
        validateProgramObject(id);
        Program p = program(id);
        if (!p.linked || index < 0 || index >= p.executable.feedback.size())
            throw new ApiException(INVALID_VALUE, "feedback varying index");
        return p.executable.feedback.get(index);
    }

    public void linkProgram(int id) {
        var p=program(id);p.linked=false;p.validated=false;p.linkAttempted=true;p.lastReflection=null;p.lastInputs=List.of();p.lastBlockBindings=new int[0];p.log="";count("programLinkAttempts");
        Shader vs=null,fs=null;
        try {
            for(var s:p.attached) {
                if(!s.compiled)throw new GlProgramCompiler.Failure("attached shader not compiled: "+s.id);
                if(s.type==0x8B31) { if(vs!=null)throw new GlProgramCompiler.Failure("multiple vertex shaders unsupported");vs=s; }
                else { if(fs!=null)throw new GlProgramCompiler.Failure("multiple fragment shaders unsupported");fs=s; }
            }
            if (vs == null) throw new GlProgramCompiler.Failure("vertex stage required");
            // Depth/stencil-only passes (including Arc3D clip masks) have no color output.
            String fragment = fs == null ? "#version 330 core\nvoid main() {}" : fs.compiledSource;
            var linked = compiler().link(vs.compiledSource, fragment, p.attributeBindings, p.fragmentBindings,
                    p.fragmentIndices, p.feedbackNames, p.feedbackMode);
            p.linkedFeedbackMode = p.feedbackMode;
            p.lastReflection=linked.reflection();
            p.lastInputs=List.copyOf(linked.inputs());
            p.lastBlockBindings=linked.blockBindings().stream().mapToInt(Integer::intValue).toArray();
            Executable replacement=new Executable(id,generation+1,linked);
            invalidateLocations(p);
            p.executable=replacement;generation++;p.log=linked.log();p.linked=true;count("programLinkSuccess");
        } catch(GlUniformBlocks.Failure failure) { p.log=failure.getMessage();count("programLinkFailure"); }
    }
    private void invalidateLocations(Program p) { for(int id:p.locations.values())locations.remove(id);p.locations.clear(); }
    public int getProgrami(int id,int pname) {
        validateProgramObject(id);var p=program(id);return switch(pname) {
            case 0x8B82->p.linked?1:0;case 0x8B80->p.deleted?1:0;case 0x8B83->p.validated?1:0;
            case 0x8B84->p.log.isEmpty()?0:utf8Length(p.log)+1;case 0x8B85->p.attached.size();
            case 0x8B86->p.lastReflection==null?0:p.lastReflection.uniforms().size();
            case 0x8B87->p.lastReflection==null?0:p.lastReflection.uniforms().stream().mapToInt(u->utf8Length(u.name())+1).max().orElse(0);
            case 0x8B89->p.lastInputs.size();
            case 0x8B8A->p.lastInputs.stream().mapToInt(a->utf8Length(a.name()+(a.array()?"[0]":""))+1).max().orElse(0);
            case 0x8A36->p.lastReflection==null?0:p.lastReflection.blocks().size();
            case 0x8A35->p.lastReflection==null?0:p.lastReflection.blocks().stream().mapToInt(b->utf8Length(b.name())+1).max().orElse(0);
            case 0x8C7F -> p.linkedFeedbackMode;
            case 0x8C83 -> p.linked ? p.executable.feedback.size() : 0;
            case 0x8C76 -> p.linked ? p.executable.feedback.stream().mapToInt(v -> utf8Length(v.name()) + 1).max().orElse(0) : 0;
            case 0x8916,0x8917,0x8918->throw new ApiException(INVALID_OPERATION,"program contains no geometry executable");
            default->throw new ApiException(INVALID_ENUM,"unknown GL3.3 program query");};
    }
    public String getProgramInfoLog(int id,int maxLength) { return log(program(id).log,maxLength); }
    private static int utf8Length(String value) { return value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length; }
    private static String log(String value,int max) {
        if(max<0)throw new ApiException(INVALID_VALUE,"negative maxLength");
        int end=0,bytes=0;
        while(end<value.length()) {int cp=value.codePointAt(end);int width=utf8Length(new String(Character.toChars(cp)));if(bytes+width>Math.max(0,max-1))break;bytes+=width;end+=Character.charCount(cp);}
        return value.substring(0,end);
    }
    public void deleteProgram(int id) { if(id==0)return;var p=program(id);p.deleted=true;if(current!=id)retire(p); }
    private void retire(Program p) { invalidateLocations(p);programs.remove(p.id);for(var s:p.attached) {s.references--;if(s.deleted&&s.references==0)shaders.remove(s.id);}p.attached.clear();count("programDeleted"); }
    public void useProgram(int id) {
        live();if(id!=0) {var p=program(id);if(!p.linked||p.executable==null)throw new ApiException(INVALID_OPERATION,"program not successfully linked");}
        int old=current;current=id;if(old!=id&&old!=0) {var p=programs.get(old);if(p!=null&&p.deleted)retire(p);}
    }
    public int currentProgram() { live();return current; }
    public int getUniformLocation(int program,CharSequence name) {
        validateProgramObject(program);var p=program(program);if(!p.linked||p.executable==null)throw new ApiException(INVALID_OPERATION,"uniform lookup requires linked program");
        if(name==null)throw new ApiException(INVALID_VALUE,"null uniform name");
        String key=name.toString();if(key.startsWith("gl_"))return -1;int element=0;int bracket=key.indexOf('[');
        if(bracket>=0){if(!key.endsWith("]"))return -1;String raw=key.substring(bracket+1,key.length()-1);if(!raw.matches("0|[1-9][0-9]*"))return -1;
            try{element=Integer.parseInt(raw);}catch(NumberFormatException ignored){return -1;}key=key.substring(0,bracket);}
        var u=p.executable.uniforms.get(key);if(u==null||element>=u.count()||bracket>=0&&!u.array())return -1;
        String baseKey=key;String lookup=baseKey+"["+element+"]";
        Integer existing=p.locations.get(lookup);if(existing!=null)return existing;
        long end=(long)nextLocation+u.count();if(end>Integer.MAX_VALUE)throw new ApiException(0x505,"uniform location namespace exhausted");
        int base=nextLocation;nextLocation+=u.count();
        for(int i=0;i<u.count();i++){int id=base+i;p.locations.put(baseKey+"["+i+"]",id);locations.put(id,new Location(p.executable,u,i));}
        return base+element;
    }
    private Program reflectionProgram(int id){validateProgramObject(id);var p=program(id);if(!p.linkAttempted)throw new ApiException(INVALID_OPERATION,"program has never been linked");return p;}
    private static List<GlProgramReflection.ActiveUniform> uniforms(Program p){return p.lastReflection==null?List.of():p.lastReflection.uniforms();}
    private static List<GlProgramReflection.Block> reflectedBlocks(Program p){return p.lastReflection==null?List.of():p.lastReflection.blocks();}
    public Executable executableForValidation(int id){validateProgramObject(id);var p=program(id);return p.linked?p.executable:null;}
    public void recordValidation(int id,boolean valid,String diagnostic){validateProgramObject(id);var p=program(id);p.validated=valid&&p.linked&&p.executable!=null;p.log=diagnostic==null?"":diagnostic;if(!p.validated&&p.log.isEmpty())p.log="Program validation failed";}
    public ActiveVariable activeAttrib(int id,int index){var p=reflectionProgram(id);if(index<0||index>=p.lastInputs.size())throw new ApiException(INVALID_VALUE,"active attribute index out of range");
        var a=p.lastInputs.get(index);return new ActiveVariable(a.name()+(a.array()?"[0]":""),a.count(),attributeType(a));}
    private static int attributeType(Input a){String type=a.type();int cols=a.columns(),rows=a.componentsPerColumn();if(type.startsWith("mat"))return matrixType(cols,rows);
        return type.startsWith("u")?(rows==1?0x1405:0x8DC6+rows-2):type.startsWith("i")?(rows==1?0x1404:0x8B53+rows-2):(rows==1?0x1406:0x8B50+rows-2);}
    private static int matrixType(int c,int r){return switch(c*10+r){case 22->0x8B5A;case 33->0x8B5B;case 44->0x8B5C;case 23->0x8B65;case 24->0x8B66;case 32->0x8B67;case 34->0x8B68;case 42->0x8B69;case 43->0x8B6A;default->throw new ApiException(INVALID_OPERATION,"unsupported reflected attribute matrix shape");};}
    public ActiveUniform activeUniform(int id,int index){var p=reflectionProgram(id);var list=uniforms(p);if(index<0||index>=list.size())throw new ApiException(INVALID_VALUE,"active uniform index out of range");
        var u=list.get(index);return new ActiveUniform(index,u.name(),u.count(),u.glType(),u.blockIndex(),u.offset(),u.arrayStride(),u.matrixStride(),u.rowMajor(),u.stages());}
    public String activeUniformName(int id,int index){return activeUniform(id,index).name();}
    private static boolean uniformName(GlProgramReflection.ActiveUniform u,String input){
        if(u.name().equals(input))return true;
        if(!u.array())return false;String base=u.name().endsWith("[0]")?u.name().substring(0,u.name().length()-3):u.name();
        if(base.equals(input))return true;if(!input.startsWith(base+"[")||!input.endsWith("]"))return false;
        String raw=input.substring(base.length()+1,input.length()-1);if(!raw.matches("0|[1-9][0-9]*"))return false;
        try{return Integer.parseInt(raw)<u.count();}catch(NumberFormatException ignored){return false;}
    }
    public int[] uniformIndices(int id,List<String> names){var p=reflectionProgram(id);if(names==null)throw new ApiException(INVALID_VALUE,"null uniform names");int[] out=new int[names.size()];Arrays.fill(out,-1);
        for(int n=0;n<names.size();n++){String name=names.get(n);if(name==null)throw new ApiException(INVALID_VALUE,"null uniform name");var list=uniforms(p);for(int i=0;i<list.size();i++)if(uniformName(list.get(i),name)){out[n]=i;break;}}return out;}
    public int[] activeUniformProperties(int id,int[] indices,int pname){reflectionProgram(id);if(indices==null)throw new ApiException(INVALID_VALUE,"null uniform indices");if(pname<0x8A37||pname>0x8A3E)throw new ApiException(INVALID_ENUM,"unknown GL3.3 uniform property");
        int[] out=new int[indices.length];for(int i=0;i<indices.length;i++){var u=activeUniform(id,indices[i]);out[i]=switch(pname){case 0x8A37->u.type();case 0x8A38->u.size();case 0x8A39->utf8Length(u.name())+1;case 0x8A3A->u.blockIndex();case 0x8A3B->u.offset();case 0x8A3C->u.arrayStride();case 0x8A3D->u.matrixStride();default->u.rowMajor()?1:0;};}return out;}
    private GlProgramReflection.Block reflectedBlock(int id,int index){var p=reflectionProgram(id);var list=reflectedBlocks(p);if(index<0||index>=list.size())throw new ApiException(INVALID_VALUE,"active block index out of range");return list.get(index);}
    public String activeUniformBlockName(int id,int index){return reflectedBlock(id,index).name();}
    public int getUniformBlockIndex(int id,CharSequence name){var p=reflectionProgram(id);if(name==null)throw new ApiException(INVALID_VALUE,"null uniform block name");for(var block:reflectedBlocks(p))if(block.name().contentEquals(name))return block.index();return -1;}
    public int[] activeUniformBlockProperty(int id,int index,int pname){var block=reflectedBlock(id,index);var p=reflectionProgram(id);
        return switch(pname){case 0x8A3F->new int[]{p.lastBlockBindings[index]};case 0x8A40->new int[]{block.size()};case 0x8A41->new int[]{utf8Length(block.name())+1};case 0x8A42->new int[]{block.uniformIndices().size()};case 0x8A43->block.uniformIndices().stream().mapToInt(Integer::intValue).toArray();case 0x8A44->new int[]{(block.stages()&1)!=0?1:0};case 0x8A45->new int[]{0};case 0x8A46->new int[]{(block.stages()&16)!=0?1:0};default->throw new ApiException(INVALID_ENUM,"unknown GL3.3 block property");};}
    public void uniformBlockBinding(int id,int index,int binding){var block=reflectedBlock(id,index);var p=reflectionProgram(id);if(binding<0||binding>=MAX_UNIFORM_BUFFER_BINDINGS)throw new ApiException(INVALID_VALUE,"uniform block binding out of range");p.lastBlockBindings[index]=binding;
        if(p.linked&&p.executable!=null&&index<p.executable.blockBindings.length)p.executable.blockBindings[index]=binding;}
    private Location location(int id) {
        live();if(id==-1)return null;var l=locations.get(id);
        if(l==null||current==0||programs.get(current)==null||programs.get(current).executable!=l.executable)
            throw new ApiException(INVALID_OPERATION,"stale or foreign uniform location");return l;
    }
    private static GlUniformData.Kind kind(GlProgramCompiler.Uniform u){
        String type=u.type();return type.equals("bool")||type.startsWith("bvec")?GlUniformData.Kind.BOOLEAN:
                type.equals("uint")||type.startsWith("uvec")?GlUniformData.Kind.UNSIGNED:
                type.equals("int")||type.startsWith("ivec")||u.sampler()?GlUniformData.Kind.SIGNED:GlUniformData.Kind.FLOAT;
    }
    private static int rows(GlProgramCompiler.Uniform u){return u.rows()>0?u.rows():u.components();}
    public UniformShape uniformShape(int id){var l=location(id);if(l==null)return null;var u=l.uniform;
        return new UniformShape(u.components(),storageColumns(u),rows(u),u.count()-l.element,u.array(),kind(u),u.sampler());}
    public int validateUniformVector(int id,int components,int count,int incoming){
        if(incoming<0||incoming>2)throw new ApiException(INVALID_ENUM,"unknown uniform input kind");
        return validateUniformVector(id,components,count,incoming==0?GlUniformData.Kind.FLOAT:incoming==1?GlUniformData.Kind.SIGNED:GlUniformData.Kind.UNSIGNED);
    }
    public int validateUniformVector(int id,int components,int count,GlUniformData.Kind incoming){
        if(count<0)throw new ApiException(INVALID_VALUE,"negative uniform count");var l=location(id);if(l==null)return 0;var u=l.uniform;
        if(components<1||components>4||u.columns()>0||u.components()!=components||!u.array()&&count>1)
            throw new ApiException(INVALID_OPERATION,"uniform vector shape/count mismatch");
        if(u.sampler()){if(incoming!=GlUniformData.Kind.SIGNED||components!=1)throw new ApiException(INVALID_OPERATION,"sampler requires 1i/1iv");}
        else if(kind(u)!=GlUniformData.Kind.BOOLEAN&&kind(u)!=incoming)throw new ApiException(INVALID_OPERATION,"uniform numeric type mismatch");
        return Math.min(count,u.count()-l.element);
    }
    private static void requireValues(int matrices,int components,int length){if((long)matrices*components>length)throw new ApiException(INVALID_VALUE,"insufficient uniform input");}
    private void write(Location l,int count,int[] bits,boolean transpose){var u=l.uniform;
        GlUniformData.writeBits(l.executable.data,u.offset(),u.stride(),l.element,count,storageColumns(u),rows(u),u.matrixStride(),u.rowMajor(),bits,transpose);
        count("uniformWrites");
    }
    public void uniformFloatVector(int id,int components,int count,float[] values){
        int actual=validateUniformVector(id,components,count,0);if(actual==0)return;
        if(values==null)throw new ApiException(INVALID_VALUE,"null uniform input");requireValues(actual,components,values.length);
        var l=location(id);int[] bits=new int[actual*components];for(int i=0;i<bits.length;i++)bits[i]=kind(l.uniform)==GlUniformData.Kind.BOOLEAN?(values[i]==0?0:1):Float.floatToRawIntBits(values[i]);
        write(l,actual,bits,false);
    }
    public void uniformIntVector(int id,int components,int count,int[] values){uniformIntegerVector(id,components,count,values,false);}
    public void uniformUIntVector(int id,int components,int count,int[] values){uniformIntegerVector(id,components,count,values,true);}
    private void uniformIntegerVector(int id,int components,int count,int[] values,boolean unsigned){
        int actual=validateUniformVector(id,components,count,unsigned?2:1);if(actual==0)return;
        if(values==null)throw new ApiException(INVALID_VALUE,"null uniform input");requireValues(actual,components,values.length);var l=location(id);var u=l.uniform;
        if(u.sampler()){
            for(int i=0;i<actual;i++)if(values[i]<0||values[i]>=MAX_SAMPLER_UNITS)throw new ApiException(INVALID_VALUE,"sampler unit out of range");
            int[] units=l.executable.samplerUnits.get(u.name());if(units==null)throw new ApiException(INVALID_OPERATION,"missing sampler value store");
            System.arraycopy(values,0,units,l.element,actual);l.executable.units.put(u.name(),units[0]);count("uniformWrites");return;
        }
        int[] bits=Arrays.copyOf(values,actual*components);if(kind(u)==GlUniformData.Kind.BOOLEAN)for(int i=0;i<bits.length;i++)bits[i]=bits[i]==0?0:1;write(l,actual,bits,false);
    }
    public void uniformFloats(int id,float... values){var l=location(id);if(l==null)return;uniformFloatVector(id,l.uniform.components(),1,values);}
    public void uniformInts(int id,int... values){var l=location(id);if(l==null)return;uniformIntVector(id,l.uniform.components(),1,values);}
    public int validateUniformMatrix(int id,int dimension,int count){return validateUniformMatrix(id,dimension,dimension,count);}
    public int validateUniformMatrix(int id,int columns,int rows,int count){
        if(count<0)throw new ApiException(INVALID_VALUE,"negative matrix count");var l=location(id);if(l==null)return 0;var u=l.uniform;
        if(columns<2||columns>4||rows<2||rows>4||u.sampler()||kind(u)!=GlUniformData.Kind.FLOAT||u.columns()!=columns||u.rows()!=rows||!u.array()&&count>1)
            throw new ApiException(INVALID_OPERATION,"matrix uniform shape/count mismatch");
        return Math.min(count,u.count()-l.element);
    }
    public void uniformMatrix(int id,int dimension,int count,boolean transpose,float[] values){uniformMatrix(id,dimension,dimension,count,transpose,values);}
    public void uniformMatrix(int id,int columns,int rows,int count,boolean transpose,float[] values){
        int actual=validateUniformMatrix(id,columns,rows,count);if(actual==0)return;
        if(values==null)throw new ApiException(INVALID_VALUE,"null matrix input");requireValues(actual,columns*rows,values.length);
        int[] bits=new int[actual*columns*rows];for(int i=0;i<bits.length;i++)bits[i]=Float.floatToRawIntBits(values[i]);write(location(id),actual,bits,transpose);
    }
    public void uniformMatrix(int id,int dimension,boolean transpose,FloatBuffer values){GlUniformMatrixFunctions.write(this,id,dimension,transpose,values);}
    private Location readLocation(int program,int id){validateProgramObject(program);var p=program(program);
        if(!p.linked||p.executable==null)throw new ApiException(INVALID_OPERATION,"uniform read requires successful link");
        var l=locations.get(id);if(l==null||l.executable!=p.executable)throw new ApiException(INVALID_OPERATION,"invalid uniform read location");return l;}
    private int[] readBits(Location l){var u=l.uniform;if(u.sampler()){int[] values=l.executable.samplerUnits.get(u.name());return new int[]{values[l.element]};}
        return GlUniformData.readBits(l.executable.data,u.offset(),u.stride(),l.element,storageColumns(u),rows(u),u.matrixStride(),u.rowMajor());}
    public float[] getUniformFloats(int program,int id){var l=readLocation(program,id);int[] bits=readBits(l);float[] values=new float[bits.length];for(int i=0;i<bits.length;i++)values[i]=GlUniformData.toFloat(bits[i],kind(l.uniform));return values;}
    public int[] getUniformInts(int program,int id){var l=readLocation(program,id);int[] bits=readBits(l);for(int i=0;i<bits.length;i++)bits[i]=GlUniformData.toSigned(bits[i],kind(l.uniform));return bits;}
    public int[] getUniformUInts(int program,int id){var l=readLocation(program,id);int[] bits=readBits(l);for(int i=0;i<bits.length;i++)bits[i]=GlUniformData.toUnsigned(bits[i],kind(l.uniform));return bits;}
    public Executable currentExecutable() { live();var p=programs.get(current);return p==null?null:p.executable; }
    public boolean isExecutableLive(Executable executable) { if(closed||executable==null)return false;var p=programs.get(executable.program);return p!=null&&p.executable==executable; }
    public Map<String,Long> statistics() {var copy=new LinkedHashMap<>(stats);copy.put("liveShaders",(long)shaders.size());copy.put("livePrograms",(long)programs.size());return Collections.unmodifiableMap(copy);}
    @Override public void close() { if(closed)return;closed=true;current=0;locations.clear();programs.clear();shaders.clear();if(compiler!=null)compiler.close(); }
}
