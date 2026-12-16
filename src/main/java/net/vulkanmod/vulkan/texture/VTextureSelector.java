package net.vulkanmod.vulkan.texture;

import net.vulkanmod.dev.PerformanceProbe;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.vulkanmod.Initializer;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.integration.opengl.GlCompatState;
import net.vulkanmod.mixin.texture.update.LightTextureAccessor;
import net.vulkanmod.render.texture.SpriteUpdateUtil;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.shader.descriptor.ImageDescriptor;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

public abstract class VTextureSelector {
    public static final int SIZE = 96;
    private static final int FIRST_CUSTOM_SLOT = 8;

    private static final VulkanImage[] boundTextures = new VulkanImage[SIZE];

    private static final SampledView[] sampledViews = new SampledView[SIZE];
    private static final int[] levels = new int[SIZE];
    private static final SamplingSource[] samplingSources = new SamplingSource[SIZE];
    /** Descriptor slots and GL texture units are distinct namespaces. */
    public record SamplingSource(int glUnit, boolean compatibilityProgram) { }

    private static final SamplingSource NO_UNIT = new SamplingSource(-1, false);
    private static final SamplingSource[] LEGACY_SOURCES = new SamplingSource[SIZE];
    private static final SamplingSource[] PROGRAM_SOURCES = new SamplingSource[GlCompatState.MAX_TEXTURE_UNITS];

    static {
        for (int slot = 0; slot < SIZE; slot++) {
            LEGACY_SOURCES[slot] = slot < GlCompatState.MAX_TEXTURE_UNITS ? new SamplingSource(slot, false) : NO_UNIT;
        }
        for (int unit = 0; unit < PROGRAM_SOURCES.length; unit++) {
            PROGRAM_SOURCES[unit] = new SamplingSource(unit, true);
        }
    }

    private static SamplingSource legacySource(int slot) {
        return LEGACY_SOURCES[slot];
    }

    public static SamplingSource getSamplingSource(int slot) {
        SamplingSource source = samplingSources[slot];
        return source == null ? legacySource(slot) : source;
    }


    private static final VulkanImage whiteTexture = VulkanImage.createWhiteTexture();
    private static final VulkanImage whiteLightTexture = VulkanImage.createWhiteTexture(16, 16);

    private static int activeTexture = 0;
    private static final Map<String, Integer> namedTextureSlots = new HashMap<>();
    private static int nextNamedTextureSlot = FIRST_CUSTOM_SLOT;

    public static void bindTexture(VulkanImage texture) {
        boundTextures[0] = texture;
        sampledViews[0] = null;
        samplingSources[0] = legacySource(0);
    }

    public static void bindTexture(int i, VulkanImage texture) {
        if (i < 0 || i >= SIZE) {
            Initializer.LOGGER.error(String.format("On Texture binding: index %d out of range [0, %d]", i, SIZE - 1));
            return;
        }

        boundTextures[i] = texture;
        sampledViews[i] = null;
        levels[i] = -1;
        samplingSources[i] = legacySource(i);
    }

    public static void bindImage(int i, VulkanImage texture, int level) {
        if (i < 0 || i > 7) {
            Initializer.LOGGER.error(String.format("On Texture binding: index %d out of range [0, %d]", i, SIZE - 1));
            return;
        }

        boundTextures[i] = texture;
        sampledViews[i] = null;
        levels[i] = level;
        samplingSources[i] = NO_UNIT;
    }

    public static void uploadSubTexture(int mipLevel, int width, int height, int xOffset, int yOffset,
                                        int unpackSkipRows, int unpackSkipPixels, int unpackRowLength,
                                        ByteBuffer buffer) {
        uploadSubTexture(mipLevel, 0, width, height, xOffset, yOffset, unpackSkipRows, unpackSkipPixels, unpackRowLength,
                         MemoryUtil.memAddress(buffer));
    }

    public static void uploadSubTexture(int mipLevel, int arrayLayer, int width, int height, int xOffset, int yOffset,
                                        int unpackSkipRows, int unpackSkipPixels, int unpackRowLength,
                                        long bufferPtr) {
        VulkanImage texture = boundTextures[activeTexture];

        if (texture == null)
            throw new NullPointerException("Texture is null at index: " + activeTexture);

        texture.uploadSubTextureAsync(mipLevel, arrayLayer, width, height, xOffset, yOffset, unpackSkipRows, unpackSkipPixels,
                                      unpackRowLength, bufferPtr);
        SpriteUpdateUtil.addTransitionedLayout(texture);
    }

