package net.vulkanmod.integration.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.RenderType;
import net.vulkanmod.dev.RenderStateValidation;
import net.vulkanmod.vulkan.VRenderSystem;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.Map;

/** Executes production scopes, snapshots and batch state; FakeSource supplies builder mechanics only. */
public final class GuiRenderRegressionTest {
    private static int passed;
    private static final RenderType ITEM=new RenderType("item"), OTHER=new RenderType("other"), ENTITY=new RenderType("entity");

    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        run("A pending survives B empty full flush", GuiRenderRegressionTest::sourceIsolation);
        run("typed flush consumes only its own RenderType", GuiRenderRegressionTest::typedOwnership);
        run("nested S-P item scopes finish at S", GuiRenderRegressionTest::nestedItems);
        run("entity captures lighting at buffer acquisition and has no ghost pending", GuiRenderRegressionTest::entityInternalFlush);
        run("full flush getBuffer lookup preserves entity prepared state", GuiRenderRegressionTest::fullInternalBufferLookup);
        run("flush callback can append different state to pending fixed batch", GuiRenderRegressionTest::appendDuringFlush);
        run("internal lookup marker suppresses exactly one query", GuiRenderRegressionTest::lookupMarkerOnce);
        run("entity deferred batch is source-owned", GuiRenderRegressionTest::entitySourceIsolation);
        run("renderer exception restores scope and discards unfinished geometry", GuiRenderRegressionTest::scopeFailure);
        run("entity renderer exception restores lighting and clears pending", GuiRenderRegressionTest::entityScopeFailure);
        run("flush exception restores state and clears counters", GuiRenderRegressionTest::flushFailure);
        run("full-full reentry retains outer token ownership", GuiRenderRegressionTest::fullReentry);
        run("typed-typed reentry retains outer token ownership", GuiRenderRegressionTest::typedReentry);
        run("scoped flush reuse isolates failures and escaped tokens", GuiRenderRegressionTest::scopedReuse);
        run("empty renderer does not create pending", GuiRenderRegressionTest::emptyRenderer);
        run("color setter synchronizes array and mapped buffer", GuiRenderRegressionTest::colorSynchronization);
        run("flush preserves state changed after pending was recorded", GuiRenderRegressionTest::flushCallerState);
        run("finished builder can be reused without resurrecting pending", GuiRenderRegressionTest::builderReuse);
        run("real snapshot round-trips every owned state field", GuiRenderRegressionTest::snapshotRoundTrip);
        run("ordinary typed and full flush preserve renderer state changes", GuiRenderRegressionTest::ordinaryFlushStateChanges);
        System.out.println("PASS "+passed+" GUI render production behavior regressions; boundaryChecks="
                +RenderStateValidation.boundaryChecks+", traceEvents="+RenderStateValidation.traces);
    }

    private static void run(String name,Runnable body) {
        clean(); initial().restore();
        body.run(); clean(); passed++;
        System.out.println("PASS "+name);
    }

    private static RenderStateSnapshot initial() {
        return RenderStateSnapshot.capture(RenderStateSnapshot.State.builder()
                .blendEnabled(false).blendFuncSeparate(1,2,3,4).blendEquation(5,6)
                .depthTestEnabled(false).depthWriteMask(false).depthCompareFunction(7)
                .cullEnabled(true).cullFace(8).frontFace(9).polygonMode(10)
                .polygonOffsetEnabled(true).polygonOffset(1.25f,2.5f)
                .colorMask(true,false,true,false).logicOpEnabled(true).logicOpFunction(11)
                .scissor(true,12,13,140,150).viewport(16,17,180,190)
                .shaderColor(.2f,.3f,.4f,.5f).shaderTexture(0,21).shaderTexture(1,22)
                .lightDirections(new RenderStateSnapshot.LightDirection(1,2,3),new RenderStateSnapshot.LightDirection(4,5,6))
                .guiRenderPass(false).topology(23).build());
    }

    private static void sourceIsolation() {
        FakeSource a=new FakeSource(),b=new FakeSource();
        var caller=now();
        var prepared=emitItem(a,ITEM,false);
        equal(caller,now(),"boundary caller");
        equal(1,a.batches.pendingBatchCount(),"A owns pending");
        b.flushFull(()->equal(caller,now(),"B must not apply A state"));
        equal(1,a.batches.pendingBatchCount(),"empty B must not remove A pending");
        a.flushType(ITEM,()->equal(prepared,now(),"A draw state"));
        equal(caller,now(),"A flush restores caller");
    }

    private static void typedOwnership() {
        FakeSource source=new FakeSource();
        var item=emitItem(source,ITEM,false);
        var other=emitItem(source,OTHER,true);
        equal(2,source.batches.pendingBatchCount(),"two typed batches");
        source.flushType(ITEM,()->equal(item,now(),"first typed draw"));
        equal(1,source.batches.pendingBatchCount(),"other pending remains");
        source.flushType(ITEM,()->check(!VRenderSystem.isGuiRenderPass(),"empty same-type flush must not apply other type"));
        equal(1,source.batches.pendingBatchCount(),"empty type did not consume other");
        source.flushType(OTHER,()->equal(other,now(),"second typed draw"));
    }

    private static void nestedItems() {
        FakeSource source=new FakeSource();
        var s=now(); RenderStateSnapshot.State p;
        try(var outer=GuiItemRenderState.begin(false)) {
            p=now();
            try(var inner=GuiItemRenderState.begin(false)) { source.buffer(ITEM).vertex(); }
            equal(p,now(),"inner returns to outer P");
        }
        equal(s,now(),"outer returns to original S");
        source.flushFull(()->equal(p,now(),"pending draws with P"));
        equal(s,now(),"final flush returns to S, never inner caller P");
    }

    private static void entityInternalFlush() {
        FakeSource source=new FakeSource(); var s=now();
        try(var entity=GuiEntityRenderState.begin()) {
            RenderSystem.setShaderLights(new Vector3f(7,8,9),new Vector3f(10,11,12));
            var lighting=now();
            source.buffer(ENTITY).vertex();
            // Simulate a change between emission and the actual flush to prove capture was at getBuffer.
            RenderSystem.setShaderLights(new Vector3f(-1,-2,-3),new Vector3f(-4,-5,-6));
            source.flushFull(()->equal(lighting,now(),"entity-specific prepared lighting"));
            equal(0,GuiEntityRenderState.pendingDepth(),"already submitted inside boundary");
        }
        equal(0,source.batches.pendingBatchCount(),"closing entity must not recreate a consumed batch");
        equal(s,now(),"entity restores caller lighting/depth");
        source.flushFull(()->equal(s,now(),"later GUI flush sees no ghost entity state"));
    }

    private static void fullInternalBufferLookup() {
        FakeSource source=new FakeSource();var s=now();
        try(var entity=GuiEntityRenderState.begin()) {
            RenderSystem.setShaderLights(new Vector3f(40,41,42),new Vector3f(43,44,45));
            var prepared=now();
            source.buffer(ENTITY).vertex();
            // GuiGraphics.flush disables depth before BufferSource.endBatch enters.
            VRenderSystem.disableDepthTest();
            RenderSystem.setShaderLights(new Vector3f(-10,-11,-12),new Vector3f(-13,-14,-15));
            var flushCaller=now();
            try(var full=source.batches.beginFlush(null)) {
                try(var lookup=source.batches.beginInternalLookup()) {
                    source.buffer(ENTITY); // Vanilla full endBatch calls getBuffer(lastState) again.
                }
                equal(1,source.batches.pendingBatchCount(),"lookup must not add or consume batch");
                source.flushType(ENTITY,()->equal(prepared,now(),"lookup must not overwrite original entity prepared"));
                equal(flushCaller,now(),"typed flush restores current full-flush caller");
            }
            equal(flushCaller,now(),"full flush restores its invocation state");
            equal(0,GuiEntityRenderState.pendingDepth(),"actual entity batch consumed");
        }
        equal(s,now(),"entity boundary finally returns to original S");
    }

    private static void appendDuringFlush() {
        appendDuringFlush(false);
        appendDuringFlush(true);
    }

    private static void appendDuringFlush(boolean full) {
        FakeSource source=new FakeSource();var s=now();
        emitItem(source,OTHER,false); // Pending fixed B starts with cull=true.
        emitItem(source,ITEM,false); // A is drawn first; callback appends a new root to B.
        Runnable append=()->{
            emitItem(source,OTHER,true);
            equal(1,source.batches.pendingBatchCount(),"only pending B remains during A callback");
        };
        if(full) {
            try(var outer=source.batches.beginFlush(null)) {
                source.flushType(ITEM,append);
                source.flushType(OTHER,()->check(!VRenderSystem.getCompatState().cullEnabled(),"full callback append must merge cull=false"));
            }
        }else {
            source.flushType(ITEM,append);
            source.flushType(OTHER,()->check(!VRenderSystem.getCompatState().cullEnabled(),"typed callback append must merge cull=false"));
        }
        equal(s,now(),"append callback and flush restore caller");
    }

    private static void lookupMarkerOnce() {
        FakeSource source=new FakeSource();var s=now();
        emitItem(source,OTHER,false);
        try(var item=GuiItemRenderState.begin(true)) {
            try(var lookup=source.batches.beginInternalLookup()) {
                source.buffer(ITEM); // Internal query consumes this marker, without appending geometry.
                source.buffer(OTHER).vertex(); // Real nested query after the marker was consumed.
            }
        }
        equal(1,source.internalLookups,"marker consumed by exactly one query");
        equal(1,source.batches.pendingBatchCount(),"internal empty query did not register pending");
        source.flushType(OTHER,()->check(!VRenderSystem.getCompatState().cullEnabled(),"second real query still merges B state"));
        source.flushFull(()->{}); // Finish the empty ITEM builder.
        try(var lookup=source.batches.beginInternalLookup()) { }
        emitItem(source,OTHER,true);
        equal(1,source.internalLookups,"unclaimed marker cleared when its token closed");
        source.flushType(OTHER,()->check(!VRenderSystem.getCompatState().cullEnabled(),"post-token real query not suppressed"));
        equal(s,now(),"lookup scope keeps caller intact");
    }

    private static void entitySourceIsolation() {
        FakeSource a=new FakeSource(),b=new FakeSource(); var s=now(); RenderStateSnapshot.State prepared;
        try(var entity=GuiEntityRenderState.begin()) {
            RenderSystem.setShaderLights(new Vector3f(20,21,22),new Vector3f(23,24,25));
            prepared=now();a.buffer(ENTITY).vertex();
        }
        equal(1,GuiEntityRenderState.pendingDepth(),"entity vertices remain");
        b.flushFull(()->equal(s,now(),"B does not borrow entity state"));
        equal(1,GuiEntityRenderState.pendingDepth(),"B does not consume entity pending");
        a.flushFull(()->equal(prepared,now(),"A uses entity lighting"));
    }

    private static void scopeFailure() {
        FakeSource source=new FakeSource(); var s=now();
        expectFailure(()->{
            try(var tooltip=GuiItemRenderState.beginTooltipOverlay()) {
                try {
                    try(var item=GuiItemRenderState.begin(false)) {
                        try {
                            source.buffer(ITEM).vertex();
                            RenderSystem.setShaderColor(.9f,.8f,.7f,.6f);
                            throw new SimulatedFailure();
                        } catch(RuntimeException|Error failure) {item.failed();throw failure;}
                    }
                } catch(RuntimeException|Error failure) {tooltip.failed();throw failure;}
            }
        });
        equal(s,now(),"exception scope restores complete caller");
        equal(0,source.liveBatches(),"failed renderer geometry discarded");
        clean();
        emitItem(source,ITEM,false);source.flushFull(()->{});
    }

    private static void entityScopeFailure() {
        FakeSource source=new FakeSource();var s=now();
        expectFailure(()->{
            try(var entity=GuiEntityRenderState.begin()) {
                try {
                    RenderSystem.setShaderLights(new Vector3f(30,31,32),new Vector3f(33,34,35));
                    source.buffer(ENTITY).vertex();
                    throw new SimulatedFailure();
                }catch(RuntimeException|Error failure){entity.failed();throw failure;}
            }
        });
        equal(s,now(),"failed entity restores original lighting and depth");
        equal(0,source.liveBatches(),"failed entity geometry discarded");
        clean();
    }

    private static void flushFailure() {
        FakeSource source=new FakeSource();var s=now();
        emitItem(source,ITEM,false);emitItem(source,OTHER,true);
        expectFailure(()->source.flushFull(()->{
            RenderSystem.setShaderColor(0,0,0,0);throw new SimulatedFailure();
        }));
        equal(s,now(),"failed full/typed flush restores caller");
        equal(0,source.liveBatches(),"all source geometry discarded after failed flush");
        clean();emitItem(source,ITEM,false);source.flushFull(()->{});
    }

    private static void fullReentry() {
        FakeSource source=new FakeSource();var s=now();var prepared=emitItem(source,ITEM,false);
        try(var outer=source.batches.beginFlush(null)) {
            equal(1,source.batches.flushDepth(),"outer full token");
            source.flushFull(()->{
                equal(3,source.batches.flushDepth(),"outer full + inner full + typed tokens");
                equal(prepared,now(),"reentered full draw");
            });
            equal(1,source.batches.flushDepth(),"inner did not release outer token");
        }
        equal(s,now(),"reentered full restores S");
    }

    private static void typedReentry() {
        FakeSource source=new FakeSource();var s=now();var prepared=emitItem(source,ITEM,false);
        try(var outer=source.batches.beginFlush(ITEM)) {
            equal(prepared,now(),"outer typed applies prepared");
            try(var inner=source.batches.beginFlush(ITEM)) {
                equal(2,source.batches.flushDepth(),"same typed method has separate invocation token");
                RenderSystem.setShaderColor(0,0,0,0);
            }
            equal(1,source.batches.flushDepth(),"inner typed did not steal ownership");
            equal(prepared,now(),"inner typed restores outer draw state");
            source.finish(ITEM);
        }
        equal(s,now(),"outer typed restores S");
    }

    private static void scopedReuse() {
        FakeSource source = new FakeSource();
        var stale = source.batches.beginFlush(null);
        stale.close();
        var caller = now();
        for (int i = 0; i < 4; i++) {
            var prepared = emitItem(source, ITEM, false);
            source.batches.flush(ITEM, () -> {
                stale.close();
                equal(1, source.batches.flushDepth(), "stale close cannot close a new invocation");
                expectFailure(() -> source.batches.flush(OTHER, () -> {
                    equal(2, source.batches.flushDepth(), "independent nested token");
                    RenderSystem.setShaderColor(0, 0, 0, 0);
                    throw new SimulatedFailure();
                }));
                equal(prepared, now(), "failed child restores its caller");
                source.finish(ITEM);
            });
            equal(caller, now(), "reused token restores current caller");
            clean();
        }
    }

    private static void emptyRenderer() {
        FakeSource source=new FakeSource();var s=now();
        try(var item=GuiItemRenderState.begin(false)) { }
        equal(0,source.batches.pendingBatchCount(),"no getBuffer creates no pending");
        try(var item=GuiItemRenderState.begin(false)) { source.buffer(ITEM); }
        equal(0,source.batches.pendingBatchCount(),"empty getBuffer creates no pending after close");
        try(var entity=GuiEntityRenderState.begin()) {source.buffer(ENTITY);}
        equal(0,GuiEntityRenderState.pendingDepth(),"empty entity renderer creates no pending");
        source.flushFull(()->equal(s,now(),"empty batches have no GUI override"));
    }

    private static void colorSynchronization() {
        RenderSystem.setShaderColor(.15f,.25f,.35f,.45f);var s=now();int writes=RenderSystem.colorWrites;
        try(var item=GuiItemRenderState.begin(false)) {
            color(1,1,1,1,"item prepares white through RenderSystem");
            RenderSystem.setShaderColor(.8f,.7f,.6f,.5f);
        }
        color(.15f,.25f,.35f,.45f,"scope restores both color stores");
        check(RenderSystem.colorWrites>=writes+3,"prepare and restore must use formal setter");
        var snapshot=RenderStateSnapshot.capture();
        RenderSystem.setShaderColor(0,0,0,0);snapshot.restore();
        equal(s,now(),"real snapshot captures authority and restores it");
        color(.15f,.25f,.35f,.45f,"snapshot restore keeps mapped buffer synchronized");
    }

    private static void flushCallerState() {
        FakeSource source=new FakeSource();var prepared=emitItem(source,ITEM,false);
        VRenderSystem.setScissorBox(100,200,300,400);RenderSystem.setShaderColor(.7f,.2f,.1f,.9f);
        var latest=now();
        source.flushType(ITEM,()->equal(prepared,now(),"draw temporarily applies pending preparation"));
        equal(latest,now(),"flush restores current caller, not historic scope caller");
    }

    private static void builderReuse() {
        FakeSource source=new FakeSource();
        emitItem(source,ITEM,false);source.flushType(ITEM,()->{});
        equal(0,source.batches.pendingBatchCount(),"first generation consumed");
        var second=emitItem(source,ITEM,true);
        source.flushType(ITEM,()->equal(second,now(),"reused builder belongs to new generation"));
        equal(0,source.batches.pendingBatchCount(),"second generation consumed");
    }

    private static void snapshotRoundTrip() {
        var stencilA=new RenderStateSnapshot.StencilFaceState(31,32,33,34,35,36,37);
        var stencilB=new RenderStateSnapshot.StencilFaceState(41,42,43,44,45,46,47);
        var value=initial().state().toBuilder().stencilTestEnabled(true).frontStencil(stencilA).backStencil(stencilB).build();
        RenderStateSnapshot.capture(value).restore();
        var saved=RenderStateSnapshot.capture();equal(value,saved.state(),"all fields captured");
        RenderStateSnapshot.capture(RenderStateSnapshot.State.builder().build()).restore();
        saved.restore();equal(value,now(),"all fields restored");
    }

    private static void ordinaryFlushStateChanges() {
        for(boolean full:new boolean[]{false,true}) {
            initial().restore();
            FakeSource source=new FakeSource();
            source.buffer(ITEM).vertex(); // Ordinary world geometry: there is no GUI scope.
            equal(0,source.batches.pendingBatchCount(),"ordinary builder has no GUI pending");
            RenderStateSnapshot.State[] rendererState=new RenderStateSnapshot.State[1];
            Runnable draw=()->{
                RenderSystem.setShaderColor(.6f,.7f,.8f,.9f);
                VRenderSystem.disableCull();
                VRenderSystem.setScissorBox(100,200,300,400);
                rendererState[0]=now();
            };
            if(full)source.flushFull(draw);else source.flushType(ITEM,draw);
            equal(rendererState[0],now(),"ordinary "+(full?"full":"typed")+" draw changes must survive flush");
            color(.6f,.7f,.8f,.9f,"ordinary renderer formal color setter remains synchronized");
            equal(0,source.liveBatches(),"ordinary builder completed");
            equal(0,source.batches.flushDepth(),"ordinary source depth zero");
            clean();
        }
    }

    private static RenderStateSnapshot.State emitItem(FakeSource source,RenderType type,boolean gui3d) {
        RenderStateSnapshot.State prepared;
        try(var item=GuiItemRenderState.begin(gui3d)) {prepared=now();source.buffer(type).vertex();}
        return prepared;
    }
    private static RenderStateSnapshot.State now(){return RenderStateSnapshot.capture().state();}
    private static void color(float r,float g,float b,float a,String message) {
        float[] expected={r,g,b,a},array=RenderSystem.getShaderColor();
        for(int i=0;i<4;i++) {
            check(Float.compare(expected[i],array[i])==0,message+" array["+i+"]");
            check(Float.compare(expected[i],VRenderSystem.shaderColor.getFloat(i*4))==0,message+" mapped["+i+"]");
        }
    }
    private static void clean(){
        equal(0,GuiItemRenderState.activeBoundaryDepth(),"active item depth");
        equal(0,GuiEntityRenderState.activeBoundaryDepth(),"active entity depth");
        equal(0,GuiItemRenderState.tooltipDepth(),"tooltip depth");
        equal(0,GuiItemRenderState.pendingDepth(),"pending item count");
        equal(0,GuiEntityRenderState.pendingDepth(),"pending entity count");
        equal(0,GuiRenderBatchState.totalFlushDepth(),"global flush depth");
    }
    private static void equal(Object expected,Object actual,String message){
        if(!expected.equals(actual))throw new AssertionError(message+": "+(expected instanceof RenderStateSnapshot.State state&&actual instanceof RenderStateSnapshot.State other?state.differences(other):"expected="+expected+", actual="+actual));
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void expectFailure(Runnable body){try{body.run();}catch(SimulatedFailure expected){return;}throw new AssertionError("simulated failure was swallowed");}
    private static final class SimulatedFailure extends RuntimeException { }

    /** Mirrors source builder acquisition/end/discard only; all GUI decisions are delegated to production classes. */
    private static final class FakeSource implements GuiBufferSourceAccess {
        final GuiRenderBatchState batches=new GuiRenderBatchState(this);
        final Map<RenderType,BufferBuilder> builders=new IdentityHashMap<>();
        int internalLookups;
        BufferBuilder buffer(RenderType type){
            boolean internal=batches.claimInternalLookup();
            BufferBuilder builder=builders.computeIfAbsent(type,ignored->new BufferBuilder());
            if(!builder.building())builder.begin();
            if(internal)internalLookups++;
            else GuiRenderScope.onBuffer(batches,type,builder);
            return builder;
        }
        void flushType(RenderType type,Runnable draw){
            batches.flush(type, () -> {
                draw.run();
                finish(type);
            });
        }
        void flushFull(Runnable draw){
            batches.flush(null, () -> {
                boolean invoked=false;
                for(RenderType type:builders.keySet().toArray(RenderType[]::new)) {
                    if(builders.get(type).building()){flushType(type,draw);invoked=true;}
                }
                if(!invoked)draw.run();
            });
        }
        void finish(RenderType type){var builder=builders.get(type);if(builder!=null&&builder.building())builder.end();}
        int liveBatches(){return (int)builders.values().stream().filter(BufferBuilder::building).count();}
        @Override public GuiRenderBatchState vulkanmod$guiBatches(){return batches;}
        @Override public boolean vulkanmod$isIdle(){return liveBatches()==0 && batches.pendingBatchCount()==0;}
        @Override public void vulkanmod$discardBatch(RenderType type){vulkanmod$discardBatch(type,builders.get(type));}
        @Override public boolean vulkanmod$isBatchLive(RenderType type,BufferBuilder builder){return builders.get(type)==builder&&builder.building();}
        @Override public void vulkanmod$discardBatch(RenderType type,BufferBuilder builder){if(builders.get(type)==builder)builder.discard();}
    }
}
