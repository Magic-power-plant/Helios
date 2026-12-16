package net.vulkanmod.dev;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.vulkanmod.Initializer;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.integration.render.GuiBufferSourceAccess;
import net.vulkanmod.integration.render.GuiEntityRenderState;
import net.vulkanmod.integration.render.GuiItemRenderState;
import net.vulkanmod.integration.render.GuiRenderBatchState;
import net.vulkanmod.integration.render.RenderStateSnapshot;
import net.vulkanmod.vulkan.VRenderSystem;
import org.joml.Vector3f;

/** Uses real transformed BufferSources; test batches inspect draw state and release vertices without drawing pixels. */
public final class GuiBatchRuntimeProbe {
    private static boolean complete;
    private static int cases;
    private GuiBatchRuntimeProbe() { }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (complete || minecraft.getOverlay() != null) return;
        complete = true;
        try {
            if (BackendSelection.isOpenGl()) {
                require(!(source() instanceof GuiBufferSourceAccess), "OpenGL BufferSource has Vulkan GUI adapter");
                pass("opengl_adapter_absent");
            } else {
                runVulkan();
                // Also exercise the independent ItemRenderer boundary.
                if (RenderStateValidation.enabled()) {
                    long before = RenderStateValidation.boundaryChecks();
                    new GuiGraphics(minecraft, source()).renderItem(new ItemStack(Items.STONE), 0, 0);
                    require(RenderStateValidation.boundaryChecks() > before, "GUI item boundary not applied");
                    pass("independent_item_boundary");
                }
            }
            Initializer.LOGGER.info("GUI_BATCH_PROBE_PASS backend={} cases={}",
                    BackendSelection.isOpenGl() ? "opengl" : "vulkan", cases);
        } catch (RuntimeException | Error failure) {
            Initializer.LOGGER.error("GUI_BATCH_PROBE_FAIL cases={}", cases, failure);
            throw failure;
        } finally {
            if (Boolean.getBoolean("vulkanmod.devGuiBatchProbeExit")) minecraft.stop();
        }
    }

    private static void runVulkan() {
        RenderStateSnapshot saved = RenderStateSnapshot.capture();
        try {
            RenderSystem.setShaderColor(.25f, .5f, .75f, .4f);
            RenderStateSnapshot caller = RenderStateSnapshot.capture();
            var a = source();
            var b = source();
            var batches = access(a).vulkanmod$guiBatches();
            var item = type("item", () -> checkColor(1, 1, 1, 1));
            try (var boundary = GuiItemRenderState.begin(true)) { quad(a.getBuffer(item)); }
            require(batches.pendingBatchCount() == 1, "A pending missing");
            b.endBatch();
            require(batches.pendingBatchCount() == 1, "B consumed A pending");
            a.endBatch();
            checkState(caller);
            require(batches.pendingBatchCount() == 0, "A did not consume pending");
            pass("two_sources");

            try (var outer = GuiItemRenderState.begin(true)) {
                try (var inner = GuiItemRenderState.begin(false)) { quad(a.getBuffer(item)); }
            }
            checkState(caller);
            a.endBatch();
            checkState(caller);
            pass("nested_items_restore_S");

            var lit = type("entity", () -> {
                require(VRenderSystem.lightDirection0.getFloat(0) == .125f,
                        "entity lighting captured before dedicated setup");
                require(VRenderSystem.getCompatState().depthTestEnabled(), "full flush overwrote entity preparation");
            });
            try (var entity = GuiEntityRenderState.begin()) {
                RenderSystem.setShaderLights(new Vector3f(.125f, .25f, .5f), new Vector3f(.75f, .5f, .25f));
                quad(a.getBuffer(lit));
                RenderSystem.setShaderLights(new Vector3f(-1, -2, -3), new Vector3f(-4, -5, -6));
                new GuiGraphics(Minecraft.getInstance(), a).flush();
            }
            require(batches.pendingBatchCount() == 0, "ghost entity pending");
            b.endBatch();
            checkState(caller);
            pass("entity_internal_flush_no_ghost");

            for (boolean typed : new boolean[]{false, true}) {
                RenderType[] recursive = new RenderType[1];
                recursive[0] = type("reentrant_" + typed, () -> {
                    if (typed) a.endBatch(recursive[0]); else a.endBatch();
                });
                try (var boundary = GuiItemRenderState.begin(true)) { quad(a.getBuffer(recursive[0])); }
                if (typed) a.endBatch(recursive[0]); else a.endBatch();
                require(batches.flushDepth() == 0 && GuiRenderBatchState.totalFlushDepth() == 0, "reentrant depth leaked");
                checkState(caller);
                pass(typed ? "typed_typed_reentry" : "full_full_reentry");
            }

            var bad = type("throws", () -> { throw new ProbeFailure(); });
            try (var boundary = GuiItemRenderState.begin(true)) { quad(a.getBuffer(bad)); }
            try {
                a.endBatch();
                throw new IllegalStateException("throwing RenderType was not invoked");
            } catch (ProbeFailure expected) { }
            checkState(caller);
            require(batches.pendingBatchCount() == 0 && batches.flushDepth() == 0, "throwing flush leaked");
            // Reuse the same source, not a fresh object: failed builders must be usable again.
            try (var boundary = GuiItemRenderState.begin(true)) { quad(a.getBuffer(item)); }
            a.endBatch();
            checkState(caller);
            pass("throwing_draw_recovery");

            try (var tooltip = GuiItemRenderState.beginTooltipOverlay()) {
                try {
                    try (var boundary = GuiItemRenderState.begin(false)) {
                        try { quad(a.getBuffer(item)); throw new ProbeFailure(); }
                        catch (ProbeFailure failure) { boundary.failed(); throw failure; }
                    }
                } catch (ProbeFailure failure) { tooltip.failed(); }
            }
            require(batches.pendingBatchCount() == 0 && GuiItemRenderState.tooltipDepth() == 0
                    && GuiItemRenderState.activeBoundaryDepth() == 0, "throwing renderer leaked");
            checkState(caller);
            pass("throwing_boundary_and_tooltip");
            var emptyType = type("empty", () -> checkState(caller));
            try (var empty = GuiItemRenderState.begin(false)) { a.getBuffer(emptyType); }
            require(batches.pendingBatchCount() == 0, "empty renderer left pending");
            a.endBatch();
            checkState(caller);
            pass("empty_renderer");
            checkColor(.25f, .5f, .75f, .4f);
            pass("canonical_color");
            checkAdjacentFills();
            checkState(caller);
            pass("adjacent_fills_and_recovery");
            checkBlockTint(net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
            checkBlockTint(net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState());
            pass("single_block_tint");
        } finally {
            saved.restore();
        }
    }

    private static void checkAdjacentFills() {
        class CountingBuilder extends BufferBuilder {
            int draws;
            int vertices;
            boolean fail;

            CountingBuilder() { super(256); }

            @Override public void endVertex() {
                super.endVertex();
                if (fail) throw new ProbeFailure();
            }

            @Override public RenderedBuffer end() {
                var result = super.end();
                draws++;
                vertices = result.drawState().vertexCount();
                return result;
            }
        }
        var builder = new CountingBuilder();
        var source = MultiBufferSource.immediate(builder);
        var graphics = new GuiGraphics(Minecraft.getInstance(), source);
        graphics.renderOutline(0, 0, 12, 12, 0x80FFFFFF);
        require(builder.draws == 1 && builder.vertices == 16, "outline did not form one ordered batch");
        graphics.flush();
        require(access(source).vulkanmod$isIdle(), "empty flush left a live batch");
        builder.fail = true;
        try {
            graphics.renderOutline(0, 0, 12, 12, 0x80FFFFFF);
            throw new IllegalStateException("outline failure suppressed");
        } catch (ProbeFailure expected) {
            require(access(source).vulkanmod$isIdle(), "failed outline left geometry");
        }
        builder.fail = false;
        graphics.fill(0, 0, 1, 1, 0x80FFFFFF);
        require(builder.draws == 2 && builder.vertices == 4, "unmanaged fill did not recover");
    }

    private static void checkBlockTint(net.minecraft.world.level.block.state.BlockState state) {
        Minecraft minecraft = Minecraft.getInstance();
        int expected = minecraft.getBlockColors().getColor(state, null, null, 0);
        require((expected & 0xFFFFFF) != 0xFFFFFF, "tint fixture must have a non-white block color");
        BufferBuilder vertices = new BufferBuilder(256);
        vertices.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        minecraft.getBlockRenderer().renderSingleBlock(state, new com.mojang.blaze3d.vertex.PoseStack(),
                ignored -> vertices, 15728880, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                net.minecraftforge.client.model.data.ModelData.EMPTY, null);
        BufferBuilder.RenderedBuffer result = vertices.end();
        try {
            var data = result.vertexBuffer();
            int stride = DefaultVertexFormat.NEW_ENTITY.getVertexSize();
            boolean found = false;
            for (int offset = 0; offset + stride <= data.remaining(); offset += stride) {
                // 1.20.1 NEW_ENTITY is position (12 bytes), RGBA, UV, overlay, light, normal.
                int r = data.get(offset + 12) & 255;
                int g = data.get(offset + 13) & 255;
                int b = data.get(offset + 14) & 255;
                if (Math.abs(r - ((expected >> 16) & 255)) <= 1
                        && Math.abs(g - ((expected >> 8) & 255)) <= 1
                        && Math.abs(b - (expected & 255)) <= 1) found = true;
            }
            require(found, "renderSingleBlock lost tint for " + state);
        } finally {
            result.release();
        }
    }

    private static MultiBufferSource.BufferSource source() { return MultiBufferSource.immediate(new BufferBuilder(256)); }
    private static GuiBufferSourceAccess access(MultiBufferSource.BufferSource source) {
        require(source instanceof GuiBufferSourceAccess, "Vulkan BufferSource GUI mixin missing");
        return (GuiBufferSourceAccess) source;
    }
    private static RenderType type(String name, Runnable inspect) {
        return new RenderType("gui_probe_" + name, DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS,
                256, false, false, () -> { }, () -> { }) {
            @Override public void end(BufferBuilder builder, VertexSorting sorting) {
                inspect.run();
                builder.end().release();
            }
        };
    }
    private static void quad(VertexConsumer consumer) {
        for (int i = 0; i < 4; i++) consumer.vertex(i & 1, (i >> 1) & 1, 0).color(255, 255, 255, 255).endVertex();
    }
    private static void checkState(RenderStateSnapshot expected) {
        String differences = expected.state().differences(RenderStateSnapshot.capture().state());
        require(differences.isEmpty(), "caller state: " + differences);
    }
    private static void checkColor(float r, float g, float b, float a) {
        float[] expected = {r, g, b, a};
        float[] array = RenderSystem.getShaderColor();
        for (int i = 0; i < 4; i++) require(array[i] == expected[i]
                && VRenderSystem.getShaderColor().getFloat(i * 4) == expected[i], "color arrays disagree at " + i);
    }
    private static void pass(String name) {
        cases++;
        Initializer.LOGGER.info("GUI_BATCH_PROBE_CASE_PASS name={}", name);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
    private static final class ProbeFailure extends RuntimeException { }
}
