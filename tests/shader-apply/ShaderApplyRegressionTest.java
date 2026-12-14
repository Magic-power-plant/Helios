package test.shaderapply;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.vulkanmod.gl.VkGlProgram;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.mixin.render.ShaderInstanceM;
import net.vulkanmod.mixin.render.vertex.BufferUploaderM;
import net.vulkanmod.render.LegacyGpuRouting;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import net.vulkanmod.vulkan.texture.VulkanImage;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Runs unchanged production mixin bodies through minimal Minecraft/renderer API fixtures. */
public final class ShaderApplyRegressionTest {
    private static int passed;

    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) throws Exception {
        run("stale RS shader A -> explicit B apply -> draw selects B", ShaderApplyRegressionTest::explicitSelection);
        run("explicit matrices/color/alpha/custom uniforms survive apply and draw", ShaderApplyRegressionTest::explicitUniforms);
        run("RenderTarget/AbstractTexture/int bind by descriptors, not JSON order", ShaderApplyRegressionTest::descriptorSamplers);
        run("explicit descriptor slots 12 and 15 bypass RS texture reads", ShaderApplyRegressionTest::highSlots);
        run("zero/negative/unsupported sampler clears historical image and sampled view", ShaderApplyRegressionTest::unbindSamplers);
        run("missing sampler uses current RS slot; GUI lightmap uses real selector fallback", ShaderApplyRegressionTest::fallbackSamplers);
        run("draw orders topology -> bind -> UBO -> draw; explicit indices retained", ShaderApplyRegressionTest::drawOrder);
        run("direct post-effect selector image and sampled view survive draw", ShaderApplyRegressionTest::directPostEffect);
        run("failed apply invalidates stale pipeline; draw without pipeline releases once", ShaderApplyRegressionTest::missingPipeline);
        run("empty/null shader/exception draw paths release exactly once", ShaderApplyRegressionTest::releasePaths);
        run("drawWithShader refreshes RS samplers and standard uniforms", ShaderApplyRegressionTest::ordinaryDraw);
        run("drawWithShader preserves explicit high samplers and GUI fog preparation", ShaderApplyRegressionTest::ordinaryHighSamplers);
        run("drawWithShader no pipeline, fallback and exceptional paths release once", ShaderApplyRegressionTest::ordinaryReleasePaths);
        run("legacy immediate paths release once", ShaderApplyRegressionTest::legacyReleasePaths);
        run("custom immediate draw and failure release exactly once", ShaderApplyRegressionTest::customReleasePaths);
        run("MC apply takes ownership from custom program", ShaderApplyRegressionTest::customToMinecraft);
        run("real legacy gl_FragCoord supplier follows bound target height/row order and rejects invalid targets", ShaderApplyRegressionTest::legacyFragCoordSupplier);
        run("generated legacy coordinate uniform is bound separately from caller uniforms", ShaderApplyRegressionTest::legacyFragCoordUniformBinding);
        run("array uniforms read current cache at draw time", ShaderApplyRegressionTest::arrayUniforms);
        run("real ShaderInstanceM.close schedules pipeline cleanup once", ShaderApplyRegressionTest::closeOnce);
        System.out.println("PASS: " + passed + " production shader apply/draw regression groups");
    }

    private static void run(String name, Checked action) throws Exception {
        reset();
        action.run();
        passed++;
        System.out.println("PASS " + name);
    }

    private static void reset() {
        Renderer r = Renderer.getInstance();
        r.bound = null;
        r.framebuffer = null;
        r.uploaded = null;
        r.failBind = r.failUbo = r.failDraw = false;
        RenderSystem.shader = null;
        Arrays.fill(RenderSystem.textures, 0);
        VkGlTexture.textures.clear();
        VkGlProgram.bound = null;
        PipelineManager.fallback = null;
        LegacyGpuRouting.ENABLED = false;
        net.vulkanmod.integration.opengl.GlProgramRuntime.selected = false;
        net.vulkanmod.integration.opengl.GlProgramRuntime.failDraw = false;
        net.vulkanmod.integration.opengl.GlProgramRuntime.customDraws = 0;
        VRenderSystem.gui = false;
        VTextureSelector.clearReservedTextures();
        for (int i = 0; i < VTextureSelector.SIZE; i++) VTextureSelector.bindTexture(i, null);
        Trace.events.clear();
        Trace.lastIndices = null;
    }

    private static GraphicsPipeline pipeline(String name, ImageDescriptor... images) {
        return new GraphicsPipeline(name, images);
    }

    private static ImageDescriptor descriptor(String name, int slot) {
        return new ImageDescriptor(name, slot);
    }

    private static VulkanImage texture(int id) {
        VulkanImage image = new VulkanImage("texture-" + id);
        VkGlTexture.textures.put(id, new VkGlTexture(image));
        return image;
    }

    private static BufferBuilder.RenderedBuffer buffer(int vertices) {
        return buffer(vertices, VertexFormat.Mode.TRIANGLES, true, false);
    }

    private static BufferBuilder.RenderedBuffer buffer(int vertices, VertexFormat.Mode mode, boolean sequential, boolean indexOnly) {
        return new BufferBuilder.RenderedBuffer(new BufferBuilder.DrawState(new VertexFormat(), vertices, vertices, mode,
                VertexFormat.IndexType.SHORT, sequential, indexOnly));
    }

    private static void explicitSelection() {
        GraphicsPipeline a = pipeline("A"), b = pipeline("B");
        ShaderInstance stale = new ShaderInstance("A", a);
        ShaderInstance explicit = new ShaderInstance("B", b);
        RenderSystem.shader = stale;
        Renderer.getInstance().bindGraphicsPipeline(a);
        Trace.events.clear();
        explicit.apply(); // Inherited real ShaderInstanceM.apply(), never overridden in the fixture.
        same(b, Renderer.getInstance().getBoundPipeline(), "apply must bind B immediately");
        check(Trace.events.stream().noneMatch(e -> e.startsWith("ubo:")), "apply must defer UBO upload");
        Trace.events.clear();
        BufferBuilder.RenderedBuffer data = buffer(3);
        BufferUploaderM.draw(data);
        same(stale, RenderSystem.getShader(), "test must retain stale A in RenderSystem");
        same(b, Renderer.getInstance().uploaded, "draw must upload B uniforms");
        equal(List.of("topology:4", "bind:B", "ubo:B", "draw:B", "release"), Trace.events, "draw must use B");
        equal(1, data.releases, "draw releases once");
    }

    private static void explicitUniforms() {
        ShaderInstance s = new ShaderInstance("explicit", pipeline("explicit"));
        s.MODEL_VIEW_MATRIX = new Uniform(); s.PROJECTION_MATRIX = new Uniform();
        s.COLOR_MODULATOR = new Uniform(); s.GLINT_ALPHA = new Uniform();
        s.TEXTURE_MATRIX = new Uniform(); s.FOG_START = new Uniform();
        Object model = new Object(), projection = new Object(), tex = new Object();
        s.MODEL_VIEW_MATRIX.set(model); s.PROJECTION_MATRIX.set(projection); s.TEXTURE_MATRIX.set(tex);
        s.COLOR_MODULATOR.set(.9f, .8f, .7f, .6f); s.GLINT_ALPHA.set(.125f); s.FOG_START.set(450f);
        Uniform custom = new Uniform(); custom.set(93f); s.uniforms.put("CustomStrength", custom);
        Object color = s.COLOR_MODULATOR.value;
        s.apply();
        same(model, s.MODEL_VIEW_MATRIX.value, "apply preserves explicit model matrix");
        same(projection, s.PROJECTION_MATRIX.value, "apply preserves explicit projection");
        same(color, s.COLOR_MODULATOR.value, "apply preserves explicit color");
        equal(.125f, s.GLINT_ALPHA.value, "apply preserves explicit alpha");
        BufferUploaderM.draw(buffer(3));
        same(model, s.MODEL_VIEW_MATRIX.value, "draw preserves explicit model matrix");
        same(projection, s.PROJECTION_MATRIX.value, "draw preserves explicit projection");
        same(tex, s.TEXTURE_MATRIX.value, "draw preserves explicit texture matrix");
        same(color, s.COLOR_MODULATOR.value, "draw preserves explicit color");
        equal(.125f, s.GLINT_ALPHA.value, "draw preserves explicit alpha");
        equal(450f, s.FOG_START.value, "draw preserves explicit fog");
        equal(93f, custom.value, "custom uniform stays caller owned");
        for (Uniform u : List.of(s.MODEL_VIEW_MATRIX, s.PROJECTION_MATRIX, s.TEXTURE_MATRIX,
                s.COLOR_MODULATOR, s.GLINT_ALPHA, s.FOG_START, custom)) equal(1, u.writes, "no extra uniform writes");
    }

    private static void descriptorSamplers() {
        VulkanImage rt = texture(101), abstractTexture = texture(102), integer = texture(103);
        GraphicsPipeline p = pipeline("samplers", descriptor("IntegerInput", 5), descriptor("TargetInput", 0), descriptor("TextureInput", 3));
        ShaderInstance s = new ShaderInstance("samplers", p, "TextureInput", "IntegerInput", "TargetInput");
        s.setSampler("TargetInput", new RenderTarget(101));
        s.setSampler("TextureInput", new AbstractTexture(102));
        s.setSampler("IntegerInput", 103);
        s.apply();
        same(rt, VTextureSelector.getBoundTexture(0), "RenderTarget selected at descriptor slot");
        same(abstractTexture, VTextureSelector.getBoundTexture(3), "AbstractTexture selected at descriptor slot");
        same(integer, VTextureSelector.getBoundTexture(5), "integer selected at descriptor slot");
        equal(101, RenderSystem.getShaderTexture(0), "RS tracks target slot");
        equal(102, RenderSystem.getShaderTexture(3), "RS tracks texture slot");
        equal(103, RenderSystem.getShaderTexture(5), "RS tracks integer slot");
        equal(List.of("blend", "rsTexture:5:103", "rsTexture:0:101", "rsTexture:3:102", "bind:samplers"), Trace.events, "descriptor traversal order");
    }

    private static void highSlots() {
        VulkanImage image12 = texture(212), image15 = texture(215);
        ShaderInstance s = new ShaderInstance("high", pipeline("high", descriptor("Extra12", 12), descriptor("Extra15", 15)), "Extra15", "Extra12");
        s.setSampler("Extra12", new RenderTarget(212)); s.setSampler("Extra15", 215);
        s.apply();
        same(image12, VTextureSelector.getBoundTexture(12), "slot 12 directly resolved");
        same(image15, VTextureSelector.getBoundTexture(15), "slot 15 directly resolved");
        equal(12, RenderSystem.textures.length, "fixture must preserve vanilla 12-slot boundary");
        BufferUploaderM.draw(buffer(3));
        same(image15, VTextureSelector.getBoundTexture(15), "draw must not re-read slot 15 from RS");
    }

    private static void unbindSamplers() {
        ShaderInstance s = new ShaderInstance("unbind", pipeline("unbind", descriptor("Input", 0)));
        for (Object missing : List.of(0, -5, new RenderTarget(0), new AbstractTexture(-2), new Object())) {
            VulkanImage old = texture(400);
            s.setSampler("Input", 400); s.apply();
            same(old, VTextureSelector.getBoundTexture(0), "precondition: historical image bound");
            VTextureSelector.bindSampledView(0, old, new VTextureSelector.SampledView(100, 200, 0, 1));
            s.setSampler("Input", missing); s.apply();
            same(VTextureSelector.getWhiteTexture(), VTextureSelector.getBoundTexture(0), "invalid sampler must replace history with white");
            equal(null, VTextureSelector.getSampledView(0), "invalid sampler clears historical sampled view");
            equal(0, RenderSystem.getShaderTexture(0), "invalid sampler mirrors zero in RS");
        }
        s.setSampler("Input", 999); // A valid positive GL id without a Vulkan image also falls back.
        s.apply();
        same(VTextureSelector.getWhiteTexture(), VTextureSelector.getBoundTexture(0), "unregistered id cannot inherit old image");
    }

    private static void fallbackSamplers() {
        VulkanImage current = texture(501);
        RenderSystem.setShaderTexture(4, 501);
        ShaderInstance s = new ShaderInstance("fallback", pipeline("fallback", descriptor("Absent", 4)));
        s.apply();
        same(current, VTextureSelector.getBoundTexture(4), "missing map entry uses RS slot");
        VRenderSystem.gui = true;
        ShaderInstance light = new ShaderInstance("light", pipeline("light", descriptor("Sampler2", 2)));
        light.setSampler("Sampler2", 501); light.apply();
        check(VTextureSelector.isWhiteLightTextureBound(), "GUI slot 2 uses real white light fallback");
        VRenderSystem.gui = false; light.apply();
        same(current, VTextureSelector.getBoundTexture(2), "world slot 2 uses explicit image");
    }

    private static void drawOrder() {
        Renderer.getInstance().bindGraphicsPipeline(pipeline("ordered"));
        BufferBuilder.RenderedBuffer data = buffer(4, VertexFormat.Mode.LINES, false, false);
        data.indices = ByteBuffer.wrap(new byte[]{0, 1, 2, 3});
        Trace.events.clear();
        BufferUploaderM.draw(data);
        equal(List.of("topology:1", "bind:ordered", "ubo:ordered", "draw:ordered", "release"), Trace.events, "topology before bind and upload");
        same(data.indices, Trace.lastIndices, "nonsequential indices passed through");
        BufferBuilder.RenderedBuffer sequential = buffer(3);
        sequential.indices = ByteBuffer.wrap(new byte[]{9}); BufferUploaderM.draw(sequential);
        equal(null, Trace.lastIndices, "sequential indices use automatic index buffer");
        BufferBuilder.RenderedBuffer indexOnly = buffer(3, VertexFormat.Mode.TRIANGLES, false, true);
        indexOnly.indices = ByteBuffer.wrap(new byte[]{9}); BufferUploaderM.draw(indexOnly);
        equal(null, Trace.lastIndices, "index-only buffer does not expose explicit indices");
    }

    private static void directPostEffect() {
        VulkanImage stale = texture(601), direct = texture(602), custom = texture(603);
        RenderSystem.setShaderTexture(0, 601);
        RenderSystem.shader = new ShaderInstance("stale", pipeline("stale"));
        GraphicsPipeline post = pipeline("post", descriptor("DiffuseSampler", 0), descriptor("CustomPost", 15));
        Renderer.getInstance().bindGraphicsPipeline(post);
        VTextureSelector.SampledView sampled = new VTextureSelector.SampledView(123, 456, 2, 1);
        VTextureSelector.bindSampledView(0, direct, sampled);
        VTextureSelector.bindTexture(15, custom);
        Trace.events.clear();
        BufferUploaderM.draw(buffer(3));
        same(direct, VTextureSelector.getBoundTexture(0), "direct effect image survives stale RS slot");
        same(sampled, VTextureSelector.getSampledView(0), "direct effect sampled view survives");
        same(custom, VTextureSelector.getBoundTexture(15), "custom direct selector survives");
        check(stale != direct, "test images differ");
        equal(List.of("topology:4", "bind:post", "ubo:post", "draw:post", "release"), Trace.events, "direct draw must not apply stale shader");
    }

    private static void missingPipeline() {
        Renderer.getInstance().bindGraphicsPipeline(pipeline("old"));
        ShaderInstance missing = new ShaderInstance("missing", null);
        missing.apply();
        equal(null, Renderer.getInstance().getBoundPipeline(), "failed apply clears old pipeline");
        Trace.events.clear();
        BufferBuilder.RenderedBuffer data = buffer(3); BufferUploaderM.draw(data);
        equal(List.of("release"), Trace.events, "no pipeline means no upload or draw");
        equal(1, data.releases, "missing pipeline release once");
    }

    private static void releasePaths() {
        BufferBuilder.RenderedBuffer empty = buffer(0); BufferUploaderM.draw(empty); equal(1, empty.releases, "empty draw");
        for (String stage : List.of("state", "bind", "ubo", "draw")) {
            Renderer r = Renderer.getInstance(); r.bound = pipeline("throws");
            BufferBuilder.RenderedBuffer data = buffer(3);
            data.failState = stage.equals("state"); r.failBind = stage.equals("bind"); r.failUbo = stage.equals("ubo"); r.failDraw = stage.equals("draw");
            expectFailure(() -> BufferUploaderM.draw(data));
            equal(1, data.releases, stage + " exception releases once");
            r.failBind = r.failUbo = r.failDraw = false;
        }
    }

    private static void ordinaryDraw() throws Exception {
        GraphicsPipeline p = pipeline("ordinary", descriptor("Sampler0", 0));
        ShaderInstance s = new ShaderInstance("ordinary", p);
        List<String> standard = List.of("MODEL_VIEW_MATRIX", "PROJECTION_MATRIX", "INVERSE_VIEW_ROTATION_MATRIX", "TEXTURE_MATRIX", "SCREEN_SIZE", "COLOR_MODULATOR", "LIGHT0_DIRECTION", "LIGHT1_DIRECTION", "GLINT_ALPHA", "FOG_START", "FOG_END", "FOG_COLOR", "FOG_SHAPE", "LINE_WIDTH", "GAME_TIME");
        for (String field : standard) ShaderInstanceM.class.getField(field).set(s, new Uniform());
        Uniform custom = new Uniform(); custom.set(99f); s.uniforms.put("Custom", custom);
        VulkanImage fresh = texture(701); texture(702);
        s.setSampler("Sampler0", 702); RenderSystem.setShaderTexture(0, 701); RenderSystem.shader = s;
        Trace.events.clear();
        BufferBuilder.RenderedBuffer data = buffer(3); BufferUploaderM.drawWithShader(data);
        same(RenderSystem.getModelViewMatrix(), s.MODEL_VIEW_MATRIX.value, "ordinary model matrix refreshed");
        same(RenderSystem.getProjectionMatrix(), s.PROJECTION_MATRIX.value, "ordinary projection refreshed");
        same(RenderSystem.getTextureMatrix(), s.TEXTURE_MATRIX.value, "ordinary texture matrix refreshed");
        check(Arrays.equals(RenderSystem.getShaderColor(), (float[]) s.COLOR_MODULATOR.value), "ordinary color refreshed");
        equal(RenderSystem.getShaderGlintAlpha(), s.GLINT_ALPHA.value, "ordinary alpha refreshed");
        equal(RenderSystem.getShaderFogStart(), s.FOG_START.value, "ordinary fog start refreshed");
        equal(RenderSystem.getShaderFogEnd(), s.FOG_END.value, "ordinary fog end refreshed");
        equal(RenderSystem.getShaderGameTime(), s.GAME_TIME.value, "ordinary time refreshed");
        for (String field : standard) check(((Uniform) ShaderInstanceM.class.getField(field).get(s)).writes > 0, field + " refreshed");
        equal(99f, custom.value, "ordinary draw preserves custom uniforms"); equal(1, custom.writes, "custom not written again");
        same(fresh, VTextureSelector.getBoundTexture(0), "ordinary RS sampler overrides stale sampler map");
        equal(12, s.samplers.size(), "vanilla numbered samplers all refreshed");
        same(p, Renderer.getInstance().uploaded, "ordinary pipeline uploaded"); equal(1, data.releases, "ordinary release once");
        int topology = Trace.events.indexOf("topology:4");
        equal(List.of("topology:4", "bind:ordinary", "ubo:ordinary", "draw:ordinary", "release"), Trace.events.subList(topology, Trace.events.size()), "ordinary draw ordering");
    }

    private static void ordinaryHighSamplers() {
        VulkanImage input = texture(715);
        ShaderInstance shader = new ShaderInstance("named", pipeline("named", descriptor("ExtraInput", 15)));
        shader.setSampler("ExtraInput", 715);
        shader.FOG_START = new Uniform();
        shader.FOG_END = new Uniform();
        VRenderSystem.gui = true;
        RenderSystem.shader = shader;
        BufferBuilder.RenderedBuffer data = buffer(3);
        BufferUploaderM.drawWithShader(data);
        same(input, VTextureSelector.getBoundTexture(15), "ordinary draw must retain apply's high-slot image");
        equal(1_000_000.0F, shader.FOG_START.value, "ordinary GUI fog start preserved after migration");
        equal(1_000_001.0F, shader.FOG_END.value, "ordinary GUI fog end preserved after migration");
        equal(1, data.releases, "ordinary high-slot draw release once");
    }

    private static void ordinaryReleasePaths() {
        BufferBuilder.RenderedBuffer empty = buffer(0); BufferUploaderM.drawWithShader(empty); equal(1, empty.releases, "ordinary empty");
        BufferBuilder.RenderedBuffer noShader = buffer(3); BufferUploaderM.drawWithShader(noShader); equal(1, noShader.releases, "ordinary null shader");
        RenderSystem.shader = new ShaderInstance("none", null);
        BufferBuilder.RenderedBuffer none = buffer(3); BufferUploaderM.drawWithShader(none); equal(1, none.releases, "ordinary no pipeline");
        GraphicsPipeline fallback = pipeline("fallback"); PipelineManager.fallback = fallback;
        BufferBuilder.RenderedBuffer fallbackData = buffer(3); BufferUploaderM.drawWithShader(fallbackData);
        same(fallback, Renderer.getInstance().uploaded, "immediate fallback used"); equal(1, fallbackData.releases, "fallback release once");
        PipelineManager.fallback = null;
        VkGlProgram.bound = new VkGlProgram(); VkGlProgram.bound.pipeline = pipeline("program");
        BufferBuilder.RenderedBuffer programData = buffer(3); BufferUploaderM.drawWithShader(programData);
        same(VkGlProgram.bound.pipeline, Renderer.getInstance().uploaded, "bound GL program fallback used"); equal(1, programData.releases, "program fallback release once");
        VkGlProgram.bound = null;
        RenderSystem.shader = new ShaderInstance("throws", pipeline("throws"));
        for (String stage : List.of("state", "bind", "ubo", "draw")) {
            Renderer r = Renderer.getInstance(); BufferBuilder.RenderedBuffer data = buffer(3);
            data.failState = stage.equals("state"); r.failBind = stage.equals("bind"); r.failUbo = stage.equals("ubo"); r.failDraw = stage.equals("draw");
            expectFailure(() -> BufferUploaderM.drawWithShader(data)); equal(1, data.releases, "ordinary " + stage + " exception releases once");
            r.failBind = r.failUbo = r.failDraw = false;
        }
    }

    private static void legacyReleasePaths() {
        LegacyGpuRouting.ENABLED = true;
        BufferBuilder.RenderedBuffer raw = buffer(3), shader = buffer(3);
        BufferUploaderM.draw(raw); BufferUploaderM.drawWithShader(shader);
        equal(1, raw.releases, "legacy raw release"); equal(1, shader.releases, "legacy shader release");
        equal(List.of("legacy", "release", "legacy", "release"), Trace.events, "legacy routes only once each");
    }

    private static void customReleasePaths() {
        net.vulkanmod.integration.opengl.GlProgramRuntime.selected = true;
        BufferBuilder.RenderedBuffer normal = buffer(3);
        BufferUploaderM.draw(normal);
        equal(1, normal.releases, "custom success release once");
        equal(1, net.vulkanmod.integration.opengl.GlProgramRuntime.customDraws, "custom submission once");
        equal(List.of("release"), Trace.events, "custom draw must not fall through stale MC pipeline");
        net.vulkanmod.integration.opengl.GlProgramRuntime.failDraw = true;
        BufferBuilder.RenderedBuffer failure = buffer(3);
        expectFailure(() -> BufferUploaderM.draw(failure));
        equal(1, failure.releases, "custom failure release once");
    }

    private static void customToMinecraft() {
        net.vulkanmod.integration.opengl.GlProgramRuntime.selected = true;
        ShaderInstance shader = new ShaderInstance("mc-owner", pipeline("mc-owner"));
        shader.apply();
        check(!net.vulkanmod.integration.opengl.GlProgramRuntime.selected, "MC apply invalidates custom owner");
        BufferBuilder.RenderedBuffer data = buffer(3);
        BufferUploaderM.draw(data);
        same(shader.getPipeline(), Renderer.getInstance().uploaded, "MC pipeline used after ownership transfer");
        equal(0, net.vulkanmod.integration.opengl.GlProgramRuntime.customDraws, "no custom submission after MC apply");
        equal(1, data.releases, "ownership change release once");
    }

    @SuppressWarnings("unchecked")
    private static java.util.function.Supplier<net.vulkanmod.vulkan.util.MappedBuffer> fragCoordSupplier() throws Exception {
        var method=ShaderInstanceM.class.getDeclaredMethod("vulkanmod$legacyFragCoordSupplier");
        method.setAccessible(true);
        return (java.util.function.Supplier<net.vulkanmod.vulkan.util.MappedBuffer>)method.invoke(null);
    }

    private static void coordinateValues(java.util.function.Supplier<net.vulkanmod.vulkan.util.MappedBuffer> supplier,
                                         float offset,float scale,String message) {
        var buffer=supplier.get();
        check(buffer.buffer.capacity()>=2*Float.BYTES,message+" has two packed floats");
        equal(offset,buffer.getFloat(0),message+" Y offset");
        equal(scale,buffer.getFloat(Float.BYTES),message+" Y scale");
    }

    private static void legacyFragCoordSupplier() throws Exception {
        Renderer renderer=Renderer.getInstance();
        renderer.framebuffer=null;
        // Creation is lazy with respect to target state; the target is read at each get().
        var supplier=fragCoordSupplier();
        expectFailure(()->supplier.get());
        var main=new net.vulkanmod.vulkan.framebuffer.Framebuffer(720,false);
        renderer.framebuffer=main;
        coordinateValues(supplier,720f,-1f,"main target");
        var offscreen=new net.vulkanmod.vulkan.framebuffer.Framebuffer(193,false);
        renderer.framebuffer=offscreen;
        coordinateValues(supplier,193f,-1f,"different offscreen target height");
        offscreen.height=317;
        coordinateValues(supplier,317f,-1f,"same target resized between draws");
        offscreen.glRowOrder=true;
        coordinateValues(supplier,0f,1f,"raw GL row-order target");
        offscreen.height=901;
        coordinateValues(supplier,0f,1f,"raw GL row-order resize stays identity");
        offscreen.glRowOrder=false;
        coordinateValues(supplier,901f,-1f,"row-order flag switched back");
        renderer.framebuffer=main;
        coordinateValues(supplier,720f,-1f,"switch back to main target");
        for(boolean rowOrder:List.of(false,true))for(int height:List.of(0,-1,-40)) {
            renderer.framebuffer=new net.vulkanmod.vulkan.framebuffer.Framebuffer(height,rowOrder);
            expectFailure(()->supplier.get());
        }
        renderer.framebuffer=null;
        expectFailure(()->supplier.get());
        renderer.framebuffer=new net.vulkanmod.vulkan.framebuffer.Framebuffer(111,false);
        coordinateValues(supplier,111f,-1f,"valid target after rejection does not use stale values");
    }

    private static void legacyFragCoordUniformBinding() throws Exception {
        ShaderInstance shader=new ShaderInstance("legacy-coordinates",pipeline("legacy-coordinates"));
        String generated="generatedTransform";
        // A source collision would give the internal field a distinct name; binding uses the exact generated name.
        var internal=new net.vulkanmod.vulkan.shader.layout.Uniform(generated,"vec2");
        var ordinary=new net.vulkanmod.vulkan.shader.layout.Uniform(generated+"_source","vec2");
        var missing=new net.vulkanmod.vulkan.shader.layout.Uniform("UnknownUniform","vec2");
        shader.uniforms.put(generated+"_source",new Uniform());
        var ubo=new net.vulkanmod.vulkan.shader.descriptor.UBO(internal,ordinary,missing);
        var method=ShaderInstanceM.class.getDeclaredMethod("vulkanmod$setUniformSuppliers",net.vulkanmod.vulkan.shader.descriptor.UBO.class,String.class);
        method.setAccessible(true);method.invoke(shader,ubo,generated);
        check(internal.supplier!=null,"generated coordinate field receives real private supplier");
        check(ordinary.supplier!=null,"ordinary source uniform keeps standard binding");
        equal(null,missing.supplier,"unrecognized non-generated field is not assigned coordinate transform");
        Renderer.getInstance().framebuffer=new net.vulkanmod.vulkan.framebuffer.Framebuffer(479,false);
        coordinateValues(internal.supplier,479f,-1f,"bound generated field");
        Renderer.getInstance().framebuffer=new net.vulkanmod.vulkan.framebuffer.Framebuffer(64,true);
        coordinateValues(internal.supplier,0f,1f,"bound generated field follows current raw target");
        var disabled=new net.vulkanmod.vulkan.shader.layout.Uniform("UnusedTransform","vec2");
        method.invoke(shader,new net.vulkanmod.vulkan.shader.descriptor.UBO(disabled),null);
        equal(null,disabled.supplier,"null generated-name opt-out does not bind coordinate supplier");
    }

    private static void arrayUniforms() throws Exception {
        class Cached extends Uniform implements net.vulkanmod.interfaces.ArrayUniform {
            Object cache;
            boolean transpose;
            public Object vulkanmod$values() { return cache; }
            public boolean vulkanmod$transpose() { return transpose; }
            public java.nio.FloatBuffer getFloatBuffer() { throw new AssertionError("no float buffer"); }
            public java.nio.IntBuffer getIntBuffer() { throw new AssertionError("no int buffer"); }
        }
        var shader = new ShaderInstance("cached", pipeline("cached"));
        var matrix = new net.vulkanmod.vulkan.shader.layout.Uniform("UVs", "mat2");
        var flag = new net.vulkanmod.vulkan.shader.layout.Uniform("hurt", "int");
        matrix.getInfo().size = 16;
        flag.getInfo().size = 1;
        Cached uv = new Cached(), hurt = new Cached();
        shader.uniforms.put("UVs", uv);
        shader.uniforms.put("hurt", hurt);
        var method = ShaderInstanceM.class.getDeclaredMethod("vulkanmod$setUniformSuppliers",
                net.vulkanmod.vulkan.shader.descriptor.UBO.class, String.class);
        method.setAccessible(true);
        method.invoke(shader, new net.vulkanmod.vulkan.shader.descriptor.UBO(matrix, flag), null);
        equal(0f, matrix.supplier.get().getFloat(0), "uninitialized cache");
        uv.cache = new float[]{1, 2, 3, 4, 5, 6, 7, 8};
        equal(2f, matrix.supplier.get().getFloat(4), "column-major");
        uv.transpose = true;
        equal(7f, matrix.supplier.get().getFloat(20), "transpose each matrix");
        uv.cache = new float[]{8, 7, 6, 5, 4, 3, 2, 1};
        equal(6f, matrix.supplier.get().getFloat(4), "replacement cache");
        hurt.cache = new int[]{41};
        equal(41, flag.supplier.get().buffer.getInt(0), "integer data");
    }

    private static void closeOnce() {
        GraphicsPipeline p = pipeline("close"); ShaderInstance s = new ShaderInstance("close", p);
        s.close(); s.close(); equal(1, p.cleanups, "close idempotent cleanup"); equal(null, s.getPipeline(), "closed shader no longer owns pipeline");
    }

    private static void expectFailure(Runnable action) {
        try { action.run(); } catch (IllegalStateException expected) { return; }
        throw new AssertionError("Expected injected renderer failure");
    }
    private static void same(Object expected, Object actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": expected same " + expected + ", got " + actual);
    }
    private static void equal(Object expected, Object actual, String message) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
}
