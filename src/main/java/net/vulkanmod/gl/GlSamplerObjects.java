package net.vulkanmod.gl;

import net.vulkanmod.integration.opengl.GlSamplerParameters;
import net.vulkanmod.integration.opengl.GlSamplerParameters.BorderKind;
import net.vulkanmod.integration.opengl.GlSamplerBindings;
import net.vulkanmod.vulkan.VRenderSystem;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntConsumer;
import static net.vulkanmod.integration.opengl.GlSamplerParameters.*;

/** Render-thread/context owned GL33 sampler semantics. No Vulkan handles are owned here. */
public final class GlSamplerObjects {
    private static final int INVALID_ENUM=0x500, INVALID_VALUE=0x501, INVALID_OPERATION=0x502, OUT_OF_MEMORY=0x505;
    private final Map<Integer,GlSamplerParameters> objects=new HashMap<>();
    private final int[] units;
    private final IntConsumer errors;
    private final Runnable onChange;
    private long nextName=1;
    private long stateVersion;
    private final GlSamplerBindings.Snapshot[] snapshots=new GlSamplerBindings.Snapshot[2];
    public GlSamplerObjects(int unitCount) { this(unitCount,e->VRenderSystem.getCompatState().errors().record(e)); }
    public GlSamplerObjects(int unitCount, IntConsumer errors) { this(unitCount,errors,()->{}); }
    public GlSamplerObjects(int unitCount, IntConsumer errors,Runnable onChange) {
        if(unitCount<=0)throw new IllegalArgumentException("Positive texture unit count required");
        units=new int[unitCount]; this.errors=Objects.requireNonNull(errors);this.onChange=Objects.requireNonNull(onChange);
    }
    private void replaceParameters(int name,GlSamplerParameters replacement) {
        GlSamplerParameters previous=objects.put(name,replacement);
        if(!replacement.equals(previous))stateChanged();
    }
    private void stateChanged() {
        stateVersion++;
        snapshots[0]=snapshots[1]=null;
        onChange.run();
    }
    public long stateVersion(){return stateVersion;}
    public GlSamplerBindings.Snapshot snapshot(boolean cubeMapSeamless) {
        int index=cubeMapSeamless?1:0;
        GlSamplerBindings.Snapshot snapshot=snapshots[index];
        if(snapshot==null) snapshots[index]=snapshot=new GlSamplerBindings.Snapshot(this,stateVersion,cubeMapSeamless);
        return snapshot;
    }
    public int unitCount(){return units.length;}
    public int gen() {
        if(nextName>0xffffffffL){errors.accept(OUT_OF_MEMORY); return 0;}
        int name=(int)nextName++;
        try { objects.put(name,GlSamplerParameters.defaults()); }
        catch(OutOfMemoryError e){errors.accept(OUT_OF_MEMORY);return 0;}
        return name;
    }
    public void gen(int[] names) {
        if(names==null){errors.accept(INVALID_VALUE);return;}
        for(int i=0;i<names.length;i++)names[i]=gen();
    }
    public void gen(IntBuffer names) {
        if(names==null||names.isReadOnly()){errors.accept(INVALID_VALUE);return;}
        for(int i=names.position();i<names.limit();i++)names.put(i,gen());
    }
    public boolean isSampler(int name){return name!=0&&objects.containsKey(name);}
    public void delete(int name) {
        if(objects.remove(name)==null)return;
        for(int i=0;i<units.length;i++)if(units[i]==name)units[i]=0;
        stateChanged();
    }
    public void delete(int[] names) {
        if(names==null){errors.accept(INVALID_VALUE);return;}
        for(int name:names)delete(name);
    }
    public void delete(IntBuffer names) {
        if(names==null){errors.accept(INVALID_VALUE);return;}
        for(int i=names.position();i<names.limit();i++)delete(names.get(i));
    }
    public void bind(int unit,int name) {
        if(!validUnit(unit))return;
        if(name!=0&&!isSampler(name)){errors.accept(INVALID_OPERATION);return;}
        if(units[unit]!=name){units[unit]=name;stateChanged();}
    }
    public int binding(int unit){return validUnit(unit)?units[unit]:0;}
    public GlSamplerParameters parameters(int name) {
        GlSamplerParameters p=objects.get(name);
        if(p==null)errors.accept(INVALID_VALUE);
        return p;
    }
    /** Resolve at draw time; sampler zero means the texture's own parameters, not defaults. */
    public GlSamplerParameters effectiveParameters(int unit,GlSamplerParameters textureParameters) {
        if(!validUnit(unit))return null;
        return units[unit]==0?textureParameters:objects.get(units[unit]);
    }
    private boolean validUnit(int unit) {
        if(unit<0||unit>=units.length){errors.accept(INVALID_VALUE);return false;}return true;
    }
    private GlSamplerParameters checked(int name,int pname) {
        GlSamplerParameters p=parameters(name);
        if(p!=null&&!accepts(pname)){errors.accept(INVALID_ENUM);return null;}return p;
    }
    public void parameteri(int name,int pname,int value){parameterf(name,pname,value);}
    public void parameterf(int name,int pname,float value) {
        GlSamplerParameters p=checked(name,pname);if(p==null)return;
        if(pname==BORDER_COLOR || !isReal(pname)&&(!Float.isFinite(value)||value!=(int)value||!validEnum(pname,(int)value))) {
            errors.accept(INVALID_ENUM);return;
        }
        replaceParameters(name,p.withScalar(pname,value));
    }
    public void parameteriv(int name,int pname,int[] values){setInts(name,pname,values,0);}
    public void parameterIiv(int name,int pname,int[] values){setInts(name,pname,values,1);}
    public void parameterIuiv(int name,int pname,int[] values){setInts(name,pname,values,2);}
    private void setInts(int name,int pname,int[] values,int kind) {
        GlSamplerParameters p=checked(name,pname);if(p==null)return;
        if(values==null||values.length<components(pname)){errors.accept(INVALID_VALUE);return;}
        if(pname!=BORDER_COLOR) {
            if(kind==2&&isReal(pname))parameterf(name,pname,(float)Integer.toUnsignedLong(values[0]));
            else parameteri(name,pname,values[0]);
            return;
        }
        int[] bits=new int[4];
        for(int i=0;i<4;i++)bits[i]=kind==0?Float.floatToRawIntBits(normalizedSigned(values[i])):values[i];
        replaceParameters(name,p.withBorder(kind==0?BorderKind.FLOAT:kind==1?BorderKind.SIGNED_INTEGER:BorderKind.UNSIGNED_INTEGER,bits));
    }
    public void parameterfv(int name,int pname,float[] values) {
        GlSamplerParameters p=checked(name,pname);if(p==null)return;
        if(values==null||values.length<components(pname)){errors.accept(INVALID_VALUE);return;}
        if(pname!=BORDER_COLOR){parameterf(name,pname,values[0]);return;}
        int[] bits=new int[4];for(int i=0;i<4;i++)bits[i]=Float.floatToRawIntBits(values[i]);
        replaceParameters(name,p.withBorder(BorderKind.FLOAT,bits));
    }
    public void parameteriv(int n,int p,IntBuffer v){setBuffer(n,p,v,0);}
    public void parameterIiv(int n,int p,IntBuffer v){setBuffer(n,p,v,1);}
    public void parameterIuiv(int n,int p,IntBuffer v){setBuffer(n,p,v,2);}
    private void setBuffer(int n,int p,IntBuffer v,int k) {
        if(checked(n,p)==null)return;
        if(v==null||v.remaining()<components(p)){errors.accept(INVALID_VALUE);return;}
        int[] a=new int[components(p)];for(int i=0;i<a.length;i++)a[i]=v.get(v.position()+i);setInts(n,p,a,k);
    }
    public void parameterfv(int n,int p,FloatBuffer v) {
        if(checked(n,p)==null)return;
        if(v==null||v.remaining()<components(p)){errors.accept(INVALID_VALUE);return;}
        float[] a=new float[components(p)];for(int i=0;i<a.length;i++)a[i]=v.get(v.position()+i);parameterfv(n,p,a);
    }
    public void getParameterfv(int n,int pname,float[] out) {
        GlSamplerParameters p=checked(n,pname);if(p==null)return;
        if(out==null||out.length<components(pname)){errors.accept(INVALID_VALUE);return;}
        for(int i=0;i<components(pname);i++)out[i]=pname==BORDER_COLOR?p.borderFloat(i):(float)p.scalar(pname);
    }
    public void getParameteriv(int n,int p,int[] out){getInts(n,p,out,0);}
    public void getParameterIiv(int n,int p,int[] out){getInts(n,p,out,1);}
    public void getParameterIuiv(int n,int p,int[] out){getInts(n,p,out,2);}
    private void getInts(int n,int pname,int[] out,int kind) {
        GlSamplerParameters p=checked(n,pname);if(p==null)return;
        if(out==null||out.length<components(pname)){errors.accept(INVALID_VALUE);return;}
        for(int i=0;i<components(pname);i++) {
            if(pname==BORDER_COLOR)out[i]=kind==0?denormalizedSigned(p.borderFloat(i)):
                p.borderKind()==BorderKind.FLOAT?(int)p.borderFloat(i):p.borderInteger(i);
            else out[i]=(int)Math.round(p.scalar(pname));
        }
    }
    public void getParameteriv(int n,int p,IntBuffer v){getBuffer(n,p,v,0);}
    public void getParameterIiv(int n,int p,IntBuffer v){getBuffer(n,p,v,1);}
    public void getParameterIuiv(int n,int p,IntBuffer v){getBuffer(n,p,v,2);}
    private void getBuffer(int n,int p,IntBuffer v,int k) {
        if(checked(n,p)==null)return;
        if(v==null||v.isReadOnly()||v.remaining()<components(p)){errors.accept(INVALID_VALUE);return;}
        int[] a=new int[components(p)];getInts(n,p,a,k);for(int i=0;i<a.length;i++)v.put(v.position()+i,a[i]);
    }
    public void getParameterfv(int n,int p,FloatBuffer v) {
        if(checked(n,p)==null)return;
        if(v==null||v.isReadOnly()||v.remaining()<components(p)){errors.accept(INVALID_VALUE);return;}
        float[] a=new float[components(p)];getParameterfv(n,p,a);for(int i=0;i<a.length;i++)v.put(v.position()+i,a[i]);
    }
}
