package net.vulkanmod.integration.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.integration.opengl.GlCompatState;
import net.vulkanmod.vulkan.VRenderSystem;
import org.joml.Vector3f;

import java.util.Objects;

/**
 * Immutable value object for the renderer state owned by a GUI/item/entity boundary.
 *
 * <p>The value object is deliberately independent from Vulkan command recording. Runtime
 * adapters capture it from the canonical state and restore it through semantic setters;
 * pure tests can exercise the same copy/nesting/deferred contracts without a GPU.</p>
 */
public final class RenderStateSnapshot {
    private final State state;

    private RenderStateSnapshot(State state) {
        this.state = state;
    }

    public static RenderStateSnapshot capture(State state) {
        return new RenderStateSnapshot(Objects.requireNonNull(state, "state"));
    }

    public enum Profile {
        GUI_ROOT,
        GUI_ITEM,
        TOOLTIP,
        GUI_ENTITY,
        CUSTOM_RENDERER
    }

    /** Capture only render-thread-owned draw state; framebuffer contents and matrix stacks are excluded. */
    public static RenderStateSnapshot capture() {
        return capture(Profile.GUI_ROOT);
    }

    public static RenderStateSnapshot capture(Profile profile) {
        Objects.requireNonNull(profile, "profile");
        return new RenderStateSnapshot(new State(VRenderSystem.getCompatState()));
    }

    private static StencilFaceState toSnapshot(GlCompatState.StencilFaceState state) {
        return new StencilFaceState(state.compareFunction(), state.reference(), state.compareMask(), state.writeMask(),
                state.failOperation(), state.depthFailOperation(), state.passOperation());
    }

    private static LightDirection toLight(net.vulkanmod.vulkan.util.MappedBuffer buffer) {
        return new LightDirection(buffer.getFloat(0), buffer.getFloat(4), buffer.getFloat(8));
    }

    public State state() {
        return state;
    }

    public void restore(StateRestorer restorer) {
        Objects.requireNonNull(restorer, "restorer").restore(state());
    }

    /** Restore through the renderer's semantic state APIs on the render thread. */
    public void restore() {
        State value = state;
        VRenderSystem.setGuiRenderPass(value.guiRenderPass());
        RenderSystem.setShaderColor(value.shaderColor().red(), value.shaderColor().green(),
                value.shaderColor().blue(), value.shaderColor().alpha());
        RenderSystem.setShaderTexture(0, value.shaderTexture0());
        RenderSystem.setShaderTexture(1, value.shaderTexture1());
        RenderSystem.setShaderLights(new Vector3f(value.light0().x(), value.light0().y(), value.light0().z()),
                new Vector3f(value.light1().x(), value.light1().y(), value.light1().z()));

        if (value.blendEnabled()) VRenderSystem.enableBlend(); else VRenderSystem.disableBlend();
        VRenderSystem.blendFuncSeparate(value.blendSrcRgb(), value.blendDstRgb(),
                value.blendSrcAlpha(), value.blendDstAlpha());
        VRenderSystem.blendOpSeparate(value.blendEquationRgb(), value.blendEquationAlpha());

        if (value.depthTestEnabled()) VRenderSystem.enableDepthTest(); else VRenderSystem.disableDepthTest();
        VRenderSystem.depthMask(value.depthWriteMask());
        VRenderSystem.depthFunc(value.depthCompareFunction());

        restoreStencil(value.frontStencil(), org.lwjgl.opengl.GL11.GL_FRONT);
        restoreStencil(value.backStencil(), org.lwjgl.opengl.GL11.GL_BACK);
        if (value.stencilTestEnabled()) {
            VRenderSystem.enableCapability(org.lwjgl.opengl.GL11.GL_STENCIL_TEST);
        } else {
            VRenderSystem.disableCapability(org.lwjgl.opengl.GL11.GL_STENCIL_TEST);
        }

        VRenderSystem.setCullFace(value.cullFace());
        VRenderSystem.setFrontFace(value.frontFace());
        if (value.cullEnabled()) VRenderSystem.enableCull(); else VRenderSystem.disableCull();
        VRenderSystem.setPolygonModeGL(value.polygonMode());
        VRenderSystem.polygonOffset(value.polygonOffsetFactor(), value.polygonOffsetUnits());
        if (value.polygonOffsetEnabled()) VRenderSystem.enablePolygonOffset(); else VRenderSystem.disablePolygonOffset();

        VRenderSystem.colorMask(value.colorMaskRed(), value.colorMaskGreen(), value.colorMaskBlue(), value.colorMaskAlpha());
        VRenderSystem.logicOp(value.logicOpFunction());
        if (value.logicOpEnabled()) VRenderSystem.enableColorLogicOp(); else VRenderSystem.disableColorLogicOp();

        VRenderSystem.restorePrimitiveTopology(value.topology());
        VRenderSystem.setViewport(value.viewportX(), value.viewportY(), value.viewportWidth(), value.viewportHeight());
        VRenderSystem.setScissorBox(value.scissorX(), value.scissorY(), value.scissorWidth(), value.scissorHeight());
        if (value.scissorEnabled()) VRenderSystem.enableScissor(); else VRenderSystem.disableScissor();
        // Restore after all generic setters, which intentionally broadcast to every draw buffer.
        VRenderSystem.restoreIndexedColorState(value.indexedColorState());
        if (value.smallState() != null) VRenderSystem.restoreSmallState(value.smallState());
    }

