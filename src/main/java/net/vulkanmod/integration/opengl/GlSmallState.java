package net.vulkanmod.integration.opengl;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.IntConsumer;

/** Context-owned GL small state. Values without a real consumer are explicitly rejected. */
public final class GlSmallState {
    public static final int SAMPLE_COVERAGE=0x80A0, SAMPLE_MASK=0x8E51, MULTISAMPLE=0x809D, PRIMITIVE_RESTART=0x8F9D;
    public static final int FIRST_VERTEX=0x8E4D, LAST_VERTEX=0x8E4E, CLAMP_READ_COLOR=0x891C, FIXED_ONLY=0x891D;
    public static final int SAMPLE_MASK_WORDS=2;
    private final IntConsumer errors;
    private final Runnable onChange;
    private Snapshot cachedSnapshot;
    private SampleState cachedSamples;
    private final float[] blendColor=new float[4];
    private final int[] sampleMask={-1,-1};
    private double depthNear=0,depthFar=1;
    private float sampleCoverage=1;
    private boolean coverageInvert,coverageEnabled,maskEnabled;
    private int provokingVertex=LAST_VERTEX;
    private boolean primitiveRestartEnabled;
    private int primitiveRestartIndex;
    public GlSmallState(IntConsumer errors){this(errors,()->{});}
    public GlSmallState(IntConsumer errors, Runnable onChange) {
        this.errors = Objects.requireNonNull(errors);
        Objects.requireNonNull(onChange);
        this.onChange = () -> {
            cachedSnapshot = null;
            cachedSamples = null;
            onChange.run();
        };
    }
    private boolean error(int code){errors.accept(code);return false;}
    private static float clamp(float value){return Math.max(0,Math.min(1,value));}
    private static double clamp(double value){return Math.max(0,Math.min(1,value));}
    public boolean setBlendColor(float r,float g,float b,float a){
        if(Float.isNaN(r)||Float.isNaN(g)||Float.isNaN(b)||Float.isNaN(a))return error(0x502);
        r=clamp(r);g=clamp(g);b=clamp(b);a=clamp(a);
        if(Float.floatToIntBits(blendColor[0])==Float.floatToIntBits(r)&&Float.floatToIntBits(blendColor[1])==Float.floatToIntBits(g)
                &&Float.floatToIntBits(blendColor[2])==Float.floatToIntBits(b)&&Float.floatToIntBits(blendColor[3])==Float.floatToIntBits(a))return true;
        blendColor[0]=r;blendColor[1]=g;blendColor[2]=b;blendColor[3]=a;onChange.run();return true;
    }
    public float[] blendColor(){return blendColor.clone();}
    public void copyBlendColor(float[] destination) {
        System.arraycopy(blendColor, 0, destination, 0, blendColor.length);
    }
    public boolean setDepthRange(double near,double far){
        if(Double.isNaN(near)||Double.isNaN(far))return error(0x502);
        near=clamp(near);far=clamp(far);
        if(Double.doubleToLongBits(depthNear)==Double.doubleToLongBits(near)&&Double.doubleToLongBits(depthFar)==Double.doubleToLongBits(far))return true;
        depthNear=near;depthFar=far;onChange.run();return true;
    }
    public double[] depthRange(){return new double[]{depthNear,depthFar};}
    public double depthRangeNear(){return depthNear;}public double depthRangeFar(){return depthFar;}
    /** Fixed shader injection currently emits gl_PointSize=1.0. No fake support for other sizes. */
    public boolean setPointSize(float size){
        if(size<=0)return error(0x501);
        if(size!=1)return error(0x502);return true;
    }
    public float pointSize(){return 1;}
    public boolean setSampleCoverage(float value,boolean invert){
        if(Float.isNaN(value))return error(0x502);
        value=clamp(value);
        if(Float.floatToIntBits(sampleCoverage)==Float.floatToIntBits(value)&&coverageInvert==invert)return true;
        sampleCoverage=value;coverageInvert=invert;onChange.run();return true;
    }
    public float sampleCoverageValue(){return sampleCoverage;}public boolean sampleCoverageInvert(){return coverageInvert;}
    public boolean setSampleMask(int word,int mask){
        if(word<0||word>=SAMPLE_MASK_WORDS)return error(0x501);
        if(sampleMask[word]!=mask){sampleMask[word]=mask;onChange.run();}return true;
    }
    public int sampleMask(int word){if(word<0||word>=SAMPLE_MASK_WORDS){error(0x501);return 0;}return sampleMask[word];}
    public boolean sampleCoverageEnabled(){return coverageEnabled;}public boolean sampleMaskEnabled(){return maskEnabled;}
    public boolean setCapability(int cap,boolean enabled){
        switch(cap){
            case SAMPLE_COVERAGE->{if(coverageEnabled==enabled)return true;coverageEnabled=enabled;}
            case SAMPLE_MASK->{if(maskEnabled==enabled)return true;maskEnabled=enabled;}
            case PRIMITIVE_RESTART->{if(primitiveRestartEnabled==enabled)return true;primitiveRestartEnabled=enabled;}
            case MULTISAMPLE->{if(!enabled)return error(0x502);return true;}
            default->{return error(0x500);}
        }
        onChange.run();return true;
    }
    public boolean isEnabled(int cap){return switch(cap){case SAMPLE_COVERAGE->coverageEnabled;case SAMPLE_MASK->maskEnabled;case PRIMITIVE_RESTART->primitiveRestartEnabled;case MULTISAMPLE->true;default->{error(0x500);yield false;}};}
    /** Native draw packing consumes FIRST/LAST explicitly while preserving topology winding. */
    public boolean setProvokingVertex(int mode){
        if(mode!=FIRST_VERTEX&&mode!=LAST_VERTEX)return error(0x500);
        if(provokingVertex!=mode){provokingVertex=mode;onChange.run();}return true;
    }
    public int provokingVertex(){return provokingVertex;}
    /** Raw uint32 sentinel. Native CPU index expansion compares it before baseVertex and never narrows it to the index type. */
    public boolean setPrimitiveRestartIndex(int index){if(primitiveRestartIndex!=index){primitiveRestartIndex=index;onChange.run();}return true;}
    public int primitiveRestartIndex(){return primitiveRestartIndex;}
    public boolean primitiveRestartEnabled(){return primitiveRestartEnabled;}
    public boolean setClampColor(int target,int clamp){
        if(target!=CLAMP_READ_COLOR)return error(0x500);
        if(clamp!=0&&clamp!=1&&clamp!=FIXED_ONLY)return error(0x500);
        if(clamp!=FIXED_ONLY)return error(0x502);return true;
    }
    public int clampReadColor(){return FIXED_ONLY;}
    /** Captures only semantic context values; the error queue and device capabilities are never part of a draw scope. */
    public Snapshot capture(){
        if (cachedSnapshot == null) {
            cachedSnapshot = new Snapshot(blendColor,depthNear,depthFar,sampleCoverage,coverageInvert,coverageEnabled,maskEnabled,
                    sampleMask,provokingVertex,primitiveRestartEnabled,primitiveRestartIndex);
        }
        return cachedSnapshot;
    }
    /** Restore through VRenderSystem.restoreSmallState when a renderer can be recording, so dynamic state is replayed. */
    public void restore(Snapshot saved){
        Objects.requireNonNull(saved,"snapshot");
        // Even a same-value scope restore must invalidate the prepared draw version.
        if (saved == cachedSnapshot) {
            onChange.run();
            cachedSnapshot = saved;
            return;
        }
        System.arraycopy(saved.blendColor,0,blendColor,0,4);
        depthNear=saved.depthNear;depthFar=saved.depthFar;sampleCoverage=saved.sampleCoverage;
        coverageInvert=saved.coverageInvert;coverageEnabled=saved.coverageEnabled;maskEnabled=saved.maskEnabled;
        System.arraycopy(saved.sampleMask,0,sampleMask,0,SAMPLE_MASK_WORDS);
        provokingVertex=saved.provokingVertex;primitiveRestartEnabled=saved.primitiveRestartEnabled;
        primitiveRestartIndex=saved.primitiveRestartIndex;
        onChange.run();
        cachedSnapshot = saved;
    }
    /** Opaque immutable capture; construction is restricted to a real context state. */
    public static final class Snapshot {
        private final float[] blendColor;
        private final double depthNear,depthFar;
        private final float sampleCoverage;
        private final boolean coverageInvert,coverageEnabled,maskEnabled,primitiveRestartEnabled;
        private final int[] sampleMask;
        private final int provokingVertex,primitiveRestartIndex;
        private Snapshot(float[] blendColor,double depthNear,double depthFar,float sampleCoverage,boolean coverageInvert,
                boolean coverageEnabled,boolean maskEnabled,int[] sampleMask,int provokingVertex,boolean restartEnabled,int restartIndex){
            this.blendColor=blendColor.clone();this.depthNear=depthNear;this.depthFar=depthFar;this.sampleCoverage=sampleCoverage;
            this.coverageInvert=coverageInvert;this.coverageEnabled=coverageEnabled;this.maskEnabled=maskEnabled;
            this.sampleMask=sampleMask.clone();this.provokingVertex=provokingVertex;
            this.primitiveRestartEnabled=restartEnabled;this.primitiveRestartIndex=restartIndex;
        }
        public float[] blendColor(){return blendColor.clone();}
        public double[] depthRange(){return new double[]{depthNear,depthFar};}
        public double depthRangeNear(){return depthNear;}public double depthRangeFar(){return depthFar;}
        public float sampleCoverageValue(){return sampleCoverage;}public boolean sampleCoverageInvert(){return coverageInvert;}
        public boolean sampleCoverageEnabled(){return coverageEnabled;}public boolean sampleMaskEnabled(){return maskEnabled;}
        public int[] sampleMasks(){return sampleMask.clone();}
        public int provokingVertex(){return provokingVertex;}
        public boolean primitiveRestartEnabled(){return primitiveRestartEnabled;}public int primitiveRestartIndex(){return primitiveRestartIndex;}
        @Override public boolean equals(Object other){
            if(this==other)return true;
            if(!(other instanceof Snapshot saved))return false;
            return Arrays.equals(blendColor,saved.blendColor)&&Double.doubleToLongBits(depthNear)==Double.doubleToLongBits(saved.depthNear)
                &&Double.doubleToLongBits(depthFar)==Double.doubleToLongBits(saved.depthFar)
                &&Float.floatToIntBits(sampleCoverage)==Float.floatToIntBits(saved.sampleCoverage)
                &&coverageInvert==saved.coverageInvert&&coverageEnabled==saved.coverageEnabled&&maskEnabled==saved.maskEnabled
                &&Arrays.equals(sampleMask,saved.sampleMask)&&provokingVertex==saved.provokingVertex
                &&primitiveRestartEnabled==saved.primitiveRestartEnabled&&primitiveRestartIndex==saved.primitiveRestartIndex;
        }
        @Override public int hashCode(){
            int result=Objects.hash(depthNear,depthFar,sampleCoverage,coverageInvert,coverageEnabled,maskEnabled,
                provokingVertex,primitiveRestartEnabled,primitiveRestartIndex);
            result=31*result+Arrays.hashCode(blendColor);return 31*result+Arrays.hashCode(sampleMask);
        }
    }
    /** Implementation-chosen fixed low-bit coverage pattern, intersected with actual framebuffer sample count. */
    public SampleState sampleState(int samples){
        if (cachedSamples != null && cachedSamples.samples == samples) return cachedSamples;
        if(samples<=0||samples>64||Integer.bitCount(samples)!=1)throw new IllegalArgumentException("Invalid sample count");
        int covered=coverageEnabled?(int)Math.floor(sampleCoverage*samples+0.5):samples;
        long full=samples==64?-1L:(1L<<samples)-1;
        long coverage=covered==64?-1L:(1L<<covered)-1;
        if(coverageEnabled&&coverageInvert)coverage=~coverage;
        if(maskEnabled)coverage&=Integer.toUnsignedLong(sampleMask[0])|((long)sampleMask[1]<<32);
        coverage&=full;
        return cachedSamples = new SampleState(samples,new int[]{(int)coverage,(int)(coverage>>>32)});
    }
    public record SampleState(int samples,int[] words){
        public SampleState{words=words.clone();}
        @Override public int[] words(){return words.clone();}
        @Override public boolean equals(Object other){return other instanceof SampleState state&&samples==state.samples&&Arrays.equals(words,state.words);}
        @Override public int hashCode(){return 31*samples+Arrays.hashCode(words);}
    }
}
