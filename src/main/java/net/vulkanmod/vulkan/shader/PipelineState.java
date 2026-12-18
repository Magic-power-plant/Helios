package net.vulkanmod.vulkan.shader;

import net.vulkanmod.integration.opengl.DepthStencilAttachmentState;
import net.vulkanmod.integration.opengl.GlCompatState;
import net.vulkanmod.integration.opengl.RasterStateTranslations;
import net.vulkanmod.integration.opengl.StencilTranslations;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.framebuffer.RenderPass;

import java.util.Arrays;
import java.util.Objects;

import static org.lwjgl.vulkan.VK10.*;

@SuppressWarnings("all")
public class PipelineState {
    private static final int DEFAULT_DEPTH_OP = 515;
//    private static final int DEFAULT_DEPTH_OP = 518;

    public static PipelineState.BlendInfo blendInfo = PipelineState.defaultBlendInfo();
    public static int[] perAttachmentBlendStates;

    /** Whether the current render target stores GL row order; installed at client init; declared before DEFAULT, which reads it. */
    public static java.util.function.BooleanSupplier glRowOrderTarget = () -> false;

    public static final PipelineState DEFAULT = new PipelineState(getAssemblyRasterState(), getBlendState(), getDepthState(),
            getLogicOpState(), VRenderSystem.getColorMask(), null, null,
            DepthStencilAttachmentState.from(VRenderSystem.getCompatState()));

    public static PipelineState currentState = DEFAULT;
    private static final Cache NO_PASS = new Cache();

    /** Owned by the pass so old framebuffer images cannot be retained by a global table. */
    public static final class Cache {
        private static final int BUCKETS = 16;
        private static final int WAYS = 4;
        private final PipelineState[] entries = new PipelineState[BUCKETS * WAYS];

        private PipelineState resolve(RenderPass pass, int raster, int blend, int depth, int logic, int mask) {
            // Only a bucket selector. Even identical packed state can have different MRT overrides or sample masks.
            int key = (((raster * 31 + blend) * 31 + depth) * 31 + logic) * 31 + mask;
            int start = ((key ^ (key >>> 16)) & (BUCKETS - 1)) * WAYS;
            int index = start;
            PipelineState state = null;
            for (; index < start + WAYS; index++) {
                PipelineState candidate = entries[index];
                if (candidate == null) break;
                if (candidate.matches(pass, raster, blend, depth, logic, mask)) {
                    state = candidate;
                    break;
                }
            }
            if (state == null) {
                state = new PipelineState(raster, blend, depth, logic, mask, pass, perAttachmentBlendStates);
                index = Math.min(index, start + WAYS - 1);
            }
            // Keep the most recently used entries first, evicting only from this bucket.
            if (index != start) System.arraycopy(entries, start, entries, start + 1, index - start);
            entries[start] = state;
            return state;
        }
    }

    public static PipelineState getCurrentPipelineState(RenderPass renderPass) {
        int raster = getAssemblyRasterState();
        int blend = getBlendState();
        int depth = getDepthState();
        int logic = getLogicOpState();
        int mask = VRenderSystem.getColorMask();
        PipelineState previous = currentState;
        if (previous != null && previous.matches(renderPass, raster, blend, depth, logic, mask)) {
            return previous;
        }
        Cache cache = renderPass == null ? NO_PASS : renderPass.pipelineStates();
        return currentState = cache.resolve(renderPass, raster, blend, depth, logic, mask);
    }

    private boolean matches(RenderPass pass, int raster, int blend, int depth, int logic, int mask) {
        GlCompatState compat = VRenderSystem.getCompatState();
        return renderPass == pass && assemblyRasterState == raster && blendState_i == blend
                && depthState_i == depth && logicOp_i == logic && colorMask_i == mask
                && depthStencilState.stencilTestEnable() == compat.stencilTestEnabled()
                && frontStencil.equals(compat.frontStencil()) && backStencil.equals(compat.backStencil())
                && matchesAttachments(perAttachmentBlendStates);
    }