    public static int getTextureIdx(String name) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.TEXTURES);
        try {

        Integer namedSlot = namedTextureSlots.get(name);
        if (namedSlot != null) {
            return namedSlot;
        }

        return switch (name) {
            case "Sampler0", "DiffuseSampler", "InSampler", "CloudFaces" -> 0;
            case "Sampler1", "BlurSampler", "DepthSampler" -> 1;
            case "Sampler2" -> 2;
            case "Sampler3" -> 3;
            case "Sampler4" -> 4;
            case "Sampler5" -> 5;
            case "Sampler6" -> 6;
            case "Sampler7" -> 7;
            default -> -1;
        };
    
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.TEXTURES, perfStart);
        }
    }

    public static int reserveTextureIdx(String name) {
        int existing = getTextureIdx(name);
        if (existing >= 0) {
            return existing;
        }
        if (nextNamedTextureSlot >= SIZE) {
            throw new IllegalStateException("No Vulkan texture selector slots remain for sampler " + name);
        }
        int slot = nextNamedTextureSlot++;
        namedTextureSlots.put(name, slot);
        return slot;
    }

    public static void clearReservedTextures() {
        for (int slot : namedTextureSlots.values()) {
            boundTextures[slot] = null;
            sampledViews[slot] = null;
            levels[slot] = -1;
            samplingSources[slot] = null;
        }
        namedTextureSlots.clear();
        nextNamedTextureSlot = FIRST_CUSTOM_SLOT;
    }

    public static void clearFramebufferBackedTextures() {
        boundTextures[0] = null;
        sampledViews[0] = null;
        levels[0] = -1;
        samplingSources[0] = legacySource(0);
        boundTextures[1] = null;
        sampledViews[1] = null;
        levels[1] = -1;
        samplingSources[1] = legacySource(1);
    }

    public static void bindShaderTextures(Pipeline pipeline) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.TEXTURES);
        try {

        var imageDescriptors = pipeline.getImageDescriptors();

        for (ImageDescriptor state : imageDescriptors) {
            bindShaderTexture(state, RenderSystem.getShaderTexture(state.imageIdx), pipeline.name);
        }

        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.TEXTURES, perfStart);
        }
    }

    /** Prepares an explicitly supplied sampler without round-tripping through RenderSystem's 12 slots. */
    public static void bindShaderTexture(ImageDescriptor descriptor, int textureId, String pipelineName) {
        long perfStart = PerformanceProbe.start(PerformanceProbe.Cpu.TEXTURES);
        try {
            boolean gui = VRenderSystem.isGuiRenderPass();
            if (descriptor.imageIdx == 2 && gui) {
                bindTexture(descriptor.imageIdx, whiteLightTexture);
            } else {
                bindGlTexture(descriptor.imageIdx, textureId);
            }
        } finally {
            PerformanceProbe.stop(PerformanceProbe.Cpu.TEXTURES, perfStart);
        }
    }

    /** Resolves a custom sampler slot without the legacy GUI lightmap substitution. */
    public static void bindRenderSystemTexture(int slot) {
        bindGlTexture(slot, RenderSystem.getShaderTexture(slot));
    }

    private static void bindGlTexture(int slot, int textureId) {
        VkGlTexture texture = VkGlTexture.getTexture(textureId);
        VulkanImage image = texture == null ? null : texture.getVulkanImage();
        if (image == null) {
            bindTexture(slot, fallbackTexture(slot));
        } else if (texture.hasIdentitySwizzle()) {
            bindTexture(slot, image);
        } else {
            // The mapping belongs to the GL name. MUI samples its R8 glyph mask as (1, 1, 1, R).
            SampledView view = texture.resolveSampledView();
            if (view == null) bindTexture(slot, fallbackTexture(slot));
            else bindSampledView(slot, image, view);
        }
    }

    public static void bindSampledView(int slot, VulkanImage image, SampledView view) {
        bindTexture(slot, image);
        sampledViews[slot] = view;
    }

    /** Explicit compatibility-program mapping; slot is not inferred as a GL unit. */
    public static void bindTextureFromUnit(int slot, int glUnit, VulkanImage image) {
        bindTexture(slot, image);
        samplingSources[slot] = glUnit >= 0 && glUnit < PROGRAM_SOURCES.length
                ? PROGRAM_SOURCES[glUnit] : new SamplingSource(glUnit, true);
    }

    public static void bindSampledViewFromUnit(int slot, int glUnit, VulkanImage image, SampledView view) {
        bindTextureFromUnit(slot, glUnit, image);
        sampledViews[slot] = view;
    }

    public static SampledView getSampledView(int slot) {
        return sampledViews[slot];
    }

    public record SampledView(long handle, long sampler, int baseMipLevel, int mipLevelCount, boolean identitySwizzle) {
        public SampledView(long handle, long sampler, int baseMipLevel, int mipLevelCount) {
            this(handle, sampler, baseMipLevel, mipLevelCount, true);
        }
    }

    public static TextureBinding captureBinding(int slot) {
        return new TextureBinding(boundTextures[slot], levels[slot], sampledViews[slot], getSamplingSource(slot));
    }

    public record TextureBinding(VulkanImage image, int level, SampledView sampledView, SamplingSource source) {
        public TextureBinding(VulkanImage image, int level, SampledView sampledView) {
            this(image, level, sampledView, NO_UNIT);
        }
        public void restore(int slot) {
            boundTextures[slot] = this.image;
            levels[slot] = this.level;
            sampledViews[slot] = this.sampledView;
            samplingSources[slot] = this.source;
        }
    }

    private static VulkanImage fallbackTexture(int imageIdx) {
        return imageIdx == 2 ? whiteLightTexture : whiteTexture;
    }

    public static VulkanImage getImage(int i) {
        return boundTextures[i];
    }

    public static void setLightTexture(VulkanImage texture) {
        boundTextures[2] = texture;
        sampledViews[2] = null;
        samplingSources[2] = legacySource(2);
    }

    public static boolean isWhiteLightTexture(VulkanImage texture) {
        return texture != null && texture == whiteLightTexture;
    }

    public static boolean isWhiteLightTextureBound() {
        return isWhiteLightTexture(boundTextures[2]);
    }

    /**
     * Establishes the actual world lightmap for an internal world draw.  A
     * prior GUI or deferred item flush is allowed to leave sampler 2 pointing
     * at the white GUI lightmap, so optimized world consumers must not inherit
     * that state accidentally.
     */
    public static boolean bindCurrentWorldLightTexture() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gameRenderer == null) {
            return false;
        }

        var lightTexture = minecraft.gameRenderer.lightTexture();
        if (lightTexture == null) {
            return false;
        }
        lightTexture.turnOnLightLayer();
        DynamicTexture dynamicLightTexture = ((LightTextureAccessor) lightTexture).vulkanmod$getLightTexture();
        if (dynamicLightTexture == null) {
            return false;
        }

        int textureId = dynamicLightTexture.getId();
        RenderSystem.setShaderTexture(2, textureId);
        VkGlTexture vkLightTexture = VkGlTexture.getTexture(textureId);
        if (vkLightTexture == null || vkLightTexture.getVulkanImage() == null) {
            return false;
        }
        bindTexture(2, vkLightTexture.getVulkanImage());
        return true;
    }

    public static void setOverlayTexture(VulkanImage texture) {
        boundTextures[1] = texture;
        sampledViews[1] = null;
        samplingSources[1] = legacySource(1);
    }

    public static void setActiveTexture(int activeTexture) {
        if (activeTexture < 0 || activeTexture >= SIZE) {
            Initializer.LOGGER.error(
                    String.format("On Texture binding: index %d out of range [0, %d]", activeTexture, SIZE - 1));
        }

        VTextureSelector.activeTexture = activeTexture;
    }

    public static VulkanImage getBoundTexture() {
        return boundTextures[activeTexture];
    }

    public static VulkanImage getBoundTexture(int i) {
        return boundTextures[i];
    }

    public static VulkanImage getWhiteTexture() {
        return whiteTexture;
    }
}
