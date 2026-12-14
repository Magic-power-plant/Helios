package net.vulkanmod.vulkan;

import net.vulkanmod.integration.opengl.GlCompatState;

/** Fixed-function state written behind GlStateManager's cache; restore after a scoped draw. */
public record DrawState(boolean blend, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha,
                        boolean depthTest, int depthFunc, boolean depthWrite,
                        boolean red, boolean green, boolean blue, boolean alpha, boolean cull,
                        int topology, int equationRgb, int equationAlpha,
                        GlCompatState.IndexedColorState indexedColorState,
                         net.vulkanmod.integration.opengl.GlSmallState.Snapshot smallState) {
    public DrawState {
        if (indexedColorState == null) indexedColorState = uniformIndexedColor(blend, red, green, blue, alpha);
    }

    /** Preserve the prior indexed-state constructor for existing callers. */
    public DrawState(boolean blend, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha,
                     boolean depthTest, int depthFunc, boolean depthWrite,
                     boolean red, boolean green, boolean blue, boolean alpha, boolean cull,
                     int topology, int equationRgb, int equationAlpha,
                     GlCompatState.IndexedColorState indexedColorState) {
        this(blend, srcRgb, dstRgb, srcAlpha, dstAlpha, depthTest, depthFunc, depthWrite,
                red, green, blue, alpha, cull, topology, equationRgb, equationAlpha, indexedColorState, null);
    }

    /** Preserves the original scalar-state constructor for legacy callers. */
    public DrawState(boolean blend, int srcRgb, int dstRgb, int srcAlpha, int dstAlpha,
                     boolean depthTest, int depthFunc, boolean depthWrite,
                     boolean red, boolean green, boolean blue, boolean alpha, boolean cull,
                     int topology, int equationRgb, int equationAlpha) {
        this(blend, srcRgb, dstRgb, srcAlpha, dstAlpha, depthTest, depthFunc, depthWrite,
                red, green, blue, alpha, cull, topology, equationRgb, equationAlpha, null);
    }

    private static GlCompatState.IndexedColorState uniformIndexedColor(boolean blend, boolean red,
            boolean green, boolean blue, boolean alpha) {
        int mask = (red ? 1 : 0) | (green ? 2 : 0) | (blue ? 4 : 0) | (alpha ? 8 : 0);
        return new GlCompatState.IndexedColorState(java.util.Collections.nCopies(8, blend),
                java.util.Collections.nCopies(8, mask));
    }
    public static DrawState capture() {
        GlCompatState state = VRenderSystem.getCompatState();
        return new DrawState(state.blendEnabled(), state.blendSrcRgb(), state.blendDstRgb(),
                state.blendSrcAlpha(), state.blendDstAlpha(), state.depthTestEnabled(), state.depthCompareFunction(),
                state.depthWriteMask(), state.colorMaskRed(), state.colorMaskGreen(), state.colorMaskBlue(),
                state.colorMaskAlpha(), state.cullEnabled(), VRenderSystem.topology,
                state.blendEquationRgb(), state.blendEquationAlpha(), state.indexedColorState(), VRenderSystem.captureSmallState());
    }

    public void restore() {
        VRenderSystem.blendFuncSeparate(this.srcRgb, this.dstRgb, this.srcAlpha, this.dstAlpha);
        VRenderSystem.blendOpSeparate(this.equationRgb, this.equationAlpha);
        VRenderSystem.depthFunc(this.depthFunc);
        VRenderSystem.depthMask(this.depthWrite);
        VRenderSystem.colorMask(this.red, this.green, this.blue, this.alpha);
        if (this.blend) VRenderSystem.enableBlend(); else VRenderSystem.disableBlend();
        if (this.depthTest) VRenderSystem.enableDepthTest(); else VRenderSystem.disableDepthTest();
        if (this.cull) VRenderSystem.enableCull(); else VRenderSystem.disableCull();
        VRenderSystem.restorePrimitiveTopology(this.topology);
        // Global blend/colorMask setters above replace every index. Restore the
        // captured per-attachment values last, including the legacy index-zero backend.
        VRenderSystem.restoreIndexedColorState(this.indexedColorState);
        if (this.smallState != null) VRenderSystem.restoreSmallState(this.smallState);
    }
}
