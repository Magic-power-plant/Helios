package net.vulkanmod.integration.opengl;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/** The semantic provider and call-site wrappers read the same frozen identity. */
public final class GlCompatStrings {
    public static final String VENDOR = "VulkanMod";
    public static final String RENDERER = "VulkanMod Vulkan Compatibility Renderer";
    public static final String SHADING_LANGUAGE_VERSION = "3.30 VulkanMod Compatibility";
    /** GL_ARB_shader_bit_encoding: floatBitsToInt/intBitsToFloat family, part of the GLSL 3.30 the compiler accepts. */
    public static final java.util.List<String> EXTENSION_NAMES = GlCompatCapabilities.current().extensions();
    public static final String EXTENSIONS = String.join(" ", EXTENSION_NAMES);

    private GlCompatStrings() {
    }

    /** The reported string, or null for a name glGetString does not accept. */
    public static String get(int name) {
        return switch (name) {
            case GL11.GL_VENDOR -> VENDOR;
            case GL11.GL_RENDERER -> RENDERER;
            case GL11.GL_VERSION -> GlCompatCapabilities.current().version();
            case GL20.GL_SHADING_LANGUAGE_VERSION -> SHADING_LANGUAGE_VERSION;
            case GL11.GL_EXTENSIONS -> EXTENSIONS;
            default -> null;
        };
    }

    /** glGetStringi(GL_EXTENSIONS, index): the extension name, or null when index is out of range. */
    public static String extension(int index) {
        return index >= 0 && index < EXTENSION_NAMES.size() ? EXTENSION_NAMES.get(index) : null;
    }

    private static final java.util.Map<Integer, java.nio.ByteBuffer> PINNED = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Integer, java.nio.ByteBuffer> PINNED_EXTENSIONS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Stable NUL-terminated copy of {@link #extension(int)}; 0 when index is out of range. */
    public static long extensionAddress(int index) {
        String value = extension(index);
        if (value == null) return 0L;
        return org.lwjgl.system.MemoryUtil.memAddress(PINNED_EXTENSIONS.computeIfAbsent(index, i -> org.lwjgl.system.MemoryUtil.memUTF8(value)));
    }

    /**
     * A stable NUL-terminated copy of {@link #get(int)} for call sites that take the raw pointer (nglGetString).
     * The values are constants, so each is pinned once for the process lifetime; 0 for an unknown name.
     */
    public static long address(int name) {
        String value = get(name);
        if (value == null) return 0L;
        return org.lwjgl.system.MemoryUtil.memAddress(PINNED.computeIfAbsent(name, n -> org.lwjgl.system.MemoryUtil.memUTF8(value)));
    }
}