    private static void restoreStencil(StencilFaceState state, int face) {
        VRenderSystem.stencilFuncSeparate(face, state.compareFunction(), state.reference(), state.compareMask());
        VRenderSystem.stencilMaskSeparate(face, state.writeMask());
        VRenderSystem.stencilOpSeparate(face, state.failOperation(), state.depthFailOperation(), state.passOperation());
    }

    public interface StateRestorer {
        void restore(State state);
    }

    public enum DeferredKind {
        ITEM,
        ENTITY
    }

    /** Small pure model used to specify BufferSource deferred-state ownership. */
    public static final class DeferredDrawModel {
        private Pending pending;
        private RenderStateSnapshot.State currentState;
        private int depth;
        private int flushDepth;

        public void begin(DeferredKind kind, State callerState, State preparedState) {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(callerState, "callerState");
            Objects.requireNonNull(preparedState, "preparedState");
            if (pending == null) {
                pending = new Pending(kind, callerState, preparedState, 1);
            } else if (pending.kind == kind
                    && pending.caller.equals(callerState)
                    && pending.prepared.equals(preparedState)) {
                pending = new Pending(kind, callerState, preparedState, pending.count + 1);
            } else {
                throw new IllegalStateException("different deferred draw state is already pending");
            }
            currentState = callerState;
            depth++;
        }

        public State currentState() {
            return currentState;
        }

        public boolean hasPending() {
            return pending != null;
        }

        public int pendingCount() {
            return pending == null ? 0 : pending.count;
        }

        public State prepareForFlush(State callerState) {
            if (pending == null) {
                return callerState;
            }
            if (!pending.caller.equals(callerState)) {
                throw new IllegalStateException("deferred draw caller state changed before flush");
            }
            currentState = pending.prepared;
            return pending.prepared;
        }

        public State finishFlush() {
            if (pending == null) {
                return currentState;
            }
            State caller = pending.caller;
            pending = null;
            currentState = caller;
            depth = 0;
            return caller;
        }

        public boolean enterFullFlush() {
            if (flushDepth != 0) {
                return false;
            }
            flushDepth = 1;
            return true;
        }

        public boolean enterTypedFlush() {
            if (flushDepth != 0) {
                return false;
            }
            flushDepth = 1;
            return true;
        }

        public void exitFlush() {
            if (flushDepth == 0) {
                throw new IllegalStateException("deferred flush underflow");
            }
            flushDepth = 0;
        }

        public void abortPending() {
            pending = null;
            currentState = null;
            depth = 0;
            flushDepth = 0;
        }

        public int depth() {
            return depth;
        }

        private record Pending(DeferredKind kind, State caller, State prepared, int count) {
        }
    }

    public record Color(float red, float green, float blue, float alpha) {
    }

    public record StencilFaceState(int compareFunction, int reference, int compareMask, int writeMask,
                                   int failOperation, int depthFailOperation, int passOperation) {
    }

    public record LightDirection(float x, float y, float z) {
    }