    private boolean matchesAttachments(int[] overrides) {
        var framebuffer = renderPass == null ? null : renderPass.getFramebuffer();
        int count = framebuffer == null ? 0 : framebuffer.getColorOutputCount();
        if (count != colorFormats.length || samples != (framebuffer == null ? VK_SAMPLE_COUNT_1_BIT : framebuffer.getSamples()))
            return false;
        var compat = VRenderSystem.getCompatState();
        if (!smallSampleState.equals(compat.smallState().sampleState(samples))) return false;
        for (int i = 0; i < count; i++) {
            if (colorFormats[i] != framebuffer.getColorOutputFormat(i)
                    || attachmentColorMasks[i] != (i < 8 ? compat.indexedColorMask(i) : colorMask_i)
                    || attachmentBlendStates[i] != attachmentBlend(i, overrides)) return false;
        }
        return true;
    }

    private int attachmentBlend(int i, int[] overrides) {
        if (overrides != null && i < overrides.length) return overrides[i];
        var compat = VRenderSystem.getCompatState();
        boolean enabled = i < 8 ? compat.indexedBlendEnabled(i) : compat.blendEnabled();
        return (blendState_i & ~BlendState.ENABLE_BIT) | (enabled ? BlendState.ENABLE_BIT : 0);
    }

    public static int getBlendState() {
        return BlendState.getState(VRenderSystem.getCompatState());
    }

    public static int getAssemblyRasterState() {
        int polygonMode = switch (VRenderSystem.getCompatState().polygonMode()) {
            case org.lwjgl.opengl.GL11.GL_POINT -> VK_POLYGON_MODE_POINT;
            case org.lwjgl.opengl.GL11.GL_LINE -> VK_POLYGON_MODE_LINE;
            case org.lwjgl.opengl.GL11.GL_FILL -> VK_POLYGON_MODE_FILL;
            default -> throw new IllegalStateException("Invalid canonical polygon mode");
        };
        var compatState = VRenderSystem.getCompatState();
        return AssemblyRasterState.encode(compatState.cullEnabled(), compatState.cullFace(), compatState.frontFace(),
                VRenderSystem.topology, polygonMode)
                | (glRowOrderTarget.getAsBoolean() ? 1 << AssemblyRasterState.GL_ROW_ORDER_OFFSET : 0);
    }

    public static int getDepthState() {
        int depthState = 0;
        var compatState = VRenderSystem.getCompatState();

        depthState |= compatState.depthTestEnabled() ? DepthState.DEPTH_TEST_BIT : 0;
        depthState |= compatState.depthWriteMask() ? DepthState.DEPTH_MASK_BIT : 0;

        depthState |= StencilTranslations.compareOp(compatState.depthCompareFunction()) << DepthState.DEPTH_FUN_OFFSET;

        return depthState;
    }

    public static int getLogicOpState() {
        int logicOpState = 0;

        var compatState = VRenderSystem.getCompatState();
        logicOpState |= compatState.logicOpEnabled() ? LogicOpState.ENABLE_BIT : 0;
        if (compatState.logicOpEnabled()) {
            logicOpState |= LogicOpState.encodeLogicOpFun(compatState.logicOpFunction());
        }

        return logicOpState;
    }

    final RenderPass renderPass;

    final int assemblyRasterState;
    final int blendState_i;
    final int depthState_i;
    final int colorMask_i;
    final int logicOp_i;
    private final GlCompatState.StencilFaceState frontStencil;
    private final GlCompatState.StencilFaceState backStencil;
    private final int hash;
    final int[] attachmentBlendStates;
    final int[] attachmentColorMasks;
    final int[] colorFormats;
    final int samples;
    final net.vulkanmod.integration.opengl.GlSmallState.SampleState smallSampleState;
    final DepthStencilAttachmentState depthStencilState;

    public boolean writesDepth() {
        return depthStencilState.depthTestEnable() && depthStencilState.depthWriteEnable();
    }

    public PipelineState(int assemblyRasterState, int blendState, int depthState, int logicOp, int colorMask,
                         RenderPass renderPass) {
        this(assemblyRasterState, blendState, depthState, logicOp, colorMask, renderPass, null);
    }

    public PipelineState(int assemblyRasterState, int blendState, int depthState, int logicOp, int colorMask,
                         RenderPass renderPass, int[] attachmentBlendStates) {
        this(assemblyRasterState, blendState, depthState, logicOp, colorMask, renderPass, attachmentBlendStates,
                DepthStencilAttachmentState.from(VRenderSystem.getCompatState()));
    }

