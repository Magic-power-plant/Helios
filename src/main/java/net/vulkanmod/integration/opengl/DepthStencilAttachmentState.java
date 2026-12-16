package net.vulkanmod.integration.opengl;

/** Immutable Vulkan-facing depth/stencil state derived from the canonical GL state. */
public final class DepthStencilAttachmentState {
    private final boolean depthTestEnable;
    private final boolean depthWriteEnable;
    private final int depthCompareOp;
    private final boolean stencilTestEnable;
    private final StencilFaceState front;
    private final StencilFaceState back;

    private DepthStencilAttachmentState(boolean depthTestEnable, boolean depthWriteEnable, int depthCompareOp,
                                        boolean stencilTestEnable, StencilFaceState front, StencilFaceState back) {
        this.depthTestEnable = depthTestEnable;
        this.depthWriteEnable = depthWriteEnable;
        this.depthCompareOp = depthCompareOp;
        this.stencilTestEnable = stencilTestEnable;
        this.front = front;
        this.back = back;
    }

    public static DepthStencilAttachmentState from(GlCompatState state) {
        return new DepthStencilAttachmentState(
                state.depthTestEnabled(),
                state.depthWriteMask(),
                StencilTranslations.compareOp(state.depthCompareFunction()),
                state.stencilTestEnabled(),
                StencilFaceState.from(state.frontStencil()),
                StencilFaceState.from(state.backStencil()));
    }

    public boolean depthTestEnable() { return depthTestEnable; }
    public boolean depthWriteEnable() { return depthWriteEnable; }
    public int depthCompareOp() { return depthCompareOp; }
    public boolean stencilTestEnable() { return stencilTestEnable; }
    public StencilFaceState front() { return front; }
    public StencilFaceState back() { return back; }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof DepthStencilAttachmentState that)) return false;
        return depthTestEnable == that.depthTestEnable
                && depthWriteEnable == that.depthWriteEnable
                && depthCompareOp == that.depthCompareOp
                && stencilTestEnable == that.stencilTestEnable
                && front.equals(that.front)
                && back.equals(that.back);
    }

    @Override
    public int hashCode() {
        int result = 31 + Boolean.hashCode(depthTestEnable);
        result = 31 * result + Boolean.hashCode(depthWriteEnable);
        result = 31 * result + depthCompareOp;
        result = 31 * result + Boolean.hashCode(stencilTestEnable);
        result = 31 * result + front.hashCode();
        return 31 * result + back.hashCode();
    }

    public record StencilFaceState(int compareOp, int failOp, int passOp, int depthFailOp,
                                   int compareMask, int writeMask, int reference) {
        private static StencilFaceState from(GlCompatState.StencilFaceState state) {
            return new StencilFaceState(
                    StencilTranslations.compareOp(state.compareFunction()),
                    StencilTranslations.stencilOp(state.failOperation()),
                    StencilTranslations.stencilOp(state.passOperation()),
                    StencilTranslations.stencilOp(state.depthFailOperation()),
                    state.compareMask(),
                    state.writeMask(),
                    state.reference());
        }
    }
}