    /** Immutable state payload. Fields are intentionally limited to draw-state ownership. */
    public static final class State {
        private final boolean blendEnabled;
        private final GlCompatState.IndexedColorState indexedColorState;
        private final int blendSrcRgb;
        private final int blendDstRgb;
        private final int blendSrcAlpha;
        private final int blendDstAlpha;
        private final int blendEquationRgb;
        private final int blendEquationAlpha;
        private final boolean depthTestEnabled;
        private final boolean depthWriteMask;
        private final int depthCompareFunction;
        private final boolean stencilTestEnabled;
        private final StencilFaceState frontStencil;
        private final StencilFaceState backStencil;
        private final boolean cullEnabled;
        private final int cullFace;
        private final int frontFace;
        private final int polygonMode;
        private final boolean polygonOffsetEnabled;
        private final float polygonOffsetFactor;
        private final float polygonOffsetUnits;
        private final boolean colorMaskRed;
        private final boolean colorMaskGreen;
        private final boolean colorMaskBlue;
        private final boolean colorMaskAlpha;
        private final boolean logicOpEnabled;
        private final int logicOpFunction;
        private final boolean scissorEnabled;
        private final int scissorX;
        private final int scissorY;
        private final int scissorWidth;
        private final int scissorHeight;
        private final int viewportX;
        private final int viewportY;
        private final int viewportWidth;
        private final int viewportHeight;
        private final Color shaderColor;
        private final int shaderTexture0;
        private final int shaderTexture1;
        private final LightDirection light0;
        private final LightDirection light1;
        private final boolean guiRenderPass;
        private final int topology;
        private final net.vulkanmod.integration.opengl.GlSmallState.Snapshot smallState;

        /** Render-thread capture writes the immutable payload directly, including indexed scalar aliases. */
        private State(GlCompatState compat) {
            indexedColorState = compat.indexedColorState();
            blendEnabled = indexedColorState.blend(0);
            blendSrcRgb = compat.blendSrcRgb();
            blendDstRgb = compat.blendDstRgb();
            blendSrcAlpha = compat.blendSrcAlpha();
            blendDstAlpha = compat.blendDstAlpha();
            blendEquationRgb = compat.blendEquationRgb();
            blendEquationAlpha = compat.blendEquationAlpha();
            depthTestEnabled = compat.depthTestEnabled();
            depthWriteMask = compat.depthWriteMask();
            depthCompareFunction = compat.depthCompareFunction();
            stencilTestEnabled = compat.stencilTestEnabled();
            frontStencil = toSnapshot(compat.frontStencil());
            backStencil = compat.frontStencil() == compat.backStencil() ? frontStencil : toSnapshot(compat.backStencil());
            cullEnabled = compat.cullEnabled();
            cullFace = compat.cullFace();
            frontFace = compat.frontFace();
            polygonMode = compat.polygonMode();
            polygonOffsetEnabled = compat.polygonOffsetEnabled();
            polygonOffsetFactor = VRenderSystem.polygonOffsetSlope();
            polygonOffsetUnits = VRenderSystem.polygonOffsetConstant();
            int mask = indexedColorState.mask(0);
            colorMaskRed = (mask & 1) != 0;
            colorMaskGreen = (mask & 2) != 0;
            colorMaskBlue = (mask & 4) != 0;
            colorMaskAlpha = (mask & 8) != 0;
            smallState = VRenderSystem.captureSmallState();
            logicOpEnabled = compat.logicOpEnabled();
            logicOpFunction = compat.logicOpFunction();
            scissorEnabled = compat.scissorEnabled();
            scissorX = compat.scissorX();
            scissorY = compat.scissorY();
            scissorWidth = compat.scissorWidth();
            scissorHeight = compat.scissorHeight();
            viewportX = compat.viewportX();
            viewportY = compat.viewportY();
            viewportWidth = compat.viewportWidth();
            viewportHeight = compat.viewportHeight();
            float[] color = RenderSystem.getShaderColor();
            shaderColor = new Color(color[0], color[1], color[2], color[3]);
            shaderTexture0 = RenderSystem.getShaderTexture(0);
            shaderTexture1 = RenderSystem.getShaderTexture(1);
            light0 = toLight(VRenderSystem.lightDirection0);
            light1 = toLight(VRenderSystem.lightDirection1);
            guiRenderPass = VRenderSystem.isGuiRenderPass();
            topology = VRenderSystem.topology;
        }