    public PipelineState(int assemblyRasterState, int blendState, int depthState, int logicOp, int colorMask,
                         RenderPass renderPass, int[] attachmentBlendStates,
                         DepthStencilAttachmentState depthStencilState) {
        this.renderPass = renderPass;

        this.assemblyRasterState = assemblyRasterState;
        this.blendState_i = blendState;
        this.depthState_i = depthState;
        this.colorMask_i = colorMask;
        this.logicOp_i = logicOp;
        int count = renderPass == null ? 0 : renderPass.getFramebuffer().getColorOutputCount();
        this.attachmentBlendStates = new int[count];
        this.attachmentColorMasks = new int[count];
        this.colorFormats = new int[count];
        this.samples = renderPass == null ? VK_SAMPLE_COUNT_1_BIT : renderPass.getFramebuffer().getSamples();
        this.smallSampleState = VRenderSystem.getCompatState().smallState().sampleState(this.samples);
        var compat = VRenderSystem.getCompatState();
        for (int i = 0; i < count; i++) {
            // Existing shader-pack overrides retain their established priority.
            this.attachmentBlendStates[i] = attachmentBlend(i, attachmentBlendStates);
            this.attachmentColorMasks[i] = i < 8 ? compat.indexedColorMask(i) : colorMask;
            this.colorFormats[i] = renderPass.getFramebuffer().getColorOutputFormat(i);
        }
        this.depthStencilState = Objects.requireNonNull(depthStencilState);
        this.frontStencil = compat.frontStencil();
        this.backStencil = compat.backStencil();
        this.hash = computeHash();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (o == null || getClass() != o.getClass())
            return false;

        PipelineState that = (PipelineState) o;
        return (blendState_i == that.blendState_i) && (depthState_i == that.depthState_i)
               && this.renderPass == that.renderPass && logicOp_i == that.logicOp_i
               && this.assemblyRasterState == that.assemblyRasterState
               && this.colorMask_i == that.colorMask_i
               && Arrays.equals(this.attachmentBlendStates, that.attachmentBlendStates)
               && Arrays.equals(this.attachmentColorMasks, that.attachmentColorMasks)
               && Arrays.equals(this.colorFormats, that.colorFormats)
               && this.samples == that.samples
               && this.smallSampleState.equals(that.smallSampleState)
               && this.depthStencilState.equals(that.depthStencilState);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    private int computeHash() {
        int result = 31 + blendState_i;
        result = 31 * result + depthState_i;
        result = 31 * result + logicOp_i;
        result = 31 * result + assemblyRasterState;
        result = 31 * result + colorMask_i;
        result = 31 * result + System.identityHashCode(renderPass);
        result = 31 * result + Arrays.hashCode(attachmentBlendStates);
        result = 31 * result + Arrays.hashCode(attachmentColorMasks);
        result = 31 * result + Arrays.hashCode(colorFormats);
        result = 31 * result + samples;
        result = 31 * result + smallSampleState.hashCode();
        result = 31 * result + depthStencilState.hashCode();
        return result;
    }

    public static BlendInfo defaultBlendInfo() {
        return new BlendInfo(true, VK_BLEND_FACTOR_SRC_ALPHA, VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA,
                             VK_BLEND_FACTOR_ONE, VK_BLEND_FACTOR_ZERO, VK_BLEND_OP_ADD);
    }

    public static class BlendInfo {
        public boolean enabled;
        public int srcRgbFactor;
        public int dstRgbFactor;
        public int srcAlphaFactor;
        public int dstAlphaFactor;
        public int blendOp;
        public int blendAlphaOp;

        public BlendInfo(boolean enabled, int srcRgbFactor, int dstRgbFactor, int srcAlphaFactor, int dstAlphaFactor,
                         int blendOp) {
            this.enabled = enabled;
            this.srcRgbFactor = srcRgbFactor;
            this.dstRgbFactor = dstRgbFactor;
            this.srcAlphaFactor = srcAlphaFactor;
            this.dstAlphaFactor = dstAlphaFactor;
            this.blendOp = blendOp;
            this.blendAlphaOp = blendOp;
        }

        /* gl to Vulkan conversion */
        public void setBlendFunction(int sourceFactor, int destFactor) {
            this.srcRgbFactor = glToVulkanBlendFactor(sourceFactor);
            this.srcAlphaFactor = glToVulkanBlendFactor(sourceFactor);
            this.dstRgbFactor = glToVulkanBlendFactor(destFactor);
            this.dstAlphaFactor = glToVulkanBlendFactor(destFactor);
        }

        /* gl to Vulkan conversion */
        public void setBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
            this.srcRgbFactor = glToVulkanBlendFactor(srcRgb);
            this.srcAlphaFactor = glToVulkanBlendFactor(srcAlpha);
            this.dstRgbFactor = glToVulkanBlendFactor(dstRgb);
            this.dstAlphaFactor = glToVulkanBlendFactor(dstAlpha);
        }

        public void setBlendOp(int i) {
            this.blendOp = glToVulkanBlendOp(i);
            this.blendAlphaOp = this.blendOp;
        }

        public void setBlendOpSeparate(int rgb, int alpha) {
            this.blendOp = glToVulkanBlendOp(rgb);
            this.blendAlphaOp = glToVulkanBlendOp(alpha);
        }


        public int createBlendState() {
            return BlendState.getState(this);
        }

        private static int glToVulkanBlendOp(int value) {
            return switch (value) {
                case 0x8006 -> VK_BLEND_OP_ADD;
                case 0x8007 -> VK_BLEND_OP_MIN;
                case 0x8008 -> VK_BLEND_OP_MAX;
                case 0x800A -> VK_BLEND_OP_SUBTRACT;
                case 0x800B -> VK_BLEND_OP_REVERSE_SUBTRACT;
                default -> throw new RuntimeException("unknown blend factor: " + value);


//                GL_FUNC_ADD = 0x8006,
//                GL_MIN      = 0x8007,
//                GL_MAX      = 0x8008;
//                GL_FUNC_SUBTRACT         = 0x800A,
//                GL_FUNC_REVERSE_SUBTRACT = 0x800B;
            };
        }

        private static int glToVulkanBlendFactor(int value) {
            return switch (value) {
                case 0 -> VK_BLEND_FACTOR_ZERO;
                case 1 -> VK_BLEND_FACTOR_ONE;
                case 768 -> VK_BLEND_FACTOR_SRC_COLOR;
                case 769 -> VK_BLEND_FACTOR_ONE_MINUS_SRC_COLOR;
                case 770 -> VK_BLEND_FACTOR_SRC_ALPHA;
                case 771 -> VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
                case 772 -> VK_BLEND_FACTOR_DST_ALPHA;
                case 773 -> VK_BLEND_FACTOR_ONE_MINUS_DST_ALPHA;
                case 774 -> VK_BLEND_FACTOR_DST_COLOR;
                case 775 -> VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR;
                case 776 -> VK_BLEND_FACTOR_SRC_ALPHA_SATURATE;
                case 32769 -> VK_BLEND_FACTOR_CONSTANT_COLOR;
                case 32770 -> VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_COLOR;
                case 32771 -> VK_BLEND_FACTOR_CONSTANT_ALPHA;
                case 32772 -> VK_BLEND_FACTOR_ONE_MINUS_CONSTANT_ALPHA;
                case 0x88F9 -> VK_BLEND_FACTOR_SRC1_COLOR;
                case 0x88FA -> VK_BLEND_FACTOR_ONE_MINUS_SRC1_COLOR;
                case 0x8589 -> VK_BLEND_FACTOR_SRC1_ALPHA;
                case 0x88FB -> VK_BLEND_FACTOR_ONE_MINUS_SRC1_ALPHA;
                default -> throw new RuntimeException("unknown blend factor: " + value);
            };
        }
    }

