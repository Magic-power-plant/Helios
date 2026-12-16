package net.vulkanmod.dev;

import org.lwjgl.vulkan.EXTDebugUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Development-only capture of Vulkan debug-utils messages for bounded probes. */
public final class VulkanValidationProbe {
    private static final Object LOCK = new Object();
    private static volatile boolean hasErrors;

    public static boolean hasErrors() {
        return hasErrors;
    }
    private static final List<Message> MESSAGES = new ArrayList<>();
    private static final Map<String, Message> FIRST_BY_ID = new LinkedHashMap<>();

    private VulkanValidationProbe() {
    }

    public static void record(int severity, String messageId, String text) {
        boolean error = (severity & EXTDebugUtils.VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT) != 0;
        boolean warning = (severity & EXTDebugUtils.VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT) != 0;
        if (!error && !warning) {
            return;
        }

        Message message = new Message(error, messageId == null ? "<unnamed>" : messageId,
                text == null ? "<empty>" : text);
        synchronized (LOCK) {
            if (error) hasErrors = true;
            MESSAGES.add(message);
            FIRST_BY_ID.putIfAbsent(message.id(), message);
        }
    }

    public static int warningCount() {
        synchronized (LOCK) {
            return (int) MESSAGES.stream().filter(message -> !message.error()).count();
        }
    }

    public static int errorCount() {
        synchronized (LOCK) {
            return (int) MESSAGES.stream().filter(Message::error).count();
        }
    }

    public static int errorCountAtLeast(int baseline) {
        return Math.max(0, errorCount() - baseline);
    }

    public static int messageCount() {
        synchronized (LOCK) {
            return MESSAGES.size();
        }
    }

    public static int phase25RelatedErrorCountAtLeast(int baselineMessageCount) {
        synchronized (LOCK) {
            return (int) MESSAGES.stream()
                    .skip(Math.min(baselineMessageCount, MESSAGES.size()))
                    .filter(message -> message.error() && isPhase25Related(message))
                    .count();
        }
    }

    public static List<String> phase25RelatedFirstOccurrencesAtLeast(int baselineMessageCount) {
        synchronized (LOCK) {
            return MESSAGES.stream()
                    .skip(Math.min(baselineMessageCount, MESSAGES.size()))
                    .filter(message -> message.error() && isPhase25Related(message))
                    .map(message -> message.id() + ": " + message.text())
                    .distinct()
                    .toList();
        }
    }

    public static List<String> firstOccurrences() {
        synchronized (LOCK) {
            return FIRST_BY_ID.values().stream()
                    .map(message -> message.id() + ": " + message.text())
                    .toList();
        }
    }

    public static String summary() {
        return "warnings=" + warningCount() + " errors=" + errorCount()
                + " firstOccurrences=" + firstOccurrences();
    }

    private static boolean isPhase25Related(Message message) {
        String id = message.id().toLowerCase(java.util.Locale.ROOT);
        String text = message.text().toLowerCase(java.util.Locale.ROOT);
        return id.contains("stencil")
                || id.contains("attachment")
                || id.contains("renderpass")
                || id.contains("render-pass")
                || id.contains("framebuffer")
                || id.contains("image-layout")
                || id.contains("imagelayout")
                || id.contains("imageview")
                || id.contains("use-after-free")
                || id.contains("double-free")
                || text.contains("stencil attachment")
                || text.contains("framebuffer attachment")
                || text.contains("use-after-free")
                || text.contains("double-free");
    }

    public record Message(boolean error, String id, String text) {
    }
}