        private State(Builder builder) {
            blendEnabled = builder.blendEnabled;
            blendSrcRgb = builder.blendSrcRgb;
            blendDstRgb = builder.blendDstRgb;
            blendSrcAlpha = builder.blendSrcAlpha;
            blendDstAlpha = builder.blendDstAlpha;
            blendEquationRgb = builder.blendEquationRgb;
            blendEquationAlpha = builder.blendEquationAlpha;
            depthTestEnabled = builder.depthTestEnabled;
            depthWriteMask = builder.depthWriteMask;
            depthCompareFunction = builder.depthCompareFunction;
            stencilTestEnabled = builder.stencilTestEnabled;
            frontStencil = builder.frontStencil;
            backStencil = builder.backStencil;
            cullEnabled = builder.cullEnabled;
            cullFace = builder.cullFace;
            frontFace = builder.frontFace;
            polygonMode = builder.polygonMode;
            polygonOffsetEnabled = builder.polygonOffsetEnabled;
            polygonOffsetFactor = builder.polygonOffsetFactor;
            polygonOffsetUnits = builder.polygonOffsetUnits;
            colorMaskRed = builder.colorMaskRed;
            colorMaskGreen = builder.colorMaskGreen;
            colorMaskBlue = builder.colorMaskBlue;
            colorMaskAlpha = builder.colorMaskAlpha;
            int mask = (colorMaskRed ? 1 : 0) | (colorMaskGreen ? 2 : 0)
                    | (colorMaskBlue ? 4 : 0) | (colorMaskAlpha ? 8 : 0);
            indexedColorState = builder.indexedColorState == null
                    ? uniformIndexedColor(blendEnabled, mask)
                    : builder.indexedColorState;
            logicOpEnabled = builder.logicOpEnabled;
            logicOpFunction = builder.logicOpFunction;
            scissorEnabled = builder.scissorEnabled;
            scissorX = builder.scissorX;
            scissorY = builder.scissorY;
            scissorWidth = builder.scissorWidth;
            scissorHeight = builder.scissorHeight;
            viewportX = builder.viewportX;
            viewportY = builder.viewportY;
            viewportWidth = builder.viewportWidth;
            viewportHeight = builder.viewportHeight;
            shaderColor = builder.shaderColor;
            shaderTexture0 = builder.shaderTexture0;
            shaderTexture1 = builder.shaderTexture1;
            light0 = builder.light0;
            light1 = builder.light1;
            guiRenderPass = builder.guiRenderPass;
            topology = builder.topology;
            smallState = builder.smallState;
        }

        private static GlCompatState.IndexedColorState uniformIndexedColor(boolean blend, int mask) {
            return new GlCompatState.IndexedColorState(
                    java.util.Collections.nCopies(8, blend), java.util.Collections.nCopies(8, mask));
        }

        public static Builder builder() {
            return new Builder();
        }

        public Builder toBuilder() {
            return new Builder(this);
        }

        public boolean blendEnabled() { return blendEnabled; }
        public GlCompatState.IndexedColorState indexedColorState() { return indexedColorState; }
        public int blendSrcRgb() { return blendSrcRgb; }
        public int blendDstRgb() { return blendDstRgb; }
        public int blendSrcAlpha() { return blendSrcAlpha; }
        public int blendDstAlpha() { return blendDstAlpha; }
        public int blendEquationRgb() { return blendEquationRgb; }
        public int blendEquationAlpha() { return blendEquationAlpha; }
        public boolean depthTestEnabled() { return depthTestEnabled; }
        public boolean depthWriteMask() { return depthWriteMask; }
        public int depthCompareFunction() { return depthCompareFunction; }
        public boolean stencilTestEnabled() { return stencilTestEnabled; }
        public StencilFaceState frontStencil() { return frontStencil; }
        public StencilFaceState backStencil() { return backStencil; }
        public boolean cullEnabled() { return cullEnabled; }
        public int cullFace() { return cullFace; }
        public int frontFace() { return frontFace; }
        public int polygonMode() { return polygonMode; }
        public boolean polygonOffsetEnabled() { return polygonOffsetEnabled; }
        public float polygonOffsetFactor() { return polygonOffsetFactor; }
        public float polygonOffsetUnits() { return polygonOffsetUnits; }
        public boolean colorMaskRed() { return colorMaskRed; }
        public boolean colorMaskGreen() { return colorMaskGreen; }
        public boolean colorMaskBlue() { return colorMaskBlue; }
        public boolean colorMaskAlpha() { return colorMaskAlpha; }
        public boolean logicOpEnabled() { return logicOpEnabled; }
        public int logicOpFunction() { return logicOpFunction; }
        public boolean scissorEnabled() { return scissorEnabled; }
        public int scissorX() { return scissorX; }
        public int scissorY() { return scissorY; }
        public int scissorWidth() { return scissorWidth; }
        public int scissorHeight() { return scissorHeight; }
        public int viewportX() { return viewportX; }
        public int viewportY() { return viewportY; }
        public int viewportWidth() { return viewportWidth; }
        public int viewportHeight() { return viewportHeight; }
        public Color shaderColor() { return shaderColor; }
        public int shaderTexture0() { return shaderTexture0; }
        public int shaderTexture1() { return shaderTexture1; }
        public LightDirection light0() { return light0; }
        public LightDirection light1() { return light1; }
        public boolean guiRenderPass() { return guiRenderPass; }
        public int topology() { return topology; }
        public net.vulkanmod.integration.opengl.GlSmallState.Snapshot smallState() { return smallState; }

