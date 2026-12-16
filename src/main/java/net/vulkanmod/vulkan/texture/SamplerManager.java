package net.vulkanmod.vulkan.texture;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.vulkanmod.Initializer;
import net.vulkanmod.vulkan.device.DeviceManager;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import org.lwjgl.vulkan.VkSamplerReductionModeCreateInfo;

import java.nio.LongBuffer;

import static net.vulkanmod.vulkan.Vulkan.getVkDevice;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK12.*;

@SuppressWarnings("all")
public abstract class SamplerManager {
    public static final int ADDRESS_MODE_BITS = 2;
    public static final int REDUCTION_MODE_BITS = 2;

    public static final int ADDRESS_MODE_U_OFFSET = 0;
    public static final int ADDRESS_MODE_V_OFFSET = 2;
    public static final int MIN_FILTER_OFFSET = 4;
    public static final int MAG_FILTER_OFFSET = 5;
    public static final int MIPMAP_MODE_OFFSET = 6;
    public static final int ANISOTROPY_OFFSET = 7;
    public static final int REDUCTION_MODE_ENABLE_OFFSET = 8;
    public static final int REDUCTION_MODE_OFFSET = 9;
    public static final int COMPARE_ENABLE_OFFSET = 11;

    static final float MIP_BIAS = -0.5f;

    static final Object2LongMap<SamplerInfo> SAMPLERS = new Object2LongOpenHashMap<>();
    // Secondary index for the texture parameter path. SAMPLERS owns all handles.
    private static final Long2LongOpenHashMap TEXTURE_SAMPLERS = new Long2LongOpenHashMap();
    private static final java.util.Map<net.vulkanmod.integration.opengl.GlSamplerDescription, Long> COMPAT_SAMPLERS = new java.util.HashMap<>();

    /** GL-specific cache. A zero return is a rejected draw, never a legacy sampler fallback. */
    public static long getCompatSampler(net.vulkanmod.integration.opengl.GlSamplerParameters parameters,
            int imageFormat, int viewMipLevels, boolean integerImage,
            float glMaxLodBias, float vkMaxLodBias) {
        return getCompatSampler(parameters, imageFormat, viewMipLevels, integerImage,
                glMaxLodBias, vkMaxLodBias,
                error -> net.vulkanmod.vulkan.VRenderSystem.getCompatState().errors().record(error));
    }

