package test.glredirect;

import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.framebuffer.RenderPass;
import net.vulkanmod.vulkan.shader.PipelineState;
import net.vulkanmod.integration.opengl.GlSmallState;
import java.util.*;

/** Executes the real production PipelineState cache-key path, with physical environment stubs only. */
public final class SmallPipelineStateRegressionTest {
    private static int assertions;
    private static void check(boolean condition){assertions++;if(!condition)throw new AssertionError("pipeline sample key "+assertions);}
    private static void different(PipelineState a,PipelineState b){check(a!=b);check(!a.equals(b));check(!b.equals(a));}
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        var compat=VRenderSystem.getCompatState();
        compat.reset();
        var small=compat.smallState();
        var pass=new RenderPass(4);
        small.setCapability(GlSmallState.SAMPLE_MASK,true);
        small.setSampleMask(0,1);
        PipelineState a=PipelineState.getCurrentPipelineState(pass);
        check(a==PipelineState.getCurrentPipelineState(pass));
        small.setSampleMask(0,2);
        PipelineState b=PipelineState.getCurrentPipelineState(pass);
        different(a,b);
        small.setSampleMask(0,1);
        PipelineState sameA=PipelineState.getCurrentPipelineState(pass);
        check(a == sameA);
        Map<PipelineState,String> pipelines=new HashMap<>();pipelines.put(a,"mask1");pipelines.put(b,"mask2");
        check(pipelines.size()==2&&pipelines.get(sameA).equals("mask1"));
        small.setCapability(GlSmallState.SAMPLE_MASK,false);
        small.setCapability(GlSmallState.SAMPLE_COVERAGE,true);
        small.setSampleCoverage(.5f,false);
        var covered=PipelineState.getCurrentPipelineState(pass);
        small.setSampleCoverage(.25f,false);
        var quarter=PipelineState.getCurrentPipelineState(pass);
        different(covered,quarter);
        small.setSampleCoverage(.5f,true);
        var inverted=PipelineState.getCurrentPipelineState(pass);
        different(covered,inverted);
        small.setSampleCoverage(.5f,false);
        check(covered.equals(PipelineState.getCurrentPipelineState(pass)));
        small.setCapability(GlSmallState.SAMPLE_COVERAGE,false);
        var full=PipelineState.getCurrentPipelineState(pass);
        different(covered,full);
        // Dynamic values must be re-recorded, not baked into or stale-cached in the static pipeline key.
        small.setBlendColor(.2f,.3f,.4f,.5f);small.setDepthRange(.75,.25);
        check(full==PipelineState.getCurrentPipelineState(pass));
        compat.setPolygonMode(0x1B01);
        var line=PipelineState.getCurrentPipelineState(pass);different(full,line);
        compat.setPolygonMode(0x1B02);
        check(full.equals(PipelineState.getCurrentPipelineState(pass)));
        var pass64=new RenderPass(64);
        small.setCapability(GlSmallState.SAMPLE_MASK,true);small.setSampleMask(0,0x80000000);small.setSampleMask(1,1);
        var high1=PipelineState.getCurrentPipelineState(pass64);
        small.setSampleMask(1,2);var high2=PipelineState.getCurrentPipelineState(pass64);different(high1,high2);
        small.setSampleMask(1,1);check(high1.equals(PipelineState.getCurrentPipelineState(pass64)));
        check(high1.hashCode()==PipelineState.getCurrentPipelineState(pass64).hashCode());
        check(compat.maxSampleMaskWords()==2);
        var otherPass = new RenderPass(64);
        different(high1, PipelineState.getCurrentPipelineState(otherPass));
        check(high1 == PipelineState.getCurrentPipelineState(pass64));
        compat.setStencilMaskSeparate(0x0405, 0x33);
        different(high1, PipelineState.getCurrentPipelineState(pass64));
        compat.setStencilMaskSeparate(0x0405, ~0);
        check(high1 == PipelineState.getCurrentPipelineState(pass64));
        compat.setIndexedColorMask(0, false, true, true, true);
        different(high1, PipelineState.getCurrentPipelineState(pass64));
        compat.setIndexedColorMask(0, true, true, true, true);
        check(high1 == PipelineState.getCurrentPipelineState(pass64));
        // The override array belongs to the shader pack and can be modified in place.
        try {
            PipelineState.perAttachmentBlendStates = new int[] { 17 };
            var override = PipelineState.getCurrentPipelineState(pass64);
            int hash = override.hashCode();
            PipelineState.perAttachmentBlendStates[0] = 42;
            different(override, PipelineState.getCurrentPipelineState(pass64));
            PipelineState.perAttachmentBlendStates[0] = 17;
            check(override == PipelineState.getCurrentPipelineState(pass64) && hash == override.hashCode());
        } finally {
            PipelineState.perAttachmentBlendStates = null;
        }
        System.out.println("PASS real PipelineState small sample masks/coverage/cache/hash assertions="+assertions);
    }
}
