package test.glredirect;

import net.vulkanmod.integration.opengl.FrameSyncProbe;
import net.vulkanmod.integration.opengl.GlCompatState;
import net.vulkanmod.integration.opengl.GlFrameSync;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.device.DeviceManager;
import java.util.List;

/** Runs REAL GlFrameSync. Stubs only record external device/renderer boundary calls. */
public final class FrameSyncRegressionTest {
    private static int assertions,callbacks;
    private static void check(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
    private static void events(String... expected){check(FrameSyncProbe.events.equals(List.of(expected)),"ordered calls expected="+List.of(expected)+" actual="+FrameSyncProbe.events);}
    private static void reset(){
        FrameSyncProbe.reset();callbacks=0;
        DeviceManager.vkDevice=new Object();DeviceManager.graphicsQueue=new Object();
        Renderer.instance=null;Renderer.recording=false;Renderer.physicalScissor=new Renderer.Scissor(9,10,11,12);
        VRenderSystem.state=new GlCompatState();
        net.vulkanmod.gl.VkGlFramebuffer.resetObjects();
    }
    private static String callback(){callbacks++;FrameSyncProbe.event("callback");return "completed";}
    private static RuntimeException failure(String point){
        RuntimeException fault=new IllegalStateException("injected "+point);FrameSyncProbe.failAt=point;FrameSyncProbe.failure=fault;return fault;
    }
    private static void throwsSame(RuntimeException expected,Runnable action){
        try{action.run();throw new AssertionError("missing failure "+expected);}
        catch(RuntimeException actual){check(actual==expected,"original external failure preserved");}
    }
    private static void throwsState(Runnable action,String diagnostic){
        try{action.run();throw new AssertionError("missing state failure");}
        catch(IllegalStateException expected){check(expected.getMessage().contains(diagnostic),"state diagnostic: "+expected.getMessage());}
    }
    private static void restored(Renderer renderer,net.vulkanmod.vulkan.shader.Pipeline pipeline,Renderer.Scissor scissor,
                                 int draw,boolean scissorEnabled,boolean cullEnabled){
        restored(renderer,pipeline,scissor,draw,12,scissorEnabled,cullEnabled);
    }
    private static void restored(Renderer renderer,net.vulkanmod.vulkan.shader.Pipeline pipeline,Renderer.Scissor scissor,
                                 int draw,int read,boolean scissorEnabled,boolean cullEnabled){
        var state=VRenderSystem.state;
        check(state.draw==draw&&state.read==read,"framebuffer states restored");
        check(state.vx==1&&state.vy==2&&state.vw==300&&state.vh==400,"viewport restored");
        check(state.sx==5&&state.sy==6&&state.sw==70&&state.sh==80,"scissor rectangle restored");
        check(state.scissor==scissorEnabled&&state.cull==cullEnabled,"capabilities restored");
        check(renderer.restoredPipeline==pipeline,"original pipeline object restored");
        check(Renderer.physicalScissor==scissor,"original physical scissor object restored");
    }
    private static void perturb(){
        var s=VRenderSystem.state;s.read=90;s.draw=91;s.vx=92;s.vy=93;s.vw=94;s.vh=95;
        s.sx=96;s.sy=97;s.sw=98;s.sh=99;s.scissor=!s.scissor;s.cull=!s.cull;
        Renderer.physicalScissor=new Renderer.Scissor(1,1,1,1);
        Renderer.instance.pipeline=new net.vulkanmod.vulkan.shader.Pipeline();
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args){
        reset();
        check(GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback).equals("completed"),"pre-renderer callback result");
        check(callbacks==1,"pre-renderer callback exactly once");
        events("upload.submit","fences.wait","device.idle","callback");
        reset();GlFrameSync.finish();events("upload.submit","fences.wait","device.idle");check(callbacks==0,"finish only completion");
        for(boolean deviceMissing:new boolean[]{true,false}){
            reset();if(deviceMissing)DeviceManager.vkDevice=null;else DeviceManager.graphicsQueue=null;
            throwsState(()->GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback),"initialized Vulkan device and graphics queue");
            events();check(callbacks==0,"uninitialized pre-renderer does not run callback");
        }
        for(String point:new String[]{"upload.submit","fences.wait","device.idle"}){
            reset();RuntimeException fault=failure(point);
            throwsSame(fault,()->GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback));
            check(callbacks==0,"pre-renderer external failure no callback "+point);
            if(point.equals("upload.submit"))events("upload.submit");
            else if(point.equals("fences.wait"))events("upload.submit","fences.wait");
            else events("upload.submit","fences.wait","device.idle");
        }
        reset();FrameSyncProbe.idleResult=-4;
        throwsState(()->GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback),"Pre-renderer GL completion device wait failed: -4");
        events("upload.submit","fences.wait","device.idle");check(callbacks==0,"device failure result no pre-renderer callback");
        reset();RuntimeException callbackFault=failure("callback");
        throwsSame(callbackFault,()->GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback));
        events("upload.submit","fences.wait","device.idle","callback");check(callbacks==1,"callback exceptions propagate once");

        reset();Renderer.instance=new Renderer();
        check(GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback).equals("completed"),"nonrecording result");
        events("renderer.uploads","device.idle","callback");check(callbacks==1,"nonrecording exactly once");
        for(String point:new String[]{"renderer.uploads","device.idle"}){
            reset();Renderer.instance=new Renderer();RuntimeException fault=failure(point);
            throwsSame(fault,()->GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback));
            check(callbacks==0,"nonrecording failure does not callback");
            if(point.equals("renderer.uploads"))events("renderer.uploads");else events("renderer.uploads","device.idle");
        }
        reset();Renderer.instance=new Renderer();FrameSyncProbe.idleResult=-4;
        throwsState(()->GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback),"GL completion device wait failed: -4");
        events("renderer.uploads","device.idle");check(callbacks==0,"nonrecording VkResult failure no callback");

        for(boolean enabled:new boolean[]{true,false})for(boolean defaultFramebuffer:new boolean[]{true,false}) {
            reset();Renderer.instance=new Renderer();Renderer.recording=true;
            var renderer=Renderer.instance;var savedPipeline=renderer.pipeline;var savedScissor=Renderer.physicalScissor;
            VRenderSystem.state.scissor=enabled;VRenderSystem.state.cull=enabled;
            VRenderSystem.state.draw=defaultFramebuffer?0:34;
            String value=GlFrameSync.submitAndWait(()->{String result=callback();perturb();return result;});
            check(value.equals("completed")&&callbacks==1,"recording callback result and count");
            restored(renderer,savedPipeline,savedScissor,defaultFramebuffer?0:34,enabled,enabled);
            events("renderer.flush","callback",defaultFramebuffer?"main.rebind":"draw.fbo:34","read.fbo:12",
                    "viewport:1,2,300,400","scissor.box:5,6,70,80",enabled?"scissor.on":"scissor.off","physical.scissor",enabled?"cull.on":"cull.off","pipeline.restore");
        }
        reset();Renderer.instance=new Renderer();Renderer.recording=true;
        var renderer=Renderer.instance;var savedPipeline=renderer.pipeline;var savedScissor=Renderer.physicalScissor;
        RuntimeException callbackException=new IllegalArgumentException("callback fault");
        throwsSame(callbackException,()->GlFrameSync.submitAndWait(()->{callback();perturb();throw callbackException;}));
        restored(renderer,savedPipeline,savedScissor,34,true,true);
        events("renderer.flush","callback","draw.fbo:34","read.fbo:12","viewport:1,2,300,400","scissor.box:5,6,70,80","scissor.on","physical.scissor","cull.on","pipeline.restore");
        reset();Renderer.instance=new Renderer();Renderer.recording=true;RuntimeException flushFault=failure("renderer.flush");
        throwsSame(flushFault,()->GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback));events("renderer.flush");check(callbacks==0,"failed flush cannot claim completion");
        reset();Renderer.instance=new Renderer();Renderer.recording=true;Renderer.physicalScissor=null;
        GlFrameSync.submitAndWait(FrameSyncRegressionTest::callback);
        events("renderer.flush","callback","draw.fbo:34","read.fbo:12","viewport:1,2,300,400","scissor.box:5,6,70,80","scissor.on","cull.on","pipeline.restore");
        reset();Renderer.instance=new Renderer();Renderer.recording=true;
        GlFrameSync.submitAndWait(()->{callback();Renderer.recording=false;return null;});
        events("renderer.flush","callback");check(callbacks==1,"stopped recording skips unsafe resume");
        for(int deletion:new int[]{1,2,3})for(boolean throwAfterDelete:new boolean[]{false,true}) {
            reset();Renderer.instance=new Renderer();Renderer.recording=true;
            var deletingRenderer=Renderer.instance;
            var deletingPipeline=deletingRenderer.pipeline;var deletingScissor=Renderer.physicalScissor;
            final boolean deleteDraw=(deletion&1)!=0,deleteRead=(deletion&2)!=0;
            RuntimeException deletionFailure=new IllegalArgumentException("callback after object deletion");
            java.util.function.Supplier<String> deletingCallback=()->{
                callback();perturb();
                if(deleteDraw)net.vulkanmod.gl.VkGlFramebuffer.deleteFramebuffer(34);
                if(deleteRead)net.vulkanmod.gl.VkGlFramebuffer.deleteFramebuffer(12);
                if(throwAfterDelete)throw deletionFailure;
                return "deleted";
            };
            if(throwAfterDelete)throwsSame(deletionFailure,()->GlFrameSync.submitAndWait(deletingCallback));
            else check(GlFrameSync.submitAndWait(deletingCallback).equals("deleted"),"deletion callback result retained");
            restored(deletingRenderer,deletingPipeline,deletingScissor,deleteDraw?0:34,deleteRead?0:12,true,true);
            check(callbacks==1,"deletion callback executed once");
            var expected=new java.util.ArrayList<String>();expected.add("renderer.flush");expected.add("callback");
            if(deleteDraw)expected.add("fbo.delete:34");if(deleteRead)expected.add("fbo.delete:12");
            expected.add(deleteDraw?"main.rebind":"draw.fbo:34");expected.add(deleteRead?"read.fbo:0":"read.fbo:12");
            expected.addAll(List.of("viewport:1,2,300,400","scissor.box:5,6,70,80","scissor.on","physical.scissor","cull.on","pipeline.restore"));
            events(expected.toArray(String[]::new));
            check((net.vulkanmod.gl.VkGlFramebuffer.getFramebuffer(34)==null)==deleteDraw&&
                    (net.vulkanmod.gl.VkGlFramebuffer.getFramebuffer(12)==null)==deleteRead,"finally never resurrects deleted FBO name");
        }
        reset();Renderer.instance=new Renderer();Renderer.recording=true;VRenderSystem.state.read=34;
        var sharedRenderer=Renderer.instance;var sharedPipeline=sharedRenderer.pipeline;var sharedScissor=Renderer.physicalScissor;
        GlFrameSync.submitAndWait(()->{callback();net.vulkanmod.gl.VkGlFramebuffer.deleteFramebuffer(34);return null;});
        restored(sharedRenderer,sharedPipeline,sharedScissor,0,0,true,true);
        events("renderer.flush","callback","fbo.delete:34","main.rebind","read.fbo:0","viewport:1,2,300,400",
                "scissor.box:5,6,70,80","scissor.on","physical.scissor","cull.on","pipeline.restore");
        System.out.println("PASS real frame completion ordering and restoration assertions="+assertions);
    }
}