        public String differences(State other) {
            StringBuilder differences = new StringBuilder();
            addDifference(differences, "blendEnabled", blendEnabled, other.blendEnabled);
            addDifference(differences, "indexedColorState", indexedColorState, other.indexedColorState);
            addDifference(differences, "smallState", smallState, other.smallState);
            addDifference(differences, "blendSrcRgb", blendSrcRgb, other.blendSrcRgb);
            addDifference(differences, "blendDstRgb", blendDstRgb, other.blendDstRgb);
            addDifference(differences, "blendSrcAlpha", blendSrcAlpha, other.blendSrcAlpha);
            addDifference(differences, "blendDstAlpha", blendDstAlpha, other.blendDstAlpha);
            addDifference(differences, "blendEquationRgb", blendEquationRgb, other.blendEquationRgb);
            addDifference(differences, "blendEquationAlpha", blendEquationAlpha, other.blendEquationAlpha);
            addDifference(differences, "depthTestEnabled", depthTestEnabled, other.depthTestEnabled);
            addDifference(differences, "depthWriteMask", depthWriteMask, other.depthWriteMask);
            addDifference(differences, "depthCompareFunction", depthCompareFunction, other.depthCompareFunction);
            addDifference(differences, "stencilTestEnabled", stencilTestEnabled, other.stencilTestEnabled);
            addDifference(differences, "frontStencil", frontStencil, other.frontStencil);
            addDifference(differences, "backStencil", backStencil, other.backStencil);
            addDifference(differences, "cullEnabled", cullEnabled, other.cullEnabled);
            addDifference(differences, "cullFace", cullFace, other.cullFace);
            addDifference(differences, "frontFace", frontFace, other.frontFace);
            addDifference(differences, "polygonMode", polygonMode, other.polygonMode);
            addDifference(differences, "polygonOffsetEnabled", polygonOffsetEnabled, other.polygonOffsetEnabled);
            addDifference(differences, "polygonOffsetFactor", polygonOffsetFactor, other.polygonOffsetFactor);
            addDifference(differences, "polygonOffsetUnits", polygonOffsetUnits, other.polygonOffsetUnits);
            addDifference(differences, "colorMaskRed", colorMaskRed, other.colorMaskRed);
            addDifference(differences, "colorMaskGreen", colorMaskGreen, other.colorMaskGreen);
            addDifference(differences, "colorMaskBlue", colorMaskBlue, other.colorMaskBlue);
            addDifference(differences, "colorMaskAlpha", colorMaskAlpha, other.colorMaskAlpha);
            addDifference(differences, "logicOpEnabled", logicOpEnabled, other.logicOpEnabled);
            addDifference(differences, "logicOpFunction", logicOpFunction, other.logicOpFunction);
            addDifference(differences, "scissorEnabled", scissorEnabled, other.scissorEnabled);
            addDifference(differences, "scissorBox", scissorX + "," + scissorY + "," + scissorWidth + "," + scissorHeight,
                    other.scissorX + "," + other.scissorY + "," + other.scissorWidth + "," + other.scissorHeight);
            addDifference(differences, "viewport", viewportX + "," + viewportY + "," + viewportWidth + "," + viewportHeight,
                    other.viewportX + "," + other.viewportY + "," + other.viewportWidth + "," + other.viewportHeight);
            addDifference(differences, "shaderColor", shaderColor, other.shaderColor);
            addDifference(differences, "shaderTexture0", shaderTexture0, other.shaderTexture0);
            addDifference(differences, "shaderTexture1", shaderTexture1, other.shaderTexture1);
            addDifference(differences, "light0", light0, other.light0);
            addDifference(differences, "light1", light1, other.light1);
            addDifference(differences, "guiRenderPass", guiRenderPass, other.guiRenderPass);
            addDifference(differences, "topology", topology, other.topology);
            return differences.toString();
        }

