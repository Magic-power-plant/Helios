package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.vulkanmod.integration.opengl.shader.GlShaderProgramStore;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.system.MemoryUtil;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import org.lwjgl.PointerBuffer;
import net.vulkanmod.integration.opengl.shader.GlProgramQueries;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Shared Java semantics for audited GL program calls; never calls LWJGL OpenGL native methods. */
public final class GlProgramRuntime {
    private static GlShaderProgramStore store;
    private static GlProgramPipelines pipelines;
    private static boolean customOwner;
    /** True while a compatibility-layer program (not a Minecraft ShaderInstance) owns draws. */
    public static boolean customProgramActive() { return customOwner; }
    private static long draws;
    private static final int MAX_SOURCE_BYTES = 16 * 1024 * 1024;
    private GlProgramRuntime() { }
    static GlShaderProgramStore store() {
        if (store == null) store = new GlShaderProgramStore();
        return store;
    }
    private static void programCall(Runnable action) {
        try { action.run(); }
        catch(GlShaderProgramStore.ApiException failure){VRenderSystem.getCompatState().errors().record(failure.errorCode());}
        catch(OutOfMemoryError failure){VRenderSystem.getCompatState().errors().record(0x505);}
    }
    private static void programMutation(Runnable action) {
        programCall(() -> {action.run();VRenderSystem.getCompatState().markDrawStateChanged();});
    }
    private static int programValue(java.util.function.IntSupplier action) {
        try { int result=action.getAsInt();VRenderSystem.getCompatState().markDrawStateChanged();return result; }
        catch(GlShaderProgramStore.ApiException failure){VRenderSystem.getCompatState().errors().record(failure.errorCode());return 0;}
    }
    public static int glCreateShader(int type) { return programValue(() -> store().createShader(type)); }
    public static void glCompileShader(int shader) { programMutation(() -> store().compileShaderChecked(shader)); }
    public static Integer checkedParameterValue(boolean program,int id,int pname) {
        try { return program?store().getProgramParameter(id,pname):store().getShaderParameter(id,pname); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); return null; }
    }
    public static int glGetShaderi(int shader, int pname) {
        Integer value=checkedParameterValue(false,shader,pname);return value==null?0:value;
    }
    public static void nglGetShaderiv(int shader,int pname,long out) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.parameter(() -> checkedParameterValue(false,shader,pname),out,VRenderSystem.getCompatState().errors()::record);
    }
    public static void glGetShaderiv(int shader,int pname,IntBuffer out) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.parameter(() -> checkedParameterValue(false,shader,pname),out,VRenderSystem.getCompatState().errors()::record);
    }
    public static void glGetShaderiv(int shader,int pname,int[] out) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.parameter(() -> checkedParameterValue(false,shader,pname),out,VRenderSystem.getCompatState().errors()::record);
    }
    public static void nglGetProgramiv(int program,int pname,long out) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.parameter(() -> checkedParameterValue(true,program,pname),out,VRenderSystem.getCompatState().errors()::record);
    }
    public static void glGetProgramiv(int program,int pname,IntBuffer out) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.parameter(() -> checkedParameterValue(true,program,pname),out,VRenderSystem.getCompatState().errors()::record);
    }
    public static void glGetProgramiv(int program,int pname,int[] out) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.parameter(() -> checkedParameterValue(true,program,pname),out,VRenderSystem.getCompatState().errors()::record);
    }
    public static String glGetShaderInfoLog(int shader,int length){return GlProgramLogs.log(()->checkedFullInfoLog(false,shader),length,programErrors());}
    public static void glDeleteShader(int shader) { programMutation(() -> store().deleteShaderChecked(shader)); }
    public static int glCreateProgram() { return programValue(() -> store().createProgram()); }
    public static void glAttachShader(int program, int shader) { programMutation(() -> store().attachShaderChecked(program,shader)); }
    public static String getShaderSourceChecked(int shader) {
        try { return store().getShaderSource(shader); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); return null; }
    }
    public static int[] getAttachedShadersChecked(int program) {
        try { return store().getAttachedShaders(program); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); return null; }
    }
    public static String glGetShaderSource(int shader) { return getShaderSourceChecked(shader); }
    public static String glGetShaderSource(int shader,int maxLength) {
        return GlProgramLogs.text(() -> getShaderSourceChecked(shader),maxLength,
                VRenderSystem.getCompatState().errors()::record);
    }
    public static void nglGetShaderSource(int shader,int maxLength,long length,long source) {
        GlProgramLogs.text(() -> getShaderSourceChecked(shader),maxLength,length,source,
                VRenderSystem.getCompatState().errors()::record);
    }
    public static void glGetShaderSource(int shader,IntBuffer length,ByteBuffer source) {
        GlProgramLogs.text(() -> getShaderSourceChecked(shader),length,source,
                VRenderSystem.getCompatState().errors()::record);
    }
    public static void glGetShaderSource(int shader,int[] length,ByteBuffer source) {
        GlProgramLogs.text(() -> getShaderSourceChecked(shader),length,source,
                VRenderSystem.getCompatState().errors()::record);
    }
    public static void nglGetAttachedShaders(int program,int maxCount,long count,long shaders) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.attached(() -> getAttachedShadersChecked(program),maxCount,count,shaders,
                VRenderSystem.getCompatState().errors()::record);
    }
    public static void glGetAttachedShaders(int program,IntBuffer count,IntBuffer shaders) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.attached(() -> getAttachedShadersChecked(program),count,shaders,
                VRenderSystem.getCompatState().errors()::record);
    }
    public static void glGetAttachedShaders(int program,int[] count,int[] shaders) {
        net.vulkanmod.integration.opengl.shader.GlProgramQueries.attached(() -> getAttachedShadersChecked(program),count,shaders,
                VRenderSystem.getCompatState().errors()::record);
    }
    public static boolean glIsShader(int shader) {
        try { return store().isShader(shader); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); return false; }
    }
    public static boolean glIsProgram(int program) {
        try { return store().isProgram(program); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); return false; }
    }
    public static void glDetachShader(int program,int shader) {
        try { store().detachShader(program,shader);VRenderSystem.getCompatState().markDrawStateChanged(); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); }
    }
    public static void glLinkProgram(int program) {
        if (GlTransformFeedback.active() && store().currentProgram() == program) { programErrors().accept(0x502); return; }
        programMutation(() -> store().linkProgramChecked(program)); }
    public static int glGetProgrami(int program, int pname) {
        Integer value=checkedParameterValue(true,program,pname);return value==null?0:value;
    }
    public static String glGetProgramInfoLog(int program,int length){return GlProgramLogs.log(()->checkedFullInfoLog(true,program),length,programErrors());}
    public static void glDeleteProgram(int program) {
        // A selected program remains executable until a later useProgram/MC ownership switch.
        programMutation(() -> store().deleteProgramChecked(program));
    }
    public static void glUseProgram(int program) {
        if (GlTransformFeedback.active()) { programErrors().accept(0x502); return; }
        programMutation(() -> {
            store().useProgramChecked(program);
            VRenderSystem.getCompatState().useProgram(program);
            customOwner = program != 0;
            Renderer renderer=Renderer.getInstance();
            if(renderer!=null)renderer.restoreGraphicsPipeline(null);
        });
    }
    public static int glGetAttribLocation(int program, CharSequence name) {
        try { return store().getAttribLocation(program, name); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); return -1; }
    }
    public static void glBindAttribLocation(int program, int index, CharSequence name) {
        try { store().bindAttribLocation(program, index, name);VRenderSystem.getCompatState().markDrawStateChanged(); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); }
    }

    public static void glBindFragDataLocation(int program,int color,CharSequence name) {
        if(color<0||color>=VRenderSystem.getCompatState().maxDrawBuffers()) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_VALUE);
            return;
        }
        try { store().bindFragDataLocation(program,color,name);VRenderSystem.getCompatState().markDrawStateChanged(); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); }
    }
    /** Dual-source binding: index 1 colors are bounded by MAX_DUAL_SOURCE_DRAW_BUFFERS in the store. */
    public static void glBindFragDataLocationIndexed(int program,int color,int index,CharSequence name) {
        if(index==0&&(color<0||color>=VRenderSystem.getCompatState().maxDrawBuffers())) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_VALUE);
            return;
        }
        try { store().bindFragDataLocationIndexed(program,color,index,name);VRenderSystem.getCompatState().markDrawStateChanged(); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); }
    }
    public static int glGetFragDataIndex(int program,CharSequence name) {
        try { return store().getFragDataIndex(program,name); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); return -1; }
    }
    public static int glGetFragDataLocation(int program,CharSequence name) {
        try { return store().getFragDataLocation(program,name); }
        catch (GlShaderProgramStore.ApiException failure) { VRenderSystem.getCompatState().errors().record(failure.errorCode()); return -1; }
    }

    /** Native GL entry: validation failure consumes this draw, with no MC fallback. */
    public static void drawNative(int mode, int first, int count, boolean indexed, int type, long offset,
                                  int instanceCount, int baseVertex) {
        RenderSystem.assertOnRenderThread();
        var executable=store().currentExecutable();
        boolean valid=customOwner && executable!=null && store().currentProgram()!=0
                && store().getProgrami(store().currentProgram(),0x8B82)!=0;
        java.util.List<GlVertexDraw.Input> inputs=new java.util.ArrayList<>();
        if(valid) for(var input:executable.inputs()) {
            String component=input.columns()>1 ? "vec"+input.componentsPerColumn() : input.type();
            for(int column=0;column<input.locationWidth();column++) inputs.add(new GlVertexDraw.Input(input.location()+column,component));
        }
        if(mode!=0 && mode!=1 && mode!=3 && mode!=4 && mode!=5 && mode!=6 && rejectedModes.add(mode))
            net.vulkanmod.Initializer.LOGGER.warn("GL native draw rejects unsupported primitive mode {}",mode);
        int previousTopology=VRenderSystem.topology;
        try(var packet=GlVertexDraw.prepare(inputs,valid,mode,first,count,indexed,type,offset,instanceCount,baseVertex)) {
            if(packet==null || packet.empty())return;
            Renderer renderer=Renderer.getInstance();
            if(renderer==null || !Renderer.isRecording() || renderer.getBoundRenderPass()==null || !renderer.getBoundRenderPass().isActive()) {
                VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION); return;
            }
            if(pipelines==null)pipelines=new GlProgramPipelines();
            VRenderSystem.restorePrimitiveTopology(packet.topology);
            if(pipelines.prepareNative(store(),executable,packet.layout)==null)return;
            if (GlQueryObjects.skipRendering()) return;
            GlTransformFeedback.draw(executable, packet, () -> Renderer.getDrawer().drawExplicit(packet.vertices,packet.instances,packet.indices,
                    packet.vertexCount,packet.firstVertex,packet.indexCount,packet.indexType,packet.instanceCount,
                    packet.layout.bindings().stream().anyMatch(b->b.binding()==0),
                    packet.layout.bindings().stream().anyMatch(b->b.binding()==1)));
            draws++;
        } catch(OutOfMemoryError failure) {
            VRenderSystem.getCompatState().errors().record(0x505);
        } catch(RuntimeException failure) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION);
            if(!nativeFailureLogged) {
                nativeFailureLogged=true;
                net.vulkanmod.Initializer.LOGGER.warn("GL native draw rejected after preparation",failure);
            }
        } finally {
            VRenderSystem.restorePrimitiveTopology(previousTopology);
        }
    }
    private static final java.util.Set<Integer> rejectedModes=new java.util.HashSet<>();
    private static boolean nativeFailureLogged;

    public static int glGetUniformLocation(int program, CharSequence name) { return locationValue(() -> store().getUniformLocation(program,name)); }
    public static int glGetUniformBlockIndex(int program, CharSequence name) { return locationValue(() -> store().getUniformBlockIndex(program,name)); }
    public static void glUniformBlockBinding(int program, int blockIndex, int binding) { programMutation(() -> store().uniformBlockBinding(program,blockIndex,binding)); }
    private static int locationValue(java.util.function.IntSupplier query) {
        try{return query.getAsInt();}catch(GlShaderProgramStore.ApiException failure){VRenderSystem.getCompatState().errors().record(failure.errorCode());return -1;}
    }
    public static void uniformFloat(int l,int c,float[] v){programMutation(()->GlUniformFunctions.scalarFloat(store(),l,c,v));}
    public static void uniformInt(int l,int c,int[] v){programMutation(()->GlUniformFunctions.scalarInteger(store(),l,c,v,false));}
    public static void uniformUInt(int l,int c,int[] v){programMutation(()->GlUniformFunctions.scalarInteger(store(),l,c,v,true));}
    public static void uniformFloats(int l,int c,FloatBuffer v){programMutation(()->GlUniformFunctions.floats(store(),l,c,v));}
    public static void uniformFloats(int l,int c,float[] v){programMutation(()->GlUniformFunctions.floats(store(),l,c,v));}
    public static void uniformFloats(int l,int c,int count,long v){programMutation(()->GlUniformFunctions.floats(store(),l,c,count,v));}
    public static void uniformInts(int l,int c,IntBuffer v){programMutation(()->GlUniformFunctions.integers(store(),l,c,v,false));}
    public static void uniformInts(int l,int c,int[] v){programMutation(()->GlUniformFunctions.integers(store(),l,c,v,false));}
    public static void uniformInts(int l,int c,int count,long v){programMutation(()->GlUniformFunctions.integers(store(),l,c,count,v,false));}
    public static void uniformUInts(int l,int c,IntBuffer v){programMutation(()->GlUniformFunctions.integers(store(),l,c,v,true));}
    public static void uniformUInts(int l,int c,int[] v){programMutation(()->GlUniformFunctions.integers(store(),l,c,v,true));}
    public static void uniformUInts(int l,int c,int count,long v){programMutation(()->GlUniformFunctions.integers(store(),l,c,count,v,true));}
    public static void glUniform1f(int l,float v0){uniformFloat(l,1,new float[]{v0});}
    public static void glUniform1i(int l,int v0){uniformInt(l,1,new int[]{v0});}
    public static void glUniform1ui(int l,int v0){uniformUInt(l,1,new int[]{v0});}
    public static void glUniform1fv(int l,FloatBuffer v){uniformFloats(l,1,v);}
    public static void glUniform1fv(int l,float[] v){uniformFloats(l,1,v);}
    public static void nglUniform1fv(int l,int count,long v){uniformFloats(l,1,count,v);}
    public static void glUniform1iv(int l,IntBuffer v){uniformInts(l,1,v);}
    public static void glUniform1iv(int l,int[] v){uniformInts(l,1,v);}
    public static void nglUniform1iv(int l,int count,long v){uniformInts(l,1,count,v);}
    public static void glUniform1uiv(int l,IntBuffer v){uniformUInts(l,1,v);}
    public static void glUniform1uiv(int l,int[] v){uniformUInts(l,1,v);}
    public static void nglUniform1uiv(int l,int count,long v){uniformUInts(l,1,count,v);}
    public static void glUniform2f(int l,float v0,float v1){uniformFloat(l,2,new float[]{v0,v1});}
    public static void glUniform2i(int l,int v0,int v1){uniformInt(l,2,new int[]{v0,v1});}
    public static void glUniform2ui(int l,int v0,int v1){uniformUInt(l,2,new int[]{v0,v1});}
    public static void glUniform2fv(int l,FloatBuffer v){uniformFloats(l,2,v);}
    public static void glUniform2fv(int l,float[] v){uniformFloats(l,2,v);}
    public static void nglUniform2fv(int l,int count,long v){uniformFloats(l,2,count,v);}
    public static void glUniform2iv(int l,IntBuffer v){uniformInts(l,2,v);}
    public static void glUniform2iv(int l,int[] v){uniformInts(l,2,v);}
    public static void nglUniform2iv(int l,int count,long v){uniformInts(l,2,count,v);}
    public static void glUniform2uiv(int l,IntBuffer v){uniformUInts(l,2,v);}
    public static void glUniform2uiv(int l,int[] v){uniformUInts(l,2,v);}
    public static void nglUniform2uiv(int l,int count,long v){uniformUInts(l,2,count,v);}
    public static void glUniform3f(int l,float v0,float v1,float v2){uniformFloat(l,3,new float[]{v0,v1,v2});}
    public static void glUniform3i(int l,int v0,int v1,int v2){uniformInt(l,3,new int[]{v0,v1,v2});}
    public static void glUniform3ui(int l,int v0,int v1,int v2){uniformUInt(l,3,new int[]{v0,v1,v2});}
    public static void glUniform3fv(int l,FloatBuffer v){uniformFloats(l,3,v);}
    public static void glUniform3fv(int l,float[] v){uniformFloats(l,3,v);}
    public static void nglUniform3fv(int l,int count,long v){uniformFloats(l,3,count,v);}
    public static void glUniform3iv(int l,IntBuffer v){uniformInts(l,3,v);}
    public static void glUniform3iv(int l,int[] v){uniformInts(l,3,v);}
    public static void nglUniform3iv(int l,int count,long v){uniformInts(l,3,count,v);}
    public static void glUniform3uiv(int l,IntBuffer v){uniformUInts(l,3,v);}
    public static void glUniform3uiv(int l,int[] v){uniformUInts(l,3,v);}
    public static void nglUniform3uiv(int l,int count,long v){uniformUInts(l,3,count,v);}
    public static void glUniform4f(int l,float v0,float v1,float v2,float v3){uniformFloat(l,4,new float[]{v0,v1,v2,v3});}
    public static void glUniform4i(int l,int v0,int v1,int v2,int v3){uniformInt(l,4,new int[]{v0,v1,v2,v3});}
    public static void glUniform4ui(int l,int v0,int v1,int v2,int v3){uniformUInt(l,4,new int[]{v0,v1,v2,v3});}
    public static void glUniform4fv(int l,FloatBuffer v){uniformFloats(l,4,v);}
    public static void glUniform4fv(int l,float[] v){uniformFloats(l,4,v);}
    public static void nglUniform4fv(int l,int count,long v){uniformFloats(l,4,count,v);}
    public static void glUniform4iv(int l,IntBuffer v){uniformInts(l,4,v);}
    public static void glUniform4iv(int l,int[] v){uniformInts(l,4,v);}
    public static void nglUniform4iv(int l,int count,long v){uniformInts(l,4,count,v);}
    public static void glUniform4uiv(int l,IntBuffer v){uniformUInts(l,4,v);}
    public static void glUniform4uiv(int l,int[] v){uniformUInts(l,4,v);}
    public static void nglUniform4uiv(int l,int count,long v){uniformUInts(l,4,count,v);}
    public static void uniformMatrix(int l,int cols,int rows,boolean transpose,FloatBuffer v){programMutation(()->GlUniformFunctions.matrix(store(),l,cols,rows,transpose,v));}
    public static void uniformMatrix(int l,int cols,int rows,boolean transpose,float[] v){programMutation(()->GlUniformFunctions.matrix(store(),l,cols,rows,transpose,v));}
    public static void uniformMatrix(int l,int cols,int rows,int count,boolean transpose,long v){programMutation(()->GlUniformFunctions.matrix(store(),l,cols,rows,count,transpose,v));}
    public static void glUniformMatrix2fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,2,2,transpose,v);}
    public static void glUniformMatrix2fv(int l,boolean transpose,float[] v){uniformMatrix(l,2,2,transpose,v);}
    public static void nglUniformMatrix2fv(int l,int count,boolean transpose,long v){uniformMatrix(l,2,2,count,transpose,v);}
    public static void glUniformMatrix3fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,3,3,transpose,v);}
    public static void glUniformMatrix3fv(int l,boolean transpose,float[] v){uniformMatrix(l,3,3,transpose,v);}
    public static void nglUniformMatrix3fv(int l,int count,boolean transpose,long v){uniformMatrix(l,3,3,count,transpose,v);}
    public static void glUniformMatrix4fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,4,4,transpose,v);}
    public static void glUniformMatrix4fv(int l,boolean transpose,float[] v){uniformMatrix(l,4,4,transpose,v);}
    public static void nglUniformMatrix4fv(int l,int count,boolean transpose,long v){uniformMatrix(l,4,4,count,transpose,v);}
    public static void glUniformMatrix2x3fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,2,3,transpose,v);}
    public static void glUniformMatrix2x3fv(int l,boolean transpose,float[] v){uniformMatrix(l,2,3,transpose,v);}
    public static void nglUniformMatrix2x3fv(int l,int count,boolean transpose,long v){uniformMatrix(l,2,3,count,transpose,v);}
    public static void glUniformMatrix2x4fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,2,4,transpose,v);}
    public static void glUniformMatrix2x4fv(int l,boolean transpose,float[] v){uniformMatrix(l,2,4,transpose,v);}
    public static void nglUniformMatrix2x4fv(int l,int count,boolean transpose,long v){uniformMatrix(l,2,4,count,transpose,v);}
    public static void glUniformMatrix3x2fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,3,2,transpose,v);}
    public static void glUniformMatrix3x2fv(int l,boolean transpose,float[] v){uniformMatrix(l,3,2,transpose,v);}
    public static void nglUniformMatrix3x2fv(int l,int count,boolean transpose,long v){uniformMatrix(l,3,2,count,transpose,v);}
    public static void glUniformMatrix3x4fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,3,4,transpose,v);}
    public static void glUniformMatrix3x4fv(int l,boolean transpose,float[] v){uniformMatrix(l,3,4,transpose,v);}
    public static void nglUniformMatrix3x4fv(int l,int count,boolean transpose,long v){uniformMatrix(l,3,4,count,transpose,v);}
    public static void glUniformMatrix4x2fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,4,2,transpose,v);}
    public static void glUniformMatrix4x2fv(int l,boolean transpose,float[] v){uniformMatrix(l,4,2,transpose,v);}
    public static void nglUniformMatrix4x2fv(int l,int count,boolean transpose,long v){uniformMatrix(l,4,2,count,transpose,v);}
    public static void glUniformMatrix4x3fv(int l,boolean transpose,FloatBuffer v){uniformMatrix(l,4,3,transpose,v);}
    public static void glUniformMatrix4x3fv(int l,boolean transpose,float[] v){uniformMatrix(l,4,3,transpose,v);}
    public static void nglUniformMatrix4x3fv(int l,int count,boolean transpose,long v){uniformMatrix(l,4,3,count,transpose,v);}
    public static void glGetUniformfv(int p,int l,FloatBuffer v){programCall(()->GlUniformFunctions.getFloats(store(),p,l,v));}
    public static void glGetUniformfv(int p,int l,float[] v){programCall(()->GlUniformFunctions.getFloats(store(),p,l,v));}
    public static void nglGetUniformfv(int p,int l,long v){programCall(()->GlUniformFunctions.getFloats(store(),p,l,v));}
    public static float glGetUniformf(int p,int l){try{return store().getUniformFloats(p,l)[0];}catch(GlShaderProgramStore.ApiException e){VRenderSystem.getCompatState().errors().record(e.errorCode());return 0;}}
    public static void glGetUniformiv(int p,int l,IntBuffer v){programCall(()->GlUniformFunctions.getIntegers(store(),p,l,v,false));}
    public static void glGetUniformiv(int p,int l,int[] v){programCall(()->GlUniformFunctions.getIntegers(store(),p,l,v,false));}
    public static void nglGetUniformiv(int p,int l,long v){programCall(()->GlUniformFunctions.getIntegers(store(),p,l,v,false));}
    public static int glGetUniformi(int p,int l){try{return store().getUniformInts(p,l)[0];}catch(GlShaderProgramStore.ApiException e){VRenderSystem.getCompatState().errors().record(e.errorCode());return 0;}}
    public static void glGetUniformuiv(int p,int l,IntBuffer v){programCall(()->GlUniformFunctions.getIntegers(store(),p,l,v,true));}
    public static void glGetUniformuiv(int p,int l,int[] v){programCall(()->GlUniformFunctions.getIntegers(store(),p,l,v,true));}
    public static void nglGetUniformuiv(int p,int l,long v){programCall(()->GlUniformFunctions.getIntegers(store(),p,l,v,true));}
    public static int glGetUniformui(int p,int l){try{return store().getUniformUInts(p,l)[0];}catch(GlShaderProgramStore.ApiException e){VRenderSystem.getCompatState().errors().record(e.errorCode());return 0;}}
    private static boolean validShader(int shader){try{store().validateShaderObject(shader);return true;}catch(GlShaderProgramStore.ApiException e){VRenderSystem.getCompatState().errors().record(e.errorCode());return false;}}
    private static java.util.function.IntConsumer programErrors(){return VRenderSystem.getCompatState().errors()::record;}
    public static String checkedFullInfoLog(boolean program,int id){try{if(program){store().validateProgramObject(id);return store().getProgramInfoLog(id,Integer.MAX_VALUE);}store().validateShaderObject(id);return store().getShaderInfoLog(id,Integer.MAX_VALUE);}catch(GlShaderProgramStore.ApiException e){programErrors().accept(e.errorCode());return null;}}
    public static void glValidateProgram(int program){programCall(()->{var executable=store().executableForValidation(program);var result=GlProgramPipelines.validate(store(),executable);store().recordValidation(program,result.valid(),result.log());});}
    public static void nglShaderSource(int shader,int count,long strings,long lengths){GlShaderSources.source(()->validShader(shader),v->programMutation(()->store().shaderSource(shader,v)),programErrors(),count,strings,lengths);}
    public static void glShaderSource(int shader,CharSequence value){GlShaderSources.source(()->validShader(shader),v->programMutation(()->store().shaderSource(shader,v)),programErrors(),value);}
    public static void glShaderSource(int shader,CharSequence[] value){GlShaderSources.source(()->validShader(shader),v->programMutation(()->store().shaderSource(shader,v)),programErrors(),value);}
    public static void glShaderSource(int shader,PointerBuffer strings,IntBuffer lengths){GlShaderSources.source(()->validShader(shader),v->programMutation(()->store().shaderSource(shader,v)),programErrors(),strings,lengths);}
    public static void glShaderSource(int shader,PointerBuffer strings,int[] lengths){GlShaderSources.source(()->validShader(shader),v->programMutation(()->store().shaderSource(shader,v)),programErrors(),strings,lengths);}

    public static String glGetShaderInfoLog(int id){return GlProgramLogs.log(()->checkedFullInfoLog(false,id),programErrors());}
    public static void nglGetShaderInfoLog(int id,int max,long length,long out){GlProgramLogs.log(()->checkedFullInfoLog(false,id),max,length,out,programErrors());}
    public static void glGetShaderInfoLog(int id,IntBuffer length,ByteBuffer out){GlProgramLogs.log(()->checkedFullInfoLog(false,id),length,out,programErrors());}
    public static void glGetShaderInfoLog(int id,int[] length,ByteBuffer out){GlProgramLogs.log(()->checkedFullInfoLog(false,id),length,out,programErrors());}
    public static String glGetProgramInfoLog(int id){return GlProgramLogs.log(()->checkedFullInfoLog(true,id),programErrors());}
    public static void nglGetProgramInfoLog(int id,int max,long length,long out){GlProgramLogs.log(()->checkedFullInfoLog(true,id),max,length,out,programErrors());}
    public static void glGetProgramInfoLog(int id,IntBuffer length,ByteBuffer out){GlProgramLogs.log(()->checkedFullInfoLog(true,id),length,out,programErrors());}
    public static void glGetProgramInfoLog(int id,int[] length,ByteBuffer out){GlProgramLogs.log(()->checkedFullInfoLog(true,id),length,out,programErrors());}
    private static <T> T checkedQuery(java.util.function.Supplier<T> query){try{return query.get();}catch(GlShaderProgramStore.ApiException e){programErrors().accept(e.errorCode());return null;}catch(OutOfMemoryError failure){programErrors().accept(0x505);return null;}}
    private static void requireLinkedName(int program){if(store().executableForValidation(program)==null)throw new GlShaderProgramStore.ApiException(0x502,"name query requires successfully linked program");}
    private static String linkedName(int program,ByteBuffer name){requireLinkedName(program);return queryName(program,name);}
    private static String linkedName(int program,long name){requireLinkedName(program);return queryName(program,name);}
    private static String blockName(int program,ByteBuffer name){store().getUniformBlockIndex(program,"");return queryName(program,name);}
    private static String blockName(int program,long name){store().getUniformBlockIndex(program,"");return queryName(program,name);}
    private static String queryName(int program,ByteBuffer name){
        store().validateProgramObject(program);
        if(name==null)throw new GlShaderProgramStore.ApiException(0x501,"null program name string");
        int start=name.position(),end=start;
        while(end<name.limit()&&name.get(end)!=0)end++;
        if(end==name.limit())throw new GlShaderProgramStore.ApiException(0x501,"unterminated program name string");
        byte[] bytes=new byte[end-start];
        for(int i=0;i<bytes.length;i++)bytes[i]=name.get(start+i);
        return new String(bytes,StandardCharsets.UTF_8);
    }
    private static String queryName(int program,long name){store().validateProgramObject(program);if(name==0)throw new GlShaderProgramStore.ApiException(0x501,"null program name string");return MemoryUtil.memUTF8(name);}
    public static int glGetUniformLocation(int p,ByteBuffer n){return locationValue(()->store().getUniformLocation(p,linkedName(p,n)));}
    public static int nglGetUniformLocation(int p,long n){return locationValue(()->store().getUniformLocation(p,linkedName(p,n)));}
    public static int glGetUniformBlockIndex(int p,ByteBuffer n){return locationValue(()->store().getUniformBlockIndex(p,blockName(p,n)));}
    public static int nglGetUniformBlockIndex(int p,long n){return locationValue(()->store().getUniformBlockIndex(p,blockName(p,n)));}
    public static int glGetAttribLocation(int p,ByteBuffer n){return locationValue(()->store().getAttribLocation(p,linkedName(p,n)));}
    public static int nglGetAttribLocation(int p,long n){return locationValue(()->store().getAttribLocation(p,linkedName(p,n)));}
    public static void glBindAttribLocation(int p,int i,ByteBuffer n){programMutation(()->{store().validateProgramObject(p);if(i<0||i>=GlShaderProgramStore.MAX_VERTEX_ATTRIBS)throw new GlShaderProgramStore.ApiException(0x501,"attribute index out of range");store().bindAttribLocation(p,i,queryName(p,n));});}
    public static void nglBindAttribLocation(int p,int i,long n){programMutation(()->{store().validateProgramObject(p);if(i<0||i>=GlShaderProgramStore.MAX_VERTEX_ATTRIBS)throw new GlShaderProgramStore.ApiException(0x501,"attribute index out of range");store().bindAttribLocation(p,i,queryName(p,n));});}
    private static GlProgramQueries.Variable activeVariable(int p,int index,boolean uniform){
        return checkedQuery(()->{if(uniform){var v=store().activeUniform(p,index);return new GlProgramQueries.Variable(v.name(),v.size(),v.type());}var v=store().activeAttrib(p,index);return new GlProgramQueries.Variable(v.name(),v.size(),v.type());});
    }
    public static void nglGetActiveUniform(int p,int i,int max,long length,long size,long type,long name){GlProgramQueries.active(()->activeVariable(p,i,true),max,length,size,type,name,programErrors());}
    public static void glGetActiveUniform(int p,int i,IntBuffer length,IntBuffer size,IntBuffer type,ByteBuffer name){GlProgramQueries.active(()->activeVariable(p,i,true),length,size,type,name,programErrors());}
    public static void glGetActiveUniform(int p,int i,int[] length,int[] size,int[] type,ByteBuffer name){GlProgramQueries.active(()->activeVariable(p,i,true),length,size,type,name,programErrors());}
    public static String glGetActiveUniform(int p,int i,int max,IntBuffer size,IntBuffer type){return GlProgramQueries.active(()->activeVariable(p,i,true),max,size,type,programErrors());}
    public static String glGetActiveUniform(int p,int i,IntBuffer size,IntBuffer type){var v=activeVariable(p,i,true);return v==null?null:GlProgramQueries.active(()->v,v.name().getBytes(StandardCharsets.UTF_8).length+1,size,type,programErrors());}
    public static void nglGetActiveAttrib(int p,int i,int max,long length,long size,long type,long name){GlProgramQueries.active(()->activeVariable(p,i,false),max,length,size,type,name,programErrors());}
    public static void glGetActiveAttrib(int p,int i,IntBuffer length,IntBuffer size,IntBuffer type,ByteBuffer name){GlProgramQueries.active(()->activeVariable(p,i,false),length,size,type,name,programErrors());}
    public static void glGetActiveAttrib(int p,int i,int[] length,int[] size,int[] type,ByteBuffer name){GlProgramQueries.active(()->activeVariable(p,i,false),length,size,type,name,programErrors());}
    public static String glGetActiveAttrib(int p,int i,int max,IntBuffer size,IntBuffer type){return GlProgramQueries.active(()->activeVariable(p,i,false),max,size,type,programErrors());}
    public static String glGetActiveAttrib(int p,int i,IntBuffer size,IntBuffer type){var v=activeVariable(p,i,false);return v==null?null:GlProgramQueries.active(()->v,v.name().getBytes(StandardCharsets.UTF_8).length+1,size,type,programErrors());}
    private static java.util.List<String> uniformNames(int program,CharSequence[] names){store().uniformIndices(program,java.util.List.of());if(names==null)throw new GlShaderProgramStore.ApiException(0x501,"null uniform names");var out=new java.util.ArrayList<String>(names.length);for(var name:names){if(name==null)throw new GlShaderProgramStore.ApiException(0x501,"null uniform name");out.add(name.toString());}return out;}
    private static java.util.List<String> uniformNames(int program,PointerBuffer names){store().uniformIndices(program,java.util.List.of());if(names==null)throw new GlShaderProgramStore.ApiException(0x501,"null uniform names");var out=new java.util.ArrayList<String>(names.remaining());for(int i=names.position();i<names.limit();i++){long pointer=names.get(i);if(pointer==0)throw new GlShaderProgramStore.ApiException(0x501,"null uniform name");out.add(MemoryUtil.memUTF8(pointer));}return out;}
    public static int glGetUniformIndices(int program,CharSequence name){
        int[] result=checkedQuery(()->store().uniformIndices(program,uniformNames(program,new CharSequence[]{name})));
        return result==null?-1:result[0];
    }
    public static void nglGetUniformIndices(int program,int count,long names,long output){GlProgramQueries.integers(()->checkedQuery(()->{store().uniformIndices(program,java.util.List.of());if(count<0||count>0&&(names==0||output==0))throw new GlShaderProgramStore.ApiException(0x501,"invalid uniform indices arguments");var list=new java.util.ArrayList<String>(count);for(int i=0;i<count;i++){long p=MemoryUtil.memGetAddress(names+(long)i*org.lwjgl.system.Pointer.POINTER_SIZE);if(p==0)throw new GlShaderProgramStore.ApiException(0x501,"null uniform name");list.add(MemoryUtil.memUTF8(p));}return store().uniformIndices(program,list);}),output,programErrors());}
    public static void glGetUniformIndices(int program,CharSequence[] names,IntBuffer output){GlProgramQueries.integers(()->checkedQuery(()->store().uniformIndices(program,uniformNames(program,names))),output,programErrors());}
    public static void glGetUniformIndices(int program,CharSequence[] names,int[] output){GlProgramQueries.integers(()->checkedQuery(()->store().uniformIndices(program,uniformNames(program,names))),output,programErrors());}
    public static void glGetUniformIndices(int program,PointerBuffer names,IntBuffer output){GlProgramQueries.integers(()->checkedQuery(()->store().uniformIndices(program,uniformNames(program,names))),output,programErrors());}
    public static void glGetUniformIndices(int program,PointerBuffer names,int[] output){GlProgramQueries.integers(()->checkedQuery(()->store().uniformIndices(program,uniformNames(program,names))),output,programErrors());}
    public static void nglGetActiveUniformsiv(int p,int count,long indices,int pname,long out){GlProgramQueries.integers(()->checkedQuery(()->{store().activeUniformProperties(p,new int[0],pname);if(count<0||count>0&&(indices==0||out==0))throw new GlShaderProgramStore.ApiException(0x501,"invalid uniform property arguments");return store().activeUniformProperties(p,GlProgramQueries.indices(count,indices),pname);}),out,programErrors());}
    public static void glGetActiveUniformsiv(int p,IntBuffer indices,int pname,IntBuffer out){GlProgramQueries.integers(()->checkedQuery(()->{store().activeUniformProperties(p,new int[0],pname);return store().activeUniformProperties(p,GlProgramQueries.indices(indices),pname);}),out,programErrors());}
    public static void glGetActiveUniformsiv(int p,int[] indices,int pname,int[] out){GlProgramQueries.integers(()->checkedQuery(()->{store().validateProgramObject(p);return store().activeUniformProperties(p,indices,pname);}),out,programErrors());}
    public static int glGetActiveUniformsi(int p,int index,int pname){int[] values=checkedQuery(()->store().activeUniformProperties(p,new int[]{index},pname));return values==null?0:values[0];}
    public static int glGetActiveUniformBlocki(int p,int index,int pname){int[] values=checkedQuery(()->store().activeUniformBlockProperty(p,index,pname));return values==null||values.length==0?0:values[0];}
    public static void nglGetActiveUniformBlockiv(int p,int index,int pname,long out){GlProgramQueries.integers(()->checkedQuery(()->store().activeUniformBlockProperty(p,index,pname)),out,programErrors());}
    public static void glGetActiveUniformBlockiv(int p,int index,int pname,IntBuffer out){GlProgramQueries.integers(()->checkedQuery(()->store().activeUniformBlockProperty(p,index,pname)),out,programErrors());}
    public static void glGetActiveUniformBlockiv(int p,int index,int pname,int[] out){GlProgramQueries.integers(()->checkedQuery(()->store().activeUniformBlockProperty(p,index,pname)),out,programErrors());}
    public static String glGetActiveUniformName(int p,int i){return GlProgramLogs.log(()->checkedQuery(()->store().activeUniformName(p,i)),programErrors());}
    public static String glGetActiveUniformName(int p,int i,int max){return GlProgramLogs.log(()->checkedQuery(()->store().activeUniformName(p,i)),max,programErrors());}
    public static void nglGetActiveUniformName(int p,int i,int max,long length,long out){GlProgramLogs.log(()->checkedQuery(()->store().activeUniformName(p,i)),max,length,out,programErrors());}
    public static void glGetActiveUniformName(int p,int i,IntBuffer length,ByteBuffer out){GlProgramLogs.log(()->checkedQuery(()->store().activeUniformName(p,i)),length,out,programErrors());}
    public static void glGetActiveUniformName(int p,int i,int[] length,ByteBuffer out){GlProgramLogs.log(()->checkedQuery(()->store().activeUniformName(p,i)),length,out,programErrors());}
    public static String glGetActiveUniformBlockName(int p,int i){return GlProgramLogs.log(()->checkedQuery(()->store().activeUniformBlockName(p,i)),programErrors());}
    public static String glGetActiveUniformBlockName(int p,int i,int max){return GlProgramLogs.log(()->checkedQuery(()->store().activeUniformBlockName(p,i)),max,programErrors());}
    public static void nglGetActiveUniformBlockName(int p,int i,int max,long length,long out){GlProgramLogs.log(()->checkedQuery(()->store().activeUniformBlockName(p,i)),max,length,out,programErrors());}
    public static void glGetActiveUniformBlockName(int p,int i,IntBuffer length,ByteBuffer out){GlProgramLogs.log(()->checkedQuery(()->store().activeUniformBlockName(p,i)),length,out,programErrors());}
    public static void glGetActiveUniformBlockName(int p,int i,int[] length,ByteBuffer out){GlProgramLogs.log(()->checkedQuery(()->store().activeUniformBlockName(p,i)),length,out,programErrors());}
    public static void glGetIntegerv(int pname, IntBuffer target) {
        GlCompatQueries.glGetIntegerv(pname,target);
    }

    /** ShaderInstance.apply takes ownership without changing non-custom legacy paths. */
    public static void minecraftShaderSelected() {
        if (!customOwner) return;
        customOwner = false;
        if (store != null) store.useProgram(0);
        VRenderSystem.getCompatState().useProgram(0);
        Renderer.getInstance().restoreGraphicsPipeline(null);
    }
    private static void clearOwner() {
        customOwner = false;
        VRenderSystem.getCompatState().useProgram(0);
        if (Renderer.getInstance() != null) Renderer.getInstance().restoreGraphicsPipeline(null);
    }

    /** Does not release renderedBuffer: the caller's original finally owns that exactly once. */
    public static boolean drawIfSelected(BufferBuilder.RenderedBuffer renderedBuffer) {
        if (!customOwner) return false;
        RenderSystem.assertOnRenderThread();
        var state = renderedBuffer.drawState();
        if (state.vertexCount() <= 0) return true;
        var executable = store().currentExecutable();
        if (executable == null) {
            Renderer.getInstance().restoreGraphicsPipeline(null);
            throw new IllegalStateException("No executable for selected custom GL program");
        }
        if (pipelines == null) pipelines = new GlProgramPipelines();
        VRenderSystem.setPrimitiveTopologyGL(state.mode().asGLMode);
        try {
            if (pipelines.prepare(store(), executable, state.format()) == null) {
                Renderer.getInstance().restoreGraphicsPipeline(null);
                return true;
            }
            net.vulkanmod.vulkan.DrawRecorder.drawImmediate(renderedBuffer, state);
            draws++;
            return true;
        } catch (RuntimeException | Error failure) {
            Renderer.getInstance().restoreGraphicsPipeline(null);
            throw failure;
        }
    }
    public static Map<String, Long> statistics() {
        Map<String, Long> values = new LinkedHashMap<>();
        if (store != null) values.putAll(store.statistics());
        values.put("vkDraws", draws);
        values.put("vkPipelines", pipelines == null ? 0 : pipelines.created());
        return Map.copyOf(values);
    }
    public static void shutdown() {
        clearOwner();
        GlLegacy.shutdown();
        GlTransformFeedback.reset();
        if (pipelines != null) { pipelines.close(); pipelines = null; }
        if (store != null) { store.close(); store = null; }
    }
}
