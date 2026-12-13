package net.vulkanmod.integration.opengl.shader;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Native SPIR-V reflection. New implementation: statically reviewed, not runtime validated yet. */
public final class GlProgramReflection {
    public record ActiveUniform(String name,String type,int glType,int count,boolean array,int blockIndex,
            int offset,int arrayStride,int matrixStride,boolean rowMajor,int stages) { }
    public record Block(int index,String name,int size,int binding,int stages,List<Integer> uniformIndices) {
        public Block { uniformIndices=List.copyOf(uniformIndices); }
        public int dataSize(){return size;}
    }
    public record Result(List<ActiveUniform> uniforms,List<Block> blocks) {
        public Result { uniforms=List.copyOf(uniforms);blocks=List.copyOf(blocks); }
    }
    record Shape(String type,int glType,int count,boolean array,int columns,int rows,int components,int numeric) { }
    record Member(String name,Shape shape,int offset,int arrayStride,int matrixStride,boolean rowMajor) {
        int extent() {
            int value=shape.columns()>0?matrixStride*(rowMajor?shape.rows():shape.columns()):shape.components()*4;
            return shape.array()?arrayStride*shape.count():value;
        }
    }
    record NativeBlock(String name,int binding,List<Member> members,int size,Set<Integer> loadedMembers) { }
    record Initial(String type,int count,boolean array,boolean initialized,int[] bits) {
        Initial { bits=bits.clone(); }
        @Override public int[] bits(){return bits.clone();}
    }
    private record Type(int op,int[] args) { }
    private record Variable(int pointer,int id,int storage,int initializer) { }
    private record Pointer(int root,int member,int element) { } // member -1 = entire object; element -2 = not yet selected, -1 = dynamic/entire array.
    private record Chain(int result,int base,int[] indices) { }
    private final Map<Integer,Type> types=new HashMap<>();
    private final Map<Integer,String> names=new HashMap<>();
    private final Map<Long,String> memberNames=new HashMap<>();
    private final Map<Integer,Map<Integer,Integer>> decorations=new HashMap<>();
    private final Map<Long,Map<Integer,Integer>> memberDecorations=new HashMap<>();
    private final Map<Integer,int[]> constantInstructions=new HashMap<>();
    private final Map<Integer,int[]> constantCache=new HashMap<>();
    private final List<Variable> variables=new ArrayList<>();
    private final List<Chain> chains=new ArrayList<>();
    private final Map<Integer,List<Integer>> aliases=new HashMap<>();
    private final Set<Integer> loads=new HashSet<>();
    private GlProgramReflection(byte[] bytes) {
        if(bytes==null||bytes.length<20||bytes.length%4!=0)throw failure("truncated SPIR-V");
        IntBuffer words=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        if(words.get(0)!=0x07230203)throw failure("SPIR-V magic");
        for(int i=5;i<words.limit();) {
            int header=words.get(i),size=header>>>16,op=header&65535;
            if(size==0||size>words.limit()-i)throw failure("malformed instruction");
            int[] a=new int[size-1];for(int n=0;n<a.length;n++)a[n]=words.get(i+1+n);
            switch(op) {
                case 5 -> {require(a,2);names.put(a[0],text(a,1));}
                case 6 -> {require(a,3);memberNames.put(key(a[0],a[1]),text(a,2));}
                case 20,21,22,23,24,25,26,27,28,29,30,32 -> {require(a,1);types.put(a[0],new Type(op,Arrays.copyOfRange(a,1,a.length)));}
                case 41,42,43,44,46 -> {require(a,2);constantInstructions.put(a[1],join(op,a));}
                case 59 -> {require(a,3);variables.add(new Variable(a[0],a[1],a[2],a.length>3?a[3]:0));}
                case 61 -> {require(a,3);loads.add(a[2]);}
                case 63,64 -> {require(a,2);loads.add(a[1]);} // OpCopyMemory source is a real read.
                case 65,66 -> {require(a,4);chains.add(new Chain(a[1],a[2],Arrays.copyOfRange(a,3,a.length)));}
                case 67,70 -> {require(a,4);throw failure("pointer arithmetic access chains are outside audited uniform reflection");}
                case 83 -> {require(a,3);aliases.put(a[1],List.of(a[2]));}
                case 169 -> {require(a,5);aliases.put(a[1],List.of(a[3],a[4]));}
                case 245 -> {require(a,4);List<Integer> sources=new ArrayList<>();for(int n=2;n<a.length;n+=2)sources.add(a[n]);aliases.put(a[1],sources);}
                case 71 -> {require(a,2);decorations.computeIfAbsent(a[0],ignored->new HashMap<>()).put(a[1],a.length>2?a[2]:1);}
                case 72 -> {require(a,3);memberDecorations.computeIfAbsent(key(a[0],a[1]),ignored->new HashMap<>()).put(a[2],a.length>3?a[3]:1);}
                default -> { }
            }
            i+=size;
        }
    }
    private static int[] join(int op,int[] a){int[] r=new int[a.length+1];r[0]=op;System.arraycopy(a,0,r,1,a.length);return r;}
    private static void require(int[] a,int n){if(a.length<n)throw failure("truncated operand list");}
    private static long key(int type,int member){return ((long)type<<32)|Integer.toUnsignedLong(member);}
    private static String text(int[] words,int start) {
        ByteBuffer bytes=ByteBuffer.allocate((words.length-start)*4).order(ByteOrder.LITTLE_ENDIAN);
        for(int i=start;i<words.length;i++)bytes.putInt(words[i]);byte[] all=bytes.array();int n=0;while(n<all.length&&all[n]!=0)n++;
        return new String(all,0,n,StandardCharsets.UTF_8);
    }
    private static GlProgramCompiler.Failure failure(String why){return new GlProgramCompiler.Failure("uniform SPIR-V: "+why);}
    private Type type(int id){Type t=types.get(id);if(t==null)throw failure("unknown type "+id);return t;}
    private int pointee(Variable v){Type t=type(v.pointer);if(t.op!=32||t.args.length!=2)throw failure("variable pointer type");return t.args[1];}
    private int decoration(int id,int kind,int fallback){return decorations.getOrDefault(id,Map.of()).getOrDefault(kind,fallback);}
    private int memberDecoration(int id,int member,int kind,int fallback){return memberDecorations.getOrDefault(key(id,member),Map.of()).getOrDefault(kind,fallback);}
    private Shape shape(int id) {
        Type t=type(id);int count=1;boolean array=false;
        if(t.op==28){require(t.args,2);array=true;int[] length=constant(t.args[1],new HashSet<>());if(length.length!=1||length[0]<1)throw failure("array length");count=length[0];id=t.args[0];t=type(id);if(t.op==28||t.op==29)throw failure("nested/runtime uniform arrays unsupported");}
        int columns=0,rows=1,components=1;
        if(t.op==24){require(t.args,2);columns=t.args[1];t=type(t.args[0]);if(t.op!=23)throw failure("matrix column type");}
        if(t.op==23){require(t.args,2);rows=t.args[1];components=rows;t=type(t.args[0]);}
        if(columns>0)components=columns*rows;
        int numeric;String scalar;
        if(t.op==20){numeric=3;scalar="bool";}
        else if(t.op==21){require(t.args,2);if(t.args[0]!=32)throw failure("only 32-bit integer uniforms supported");numeric=t.args[1]==0?2:1;scalar=numeric==2?"uint":"int";}
        else if(t.op==22){require(t.args,1);if(t.args[0]!=32)throw failure("double/half uniforms unsupported");numeric=0;scalar="float";}
        else throw failure("struct/opaque uniform type is not a scalar/vector/matrix");
        if(columns>0&&(numeric!=0||columns<2||columns>4||rows<2||rows>4))throw failure("matrix shape");
        if(rows<1||rows>4)throw failure("vector shape");
        String name=columns>0?"mat"+columns+(columns==rows?"":"x"+rows):rows>1?(numeric==0?"vec":numeric==1?"ivec":numeric==2?"uvec":"bvec")+rows:scalar;
        return new Shape(name,glType(name),count,array,columns,rows,components,numeric);
    }
    static int glType(String type) {
        return switch(type) {
            case "float"->0x1406;case "int"->0x1404;case "uint"->0x1405;case "bool"->0x8B56;
            case "vec2"->0x8B50;case "vec3"->0x8B51;case "vec4"->0x8B52;
            case "ivec2"->0x8B53;case "ivec3"->0x8B54;case "ivec4"->0x8B55;
            case "bvec2"->0x8B57;case "bvec3"->0x8B58;case "bvec4"->0x8B59;
            case "uvec2"->0x8DC6;case "uvec3"->0x8DC7;case "uvec4"->0x8DC8;
            case "mat2","mat2x2"->0x8B5A;case "mat3","mat3x3"->0x8B5B;case "mat4","mat4x4"->0x8B5C;
            case "mat2x3"->0x8B65;case "mat2x4"->0x8B66;case "mat3x2"->0x8B67;case "mat3x4"->0x8B68;case "mat4x2"->0x8B69;case "mat4x3"->0x8B6A;
            default -> {GlSamplerType sampler=GlSamplerType.fromGlsl(type);if(sampler==null)throw failure("unknown GL uniform type "+type);yield samplerGlType(type);}
        };
    }
    private static int samplerGlType(String type) {
        return switch(type){case "sampler2DMS" -> 0x9108; case "isampler2DMS" -> 0x9109; case "usampler2DMS" -> 0x910A;
            case "sampler2DMSArray" -> 0x910B; case "isampler2DMSArray" -> 0x910C; case "usampler2DMSArray" -> 0x910D;
            case "sampler2D"->0x8B5E;case "sampler3D"->0x8B5F;case "samplerCube"->0x8B60;case "sampler2DShadow"->0x8B62;case "sampler2DArray"->0x8DC1;case "sampler2DArrayShadow"->0x8DC4;case "samplerCubeShadow"->0x8DC5;
            case "isampler2D"->0x8DCA;case "isampler3D"->0x8DCB;case "isamplerCube"->0x8DCC;case "isampler2DArray"->0x8DCF;
            case "usampler2D"->0x8DD2;case "usampler3D"->0x8DD3;case "usamplerCube"->0x8DD4;case "usampler2DArray"->0x8DD7;
            case "sampler1D"->0x8B5D;case "sampler1DShadow"->0x8B61;case "isampler1D"->0x8DC9;case "usampler1D"->0x8DD1;
            case "samplerBuffer"->0x8DC2;case "isamplerBuffer"->0x8DD0;case "usamplerBuffer"->0x8DD8;default->throw failure("unmapped sampler GL type "+type);};
    }
    private int scalarWords(int id){Shape s=shape(id);return Math.multiplyExact(s.count,s.components);}
    private int[] constant(int id,Set<Integer> visiting) {
        int[] cached=constantCache.get(id);if(cached!=null)return cached.clone();
        if(!visiting.add(id))throw failure("constant cycle");
        int[] instruction=constantInstructions.get(id);if(instruction==null)throw failure("initializer is not a native ordinary constant");
        int op=instruction[0],type=instruction[1];int[] value;
        if(op==41||op==42)value=new int[]{op==41?1:0};
        else if(op==43){if(instruction.length!=4)throw failure("non-32-bit initializer constant");value=new int[]{instruction[3]};}
        else if(op==46)value=new int[scalarWords(type)];
        else {
            List<Integer> words=new ArrayList<>();for(int n=3;n<instruction.length;n++)for(int bit:constant(instruction[n],visiting))words.add(bit);
            value=words.stream().mapToInt(Integer::intValue).toArray();
            if(value.length!=scalarWords(type))throw failure("initializer constant shape mismatch");
        }
        visiting.remove(id);constantCache.put(id,value.clone());return value;
    }
    /** OpenGL compilation retains native default-uniform initializer constants and integer arithmetic semantics. */
    static Map<String,Initial> initializers(byte[] spirv) {
        var module=new GlProgramReflection(spirv);Map<String,Initial> result=new LinkedHashMap<>();
        for(var v:module.variables)if(v.storage==0||v.storage==2) {
            int id=module.pointee(v);Type t=module.type(id);
            Type element=t;
            if(t.op==28){require(t.args,2);element=module.type(t.args[0]);}
            // Opaque values have no numeric default payload. Their existing compiler policy
            // (including the explicit sampler-array rejection) is checked separately.
            if(element.op==30||element.op==25||element.op==27||element.op==26)continue;
            String name=module.names.get(v.id);if(name==null)continue;
            Shape s=module.shape(id);int[] bits=v.initializer==0?new int[s.components*s.count]:module.constant(v.initializer,new HashSet<>());
            if(bits.length!=s.components*s.count)throw failure("initializer width mismatch "+name);
            result.put(name,new Initial(s.type,s.count,s.array,v.initializer!=0,bits));
        }
        return result;
    }
    private Map<Integer,Set<Pointer>> pointerOrigins() {
        Map<Integer,Set<Pointer>> origins=new HashMap<>();Map<Integer,Integer> rootTypes=new HashMap<>();
        for(var v:variables)if(v.storage==2){int t=pointee(v);if(type(t).op==30){origins.put(v.id,new HashSet<>(Set.of(new Pointer(v.id,-1,-2))));rootTypes.put(v.id,t);}}
        boolean changed;
        do {
            changed=false;
            for(var chain:chains)for(var base:new ArrayList<>(origins.getOrDefault(chain.base,Set.of()))) {
                int member=base.member,element=base.element,next=0;
                if(member<0&&chain.indices.length>0){member=indexConstant(chain.indices[0]);next=1;if(member<0)throw failure("nonconstant block member index");}
                if(member>=0) {
                    Type block=type(rootTypes.get(base.root));if(member>=block.args.length)throw failure("block member index");
                    if(type(block.args[member]).op==28&&element==-2&&next<chain.indices.length)element=indexConstant(chain.indices[next]);
                }
                changed|=origins.computeIfAbsent(chain.result,ignored->new HashSet<>()).add(new Pointer(base.root,member,element));
            }
            for(var alias:aliases.entrySet())for(int source:alias.getValue())changed|=origins.computeIfAbsent(alias.getKey(),ignored->new HashSet<>()).addAll(origins.getOrDefault(source,Set.of()));
        }while(changed);
        return origins;
    }
    private int indexConstant(int id) {
        if(!constantInstructions.containsKey(id))return -1;int[] c=constant(id,new HashSet<>());
        if(c.length!=1||c[0]<0)throw failure("invalid access-chain constant index");return c[0];
    }
    private Map<Integer,Set<Integer>> loadedMembers() {
        var origins=pointerOrigins();Map<Integer,Integer> rootTypes=new HashMap<>();
        for(var v:variables)if(v.storage==2)rootTypes.put(v.id,pointee(v));
        Map<Integer,Set<Integer>> loaded=new HashMap<>();
        for(int pointer:loads)for(var origin:origins.getOrDefault(pointer,Set.of())) {
            int members=type(rootTypes.get(origin.root)).args.length;
            if(origin.member<0)for(int i=0;i<members;i++)loaded.computeIfAbsent(origin.root,ignored->new HashSet<>()).add(i);
            else {if(origin.member>=members)throw failure("member access index outside struct");loaded.computeIfAbsent(origin.root,ignored->new HashSet<>()).add(origin.member);}
        }
        return loaded;
    }
    static Map<Integer,NativeBlock> nativeBlocks(byte[] spirv) {
        var m=new GlProgramReflection(spirv);Map<Integer,Set<Integer>> loaded=m.loadedMembers();Map<Integer,NativeBlock> result=new LinkedHashMap<>();
        for(var v:m.variables)if(v.storage==2) {
            int id=m.pointee(v);Type type=m.type(id);if(type.op!=30)continue;
            if(m.decoration(id,2,0)==0)throw failure("uniform struct lacks Block decoration");
            int binding=m.decoration(v.id,33,-1);if(binding<0||m.decoration(v.id,34,-1)!=0)throw failure("uniform block descriptor set/binding");
            List<Member> members=new ArrayList<>();
            int size=m.flattenMembers(id,0,"",members,new HashSet<>());
            String name=m.names.getOrDefault(id,m.names.getOrDefault(v.id,""));
            NativeBlock block=new NativeBlock(name,binding,List.copyOf(members),(size+15)/16*16,Set.copyOf(loaded.getOrDefault(v.id,Set.of())));
            if(result.putIfAbsent(binding,block)!=null)throw failure("duplicate uniform block binding");
        }
        return result;
    }
    /**
     * Appends the scalar/vector/matrix leaves of struct {@code id} with absolute offsets; nested struct members
     * are flattened to {@code member.field} names (GL's naming for struct members in blocks). Returns the end offset.
     */
    private int flattenMembers(int id,int base,String prefix,List<Member> members,Set<Integer> nesting) {
        Type type=type(id);int size=base;
        if(!nesting.add(id))throw failure("recursive struct");
        for(int i=0;i<type.args.length;i++) {
            int memberType=type.args[i];int offset=memberDecoration(id,i,35,-1);
            String name=memberNames.get(key(id,i));if(name==null)throw failure("layout artifact lacks member names");
            if(offset<0)throw failure("missing native member layout decoration");
            offset=Math.addExact(base,offset);
            Type t=type(memberType);
            if(t.op==30){size=Math.max(size,flattenMembers(memberType,offset,prefix+name+".",members,nesting));continue;}
            if(t.op==28&&t.args.length>0&&type(t.args[0]).op==30)throw failure("arrays of structs in uniform blocks are unsupported");
            Shape shape=shape(memberType);
            int arrayStride=shape.array?decoration(memberType,6,-1):0;
            int matrixStride=shape.columns>0?memberDecoration(id,i,7,-1):0;
            boolean rowMajor=memberDecoration(id,i,4,0)!=0;
            if(shape.array&&arrayStride<=0||shape.columns>0&&matrixStride<=0)throw failure("missing native member layout decoration");
            var member=new Member(prefix+name,shape,offset,arrayStride,matrixStride,rowMajor);members.add(member);
            size=Math.max(size,Math.addExact(offset,member.extent()));
        }
        nesting.remove(id);
        return size;
    }
    /** Match optimized member activity against the unoptimized native layout by immutable byte offset.
     * Optimizers may remove names and unused members; declaration order is never treated as activity. */
    static Set<Integer> activeOffsets(byte[] optimized,int binding){return activeCounts(optimized,binding).keySet();}
    /** Byte offset -> active array size proven by real accesses; dynamic/whole-array reads retain full size. */
    static Map<Integer,Integer> activeCounts(byte[] optimized,int binding) {
        var m=new GlProgramReflection(optimized);var origins=m.pointerOrigins();Map<Integer,Variable> roots=new HashMap<>();
        for(var v:m.variables)if(v.storage==2&&m.decoration(v.id,33,-1)==binding)roots.put(v.id,v);
        Map<Integer,Integer> counts=new HashMap<>();
        for(int load:m.loads)for(var origin:origins.getOrDefault(load,Set.of())) {
            var variable=roots.get(origin.root);if(variable==null)continue;
            int id=m.pointee(variable);Type block=m.type(id);if(block.op!=30)throw failure("active uniform is not a block");
            int first=origin.member<0?0:origin.member,last=origin.member<0?block.args.length:origin.member+1;
            for(int member=first;member<last;member++) {
                int offset=m.memberDecoration(id,member,35,-1);if(offset<0)throw failure("active member missing byte offset");
                Shape shape=m.shape(block.args[member]);int count=shape.count;
                if(shape.array&&origin.member>=0&&origin.element>=0){if(origin.element>=count)throw failure("constant uniform array access outside native length");count=origin.element+1;}
                counts.merge(offset,count,Math::max);
            }
        }
        return Collections.unmodifiableMap(counts);
    }
    static Shape declaredShape(String type,int count,boolean array) {
        int columns=type.matches("mat[234](?:x[234])?")?type.charAt(3)-'0':0;
        int rows=columns>0?(type.length()>4?type.charAt(5)-'0':columns):type.matches("[biu]?vec[234]")?type.charAt(type.length()-1)-'0':1;
        int numeric=type.equals("bool")||type.startsWith("bvec")?3:type.equals("uint")||type.startsWith("uvec")?2:type.equals("int")||type.startsWith("ivec")?1:0;
        return new Shape(type,glType(type),count,array,columns,rows,columns>0?columns*rows:rows,numeric);
    }
    static boolean equivalent(Shape nativeShape,Shape expected) {
        boolean numeric=nativeShape.numeric==expected.numeric || expected.numeric==3&&nativeShape.numeric==2; // Vulkan bool block storage lowers to uint.
        return numeric&&nativeShape.count==expected.count&&nativeShape.array==expected.array&&nativeShape.columns==expected.columns&&nativeShape.rows==expected.rows;
    }
}