    public static class BlendState {
        public static final int SRC_RGB_OFFSET = 0;
        public static final int DST_RGB_OFFSET = 5;
        public static final int SRC_A_OFFSET = 10;
        public static final int DST_A_OFFSET = 15;
        public static final int FUN_OFFSET = 20;
        public static final int FUN_ALPHA_OFFSET = 25;

        public static final int ENABLE_BIT = 1 << 24;

        public static final int OP_MASK = 0xF;
        public static final int FACTOR_MASK = 0x1F;

        public static int getState(BlendInfo blendInfo) {
            int s = 0;
            s |= blendInfo.enabled ? ENABLE_BIT : 0;
            s |= encode(blendInfo.srcRgbFactor, SRC_RGB_OFFSET, FACTOR_MASK);
            s |= encode(blendInfo.dstRgbFactor, DST_RGB_OFFSET, FACTOR_MASK);
            s |= encode(blendInfo.srcAlphaFactor, SRC_A_OFFSET, FACTOR_MASK);
            s |= encode(blendInfo.dstAlphaFactor, DST_A_OFFSET, FACTOR_MASK);
            s |= encode(blendInfo.blendOp, FUN_OFFSET, OP_MASK);
            s |= encode(blendInfo.blendAlphaOp, FUN_ALPHA_OFFSET, OP_MASK);

            return s;
        }