    public static long getCompatSampler(net.vulkanmod.integration.opengl.GlSamplerParameters parameters,
            int imageFormat, int viewMipLevels, boolean integerImage,
            float glMaxLodBias, float vkMaxLodBias, java.util.function.IntConsumer errors) {
        var description = net.vulkanmod.integration.opengl.GlSamplerDescription.describe(parameters,
                imageFormat, viewMipLevels, integerImage, glMaxLodBias, vkMaxLodBias, errors);
        if (description == null) return 0L;
        Long cached = COMPAT_SAMPLERS.get(description);
        if (cached != null) return cached;
        if (DeviceManager.deviceProperties == null || getVkDevice() == null) {
            errors.accept(0x502); return 0L;
        }
        // Both caches allocate the same device resource. Do not exceed Vulkan's
        // hard allocation limit and rely on a driver failure to detect it.
        long maxSamplers = Integer.toUnsignedLong(DeviceManager.deviceProperties.limits().maxSamplerAllocationCount());
        if ((long) SAMPLERS.size() + COMPAT_SAMPLERS.size() >= maxSamplers) {
            errors.accept(0x505); return 0L;
        }
        try (MemoryStack stack = stackPush()) {
            VkSamplerCreateInfo info = description.createInfo(stack);
            LongBuffer handle = stack.mallocLong(1);
            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.SAMPLER_CREATE);
            int result = vkCreateSampler(getVkDevice(), info, null, handle);
            if (result != VK_SUCCESS) {
                errors.accept(result == VK_ERROR_OUT_OF_HOST_MEMORY || result == VK_ERROR_OUT_OF_DEVICE_MEMORY ? 0x505 : 0x502);
                return 0L;
            }
            long sampler = handle.get(0);
            COMPAT_SAMPLERS.put(description, sampler);
            return sampler;
        }
    }


    public static long getSampler(boolean clamp, boolean linearFiltering, int maxLod) {
        return getSampler(clamp, linearFiltering, maxLod, false, 0);
    }

    public static long getSampler(boolean clamp, boolean linearFiltering, int maxLod, boolean anisotropy, int maxAnisotropy) {
        int addressMode = clamp ? VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE : VK_SAMPLER_ADDRESS_MODE_REPEAT;
        int filter = linearFiltering ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        int mipmapMode = linearFiltering ? VK_SAMPLER_MIPMAP_MODE_LINEAR : VK_SAMPLER_MIPMAP_MODE_NEAREST;

        return getSampler(addressMode, addressMode, filter, filter, mipmapMode, maxLod, anisotropy, maxAnisotropy, -1);
    }

    public static long getDepthCompareSampler(boolean clamp, boolean linearFiltering, int maxLod) {
        int addressMode = clamp ? VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE : VK_SAMPLER_ADDRESS_MODE_REPEAT;
        int filter = linearFiltering ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        int mipmapMode = linearFiltering ? VK_SAMPLER_MIPMAP_MODE_LINEAR : VK_SAMPLER_MIPMAP_MODE_NEAREST;

        return getSampler(addressMode, addressMode, filter, filter, mipmapMode, maxLod,
                false, 0, -1, true, VK_COMPARE_OP_LESS_OR_EQUAL);
    }

    public static long getSampler(int addressModeU, int addressModeV,
                                  int minFilter, int magFilter, int mipmapMode, float maxLod,
                                  boolean anisotropy, float maxAnisotropy, int reductionMode) {
        return getSampler(addressModeU, addressModeV, minFilter, magFilter, mipmapMode, maxLod,
                anisotropy, maxAnisotropy, reductionMode, false, VK_COMPARE_OP_ALWAYS);
    }

    private static long getSampler(int addressModeU, int addressModeV,
                                   int minFilter, int magFilter, int mipmapMode, float maxLod,
                                   boolean anisotropy, float maxAnisotropy, int reductionMode,
                                   boolean compareEnable, int compareOp) {
        int state = SamplerInfo.encode(addressModeU, addressModeV, minFilter, magFilter, mipmapMode,
                anisotropy, reductionMode, compareEnable);
        int lod = (int) maxLod;
        int anisotropyLimit = (int) maxAnisotropy;
        if (anisotropyLimit != 0 || compareOp != VK_COMPARE_OP_ALWAYS) {
            return getOrCreate(new SamplerInfo(state, lod, anisotropyLimit, compareOp, MIP_BIAS));
        }
        long key = ((long) state << 32) | Integer.toUnsignedLong(lod);
        long sampler = TEXTURE_SAMPLERS.get(key);
        if (sampler == 0L) {
            sampler = getOrCreate(new SamplerInfo(state, lod, anisotropyLimit, compareOp, MIP_BIAS));
            TEXTURE_SAMPLERS.put(key, sampler);
        }
        return sampler;
    }

    /** Facade samplers use the same unbiased mip selection as OpenGL. */
    public static long getGpuSampler(int addressModeU, int addressModeV, int minFilter, int magFilter,
                                     int mipmapMode, int maxLod) {
        return getOrCreate(new SamplerInfo(addressModeU, addressModeV, minFilter, magFilter, mipmapMode,
                maxLod, false, 0, -1, false, VK_COMPARE_OP_ALWAYS, 0.0F));
    }

    private static long getOrCreate(SamplerInfo samplerInfo) {

        long sampler = SAMPLERS.getOrDefault(samplerInfo, 0L);

        if (sampler == 0L) {
            sampler = createTextureSampler(samplerInfo);
            SAMPLERS.put(samplerInfo, sampler);
            if (samplerInfo.getCompareEnable()) {
                Initializer.LOGGER.info(
                        "event=VULKAN_SAMPLER_CREATE type=depth_compare sampler={} minFilter={} magFilter={} mipmapMode={} maxLod={} addressModeU={} addressModeV={} compareEnable={} compareOp={}",
                        sampler, samplerInfo.getMinFilter(), samplerInfo.getMagFilter(), samplerInfo.getMipmapMode(),
                        (float) samplerInfo.getMaxLod(), samplerInfo.getAddressModeU(), samplerInfo.getAddressModeV(),
                        samplerInfo.getCompareEnable(), samplerInfo.getCompareOp());
            }
        }

        return sampler;
    }

    public static long getDefaultSampler() {
        return getSampler(false, false, 0);
    }

    /** Read-only DEV diagnostic for the immutable state associated with an existing cached handle. */
    public static String describeSampler(long samplerHandle) {
        for (Object2LongMap.Entry<SamplerInfo> entry : SAMPLERS.object2LongEntrySet()) {
            if (entry.getLongValue() == samplerHandle) {
                return entry.getKey().describe(samplerHandle);
            }
        }
        return "sampler=" + samplerHandle + " state=not_cached";
    }

    private static long createTextureSampler(SamplerInfo sampler) {
        try (MemoryStack stack = stackPush()) {
            VkSamplerCreateInfo samplerInfo = VkSamplerCreateInfo.calloc(stack);
            samplerInfo.sType(VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO);

            samplerInfo.magFilter(sampler.getMagFilter());
            samplerInfo.minFilter(sampler.getMinFilter());

            samplerInfo.addressModeU(sampler.getAddressModeU());
            samplerInfo.addressModeV(sampler.getAddressModeV());
            samplerInfo.addressModeW(sampler.getAddressModeV());

            samplerInfo.anisotropyEnable(sampler.getAnisotropy());
            samplerInfo.maxAnisotropy(sampler.getMaxAnisotropy());
            samplerInfo.borderColor(VK_BORDER_COLOR_INT_OPAQUE_WHITE);
            samplerInfo.unnormalizedCoordinates(false);
            samplerInfo.compareEnable(sampler.getCompareEnable());
            samplerInfo.compareOp(sampler.getCompareOp());

            samplerInfo.mipmapMode(sampler.getMipmapMode());
            samplerInfo.maxLod(sampler.getMaxLod());
            samplerInfo.minLod(0.0F);
            samplerInfo.mipLodBias(sampler.mipLodBias);

            // Reduction Mode
            if (sampler.hasReductionMode()) {
                VkSamplerReductionModeCreateInfo reductionModeInfo = VkSamplerReductionModeCreateInfo.calloc(stack);
                reductionModeInfo.sType$Default();
                reductionModeInfo.reductionMode(sampler.getReductionMode());
                samplerInfo.pNext(reductionModeInfo.address());
            }

            LongBuffer pTextureSampler = stack.mallocLong(1);

            net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.SAMPLER_CREATE);
            if (vkCreateSampler(getVkDevice(), samplerInfo, null, pTextureSampler) != VK_SUCCESS) {
                throw new RuntimeException("Failed to create texture sampler");
            }

            return pTextureSampler.get(0);
        }
    }

    public static void cleanUp() {
        for (long id : SAMPLERS.values()) {
            vkDestroySampler(DeviceManager.vkDevice, id, null);
        }
        TEXTURE_SAMPLERS.clear();
        SAMPLERS.clear();
        for (long id : COMPAT_SAMPLERS.values()) {
            vkDestroySampler(DeviceManager.vkDevice, id, null);
        }
        COMPAT_SAMPLERS.clear();
    }

    public static class SamplerInfo {
        final int encodedState;
        final int maxLod;
        final int maxAnisotropy;
        final int compareOp;
        final float mipLodBias;

        public SamplerInfo() {
            this(VK_SAMPLER_ADDRESS_MODE_REPEAT, VK_SAMPLER_ADDRESS_MODE_REPEAT,
                 VK_FILTER_NEAREST, VK_FILTER_NEAREST, VK_SAMPLER_MIPMAP_MODE_NEAREST,
                 0, false, 0, -1, false, VK_COMPARE_OP_ALWAYS);
        }



        public SamplerInfo(int addressModeU, int addressModeV, int minFilter, int magFilter, int mipmapMode,
                           float maxLod, boolean anisotropy, float maxAnisotropy, int reductionMode) {
            this(addressModeU, addressModeV, minFilter, magFilter, mipmapMode, maxLod,
                    anisotropy, maxAnisotropy, reductionMode, false, VK_COMPARE_OP_ALWAYS);
        }

        public SamplerInfo(int addressModeU, int addressModeV, int minFilter, int magFilter, int mipmapMode,
                           float maxLod, boolean anisotropy, float maxAnisotropy, int reductionMode,
                           boolean compareEnable, int compareOp) {
            this(addressModeU, addressModeV, minFilter, magFilter, mipmapMode, maxLod, anisotropy,
                    maxAnisotropy, reductionMode, compareEnable, compareOp, MIP_BIAS);
        }

        private SamplerInfo(int addressModeU, int addressModeV, int minFilter, int magFilter, int mipmapMode,
                            float maxLod, boolean anisotropy, float maxAnisotropy, int reductionMode,
                            boolean compareEnable, int compareOp, float mipLodBias) {
            this(encode(addressModeU, addressModeV, minFilter, magFilter, mipmapMode, anisotropy,
                    reductionMode, compareEnable), (int) maxLod, (int) maxAnisotropy, compareOp, mipLodBias);
        }

        private SamplerInfo(int encodedState, int maxLod, int maxAnisotropy, int compareOp, float mipLodBias) {
            this.encodedState = encodedState;
            this.mipLodBias = mipLodBias;
            this.maxLod = maxLod;
            this.maxAnisotropy = maxAnisotropy;
            this.compareOp = compareOp;
        }

        private static int encode(int addressModeU, int addressModeV, int minFilter, int magFilter,
                                  int mipmapMode, boolean anisotropy, int reductionMode, boolean compareEnable) {
            int encodedState = (addressModeU & ADDRESS_MODE_BITS) << ADDRESS_MODE_U_OFFSET;
            encodedState |= (addressModeV & ADDRESS_MODE_BITS) << ADDRESS_MODE_V_OFFSET;
            encodedState |= (minFilter & 1) << MIN_FILTER_OFFSET;
            encodedState |= (magFilter & 1) << MAG_FILTER_OFFSET;
            encodedState |= (mipmapMode & 1) << MIPMAP_MODE_OFFSET;
            encodedState |= ((anisotropy ? 1 : 0) & 1) << ANISOTROPY_OFFSET;
            encodedState |= (reductionMode != -1 ? 1 : 0) << REDUCTION_MODE_ENABLE_OFFSET;
            encodedState |= (reductionMode & REDUCTION_MODE_BITS) << REDUCTION_MODE_OFFSET;
            encodedState |= ((compareEnable ? 1 : 0) & 1) << COMPARE_ENABLE_OFFSET;

            return encodedState;
        }

        public int getAddressModeU() {
            return (this.encodedState >> ADDRESS_MODE_U_OFFSET) & ADDRESS_MODE_BITS;
        }

        public int getAddressModeV() {
            return (this.encodedState >> ADDRESS_MODE_V_OFFSET) & ADDRESS_MODE_BITS;
        }

        public int getMinFilter() {
            return (this.encodedState >> MIN_FILTER_OFFSET) & 1;
        }

        public int getMagFilter() {
            return (this.encodedState >> MAG_FILTER_OFFSET) & 1;
        }

        public int getMipmapMode() {
            return (this.encodedState >> MIPMAP_MODE_OFFSET) & 1;
        }

        public boolean getAnisotropy() {
            return ((this.encodedState >> ANISOTROPY_OFFSET) & 1) != 0;
        }

        public boolean hasReductionMode() {
            return ((this.encodedState >> REDUCTION_MODE_ENABLE_OFFSET) & 1) != 0;
        }

        public int getReductionMode() {
            return (this.encodedState >> REDUCTION_MODE_OFFSET) & REDUCTION_MODE_BITS;
        }

        public int getMaxAnisotropy() {
            return maxAnisotropy;
        }

        public int getMaxLod() {
            return maxLod;
        }

        public boolean getCompareEnable() {
            return ((this.encodedState >> COMPARE_ENABLE_OFFSET) & 1) != 0;
        }

        public int getCompareOp() {
            return compareOp;
        }

        private String describe(long handle) {
            return "sampler=" + handle
                    + " addressU=" + addressModeName(getAddressModeU())
                    + " addressV=" + addressModeName(getAddressModeV())
                    + " minFilter=" + filterName(getMinFilter())
                    + " magFilter=" + filterName(getMagFilter())
                    + " mipmapMode=" + mipmapModeName(getMipmapMode())
                    + " minLod=0.0 maxLod=" + getMaxLod()
                    + " mipLodBias=" + mipLodBias
                    + " anisotropyEnable=" + getAnisotropy()
                    + " maxAnisotropy=" + getMaxAnisotropy()
                    + " compareEnable=" + getCompareEnable()
                    + " compareOp=" + compareOpName(getCompareOp())
                    + " reductionMode=" + (hasReductionMode()
                    ? reductionModeName(getReductionMode()) : "none");
        }

        private static String addressModeName(int mode) {
            return switch (mode) {
                case VK_SAMPLER_ADDRESS_MODE_REPEAT -> "REPEAT(0)";
                case VK_SAMPLER_ADDRESS_MODE_MIRRORED_REPEAT -> "MIRRORED_REPEAT(1)";
                case VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE -> "CLAMP_TO_EDGE(2)";
                case VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_BORDER -> "CLAMP_TO_BORDER(3)";
                default -> "UNKNOWN(" + mode + ")";
            };
        }

        private static String filterName(int filter) {
            return switch (filter) {
                case VK_FILTER_NEAREST -> "NEAREST(0)";
                case VK_FILTER_LINEAR -> "LINEAR(1)";
                default -> "UNKNOWN(" + filter + ")";
            };
        }

        private static String mipmapModeName(int mode) {
            return switch (mode) {
                case VK_SAMPLER_MIPMAP_MODE_NEAREST -> "NEAREST(0)";
                case VK_SAMPLER_MIPMAP_MODE_LINEAR -> "LINEAR(1)";
                default -> "UNKNOWN(" + mode + ")";
            };
        }

        private static String compareOpName(int op) {
            return switch (op) {
                case VK_COMPARE_OP_NEVER -> "NEVER(0)";
                case VK_COMPARE_OP_LESS -> "LESS(1)";
                case VK_COMPARE_OP_EQUAL -> "EQUAL(2)";
                case VK_COMPARE_OP_LESS_OR_EQUAL -> "LESS_OR_EQUAL(3)";
                case VK_COMPARE_OP_GREATER -> "GREATER(4)";
                case VK_COMPARE_OP_NOT_EQUAL -> "NOT_EQUAL(5)";
                case VK_COMPARE_OP_GREATER_OR_EQUAL -> "GREATER_OR_EQUAL(6)";
                case VK_COMPARE_OP_ALWAYS -> "ALWAYS(7)";
                default -> "UNKNOWN(" + op + ")";
            };
        }

        private static String reductionModeName(int mode) {
            return switch (mode) {
                case VK_SAMPLER_REDUCTION_MODE_WEIGHTED_AVERAGE -> "WEIGHTED_AVERAGE(0)";
                case VK_SAMPLER_REDUCTION_MODE_MIN -> "MIN(1)";
                case VK_SAMPLER_REDUCTION_MODE_MAX -> "MAX(2)";
                default -> "UNKNOWN(" + mode + ")";
            };
        }

        @Override
        public boolean equals(Object o) {
            if (o == null || getClass() != o.getClass()) return false;

            SamplerInfo samplerInfo = (SamplerInfo) o;
            return maxLod == samplerInfo.maxLod && maxAnisotropy == samplerInfo.maxAnisotropy
                    && encodedState == samplerInfo.encodedState && compareOp == samplerInfo.compareOp
                    && mipLodBias == samplerInfo.mipLodBias;
        }

        @Override
        public int hashCode() {
            int result = encodedState;
            result = 31 * result + maxLod;
            result = 31 * result + maxAnisotropy;
            result = 31 * result + compareOp;
            return 31 * result + Float.hashCode(mipLodBias);
        }
    }

}
