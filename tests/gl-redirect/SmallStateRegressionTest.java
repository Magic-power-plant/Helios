package test.glredirect;

import net.vulkanmod.integration.opengl.GlSmallState;
import net.vulkanmod.integration.opengl.GlSmallStateDescription;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import java.util.*;
import static org.lwjgl.vulkan.VK10.*;

/** Real semantics and actual dynamic recording/struct production helpers; no device is initialized. */
public final class SmallStateRegressionTest {
    private static int assertions;
    private static void check(boolean value){assertions++;if(!value)throw new AssertionError("small state assertion "+assertions);}
    private static void same(float a,float b){check(Float.floatToRawIntBits(a)==Float.floatToRawIntBits(b));}
    private static List<Integer> errors=new ArrayList<>();
    private static void error(int expected){check(errors.size()==1&&errors.get(0)==expected);errors.clear();}
    private static int bitCount(GlSmallState.SampleState state){return Integer.bitCount(state.words()[0])+Integer.bitCount(state.words()[1]);}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var state=new GlSmallState(errors::add);
        check(Arrays.equals(state.blendColor(),new float[4]));
        check(Arrays.equals(state.depthRange(),new double[]{0,1}));
        check(state.pointSize()==1&&state.provokingVertex()==GlSmallState.LAST_VERTEX&&state.primitiveRestartIndex()==0&&state.clampReadColor()==GlSmallState.FIXED_ONLY);
        check(!state.sampleCoverageEnabled()&&!state.sampleMaskEnabled()&&state.sampleCoverageValue()==1&&!state.sampleCoverageInvert());
        check(state.sampleMask(0)==-1&&state.sampleMask(1)==-1&&GlSmallState.SAMPLE_MASK_WORDS==2);
        check(state.setBlendColor(-5,0.25f,9,Float.POSITIVE_INFINITY));
        check(Arrays.equals(state.blendColor(),new float[]{0,.25f,1,1}));
        float[] escaped=state.blendColor();escaped[0]=99;check(state.blendColor()[0]==0);
        check(!state.setBlendColor(Float.NaN,0,0,0));error(0x502);check(state.blendColor()[1]==.25f);
        check(state.setDepthRange(2,-5));check(state.depthRangeNear()==1&&state.depthRangeFar()==0);
        double[] depth=state.depthRange();depth[0]=55;check(state.depthRangeNear()==1);
        check(!state.setDepthRange(Double.NaN,0));error(0x502);check(state.depthRangeNear()==1&&state.depthRangeFar()==0);
        check(state.setDepthRange(Double.NEGATIVE_INFINITY,Double.POSITIVE_INFINITY));check(state.depthRangeNear()==0&&state.depthRangeFar()==1);
        check(!state.setPointSize(0));error(0x501);
        check(!state.setPointSize(-2));error(0x501);
        check(!state.setPointSize(2));error(0x502);check(state.pointSize()==1);
        check(state.setPointSize(1));
        check(state.setProvokingVertex(GlSmallState.FIRST_VERTEX));check(state.provokingVertex()==GlSmallState.FIRST_VERTEX);
        check(!state.setProvokingVertex(55));error(0x500);check(state.provokingVertex()==GlSmallState.FIRST_VERTEX);
        check(state.setProvokingVertex(GlSmallState.LAST_VERTEX));
        check(state.setPrimitiveRestartIndex(-1));check(state.primitiveRestartIndex()==-1);
        check(state.setPrimitiveRestartIndex(0));check(state.primitiveRestartIndex()==0);
        check(!state.setClampColor(0,GlSmallState.FIXED_ONLY));error(0x500);
        check(!state.setClampColor(GlSmallState.CLAMP_READ_COLOR,55));error(0x500);
        check(!state.setClampColor(GlSmallState.CLAMP_READ_COLOR,1));error(0x502);
        check(!state.setClampColor(GlSmallState.CLAMP_READ_COLOR,0));error(0x502);
        check(state.setClampColor(GlSmallState.CLAMP_READ_COLOR,GlSmallState.FIXED_ONLY));check(state.clampReadColor()==GlSmallState.FIXED_ONLY);
        check(!state.setCapability(GlSmallState.MULTISAMPLE,false));error(0x502);check(state.isEnabled(GlSmallState.MULTISAMPLE));
        check(!state.setCapability(0,true));error(0x500);
        check(!state.isEnabled(0));error(0x500);
        check(!state.setSampleMask(-1,0));error(0x501);
        check(!state.setSampleMask(2,0));error(0x501);
        check(state.sampleMask(0)==-1&&state.sampleMask(1)==-1);
        check(state.sampleMask(2)==0);error(0x501);
        for(int samples:new int[]{1,2,4,8,16,32,64}){
            for(float coverage:new float[]{0,0.5f,1})for(boolean invert:new boolean[]{false,true}){
                check(state.setCapability(GlSmallState.SAMPLE_COVERAGE,true));
                check(state.setCapability(GlSmallState.SAMPLE_MASK,false));
                check(state.setSampleCoverage(coverage,invert));
                var snapshot=state.sampleState(samples);
                int selected=(int)Math.floor(coverage*samples+0.5);
                check(bitCount(snapshot)==(invert?samples-selected:selected));
                check(snapshot.samples()==samples);
                try(MemoryStack stack=MemoryStack.stackPush()){
                    var info=GlSmallStateDescription.multisampling(VkPipelineMultisampleStateCreateInfo.calloc(stack),snapshot,stack);
                    check(info.sType()==VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO);
                    check(info.rasterizationSamples()==samples&&!info.sampleShadingEnable());
                    check(info.pSampleMask((samples+31)/32).remaining()==(samples+31)/32);
                    check(info.pSampleMask((samples+31)/32).get(0)==snapshot.words()[0]);
                    if(samples==64)check(info.pSampleMask((samples+31)/32).get(1)==snapshot.words()[1]);
                }
                var duplicate=state.sampleState(samples);check(snapshot.equals(duplicate)&&snapshot.hashCode()==duplicate.hashCode());
                int[] changed=snapshot.words();changed[0]=0x12345678;check(!Arrays.equals(snapshot.words(),changed));
            }
        }
        state.setCapability(GlSmallState.SAMPLE_COVERAGE,false);
        state.setCapability(GlSmallState.SAMPLE_MASK,true);
        check(state.setSampleMask(0,0x80000001));check(state.setSampleMask(1,0x80000002));
        check(Arrays.equals(state.sampleState(64).words(),new int[]{0x80000001,0x80000002}));
        check(Arrays.equals(state.sampleState(32).words(),new int[]{0x80000001,0}));
        state.setCapability(GlSmallState.SAMPLE_COVERAGE,true);state.setSampleCoverage(.5f,false);
        check(Arrays.equals(state.sampleState(64).words(),new int[]{0x80000001,0}));
        state.setSampleCoverage(.5f,true);check(Arrays.equals(state.sampleState(64).words(),new int[]{0,0x80000002}));
        var before=state.sampleState(64);check(!state.setSampleCoverage(Float.NaN,false));error(0x502);check(before.equals(state.sampleState(64)));
        state.setSampleCoverage(-3,false);check(state.sampleCoverageValue()==0);
        state.setSampleCoverage(3,true);check(state.sampleCoverageValue()==1&&state.sampleCoverageInvert());
        var isolated=new GlSmallState(errors::add);check(Arrays.equals(isolated.blendColor(),new float[4])&&isolated.sampleMask(0)==-1);
        state.setBlendColor(.2f,.4f,.6f,.8f);state.setDepthRange(.75,.25);
        List<String> calls=new ArrayList<>();
        float[] scratch = new float[4];
        var sink=new GlSmallStateDescription.DynamicCommands(){
            public float[] blendScratch(){return scratch;}
            public void blendConstants(float[] values){calls.add("blend");check(values==scratch);check(Arrays.equals(values,new float[]{.2f,.4f,.6f,.8f}));values[0]=9;}
            public void lineWidth(float width){calls.add("lineWidth");same(width,1);}
            public void viewport(VkViewport.Buffer viewport){calls.add("viewport");
                check(viewport.remaining()==1);same(viewport.x(),4);same(viewport.y(),38);same(viewport.width(),16);same(viewport.height(),-32);
                same(viewport.minDepth(),.75f);same(viewport.maxDepth(),.25f);
            }
        };
        GlSmallStateDescription.recordDynamic(state,true,4,38,16,-32,sink);
        check(calls.equals(List.of("blend","lineWidth","viewport")));same(state.blendColor()[0],.2f);
        calls.clear();GlSmallStateDescription.recordDynamic(state,false,0,0,0,0,sink);check(calls.equals(List.of("blend","lineWidth")));
        GlSmallStateDescription.recordDynamic(state,false,0,0,0,0,2.5f,new GlSmallStateDescription.DynamicCommands(){
            public void blendConstants(float[] values){}
            public void lineWidth(float width){same(width,2.5f);}
            public void viewport(VkViewport.Buffer viewport){throw new AssertionError("Unknown viewport must not be recorded");}
        });
        for(boolean line:new boolean[]{false,true}){
            int[] dynamic=GlSmallStateDescription.dynamicStates(line);
            check(Arrays.stream(dynamic).anyMatch(s->s==VK_DYNAMIC_STATE_BLEND_CONSTANTS));
            check(Arrays.stream(dynamic).anyMatch(s->s==VK_DYNAMIC_STATE_VIEWPORT));
            check(Arrays.stream(dynamic).anyMatch(s->s==VK_DYNAMIC_STATE_LINE_WIDTH)==line);
        }
        check(GlSmallStateDescription.validPolygon(0x0408,0x1B02,false));
        check(!GlSmallStateDescription.validPolygon(0x0404,0x1B02,true));
        check(!GlSmallStateDescription.validPolygon(0x0408,0x1B01,false));
        check(GlSmallStateDescription.validPolygon(0x0408,0x1B01,true));
        check(GlSmallStateDescription.validPolygon(0x0408,0x1B00,true));
        check(GlSmallStateDescription.polygonError(0x0404,0x1B02,true)==0x500);
        check(GlSmallStateDescription.polygonError(0x0408,0,true)==0x500);
        check(GlSmallStateDescription.polygonError(0x0408,0x1B01,false)==0x502);
        try(MemoryStack stack=MemoryStack.stackPush()) {
            for(int mode:new int[]{VK_POLYGON_MODE_FILL,VK_POLYGON_MODE_LINE,VK_POLYGON_MODE_POINT}) {
                var raster=GlSmallStateDescription.rasterization(VkPipelineRasterizationStateCreateInfo.calloc(stack),mode);
                check(raster.polygonMode()==mode);
            }
        }
        check(errors.isEmpty());
        System.out.println("PASS small state semantics/dynamic recording/sample descriptors assertions="+assertions);
    }
}
