package net.vulkanmod.integration.modernui;

import com.mojang.blaze3d.systems.RenderSystem;
import icyllis.arc3d.opengl.GLTexture;
import icyllis.modernui.mc.text.GLFontAtlas;
import net.minecraft.client.Minecraft;
import net.vulkanmod.Initializer;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.gpu.FilterMode;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.TextureFormat;
import net.vulkanmod.gpu.vulkan.VulkanTextures;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** Keeps Arc3D's native glyph atlas names separate from Minecraft's Vulkan texture names. */
public final class ModernUiTextBridge {
    private static final Map<Integer, Atlas> atlases = new HashMap<>();
    private static final Deque<TextBinding> textBindings = new ArrayDeque<>();
    private static Atlas boundAtlas;
    private static long uploads;
    private static long bindings;

    private ModernUiTextBridge() {
    }

    public static void changed(GLFontAtlas atlas) {
        changed(atlas.getTexture(), atlas.getMaskFormat() == 0);
    }

    public static void changed(GLTexture source, boolean alphaOnly) {
        if (source == null) return;
        RenderSystem.assertOnRenderThread();
        int name = source.getHandle();
        Atlas entry = atlases.get(name);
        if (entry == null || entry.source != source) {
            if (entry != null) entry.close();
            entry = new Atlas(source, alphaOnly);
            atlases.put(name, entry);
        }
        entry.dirty = true;
    }

    public static void release(GLTexture source) {
        if (source == null) return;
        if (!RenderSystem.isOnRenderThread()) {
            Minecraft.getInstance().execute(() -> release(source));
            return;
        }
        var iterator = atlases.values().iterator();
        while (iterator.hasNext()) {
            Atlas entry = iterator.next();
            if (entry.source == source) {
                iterator.remove();
                if (boundAtlas == entry) boundAtlas = null;
                entry.close();
                return;
            }
        }
    }

    public static void bind(int slot, int nativeTexture) {
        RenderSystem.assertOnRenderThread();
        Atlas entry = atlases.get(nativeTexture);
        // Synchronize before opening the binding scope: a failed upload must not leave a pending restore.
        if (entry != null) {
            entry.synchronize();
            entry.texture.setTextureFilter(FilterMode.NEAREST, FilterMode.NEAREST);
        }
        TextBinding previous = new TextBinding(slot, RenderSystem.getShaderTexture(slot), boundAtlas);
        textBindings.push(previous);
        boundAtlas = entry;
        try {
            // Some bitmap-font paths use a Minecraft-owned texture already.
            RenderSystem.setShaderTexture(slot, entry == null ? nativeTexture : entry.compatibilityId);
            // MUI's RenderType enables depth writes; GUI text must not occlude later screen backgrounds.
            if (net.vulkanmod.vulkan.VRenderSystem.isGuiRenderPass()) {
                RenderSystem.depthMask(false);
            }
        } catch (RuntimeException | Error failure) {
            try { endText(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        if (entry != null && ++bindings == 1) {
            Initializer.LOGGER.info("MUI_TEXT_VULKAN_BIND native={} compatibility={} alphaOnly={}",
                    nativeTexture, entry.compatibilityId, entry.alphaOnly);
        }
    }

    public static void endText() {
        if (textBindings.isEmpty()) return;
        TextBinding previous = textBindings.pop();
        try {
            RenderSystem.setShaderTexture(previous.slot, previous.texture);
        } finally {
            boundAtlas = previous.atlas;
        }
    }

    private record TextBinding(int slot, int texture, Atlas atlas) { }

    /** TextRenderType's GL sampler override applies only to its current atlas. */
    public static void sampler(int slot, int sampler) {
        if (slot == 0 && boundAtlas != null) {
            FilterMode filter = sampler == 0 ? FilterMode.NEAREST : FilterMode.LINEAR;
            boundAtlas.texture.setTextureFilter(filter, filter);
        }
    }

    public static long bindings() { return bindings; }
    public static long uploads() { return uploads; }

    public static void close() {
        for (Atlas atlas : atlases.values()) atlas.close();
        atlases.clear();
        textBindings.clear();
        boundAtlas = null;
    }

    private static final class Atlas {
        private final GLTexture source;
        private final boolean alphaOnly;
        private GpuTexture texture;
        private int compatibilityId;
        private boolean dirty = true;

        private Atlas(GLTexture source, boolean alphaOnly) {
            this.source = source;
            this.alphaOnly = alphaOnly;
        }

        private void synchronize() {
            if (!dirty && texture != null) return;
            int width = source.getWidth();
            int height = source.getHeight();
            int pixels = Math.multiplyExact(width, height);
            ByteBuffer rgba = MemoryUtil.memAlloc(Math.multiplyExact(pixels, 4));
            ByteBuffer red = alphaOnly ? MemoryUtil.memAlloc(pixels) : null;
            try {
                try (var ignored = ModernUiBridge.useOpenGl()) {
                    read(source.getHandle(), alphaOnly ? GL11C.GL_RED : GL11C.GL_RGBA, alphaOnly ? red : rgba);
                }
                if (alphaOnly) {
                    for (int i = 0; i < pixels; i++) {
                        int offset = i * 4;
                        rgba.put(offset, (byte) 255);
                        rgba.put(offset + 1, (byte) 255);
                        rgba.put(offset + 2, (byte) 255);
                        rgba.put(offset + 3, red.get(i));
                    }
                }
                GpuDevice device = GpuDevice.get();
                if (texture == null) {
                    texture = device.createTexture("Modern UI glyph atlas", GpuTexture.USAGE_COPY_DST
                            | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, width, height);
                    compatibilityId = VkGlTexture.genTextureId();
                    VkGlTexture.bindBorrowedImage(compatibilityId, VulkanTextures.image(texture));
                }
                try (var encoder = device.createCommandEncoder()) {
                    encoder.writeToTexture(texture, rgba, 0, 0, width, height);
                }
                dirty = false;
                uploads++;
            } finally {
                MemoryUtil.memFree(red);
                MemoryUtil.memFree(rgba);
            }
        }

        private void close() {
            if (compatibilityId != 0) VkGlTexture.glDeleteTextures(compatibilityId);
            if (texture != null) texture.close();
            compatibilityId = 0;
            texture = null;
        }
    }

    private static void read(int name, int format, ByteBuffer destination) {
        int oldTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int oldBuffer = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
        int alignment = GL11C.glGetInteger(GL11C.GL_PACK_ALIGNMENT);
        int rowLength = GL11C.glGetInteger(GL11C.GL_PACK_ROW_LENGTH);
        int skipRows = GL11C.glGetInteger(GL11C.GL_PACK_SKIP_ROWS);
        int skipPixels = GL11C.glGetInteger(GL11C.GL_PACK_SKIP_PIXELS);
        try {
            GL21C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_ALIGNMENT, 1);
            GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS, 0);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, name);
            GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D, 0, format, GL11C.GL_UNSIGNED_BYTE, destination);
        } finally {
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, oldTexture);
            GL21C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, oldBuffer);
            GL11C.glPixelStorei(GL11C.GL_PACK_ALIGNMENT, alignment);
            GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH, rowLength);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS, skipRows);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS, skipPixels);
        }
    }
}