        public static int getState(net.vulkanmod.integration.opengl.GlCompatState state) {
            int s = 0;
            s |= state.blendEnabled() ? ENABLE_BIT : 0;
            s |= encode(BlendInfo.glToVulkanBlendFactor(state.blendSrcRgb()), SRC_RGB_OFFSET, FACTOR_MASK);
            s |= encode(BlendInfo.glToVulkanBlendFactor(state.blendDstRgb()), DST_RGB_OFFSET, FACTOR_MASK);
            s |= encode(BlendInfo.glToVulkanBlendFactor(state.blendSrcAlpha()), SRC_A_OFFSET, FACTOR_MASK);
            s |= encode(BlendInfo.glToVulkanBlendFactor(state.blendDstAlpha()), DST_A_OFFSET, FACTOR_MASK);
            s |= encode(BlendInfo.glToVulkanBlendOp(state.blendEquationRgb()), FUN_OFFSET, OP_MASK);
            s |= encode(BlendInfo.glToVulkanBlendOp(state.blendEquationAlpha()), FUN_ALPHA_OFFSET, OP_MASK);
            return s;
        }

        public static boolean enable(int i) {
            return (i & ENABLE_BIT) != 0;
        }

        public static int encode(int i, int offset, int mask) {
            return (i & mask) << offset;
        }

        public static int decode(int i, int offset, int bits) {
            return (i >>> offset) & bits;
        }

        public static int getSrcRgbFactor(int s) {
            return decode(s, SRC_RGB_OFFSET, FACTOR_MASK);
        }

        public static int getDstRgbFactor(int s) {
            return decode(s, DST_RGB_OFFSET, FACTOR_MASK);
        }

        public static int getSrcAlphaFactor(int s) {
            return decode(s, SRC_A_OFFSET, FACTOR_MASK);
        }

        public static int getDstAlphaFactor(int s) {
            return decode(s, DST_A_OFFSET, FACTOR_MASK);
        }

        public static int blendOp(int state) {
            return decode(state, FUN_OFFSET, OP_MASK);
        }

        public static int blendAlphaOp(int state) {
            return decode(state, FUN_ALPHA_OFFSET, OP_MASK);
        }

    }

    public abstract static class LogicOpState {
        public static final int ENABLE_BIT = 1;

        public static final int FUN_OFFSET = 1;
        public static final int FUN_BITS = 5;

        public static boolean enable(int i) {
            return (i & ENABLE_BIT) != 0;
        }

        public static int encodeLogicOpFun(int glFun) {
            int fun = glToVulkan(glFun);

            return fun << FUN_OFFSET;
        }

        public static int decodeFun(int state) {
            return state >>> FUN_OFFSET;
        }

        public static int glToVulkan(int f) {
            return switch (f) {
                case 5376 -> VK_LOGIC_OP_CLEAR;
                case 5377 -> VK_LOGIC_OP_SET;
                case 5378 -> VK_LOGIC_OP_COPY;
                case 5379 -> VK_LOGIC_OP_COPY_INVERTED;
                case 5380 -> VK_LOGIC_OP_NO_OP;
                case 5381 -> VK_LOGIC_OP_INVERT;
                case 5382 -> VK_LOGIC_OP_AND;
                case 5383 -> VK_LOGIC_OP_NAND;
                case 5384 -> VK_LOGIC_OP_OR;
                case 5385 -> VK_LOGIC_OP_NOR;
                case 5386 -> VK_LOGIC_OP_XOR;
                case 5387 -> VK_LOGIC_OP_OR_REVERSE;
                case 5388 -> VK_LOGIC_OP_EQUIVALENT;
                case 5389 -> VK_LOGIC_OP_AND_REVERSE;
                case 5390 -> VK_LOGIC_OP_OR_INVERTED;
                case 5391 -> VK_LOGIC_OP_AND_INVERTED;
                default -> throw new RuntimeException("unknown logic op: " + f);
            };
        }

    }