        private static void addDifference(StringBuilder result, String field, Object expected, Object actual) {
            if (!Objects.equals(expected, actual)) {
                if (result.length() != 0) result.append(';');
                result.append(field).append(" expected=").append(expected).append(" actual=").append(actual);
            }
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof State other)) return false;
            return blendEnabled == other.blendEnabled
                    && indexedColorState.equals(other.indexedColorState)
                    && Objects.equals(smallState, other.smallState)
                    && blendSrcRgb == other.blendSrcRgb
                    && blendDstRgb == other.blendDstRgb
                    && blendSrcAlpha == other.blendSrcAlpha
                    && blendDstAlpha == other.blendDstAlpha
                    && blendEquationRgb == other.blendEquationRgb
                    && blendEquationAlpha == other.blendEquationAlpha
                    && depthTestEnabled == other.depthTestEnabled
                    && depthWriteMask == other.depthWriteMask
                    && depthCompareFunction == other.depthCompareFunction
                    && stencilTestEnabled == other.stencilTestEnabled
                    && Objects.equals(frontStencil, other.frontStencil)
                    && Objects.equals(backStencil, other.backStencil)
                    && cullEnabled == other.cullEnabled
                    && cullFace == other.cullFace
                    && frontFace == other.frontFace
                    && polygonMode == other.polygonMode
                    && polygonOffsetEnabled == other.polygonOffsetEnabled
                    && Float.compare(polygonOffsetFactor, other.polygonOffsetFactor) == 0
                    && Float.compare(polygonOffsetUnits, other.polygonOffsetUnits) == 0
                    && colorMaskRed == other.colorMaskRed
                    && colorMaskGreen == other.colorMaskGreen
                    && colorMaskBlue == other.colorMaskBlue
                    && colorMaskAlpha == other.colorMaskAlpha
                    && logicOpEnabled == other.logicOpEnabled
                    && logicOpFunction == other.logicOpFunction
                    && scissorEnabled == other.scissorEnabled
                    && scissorX == other.scissorX
                    && scissorY == other.scissorY
                    && scissorWidth == other.scissorWidth
                    && scissorHeight == other.scissorHeight
                    && viewportX == other.viewportX
                    && viewportY == other.viewportY
                    && viewportWidth == other.viewportWidth
                    && viewportHeight == other.viewportHeight
                    && Objects.equals(shaderColor, other.shaderColor)
                    && shaderTexture0 == other.shaderTexture0
                    && shaderTexture1 == other.shaderTexture1
                    && Objects.equals(light0, other.light0)
                    && Objects.equals(light1, other.light1)
                    && guiRenderPass == other.guiRenderPass
                    && topology == other.topology;
        }

        @Override
        public int hashCode() {
            return Objects.hash(blendEnabled, indexedColorState, smallState, blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha,
                    blendEquationRgb, blendEquationAlpha, depthTestEnabled, depthWriteMask,
                    depthCompareFunction, stencilTestEnabled, frontStencil, backStencil, cullEnabled,
                    cullFace, frontFace, polygonMode, polygonOffsetEnabled, polygonOffsetFactor,
                    polygonOffsetUnits, colorMaskRed, colorMaskGreen, colorMaskBlue, colorMaskAlpha,
                    logicOpEnabled, logicOpFunction, scissorEnabled, scissorX, scissorY, scissorWidth,
                    scissorHeight, viewportX, viewportY, viewportWidth, viewportHeight, shaderColor,
                    shaderTexture0, shaderTexture1, light0, light1, guiRenderPass, topology);
        }

        public static final class Builder {
            private boolean blendEnabled = true;
            private GlCompatState.IndexedColorState indexedColorState;
            private int blendSrcRgb;
            private int blendDstRgb;
            private int blendSrcAlpha;
            private int blendDstAlpha;
            private int blendEquationRgb;
            private int blendEquationAlpha;
            private boolean depthTestEnabled = true;
            private boolean depthWriteMask = true;
            private int depthCompareFunction;
            private boolean stencilTestEnabled;
            private StencilFaceState frontStencil = new StencilFaceState(0, 0, 0, 0, 0, 0, 0);
            private StencilFaceState backStencil = frontStencil;
            private boolean cullEnabled = true;
            private int cullFace;
            private int frontFace;
            private int polygonMode;
            private boolean polygonOffsetEnabled;
            private float polygonOffsetFactor;
            private float polygonOffsetUnits;
            private boolean colorMaskRed = true;
            private boolean colorMaskGreen = true;
            private boolean colorMaskBlue = true;
            private boolean colorMaskAlpha = true;
            private boolean logicOpEnabled;
            private int logicOpFunction;
            private boolean scissorEnabled;
            private int scissorX;
            private int scissorY;
            private int scissorWidth;
            private int scissorHeight;
            private int viewportX;
            private int viewportY;
            private int viewportWidth;
            private int viewportHeight;
            private Color shaderColor = new Color(1, 1, 1, 1);
            private int shaderTexture0;
            private int shaderTexture1;
            private LightDirection light0 = new LightDirection(0, 0, 0);
            private LightDirection light1 = new LightDirection(0, 0, 0);
            private boolean guiRenderPass;
            private int topology;
            private net.vulkanmod.integration.opengl.GlSmallState.Snapshot smallState;

            private Builder() {
            }

            private Builder(State state) {
                blendEnabled = state.blendEnabled;
                indexedColorState = state.indexedColorState;
                blendSrcRgb = state.blendSrcRgb;
                blendDstRgb = state.blendDstRgb;
                blendSrcAlpha = state.blendSrcAlpha;
                blendDstAlpha = state.blendDstAlpha;
                blendEquationRgb = state.blendEquationRgb;
                blendEquationAlpha = state.blendEquationAlpha;
                depthTestEnabled = state.depthTestEnabled;
                depthWriteMask = state.depthWriteMask;
                depthCompareFunction = state.depthCompareFunction;
                stencilTestEnabled = state.stencilTestEnabled;
                frontStencil = state.frontStencil;
                backStencil = state.backStencil;
                cullEnabled = state.cullEnabled;
                cullFace = state.cullFace;
                frontFace = state.frontFace;
                polygonMode = state.polygonMode;
                polygonOffsetEnabled = state.polygonOffsetEnabled;
                polygonOffsetFactor = state.polygonOffsetFactor;
                polygonOffsetUnits = state.polygonOffsetUnits;
                colorMaskRed = state.colorMaskRed;
                colorMaskGreen = state.colorMaskGreen;
                colorMaskBlue = state.colorMaskBlue;
                colorMaskAlpha = state.colorMaskAlpha;
                logicOpEnabled = state.logicOpEnabled;
                logicOpFunction = state.logicOpFunction;
                scissorEnabled = state.scissorEnabled;
                scissorX = state.scissorX;
                scissorY = state.scissorY;
                scissorWidth = state.scissorWidth;
                scissorHeight = state.scissorHeight;
                viewportX = state.viewportX;
                viewportY = state.viewportY;
                viewportWidth = state.viewportWidth;
                viewportHeight = state.viewportHeight;
                shaderColor = state.shaderColor;
                shaderTexture0 = state.shaderTexture0;
                shaderTexture1 = state.shaderTexture1;
                light0 = state.light0;
                light1 = state.light1;
                guiRenderPass = state.guiRenderPass;
                topology = state.topology;
                smallState = state.smallState;
            }

            public Builder blendEnabled(boolean value) {
                blendEnabled = value;
                if (indexedColorState != null) {
                    int blendBits = value ? 0xFF : 0;
                    int maskBits = 0;
                    for (int i = 0; i < 8; i++) maskBits |= indexedColorState.mask(i) << (i * 4);
                    indexedColorState = GlCompatState.IndexedColorState.packed(blendBits, maskBits);
                }
                return this;
            }
            public Builder indexedColorState(GlCompatState.IndexedColorState value) {
                indexedColorState = value;
                if (indexedColorState != null) {
                    // Explicit indexed state wins over preceding generic setters,
                    // including the scalar aliases used by legacy callers.
                    blendEnabled = indexedColorState.blend(0);
                    int mask = indexedColorState.mask(0);
                    colorMaskRed = (mask & 1) != 0; colorMaskGreen = (mask & 2) != 0;
                    colorMaskBlue = (mask & 4) != 0; colorMaskAlpha = (mask & 8) != 0;
                }
                return this;
            }
            /** The captured payload is immutable and owns defensive copies. */
            public Builder smallState(net.vulkanmod.integration.opengl.GlSmallState.Snapshot value) {
                smallState = value;
                return this;
            }
            public Builder blendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
                blendSrcRgb = srcRgb; blendDstRgb = dstRgb; blendSrcAlpha = srcAlpha; blendDstAlpha = dstAlpha;
                return this;
            }
            public Builder blendEquation(int rgb, int alpha) { blendEquationRgb = rgb; blendEquationAlpha = alpha; return this; }
            public Builder depthTestEnabled(boolean value) { depthTestEnabled = value; return this; }
            public Builder depthWriteMask(boolean value) { depthWriteMask = value; return this; }
            public Builder depthCompareFunction(int value) { depthCompareFunction = value; return this; }
            public Builder stencilTestEnabled(boolean value) { stencilTestEnabled = value; return this; }
            public Builder frontStencil(StencilFaceState value) { frontStencil = Objects.requireNonNull(value); return this; }
            public Builder backStencil(StencilFaceState value) { backStencil = Objects.requireNonNull(value); return this; }
            public Builder cullEnabled(boolean value) { cullEnabled = value; return this; }
            public Builder cullFace(int value) { cullFace = value; return this; }
            public Builder frontFace(int value) { frontFace = value; return this; }
            public Builder polygonMode(int value) { polygonMode = value; return this; }
            public Builder polygonOffsetEnabled(boolean value) { polygonOffsetEnabled = value; return this; }
            public Builder polygonOffset(float factor, float units) { polygonOffsetFactor = factor; polygonOffsetUnits = units; return this; }
            public Builder colorMask(boolean red, boolean green, boolean blue, boolean alpha) {
                colorMaskRed = red; colorMaskGreen = green; colorMaskBlue = blue; colorMaskAlpha = alpha;
                if (indexedColorState != null) {
                    int mask = (red ? 1 : 0) | (green ? 2 : 0) | (blue ? 4 : 0) | (alpha ? 8 : 0);
                    int blendBits = 0;
                    for (int i = 0; i < 8; i++) if (indexedColorState.blend(i)) blendBits |= 1 << i;
                    int maskBits = 0;
                    for (int i = 0; i < 8; i++) maskBits |= mask << (i * 4);
                    indexedColorState = GlCompatState.IndexedColorState.packed(blendBits, maskBits);
                }
                return this;
            }
            public Builder logicOpEnabled(boolean value) { logicOpEnabled = value; return this; }
            public Builder logicOpFunction(int value) { logicOpFunction = value; return this; }
            public Builder scissor(boolean enabled, int x, int y, int width, int height) {
                scissorEnabled = enabled; scissorX = x; scissorY = y; scissorWidth = width; scissorHeight = height; return this;
            }
            public Builder viewport(int x, int y, int width, int height) {
                viewportX = x; viewportY = y; viewportWidth = width; viewportHeight = height; return this;
            }
            public Builder shaderColor(float red, float green, float blue, float alpha) {
                shaderColor = new Color(red, green, blue, alpha); return this;
            }
            public Builder shaderTexture(int slot, int value) {
                if (slot == 0) shaderTexture0 = value;
                else if (slot == 1) shaderTexture1 = value;
                else throw new IllegalArgumentException("only shader texture slots 0 and 1 are owned");
                return this;
            }
            public Builder lightDirections(LightDirection first, LightDirection second) {
                light0 = Objects.requireNonNull(first); light1 = Objects.requireNonNull(second); return this;
            }
            public Builder guiRenderPass(boolean value) { guiRenderPass = value; return this; }
            public Builder topology(int value) { topology = value; return this; }
            public State build() { return new State(this); }
        }
    }
}
