package net.vulkanmod.integration.opengl;

import net.vulkanmod.Initializer;

import java.util.HashSet;
import java.util.Set;

/** Describes the clear path allowed by Vulkan for the OpenGL stencil-write-mask contract. */
public final class GlStencilClear {
    public enum Mode { NO_OP, FULL_CLEAR, MASKED_UNSUPPORTED }

    private static final Set<Integer> LOGGED_MASKS = new HashSet<>();
    private static int maskedUnsupportedRequests;

    private GlStencilClear() {
    }

    public static Mode mode(int writeMask, int stencilBits) {
        if (stencilBits <= 0 || stencilBits > 31) {
            throw new IllegalArgumentException("Unsupported stencil bit width: " + stencilBits);
        }
        int fullMask = (1 << stencilBits) - 1;
        int effectiveMask = writeMask & fullMask;
        if (effectiveMask == 0) return Mode.NO_OP;
        return effectiveMask == fullMask ? Mode.FULL_CLEAR : Mode.MASKED_UNSUPPORTED;
    }

    /** Development-only telemetry for the explicitly unsupported OpenGL corner case. */
    public static void recordMaskedUnsupported(int writeMask, int clearValue) {
        if (!Boolean.getBoolean("vulkanmod.devMode")
                && !Boolean.getBoolean("vulkanmod.devStencilProbe")) {
            return;
        }
        int effectiveMask = writeMask & 0xFF;
        maskedUnsupportedRequests++;
        if (LOGGED_MASKS.add(effectiveMask)) {
            Initializer.LOGGER.warn("[Helios/Compat] Partial stencil clear requested: writeMask=0x{} clearValue=0x{}",
                    Integer.toHexString(effectiveMask), Integer.toHexString(clearValue & 0xFF));
        }
    }

    public static int maskedUnsupportedRequests() {
        return maskedUnsupportedRequests;
    }

    public static int uniqueUnsupportedMasks() {
        return LOGGED_MASKS.size();
    }
}