    public abstract static class AssemblyRasterState {
        public static final int POLYGON_MODE_MASK = 7;

        public static final int TOPOLOGY_OFFSET = 3;
        public static final int TOPOLOGY_BITS = 4;
        public static final int TOPOLOGY_MASK = (1 << TOPOLOGY_BITS) - 1;

        public static final int CULL_MODE_OFFSET = TOPOLOGY_OFFSET + TOPOLOGY_BITS;
        public static final int CULL_MODE_BITS = 2;
        public static final int CULL_MODE_MASK = 0b11;

        public static final int FRONT_FACE_OFFSET = CULL_MODE_OFFSET + CULL_MODE_BITS;
        public static final int FRONT_FACE_MASK = 0b1;

        /** Target stores rows in GL order (positive viewport), which reverses the framebuffer winding. */
        public static final int GL_ROW_ORDER_OFFSET = FRONT_FACE_OFFSET + 1;

        public static boolean decodeGlRowOrder(int state) {
            return ((state >>> GL_ROW_ORDER_OFFSET) & 1) != 0;
        }

        public static int encode(boolean cull, int glCullFace, int glFrontFace, int topology, int polygonMode) {
            int state = (polygonMode | (topology << TOPOLOGY_OFFSET));
            state |= RasterStateTranslations.cullMode(cull, glCullFace) << CULL_MODE_OFFSET;
            state |= RasterStateTranslations.frontFace(glFrontFace) << FRONT_FACE_OFFSET;

            return state;
        }

        public static int decodeTopology(int state) {
            return (state >>> TOPOLOGY_OFFSET) & TOPOLOGY_MASK;
        }

        public static int decodePolygonMode(int state) {
            return state & POLYGON_MODE_MASK;
        }

        public static int decodeCullMode(int state) {
            return (state >>> CULL_MODE_OFFSET) & CULL_MODE_MASK;
        }

        public static int decodeFrontFace(int state) {
            return (state >>> FRONT_FACE_OFFSET) & FRONT_FACE_MASK;
        }
    }

    public static abstract class ColorMask {

        public static int getColorMask(boolean r, boolean g, boolean b, boolean a) {
            return (r ? VK_COLOR_COMPONENT_R_BIT : 0)
                   | (g ? VK_COLOR_COMPONENT_G_BIT : 0)
                   | (b ? VK_COLOR_COMPONENT_B_BIT : 0)
                   | (a ? VK_COLOR_COMPONENT_A_BIT : 0);
        }

    }

    public static abstract class DepthState {
        public static final int DEPTH_TEST_BIT = 1;
        public static final int DEPTH_MASK_BIT = 2;

        public static final int DEPTH_FUN_OFFSET = 2;
        public static final int DEPTH_FUN_BITS = 4;

        public static boolean depthTest(int i) {
            return (i & DEPTH_TEST_BIT) != 0;
        }

        public static boolean depthMask(int i) {
            return (i & DEPTH_MASK_BIT) != 0;
        }

        public static int encodeDepthFun(int glFun) {
            int fun = glToVulkan(glFun);

            return fun << DEPTH_FUN_OFFSET;
        }

        public static int decodeDepthFun(int state) {
            return state >>> DEPTH_FUN_OFFSET;
        }

        private static int glToVulkan(int value) {
            return switch (value) {
                case 512 -> VK_COMPARE_OP_NEVER;
                case 513 -> VK_COMPARE_OP_LESS;
                case 514 -> VK_COMPARE_OP_EQUAL;
                case 515 -> VK_COMPARE_OP_LESS_OR_EQUAL;
                case 516 -> VK_COMPARE_OP_GREATER;
                case 517 -> VK_COMPARE_OP_NOT_EQUAL;
                case 518 -> VK_COMPARE_OP_GREATER_OR_EQUAL;
                case 519 -> VK_COMPARE_OP_ALWAYS;
                default -> throw new RuntimeException("unknown depth function: " + value);
            };
        }

    }
}
