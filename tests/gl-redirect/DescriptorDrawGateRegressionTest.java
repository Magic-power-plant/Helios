package test.glredirect;

import net.vulkanmod.gl.GlSamplerObjects;
import net.vulkanmod.integration.opengl.GlSamplerBindings;
import net.vulkanmod.integration.opengl.GlSamplerParameters;
import net.vulkanmod.vulkan.DescriptorDrawGate;
import net.vulkanmod.vulkan.shader.DescriptorBindCache;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import static net.vulkanmod.integration.opengl.GlSamplerParameters.*;
import static org.lwjgl.vulkan.VK10.*;

/** Exercises the production gate and real sampler snapshots, without a GPU. */
public final class DescriptorDrawGateRegressionTest {
    private static int assertions;
    private static final Object PIPELINE = new Object();
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    private static void bind(DescriptorDrawGate gate, GlSamplerObjects store, Runnable descriptorWrites) {
        try {
            gate.bind(PIPELINE, false, descriptorWrites, () -> GlSamplerBindings.snapshot(store));
        } catch (GlSamplerBindings.RejectedDraw rejected) {
            gate.invalidate();
        }
    }
    private static boolean draw(DescriptorDrawGate gate, GlSamplerObjects store, Runnable refresh, AtomicInteger draws) {
        boolean ready = gate.prepare(PIPELINE, GlSamplerBindings.snapshot(store), refresh, () -> {});
        if (ready) draws.incrementAndGet();
        return ready;
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[]{System.getProperty("vulkanmod.test.repo", ".")});
    }

    @org.junit.jupiter.api.Test
    public void graphicsSetBindingsBelongToOneRecording() {
        DescriptorBindCache cache = new DescriptorBindCache();
        IntBuffer offsets = IntBuffer.wrap(new int[]{16, 32, 64}, 1, 2);
        cache.record(PIPELINE, 1, 2, 3, 4, offsets);
        check(cache.matches(PIPELINE, 1, 2, 3, 4, offsets), "identical dynamic binding");
        offsets.put(2, 128);
        check(!cache.matches(PIPELINE, 1, 2, 3, 4, offsets), "snapshot survives offset buffer mutation");
        offsets.put(2, 64);
        check(offsets.position() == 1, "cache preserves the Vulkan buffer position");
        check(!cache.matches(PIPELINE, 1, 2, 3, 4, offsets.slice(1, 1)), "dynamic offset count changed");
        check(!cache.matches(PIPELINE, 1, 2, 3, 5, offsets), "draw state changed");
        check(!cache.matches(PIPELINE, 1, 2, 4, 4, offsets), "framebuffer or descriptor rewritten");
        check(!cache.matches(PIPELINE, 1, 3, 3, 4, offsets), "another set");
        check(!cache.matches(PIPELINE, 2, 2, 3, 4, offsets), "another layout");
        cache.record(new Object(), 1, 2, 3, 4, offsets);
        check(!cache.matches(PIPELINE, 1, 2, 3, 4, offsets), "intervening pipeline binding");
        IntBuffer empty = IntBuffer.allocate(0);
        cache.record(PIPELINE, 1, 2, 3, 4, empty);
        check(cache.matches(PIPELINE, 1, 2, 3, 4, empty), "set without dynamic offsets");
        cache.reset();
        check(!cache.matches(PIPELINE, 1, 2, 3, 4, empty), "flush or frame restart");
    }

    public static void main(String[] args) throws Exception {
        AtomicInteger errors = new AtomicInteger(), draws = new AtomicInteger(), writes = new AtomicInteger();
        GlSamplerObjects store = new GlSamplerObjects(32, code -> errors.incrementAndGet());
        DescriptorDrawGate gate = new DescriptorDrawGate();
        check(gate.ready(), "legacy prepared path starts unchanged");
        bind(gate, store, writes::incrementAndGet);
        for (int i=0;i<8;i++) check(draw(gate,store,()->{throw new AssertionError("unchanged cache refreshed");},draws), "zero binding cached batch");
        check(draws.get()==8 && writes.get()==1, "unchanged batch reuses prepared descriptors");

        int name=store.gen(); store.bind(3,name);
        store.parameteri(name,MIN_FILTER,0x2600); store.parameteri(name,MAG_FILTER,0x2600);
        check(draw(gate,store,()->bind(gate,store,writes::incrementAndGet),draws), "binding change refreshes");
        check(writes.get()==2, "exactly one refresh for changed binding");
        var before=GlSamplerBindings.snapshot(store);
        store.parameterf(name,MIN_LOD,0.25f);
        check(!before.equals(GlSamplerBindings.snapshot(store)), "parameter mutation changes snapshot");
        check(draw(gate,store,()->bind(gate,store,writes::incrementAndGet),draws), "parameter change refreshes");
        check(writes.get()==3, "parameter refresh count");
        store.delete(name);
        check(draw(gate,store,()->bind(gate,store,writes::incrementAndGet),draws), "delete back to zero refreshes");
        check(writes.get()==4, "delete refresh count");
        GlSamplerObjects reset = new GlSamplerObjects(32, code -> errors.incrementAndGet());
        check(!GlSamplerBindings.snapshot(store).equals(GlSamplerBindings.snapshot(reset)), "context identity distinguishes equal defaults");
        check(draw(gate,reset,()->bind(gate,reset,writes::incrementAndGet),draws), "context reset refreshes");

        int incompatible=reset.gen(); reset.bind(0,incompatible);
        var image=new GlSamplerBindings.ImageInfo(VK_FORMAT_R8G8B8A8_UNORM,VK_IMAGE_VIEW_TYPE_2D,1,
                VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT|VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT,true);
        reset.parameteri(incompatible,COMPARE_MODE,0x884E); // shadow mismatch, a real semantic rejection
        int beforeDraws=draws.get();
        bind(gate,reset,()->GlSamplerBindings.require(GlSamplerBindings.resolve(reset,0,"sampler2D",image,17L,
                (parameters,info)->99L,code->errors.incrementAndGet())));
        check(errors.get()==1 && !gate.ready(), "real sampler rejection records error and closes gate");
        for(int i=0;i<12;i++) check(!draw(gate,reset,()->{throw new AssertionError("rejected batch auto retried");},draws),"all remaining direct/indexed/indirect batch draws blocked");
        check(draws.get()==beforeDraws,"no zero or stale sampler submission");
        reset.bind(0,0);
        check(!draw(gate,reset,()->{throw new AssertionError("mutation cannot revive rejected batch");},draws),"delete/unbind does not consume rejection");
        // Frame/pass/pipeline bookkeeping does not call bound(): only a real complete bind restores readiness.
        check(!gate.ready(), "rejection survives logical restore and new batch");
        bind(gate,reset,writes::incrementAndGet);
        check(draw(gate,reset,()->{throw new AssertionError("successful bind snapshot stale");},draws),"next successful zero bind recovers");

        RuntimeException fault=new IllegalStateException("programming/native failure");
        try {
            gate.bind(PIPELINE, false, ()->{throw fault;},()->GlSamplerBindings.snapshot(reset));
            throw new AssertionError("non-sampler failure swallowed");
        } catch (RuntimeException seen) {
            check(seen==fault,"unrelated exception identity preserved");
        }
        check(!gate.ready(),"partial ordinary failure invalidates old descriptors");
        bind(gate,reset,writes::incrementAndGet);
        check(gate.ready(),"ordinary failure recoverable with a successful bind");
        try {
            gate.bind(PIPELINE, false, writes::incrementAndGet,()->{throw fault;});
            throw new AssertionError("snapshot failure swallowed");
        } catch (RuntimeException seen) { check(seen==fault,"snapshot failure propagates"); }
        check(!gate.ready(),"failed capture cannot mark ready");
        bind(gate,reset,writes::incrementAndGet);
        GlSamplerObjects nextContext = new GlSamplerObjects(32,code->errors.incrementAndGet());
        check(!draw(gate,nextContext,()->{},draws),"refresh without completed bind fails closed");
        check(!draw(gate,nextContext,()->{throw new AssertionError("one shot");},draws),"failed refresh remains closed");
        bind(gate,nextContext,writes::incrementAndGet);
        check(draw(gate,nextContext,()->{throw new AssertionError("unexpected refresh");},draws),"later successful context bind restores");
        Object restoredPipeline = new Object();
        nextContext.bind(0,nextContext.gen());
        check(!gate.prepare(restoredPipeline,GlSamplerBindings.snapshot(nextContext),
                ()->{throw new AssertionError("must not refresh incompatible pipeline layout");},errors::incrementAndGet),"pipeline restore cannot reuse another owner");
        check(!gate.ready(),"owner mismatch remains rejected for batch");
        gate.bind(restoredPipeline,false,writes::incrementAndGet,()->GlSamplerBindings.snapshot(nextContext));
        check(gate.prepare(restoredPipeline,GlSamplerBindings.snapshot(nextContext),
                ()->{throw new AssertionError("explicit restored bind stale");},errors::incrementAndGet),"explicit owner bind recovers");

        gate.bind(PIPELINE,true,writes::incrementAndGet,()->GlSamplerBindings.snapshot(nextContext));
        int beforeScopedErrors=errors.get();
        check(gate.prepare(PIPELINE,GlSamplerBindings.snapshot(nextContext),
                ()->{throw new AssertionError("unchanged scoped binding refreshed");},errors::incrementAndGet),"scoped prepared draw allowed unchanged");
        nextContext.bind(0,0);
        check(!gate.prepare(PIPELINE,GlSamplerBindings.snapshot(nextContext),
                ()->{throw new AssertionError("must not sample restored MC selectors");},errors::incrementAndGet),"scoped mutation requires prepare");
        check(errors.get()==beforeScopedErrors+1,"scoped refusal reports one GL error");
        for(int i=0;i<6;i++) check(!gate.prepare(PIPELINE,GlSamplerBindings.snapshot(nextContext),
                ()->{throw new AssertionError("scoped rejection consumed");},errors::incrementAndGet),"scoped entire batch stays closed");
        check(errors.get()==beforeScopedErrors+1,"rejected batch does not duplicate errors per draw");
        gate.bind(PIPELINE,true,writes::incrementAndGet,()->GlSamplerBindings.snapshot(nextContext));
        check(gate.prepare(PIPELINE,GlSamplerBindings.snapshot(nextContext),
                ()->{throw new AssertionError("fresh prepare snapshot mismatch");},errors::incrementAndGet),"explicit scoped prepare recovers");

        versionedGate();

        if(args.length>0) {
            Path root=Path.of(args[0]);
            int commands=0;
            try(var paths=Files.walk(root.resolve("src/main/java"))) {
                for(Path path:paths.filter(p->p.toString().endsWith(".java")).toList()) {
                    boolean guardedIndirectBatch = false;
                    boolean indirectEntry = false;
                    for(String line:Files.readAllLines(path)) {
                        String trimmed=line.stripLeading();
                        if(trimmed.startsWith("//")||trimmed.startsWith("import "))continue;
                        // DrawBuffers checks the entire indirect batch once, before splitting it by device limit.
                        if (indirectEntry) {
                            guardedIndirectBatch = trimmed.equals("if (drawCount == 0 || !Renderer.isDrawReady()) return;");
                        }
                        indirectEntry = path.endsWith("DrawBuffers.java") && trimmed.startsWith("public static void drawIndirect(");
                        if (line.equals("    }")) guardedIndirectBatch = false;
                        if(line.matches(".*\\b(?:VK11\\.)?vkCmdDraw(?:Indexed|IndexedIndirect)?\\(.*")) {
                            commands++;
                            check(line.contains("if (Renderer.isDrawReady())") ||
                                    (guardedIndirectBatch && trimmed.startsWith("vkCmdDrawIndexedIndirect(")),
                                    "ungated native draw: "+path+": "+line);
                        }
                    }
                }
            }
            check(commands==18,"audited eighteen real native draw calls, found "+commands);
        }
        System.out.println("PASS real descriptor draw gate assertions="+assertions);
    }

    /** Exercise the production version protocol, including equal sampler snapshots
     * while buffer/image/program state changes. No renderer or GPU is initialized.
     */
    private static void versionedGate() {
        DescriptorDrawGate gate = new DescriptorDrawGate();
        Object owner = new Object(), equalSnapshot = new Object();
        java.util.concurrent.atomic.AtomicLong version = new java.util.concurrent.atomic.AtomicLong(10);
        AtomicInteger captures = new AtomicInteger(), refreshes = new AtomicInteger(), rejections = new AtomicInteger();
        java.util.function.Supplier<Object> capture = () -> { captures.incrementAndGet(); return equalSnapshot; };
        Runnable reject = rejections::incrementAndGet;
        gate.bindVersioned(owner, false, () -> {}, capture, version::get);
        captures.set(0);
        for (int i = 0; i < 8; i++) {
            check(gate.prepareVersioned(owner, version.get(), capture, refreshes::incrementAndGet, reject),
                    "same version retains prepared batch");
        }
        check(captures.get() == 0 && refreshes.get() == 0 && rejections.get() == 0,
                "same-version fast path invokes neither capture nor refresh");

        version.incrementAndGet();
        check(gate.prepareVersioned(owner, version.get(), capture, () -> {
            refreshes.incrementAndGet();
            gate.bindVersioned(owner, false, () -> {}, capture, version::get);
        }, reject), "different version forces a real ordinary bind even for an equal snapshot");
        check(refreshes.get() == 1 && captures.get() == 1, "changed version performs the bind's real capture exactly once");
        check(gate.prepareVersioned(owner, version.get(), () -> { throw new AssertionError("saved version recaptured"); },
                () -> { throw new AssertionError("saved version refreshed twice"); }, reject), "successful bind records the new version");

        version.incrementAndGet();
        check(!gate.prepareVersioned(owner, version.get(), capture, refreshes::incrementAndGet, reject),
                "refresh callback without an actual bind cannot reopen the gate");
        int afterNoBind = refreshes.get();
        check(!gate.prepareVersioned(owner, version.get(), () -> { throw new AssertionError("closed gate capture"); },
                () -> { throw new AssertionError("closed gate retried"); }, reject), "failed ordinary refresh remains closed");
        check(refreshes.get() == afterNoBind, "closed batch does not consume a one-shot rejection");

        gate.bindVersioned(owner, true, () -> {}, capture, version::get);
        version.incrementAndGet();
        check(!gate.prepareVersioned(owner, version.get(), capture,
                () -> { throw new AssertionError("scoped draw refreshed restored selectors"); }, reject),
                "scoped version change rejects even though its sampler snapshot is equal");
        check(rejections.get() == 1, "scoped rejection callback fires once");
        for (int i = 0; i < 6; i++) check(!gate.prepareVersioned(owner, version.get(), capture,
                () -> { throw new AssertionError("scoped batch leaked"); }, reject), "remaining scoped batch stays rejected");
        check(rejections.get() == 1, "rejected scoped batch does not repeat the callback");
        gate.bindVersioned(owner, true, () -> {}, capture, version::get);
        check(gate.prepareVersioned(owner, version.get(), () -> { throw new AssertionError("fresh scoped capture"); },
                () -> { throw new AssertionError("fresh scoped refresh"); }, reject), "explicit scoped preparation recovers");

        gate.bindVersioned(owner, false, () -> {}, capture, version::get);
        Object anotherOwner = new Object(); version.incrementAndGet();
        check(!gate.prepareVersioned(anotherOwner, version.get(), capture,
                () -> { throw new AssertionError("another pipeline descriptor owner refreshed"); }, reject),
                "version change with a different pipeline owner rejects");
        check(rejections.get() == 2, "owner rejection is reported once");
        gate.bindVersioned(anotherOwner, false, () -> {}, capture, version::get);
        check(gate.prepareVersioned(anotherOwner, version.get(), capture,
                () -> { throw new AssertionError("new owner needs no refresh"); }, reject), "explicit new owner bind recovers");

        version.incrementAndGet();
        long entryVersion = version.get();
        check(gate.prepareVersioned(anotherOwner, entryVersion, capture, () -> {
            refreshes.incrementAndGet();
            gate.bindVersioned(anotherOwner, false, version::incrementAndGet, () -> {
                captures.incrementAndGet(); version.incrementAndGet(); return equalSnapshot;
            }, version::get);
        }, reject), "refresh may advance state during binding and capture");
        check(version.get() == entryVersion + 2, "fixture advances the version through real binding callbacks");
        check(gate.prepareVersioned(anotherOwner, version.get(), () -> { throw new AssertionError("end version overwritten by entry version"); },
                () -> { throw new AssertionError("end version refresh loop"); }, reject),
                "final bind version is retained instead of the older prepare entry version");

        RuntimeException fault = new IllegalStateException("version source failed");
        try {
            gate.bindVersioned(owner, false, () -> {}, capture, () -> { throw fault; });
            throw new AssertionError("version capture failure swallowed");
        } catch (RuntimeException seen) { check(seen == fault, "version-source failure preserves exception identity"); }
        check(!gate.ready(), "failure to capture the final version cannot publish a ready descriptor batch");
    }
}
