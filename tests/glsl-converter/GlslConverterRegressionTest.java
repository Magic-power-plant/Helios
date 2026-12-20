package test.glsl;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.vulkanmod.gpu.ShaderSources;
import net.vulkanmod.vulkan.shader.parser.GlslComments;
import net.vulkanmod.vulkan.shader.parser.GlslConverter;
import org.lwjgl.util.shaderc.Shaderc;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Real parser/source loader/shaderc. GPU layout and Minecraft resource objects are isolated stubs. */
public final class GlslConverterRegressionTest {
 private static int assertions, compiled;
 private static final String V="#version 150\nin vec3 Position;\nvoid main() { gl_Position=vec4(Position,1.0); }\n";
 private static final String F="#version 150\nout vec4 fragColor;\nvoid main() { fragColor=vec4(1.0); }\n";
 private static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
 @FunctionalInterface interface Checked {void run()throws Exception;}
 private static void rejects(Checked action,String message)throws Exception {try{action.run();}catch(IllegalArgumentException expected){check(expected.getMessage()!=null,message+" diagnostic");return;}throw new AssertionError("Expected IllegalArgumentException: "+message);}
 private static GlslConverter convert(String v,String f){var c=new GlslConverter();c.process(v,f);return c;}
 private static int count(String s,String token){int n=0,p=0;while((p=s.indexOf(token,p))>=0){n++;p+=token.length();}return n;}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        Path fancyMenuJar = Path.of(System.getProperty("vulkanmod.test.fancyMenuJar"));
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(fancyMenuJar), "FancyMenu fixture is not available");
        main(new String[]{fancyMenuJar.toString(), System.getProperty("vulkanmod.test.glslOutput")});
    }

 public static void main(String[] args)throws Exception {
  if(args.length!=2)throw new IllegalArgumentException("FancyMenu jar and output directory required");
  Path output=Path.of(args[1]);Files.createDirectories(output);
  varyingLocations(output);
  compute(output);
   samplerSlots(); samplerArrays(output); extraStages(output);
  comments(); declarations(); imports(); legacyFragCoord(output); legacyFragCoordDeclarationsAndDirectives(output); fragmentOutputs(output); vertexInputLocations(output); interpolationQualifiers(output); fancy(Path.of(args[0]),output);
  System.out.println("PASS GLSL converter/source regression: assertions="+assertions+" realShadercStages="+compiled+"; GPU layout NOT tested (AlignedStruct/UBO stubs)");
 }
  private static void compute(Path output)throws Exception {
   String source="#version 450\nlayout(local_size_x = 8, local_size_y = 2, local_size_z = 1) in;\n"
     +"uniform float Scale;\nuniform sampler2D Source;\nuniform sampler2DShadow Depth;\nuniform image2D Output;\n"
     +"void main() { vec4 value=texture(Source,vec2(0.0))*texture(Depth,vec3(0.0))*Scale; imageStore(Output,ivec2(gl_GlobalInvocationID.xy),value); }\n";
   var c=new GlslConverter();c.processCompute(source);String text=c.getCshConverted();
   check(text.startsWith("#version 450\n"),"compute output targets GLSL 450");
   check(text.contains("layout(local_size_x = 8, local_size_y = 2, local_size_z = 1) in;"),"compute local_size is preserved");
   check(text.contains("layout(binding = 0) uniform UniformBufferObject {"),"compute uniforms use a UBO");
   check(text.contains("float Scale;")&&count(text,"uniform float Scale;")==0,"compute uniform becomes a UBO field");
   check(c.getUBO()!=null&&c.getUBO().binding==0&&c.getUBO().stages==0x20,"compute UBO has compute visibility");
   var descriptors=c.getSamplerList();
   check(descriptors.size()==3,"compute sampler/shadow/storage image descriptors are allocated");
   check(descriptors.get(0).name.equals("Source")&&descriptors.get(0).getBinding()==1&&descriptors.get(0).imageIdx==0,"compute sampler binding");
   check(descriptors.get(1).name.equals("Depth")&&descriptors.get(1).getBinding()==2,"sampler2DShadow binding");
   check(descriptors.get(2).name.equals("Output")&&descriptors.get(2).getBinding()==3&&descriptors.get(2).isStorageImage(),"image2D is a storage image");
   check(text.contains("layout(binding = 1) uniform sampler2D Source;"),"sampler declaration receives its descriptor binding");
   check(text.contains("layout(binding = 2) uniform sampler2DShadow Depth;"),"shadow sampler declaration receives its descriptor binding");
   check(text.contains("layout(rgba8, binding = 3) uniform image2D Output;"),"storage image receives a Vulkan format and binding");
   compile(text,Shaderc.shaderc_glsl_compute_shader,"compute-resources.csh",output.resolve("compute-resources.comp.spv"));

   c.processCompute("in vec4 graphicsInput;\nout vec4 fragColor;\nvoid main() {}\n");
   check(!c.getCshConverted().contains("graphicsInput")&&!c.getCshConverted().contains("fragColor")&&!c.getCshConverted().contains("layout(location"),"compute emits no graphics inputs, outputs or locations");
   check(c.getUBO()==null&&c.getSamplerList().isEmpty(),"compute reuse clears prior resources");

   String storage="#version 450\nlayout(local_size_x=1) in;\nlayout(std430) buffer Results { uint values[]; };\nvoid main() { values[gl_GlobalInvocationID.x]=gl_GlobalInvocationID.x+1u; }\n";
   c.processCompute(storage);text=c.getCshConverted();
   check(text.contains("layout(std430) buffer Results { uint values[]; };"),"storage block declaration is preserved for the GPU backend");
   check(!text.contains("readonly"),"parser does not make writable compute storage read-only");
   String bound=text.replace("layout(std430) buffer Results","layout(std430, binding = 64) buffer Results");
   compile(bound,Shaderc.shaderc_glsl_compute_shader,"compute-storage.csh",output.resolve("compute-storage.comp.spv"));

   c.process(V,F);check(c.getCshConverted()==null,"graphics conversion clears stale compute output");
   var mrt=convert(V,"#version 150\nout vec4 color0;\nout vec4 color1;\nvoid main(){color0=vec4(1.0);color1=vec4(0.0);}\n");
   check(mrt.getFshConverted().contains("layout(location = 0) out vec4 color0;")&&mrt.getFshConverted().contains("layout(location = 1) out vec4 color1;"),"graphics MRT locations still work after compute support");
  }
  /** "flat out int" (FRMC's Stellar View sky batch shader) used to pass through without a location: SPIR-V rejected it. */
 private static void interpolationQualifiers(Path output)throws Exception {
  String v="#version 150\nin vec3 Position;\nin ivec2 UV2;\nout vec2 texCoord0;\nflat out int additive;\nsmooth out float fade;\n"
    +"void main() { gl_Position=vec4(Position,1.0); texCoord0=vec2(0.0); additive=UV2.y; fade=1.0; }\n";
  String f="#version 150\nin vec2 texCoord0;\nflat in int additive;\nsmooth in float fade;\nout vec4 fragColor;\n"
    +"void main() { fragColor=vec4(texCoord0, additive==1?0.0:1.0, fade); }\n";
  var c=convert(v,f);
  check(c.getVshConverted().contains(") flat out int additive;"),"vertex flat output keeps qualifier with a location");
  check(c.getVshConverted().contains(") smooth out float fade;"),"vertex smooth output keeps qualifier");
  check(c.getFshConverted().contains(") flat in int additive;"),"fragment flat input mirrors the vertex qualifier");
  check(!c.getVshConverted().contains("\nflat out int additive;"),"no unlocated pass-through declaration remains");
  compile(c.getVshConverted(),Shaderc.shaderc_glsl_vertex_shader,"flat-varying.vsh",output.resolve("flat-varying.vert.spv"));
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"flat-varying.fsh",output.resolve("flat-varying.frag.spv"));
 }
 private static void samplerSlots() {
  String light="uniform sampler2D Sampler2;\n";
  StringBuilder frag=new StringBuilder("uniform sampler2D Sampler0;\n");
  for(int i=0;i<10;i++) frag.append("uniform sampler2D CosmicSampler").append(i).append(";\n");
  var c=convert(light+V,frag+light+F);
  var slots=c.getSamplerList();
  check(slots.size()==12,"shared sampler emitted once");
  check(slots.get(0).imageIdx==2 && slots.get(1).imageIdx==0,"known slots preserved");
  check(slots.stream().map(s->s.imageIdx).distinct().count()==12,"each cosmic sampler has its own slot");
  check(slots.stream().allMatch(s->s.imageIdx>=0 && s.imageIdx<12),"samplers fit RenderSystem slots");
 }
  private static void samplerArrays(Path output)throws Exception {
   String vertex="#version 450\nin vec3 Position;\nout vec3 color;\nvoid main(){gl_Position=vec4(Position,1.0);color=Position;}\n";
   String fragment="#version 450\nconst int COUNT=2;\nuniform sampler2D Textures[COUNT];\nuniform sampler2DArrayShadow Shadows[2];\n"
     +"in vec3 color;\nout vec4 fragColor;\nvoid main(){int index=int(gl_FragCoord.x);fragColor=texture(Textures[index],color.xy)*texture(Shadows[0],vec4(color,1.0));}\n";
   var c=new GlslConverter();c.process(vertex,fragment,null,null,null,name->{
    int base=name.contains("Shadows")?6:4;
    int marker=name.lastIndexOf("_vulkanmod_element_");
    return marker<0?base:base+Integer.parseInt(name.substring(marker+"_vulkanmod_element_".length()));
   });
   var descriptors=c.getSamplerList();
   check(descriptors.size()==4,"sampler arrays expand to one descriptor per element");
   check(descriptors.get(0).name.equals("Textures_vulkanmod_element_0")&&descriptors.get(0).imageIdx==4,"first sampler array element uses base slot");
   check(descriptors.get(1).imageIdx==5&&descriptors.get(2).imageIdx==6&&descriptors.get(3).imageIdx==7,"sampler array elements use consecutive slots");
   check(descriptors.get(2).qualifier.equals("sampler2DArrayShadow"),"array shadow type is retained");
   check(c.getFshConverted().contains("vulkanmod_texture_Textures(int index, vec2 uv)"),"dynamic sampler array texture call is lowered");
   check(!c.getFshConverted().contains("uniform sampler2D Textures["),"Vulkan sampler array declaration is expanded");
   Files.writeString(output.resolve("sampler-array-converted.fsh"),c.getFshConverted());
   compile(c.getVshConverted(),Shaderc.shaderc_glsl_vertex_shader,"sampler-array.vsh",output.resolve("sampler-array.vert.spv"));
   compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"sampler-array.fsh",output.resolve("sampler-array.frag.spv"));
  }
  private static void extraStages(Path output)throws Exception {
   String v="#version 450\nin vec3 Position;\nout vec3 value;\nvoid main(){gl_Position=vec4(Position,1.0);value=Position;}\n";
   String tc="#version 450\nlayout(vertices=3) out;\nin vec3 value[];\nout vec3 control[];\n"
     +"void main(){control[gl_InvocationID]=value[gl_InvocationID];gl_TessLevelOuter[0]=1.0;gl_TessLevelOuter[1]=1.0;gl_TessLevelOuter[2]=1.0;gl_TessLevelInner[0]=1.0;}\n";
   String te="#version 450\nlayout(triangles) in;\nin vec3 control[];\nout vec3 value;\n"
     +"void main(){value=control[0];gl_Position=vec4(value,1.0);}\n";
   String g="#version 450\nlayout(triangles) in;\nlayout(triangle_strip, max_vertices=3) out;\nin vec3 value[];\nout vec3 result;\n"
     +"void main(){result=value[0];gl_Position=gl_in[0].gl_Position;EmitVertex();EndPrimitive();}\n";
   String f="#version 450\nin vec3 result;\nout vec4 fragColor;\nvoid main(){fragColor=vec4(result,1.0);}\n";
   var c=new GlslConverter();c.process(v,f,g,tc,te);
   check(c.getGshConverted()!=null&&c.getTscConverted()!=null&&c.getTesConverted()!=null,"all optional stage sources are converted");
   check(c.getTscConverted().contains("location = 0) in vec3 value[];"),"tessellation control input mirrors vertex output location");
   check(c.getTesConverted().contains("location = 0) in vec3 control[];"),"tessellation evaluation input mirrors control output location");
   check(c.getGshConverted().contains("location = 0) in vec3 value[];"),"geometry input mirrors evaluation output location");
   check(c.getFshConverted().contains("location = 0) in vec3 result;"),"fragment input mirrors geometry output location");
   compile(c.getVshConverted(),Shaderc.shaderc_glsl_vertex_shader,"stages.vsh",output.resolve("stages.vert.spv"));
   compile(c.getTscConverted(),Shaderc.shaderc_glsl_tess_control_shader,"stages.tsc",output.resolve("stages.tesc.spv"));
   compile(c.getTesConverted(),Shaderc.shaderc_glsl_tess_evaluation_shader,"stages.tes",output.resolve("stages.tese.spv"));
   compile(c.getGshConverted(),Shaderc.shaderc_glsl_geometry_shader,"stages.gsh",output.resolve("stages.geom.spv"));
   compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"stages.fsh",output.resolve("stages.frag.spv"));
   c.process(v,F);check(c.getGshConverted()==null&&c.getTscConverted()==null&&c.getTesConverted()==null,"absent stages stay null and converter reuse clears them");
  }
 private static void varyingLocations(Path output)throws Exception {
  String fields="out mat4 model;\nout mat4 proj;\nout mat3 rotation;\nout mat2x3 pairs[2];\nout vec3 pos;\n";
  var c=convert(fields+V,fields.replace("out ","in ")+F);
  check(c.getVshConverted().contains("location = 4) out mat4 proj;"),"mat4 reserves four locations");
  check(c.getVshConverted().contains("location = 11) out mat2x3 pairs[2];"),"mat3 reserves three locations");
  check(c.getFshConverted().contains("location = 15) in vec3 pos;"),"matrix arrays advance by column count");
  compile(c.getVshConverted(),Shaderc.shaderc_glsl_vertex_shader,"matrix.vsh",output.resolve("matrix.vert.spv"));
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"matrix.fsh",output.resolve("matrix.frag.spv"));
  c.processLegacy("uniform mat3 IViewRotMat;\n"+V,"in vec2 unused;\nin mat3 frag_IViewRotMat;\n"
          +F.replace("vec4(1.0)","vec4(frag_IViewRotMat[0],1.0)"));
  check(!c.getFshConverted().contains("unused"),"unread unmatched fragment input is inactive");
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"rotation.fsh",output.resolve("rotation.frag.spv"));
  rejects(()->convert(V,"in vec4 missing;\n"+F.replace("vec4(1.0)","missing")),"active unmatched input");
 }
 private static void comments()throws Exception {
  String source="uniform/*boundary*/vec4 Color; // trailing\r\n/* block\r\n uniform vec4 Fake; */\nconst int X=1;";
  String clean=GlslComments.strip(source);
  check(clean.length()==source.length(),"comment stripping preserves length");
  check(count(clean,"\n")==count(source,"\n")&&count(clean,"\r")==count(source,"\r"),"preserves CR/LF lines");
  check(clean.contains("uniform            vec4 Color;"),"comment replacement prevents token concatenation");
  check(!clean.contains("Fake")&&!clean.contains("trailing"),"comments removed");
  String quoted="#moj_import \"folder//literal/*name*/.glsl\" // trailing";
  check(GlslComments.strip(quoted).startsWith("#moj_import \"folder//literal/*name*/.glsl\""),"quoted import path remains byte-identical");
  check(GlslComments.strip("// EOF").isBlank(),"line comment at EOF allowed");
  rejects(()->GlslComments.strip("void main() {} /* never closes"),"unterminated block rejected");
  rejects(()->GlslComments.strip("/* /"),"partial block closer rejected");
 }
 private static void declarations()throws Exception {
  String v="#version 150\nin vec3 Position; // position\nuniform/*split*/mat4 Transform; // matrix\nuniform vec4/*x*/Tint;/* inline */\n/* multiline\nuniform vec4 Fake;\nconst int COUNT=99;\n*/\nconst int COUNT=2; // array count\nuniform vec4 Data[COUNT]; // array\nvoid main() { gl_Position=Transform*vec4(Position,1.0); } // vertex EOF";
  String f="#version 150\nuniform float FragmentOnly; // valid\nout vec4 fragColor; // output\nvoid main() { fragColor=vec4(FragmentOnly); }";
  var c=convert(v,f);
  for(String text:List.of(c.getVshConverted(),c.getFshConverted())){
   check(text.contains("mat4 Transform;"),"trailing comment uniform parsed");
   check(text.contains("vec4 Tint;"),"inline block uniform parsed");
   check(text.contains("vec4 Data[2];"),"real constant selected rather than commented fake");
   check(!text.contains("Fake")&&!text.contains("COUNT=99"),"fake declarations absent");
   check(text.contains("float FragmentOnly;"),"vertex EOF line comment does not consume fragment stage");
   check(count(text,"mat4 Transform;")==1,"uniform emitted once");
  }
  c.process(V,F);check(!c.getVshConverted().contains("Transform"),"converter reuse clears prior uniforms");
  rejects(()->convert("/* vertex unclosed",F+"\n*/"),"block state cannot leak between stages");
  rejects(()->convert(V,"uniform vec4 MissingSemicolon\n"+F),"missing semicolon still rejected");
  rejects(()->convert(V,"uniform vec4 A, B; // illegal\n"+F),"multiple declarators still rejected");
  rejects(()->convert(V,"// const int GHOST=2;\nuniform vec4 Data[GHOST];\n"+F),"commented constant is unresolved");
  rejects(()->convert(V,"/* const int GHOST=2; */\nuniform vec4 Data[GHOST];\n"+F),"block-commented constant is unresolved");
  rejects(()->convert(V,"uniform vec4 Data[0];\n"+F),"zero length still rejected");
   check(convert(V,"uniform sampler2D Textures[2];\n"+F).getSamplerList().size()==2,"sampler arrays are accepted");
  rejects(()->convert(V,F+"\n/* unterminated"),"fragment unterminated comment rejected");
  String raw=GlslComments.strip("uni/*x*/form vec4 X;");check(!raw.contains("uniform"),"comment cannot manufacture a keyword");
 }
 private static void imports()throws Exception {
  Map<ResourceLocation,String> map=new HashMap<>();Map<ResourceLocation,Integer> reads=new HashMap<>();
  ResourceLocation root=id("demo:shaders/core/root.vsh"), shared=id("minecraft:shaders/include/shared.glsl"), local=id("minecraft:shaders/core/local.glsl");
  map.put(root,"#version 150\n#moj_import <shared.glsl> // trailing\n#moj_import \"local.glsl\" /* trailing */\n#moj_import <shared.glsl>\n// #moj_import <missing.glsl>\n/* #moj_import <missing2.glsl> */\nvoid main() {}\n");
  map.put(shared,"const float SHARED=1.0;\n");map.put(local,"#moj_import <shared.glsl>\nconst float LOCAL=2.0;\n");
  ResourceProvider provider=file->{reads.merge(file,1,Integer::sum);String s=map.get(file);if(s==null)throw new FileNotFoundException(file.toString());return new BufferedReader(new StringReader(s));};
  String expanded=ShaderSources.loadSource(provider,root);
  check(count(expanded,"SHARED=1.0")==1,"angle imports deduplicated through relative include");
  check(count(expanded,"LOCAL=2.0")==1,"quoted import uses current directory and Forge default minecraft namespace");
  check(reads.get(shared)==1&&reads.get(local)==1,"each included resource opened once");
  check(!expanded.contains("#moj_import"),"all directives expanded or stripped");
  ShaderSources.loadSource(provider,root);check(reads.get(shared)==2,"include set independent per load/stage");
  ResourceLocation named=id("other:shaders/include/named.glsl");map.put(named,"const int NAMED=3;");map.put(root,"#moj_import <other:named.glsl>");
  check(ShaderSources.loadSource(provider,root).contains("NAMED=3"),"explicit angle namespace supported");
  ResourceLocation literal=id("minecraft:shaders/core/folder/literal.glsl");map.put(literal,"const int QUOTED=4;");map.put(root,"#moj_import \"folder//literal.glsl\"");
  check(ShaderSources.loadSource(provider,root).contains("QUOTED=4"),"quoted // path preserved until helper normalization");
  ResourceLocation normalized=id("minecraft:shaders/common.glsl");map.put(normalized,"const int NORMALIZED=5;");
  map.put(root,"#moj_import \"../common.glsl\"\n#moj_import \"../core/../common.glsl\"");
  String normalizedSource=ShaderSources.loadSource(provider,root);
  check(count(normalizedSource,"NORMALIZED=5")==1,"relative ../ aliases deduplicate after normalization");
  check(reads.get(normalized)==1,"normalized resource opened only once");
  ResourceLocation explicit=id("other:shaders/core/local.glsl");map.put(explicit,"const int EXPLICIT=6;");map.put(root,"#moj_import \"other:local.glsl\"");
  check(ShaderSources.loadSource(provider,root).contains("EXPLICIT=6"),"relative explicit namespace follows import path");
  map.put(root,"#moj_import <bad space.glsl>");
  try{ShaderSources.loadSource(provider,root);throw new AssertionError("invalid include accepted");}catch(IOException e){check(e.getMessage().contains("Invalid shader import"),"helper failure wrapped as import IOException");check(e.getCause() instanceof RuntimeException,"helper failure retains runtime cause");}
  map.put(root,"#moj_import \"missing.glsl\"");
  try{ShaderSources.loadSource(provider,root);throw new AssertionError("missing include accepted");}catch(IOException e){check(e.getMessage().contains("minecraft:shaders/core/missing.glsl"),"missing relative resource error identifies Forge-default path");check(e.getCause()!=null,"missing resource preserves cause");}
  map.put(root,"/* unclosed");rejects(()->ShaderSources.loadSource(provider,root),"loader rejects unterminated block");
 }
 private static String compact(String source){return source.replaceAll("\\s+","");}
 private static void legacyFragCoord(Path output)throws Exception {
  String read="#version 150\nout vec4 fragColor;\nvoid main() { fragColor=gl_FragCoord; }\n";
  var defaults=convert(V,read);
  check(defaults.getFragCoordTransformName()==null,"default process does not enable legacy transform");
  check(defaults.getFshConverted().contains("fragColor=gl_FragCoord;"),"default builtin read unchanged");
  compile(defaults.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"default-fragcoord.fsh",output.resolve("default-fragcoord.frag.spv"));
  var c=new GlslConverter();c.processLegacy(V,F);
  check(c.getFragCoordTransformName()==null,"no builtin means no generated uniform");
  equalSource(convert(V,F),c,"legacy without builtin is byte-identical to default conversion");
  c.processLegacy(V,read);
  String name=c.getFragCoordTransformName();check(name!=null&&!name.isBlank(),"legacy builtin exposes internal uniform name");
  String declaration="vec2 "+name+";";
  check(count(c.getFshConverted(),declaration)==1,"generated fragment UBO field appears once");
  check(count(c.getVshConverted(),declaration)==1,"shared vertex UBO layout contains generated field once");
  String expression="vec4(gl_FragCoord.x,"+name+".x+"+name+".y*gl_FragCoord.y,gl_FragCoord.zw)";
  check(compact(c.getFshConverted()).contains(expression),"rewrite keeps X and ZW and transforms only Y");
  check(compact(c.getVshConverted()).contains("gl_Position=vec4(Position,1.0);"),"vertex body unchanged");
  compile(c.getVshConverted(),Shaderc.shaderc_glsl_vertex_shader,"legacy-fragcoord.vsh",output.resolve("legacy-fragcoord.vert.spv"));
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"legacy-fragcoord.fsh",output.resolve("legacy-fragcoord.frag.spv"));
  String suffixes="#version 150\nout vec4 fragColor;\nvoid main() { vec4 full=gl_FragCoord; float x=gl_FragCoord.x; float y=gl_FragCoord.y; float z=gl_FragCoord.z; float w=gl_FragCoord.w; vec2 zw=gl_FragCoord.zw; vec2 xy=gl_FragCoord.xy; float ix=gl_FragCoord[0]; fragColor=full+vec4(x+y+z+w+ix)+vec4(zw,xy); }\n";
  c.processLegacy(V,suffixes);name=c.getFragCoordTransformName();
  expression="vec4(gl_FragCoord.x,"+name+".x+"+name+".y*gl_FragCoord.y,gl_FragCoord.zw)";
  String rewritten=compact(c.getFshConverted());
  check(count(rewritten,expression)==8,"each complete builtin read rewritten exactly once");
  for(String suffix:List.of(".x",".y",".z",".w",".zw",".xy","[0]"))check(rewritten.contains(expression+")"+suffix),"reference suffix retained: "+suffix);
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"legacy-suffixes.fsh",output.resolve("legacy-suffixes.frag.spv"));
  String vertexRead=V.replace("vec4(Position,1.0)","gl_FragCoord");
  c.processLegacy(vertexRead,F);
  check(c.getFragCoordTransformName()==null,"vertex-only builtin does not enable fragment transform");
  check(c.getVshConverted().contains("gl_Position=gl_FragCoord;"),"vertex builtin is never rewritten");
  c.processLegacy(vertexRead,read);
  check(c.getVshConverted().contains("gl_Position=gl_FragCoord;"),"vertex read still untouched when fragment transform active");
  String identifiers=read.replace("fragColor=gl_FragCoord;","vec4 prefix_gl_FragCoord=vec4(1.0); vec4 gl_FragCoord_suffix=prefix_gl_FragCoord; fragColor=gl_FragCoord_suffix;");
  c.processLegacy(V,identifiers);check(c.getFragCoordTransformName()==null,"identifier substrings are not builtin reads");
  String commentsOnly=F+"\n// gl_FragCoord.y\n/* gl_FragCoord */\n";
  c.processLegacy(V,commentsOnly);check(c.getFragCoordTransformName()==null,"comment-only reads do not inject uniform");
  c.processLegacy(V,read.replace("gl_FragCoord;","gl_FragCoord/*suffix boundary*/.xyxy;"));
  check(compact(c.getFshConverted()).contains("gl_FragCoord.zw)).xyxy"),"comments stripped before suffix rewrite");
  String quoted="#version 150\n#moj_import \"folder/gl_FragCoord.glsl\"\n"+F.substring(F.indexOf("out vec4"));
  c.processLegacy(V,quoted);check(c.getFragCoordTransformName()==null,"quoted-only builtin text does not inject uniform");
  check(c.getFshConverted().contains("#include \"folder/gl_FragCoord.glsl\""),"quoted import path preserved");
  c.processLegacy(V,quoted.replace("fragColor=vec4(1.0);","fragColor=gl_FragCoord;"));
  check(c.getFragCoordTransformName()!=null,"real read after quoted import still rewritten");
  check(c.getFshConverted().contains("#include \"folder/gl_FragCoord.glsl\""),"quoted path unchanged with active transform");
  String collisionVertex=V.replace("in vec3 Position;","in vec3 Position;\nuniform vec2 "+name+";\nuniform vec2 "+name+"_;");
  String collisionFragment=read.replace("out vec4 fragColor;","out vec4 fragColor;\nuniform vec2 "+name+"__;");
  c.processLegacy(collisionVertex,collisionFragment);String collision=c.getFragCoordTransformName();
  check(collision!=null&&!Set.of(name,name+"_",name+"__").contains(collision),"internal name avoids both stages' source identifiers");
  check(count(c.getFshConverted(),"vec2 "+collision+";")==1,"collision-safe uniform declared once");
  compile(c.getVshConverted(),Shaderc.shaderc_glsl_vertex_shader,"legacy-collision.vsh",output.resolve("legacy-collision.vert.spv"));
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"legacy-collision.fsh",output.resolve("legacy-collision.frag.spv"));
  c.processLegacy(V,read);check(Objects.equals(name,c.getFragCoordTransformName()),"repeat legacy conversion resets generated-name search");
  c.process(V,read);check(c.getFragCoordTransformName()==null,"default process resets prior legacy state");
  equalSource(defaults,c,"default after legacy still leaves builtin unchanged");
  c.processLegacy(V,read);c.process(V,read,slot->slot.hashCode()&7);
  check(c.getFragCoordTransformName()==null,"custom-sampler overload stays opt-out and resets legacy state");
  check(c.getFshConverted().contains("fragColor=gl_FragCoord;"),"custom-sampler overload does not rewrite builtin");
  c.processLegacy(V,F);check(c.getFragCoordTransformName()==null,"subsequent no-builtin conversion resets state");
  equalSource(convert(V,F),c,"no stale generated uniform after converter reuse");
 }
 private static void legacyFragCoordDeclarationsAndDirectives(Path output)throws Exception {
  String upper="#version 150\nlayout(origin_upper_left) in vec4 gl_FragCoord;\nout vec4 fragColor;\nvoid main() { fragColor=gl_FragCoord+vec4(gl_FragCoord.xy,gl_FragCoord.zw); }\n";
  var c=new GlslConverter();c.processLegacy(V,upper);
  check(c.getFragCoordTransformName()==null,"explicit origin_upper_left declaration bypasses legacy stage rewrite");
  equalSource(convert(V,upper),c,"explicit coordinate contract is identical to default conversion");
  check(c.getFshConverted().contains("layout(origin_upper_left) in vec4 gl_FragCoord;"),"explicit builtin declaration is not rewritten");
  check(c.getFshConverted().contains("fragColor=gl_FragCoord+vec4(gl_FragCoord.xy,gl_FragCoord.zw);"),"all explicit-coordinate stage reads remain unchanged");
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"legacy-explicit-upper-left.fsh",output.resolve("legacy-explicit-upper-left.frag.spv"));
  String precision=upper.replace("in vec4 gl_FragCoord;","in highp vec4 gl_FragCoord;");
  c.processLegacy(V,precision);check(c.getFragCoordTransformName()==null,"precision-qualified builtin input also bypasses rewrite");
  equalSource(convert(V,precision),c,"precision-qualified explicit-coordinate source preserved");
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"legacy-explicit-upper-left-highp.fsh",output.resolve("legacy-explicit-upper-left-highp.frag.spv"));
  // Each condition is valid GLSL preprocessor syntax. Builtin names here are macro identifiers, not reads.
  String conditions="#if defined(gl_FragCoord) || \\\n defined(gl_FragCoord)\n#define BRANCH_IF 0.0\n#else\n#define BRANCH_IF 1.0\n#endif\n"
    +"#ifdef \\\n gl_FragCoord\n#define BRANCH_IFDEF 0.0\n#else\n#define BRANCH_IFDEF 1.0\n#endif\n"
    +"#ifndef \\\n gl_FragCoord\n#define BRANCH_IFNDEF 1.0\n#else\n#define BRANCH_IFNDEF 0.0\n#endif\n"
    +"#if 0\n#define BRANCH_ELIF 0.0\n#elif defined( \\\n gl_FragCoord )\n#define BRANCH_ELIF 0.0\n#else\n#define BRANCH_ELIF 1.0\n#endif\n";
  String preprocessor="#version 150\n"+conditions+"out vec4 fragColor;\nvoid main() { fragColor=vec4(BRANCH_IF+BRANCH_IFDEF+BRANCH_IFNDEF+BRANCH_ELIF); }\n";
  c.processLegacy(V,preprocessor);
  check(c.getFragCoordTransformName()==null,"conditional builtin identifiers alone do not inject a transform");
  equalSource(convert(V,preprocessor),c,"condition-only source preserved including logical continuations");
  for(String directive:List.of("#if defined(gl_FragCoord) || \\\n defined(gl_FragCoord)","#ifdef \\\n gl_FragCoord","#ifndef \\\n gl_FragCoord","#elif defined( \\\n gl_FragCoord )"))
   check(c.getFshConverted().contains(directive),"conditional directive retained byte-for-byte: "+directive.replace('\n',' '));
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"legacy-conditional-identifiers.fsh",output.resolve("legacy-conditional-identifiers.frag.spv"));
  String macros=preprocessor.replace("out vec4 fragColor;","#define READ_COORD() gl_FragCoord\n#define READ_COORD_Y() \\\n gl_FragCoord.y\nout vec4 fragColor;")
    .replace("fragColor=vec4(BRANCH_IF+BRANCH_IFDEF+BRANCH_IFNDEF+BRANCH_ELIF);","fragColor=READ_COORD()+vec4(READ_COORD_Y());");
  c.processLegacy(V,macros);String name=c.getFragCoordTransformName();
  check(name!=null,"function-like define builtin reads still enable legacy transform");
  check(count(compact(c.getFshConverted()),name+".x+"+name+".y*gl_FragCoord.y")==2,"both ordinary and continued function macros rewrite actual builtin reads");
  check(c.getFshConverted().contains("#if defined(gl_FragCoord) || \\\n defined(gl_FragCoord)"),"conditional identifiers remain untouched while define bodies rewrite");
  check(c.getFshConverted().contains("#elif defined( \\\n gl_FragCoord )"),"continued elif remains untouched while define bodies rewrite");
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"legacy-conditional-macro-reads.fsh",output.resolve("legacy-conditional-macro-reads.frag.spv"));
  c.processLegacy(V,upper);check(c.getFragCoordTransformName()==null,"explicit declaration clears previous macro-read transform state");
 }
 private static void fragmentOutputs(Path output)throws Exception {
  // Multiple render targets (Photon particle/bloom): declared outputs must survive with real locations.
  String mrt="#version 150\nout vec4 fragData[2];\nvoid main() { fragData[0]=vec4(1.0); fragData[1]=vec4(0.5); }\n";
  var c=convert(V,mrt);
  check(c.getFshConverted().contains("layout(location = 0) out vec4 fragData[2];"),"fragment output array keeps its declaration");
  check(!c.getFshConverted().contains("out vec4 fragColor;"),"no implicit fragColor beside declared outputs");
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"mrt-array.fsh",output.resolve("mrt-array.frag.spv"));
  String named="#version 150\nout vec4 color0;\nout vec4 color1;\nvoid main() { color0=vec4(1.0); color1=vec4(0.0); }\n";
  c=convert(V,named);
  check(c.getFshConverted().contains("layout(location = 0) out vec4 color0;")&&c.getFshConverted().contains("layout(location = 1) out vec4 color1;"),"named outputs take consecutive locations");
  compile(c.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"mrt-named.fsh",output.resolve("mrt-named.frag.spv"));
  String after="#version 150\nout vec4 bloom[2];\nout vec4 extra;\nvoid main() { bloom[0]=vec4(1.0); bloom[1]=vec4(1.0); extra=vec4(0.0); }\n";
  check(convert(V,after).getFshConverted().contains("layout(location = 2) out vec4 extra;"),"output after an array skips its locations");
 }
 private static void vertexInputLocations(Path output)throws Exception {
  // FancyMenu's gui alpha texture shader declares Color before UV0 for POSITION_TEX_COLOR. GL binds inputs by name,
  // so with the format's names each input must take its element's location, not its declaration index.
  String vsh="#version 150\nin vec3 Position;\nin vec4 Color;\nin vec2 UV0;\nin vec3 Extra;\nout vec4 vertexColor;\nout vec2 texCoord0;\n"
    +"void main() { gl_Position=vec4(Position+Extra,1.0); vertexColor=Color; texCoord0=UV0; }\n";
  String fsh="#version 150\nin vec4 vertexColor;\nin vec2 texCoord0;\nout vec4 fragColor;\nvoid main() { fragColor=vertexColor*texCoord0.x; }\n";
  var c=new GlslConverter().withVertexAttributes(List.of("Position","UV0","Color"));c.process(vsh,fsh);
  String v=c.getVshConverted();
  check(v.contains("layout(location = 0) in vec3 Position;"),"Position takes format location 0");
  check(v.contains("layout(location = 1) in vec2 UV0;"),"UV0 takes its format location although declared last");
  check(v.contains("layout(location = 2) in vec4 Color;"),"Color takes its format location although declared before UV0");
  check(v.contains("layout(location = 3) in vec3 Extra;"),"input missing from the format follows the format locations");
  compile(v,Shaderc.shaderc_glsl_vertex_shader,"vertex-input-names.vsh",output.resolve("vertex-input-names.vert.spv"));
  var legacy=convert(vsh,fsh).getVshConverted();
  check(legacy.contains("layout(location = 1) in vec4 Color;"),"without format names inputs keep declaration order");
 }
 private static void equalSource(GlslConverter expected,GlslConverter actual,String message){check(expected.getVshConverted().equals(actual.getVshConverted())&&expected.getFshConverted().equals(actual.getFshConverted()),message);}
 private static ResourceLocation id(String s){return Objects.requireNonNull(ResourceLocation.tryParse(s));}
 private static void fancy(Path jar,Path output)throws Exception {
  try(ZipFile zip=new ZipFile(jar.toFile())){
   Set<String> opened=new LinkedHashSet<>();
   ResourceProvider resources=file->{String entry="assets/"+file.getNamespace()+"/"+file.getPath();ZipEntry e=zip.getEntry(entry);if(e==null)throw new FileNotFoundException(entry);opened.add(entry);return new BufferedReader(new InputStreamReader(zip.getInputStream(e),java.nio.charset.StandardCharsets.UTF_8));};
   String base="minecraft:shaders/core/fancymenu_gui_smooth_rect_local";
   String v=ShaderSources.loadSource(resources,id(base+".vsh")), f=ShaderSources.loadSource(resources,id(base+".fsh"));
   check(opened.contains("assets/minecraft/shaders/include/fancymenu_rounded_box.glsl"),"FancyMenu real include loaded from original jar");
   check(f.contains("fancymenuRoundedBoxAlpha"),"expanded original rounded box helper present");
   check(!f.contains("#moj_import"),"real include fully expanded");
   var defaults=convert(v,f);
   check(defaults.getFragCoordTransformName()==null,"FancyMenu default conversion does not inject legacy coordinate uniform");
   var c=new GlslConverter();c.processLegacy(v,f);String cv=c.getVshConverted(),cf=c.getFshConverted();
   String coordinateName=c.getFragCoordTransformName();
   check(coordinateName!=null,"FancyMenu original fragment reads request legacy coordinate transform");
   check(cf.contains("vec2 "+coordinateName+";"),"FancyMenu legacy transform has a UBO declaration");
   check(compact(cf).contains(coordinateName+".x+"+coordinateName+".y*gl_FragCoord.y"),"FancyMenu real fragment reads use transformed Y");
   Files.writeString(output.resolve("fancymenu-default-converted.vsh"),defaults.getVshConverted());
   Files.writeString(output.resolve("fancymenu-default-converted.fsh"),defaults.getFshConverted());
   compile(defaults.getFshConverted(),Shaderc.shaderc_glsl_fragment_shader,"fancymenu-default.fsh",output.resolve("fancymenu-default.frag.spv"));
   for(String u:List.of("mat4 ModelViewMat;","mat4 ProjMat;","vec4 Rect;","vec4 Rotation;","vec4 CornerRadii;","float BorderThickness;","vec4 Color;")){
    check(cv.contains(u),"original uniform retained in vertex UBO: "+u);check(cf.contains(u),"original uniform retained in fragment UBO: "+u);
   }
   check(cf.contains("fancymenuRoundedBoxAlpha"),"helper survives conversion");
   Files.writeString(output.resolve("fancymenu-original-expanded.vsh"),v);Files.writeString(output.resolve("fancymenu-original-expanded.fsh"),f);
   Files.writeString(output.resolve("fancymenu-converted.vsh"),cv);Files.writeString(output.resolve("fancymenu-converted.fsh"),cf);
   compile(cv,Shaderc.shaderc_glsl_vertex_shader,"fancymenu.vsh",output.resolve("fancymenu.vert.spv"));
   compile(cf,Shaderc.shaderc_glsl_fragment_shader,"fancymenu.fsh",output.resolve("fancymenu.frag.spv"));
   System.out.println("FancyMenu original assets opened="+opened);
  }
 }
 private static void compile(String text,int kind,String name,Path path)throws IOException {
  long compiler=Shaderc.shaderc_compiler_initialize(),options=Shaderc.shaderc_compile_options_initialize();
  check(compiler!=0&&options!=0,"real shaderc handles allocated");long result=0;
  try{
   Shaderc.shaderc_compile_options_set_target_env(options,Shaderc.shaderc_target_env_vulkan,Shaderc.shaderc_env_version_vulkan_1_0);
   result=Shaderc.shaderc_compile_into_spv(compiler,text,kind,name,"main",options);
   check(result!=0,"shaderc result exists");int status=Shaderc.shaderc_result_get_compilation_status(result);
   check(status==Shaderc.shaderc_compilation_status_success,"real shaderc compiles "+name+": "+Shaderc.shaderc_result_get_error_message(result));
   ByteBuffer bytes=Objects.requireNonNull(Shaderc.shaderc_result_get_bytes(result));check(bytes.remaining()>20&&bytes.order(ByteOrder.LITTLE_ENDIAN).getInt(0)==0x07230203,"valid SPIR-V magic "+name);
   byte[] copy=new byte[bytes.remaining()];bytes.get(copy);Files.write(path,copy);compiled++;System.out.println("PASS real shaderc "+name+" SPIR-V bytes="+copy.length);
  }finally{if(result!=0)Shaderc.shaderc_result_release(result);if(options!=0)Shaderc.shaderc_compile_options_release(options);if(compiler!=0)Shaderc.shaderc_compiler_release(compiler);}
 }
}
