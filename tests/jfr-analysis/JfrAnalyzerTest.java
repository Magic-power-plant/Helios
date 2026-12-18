import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JfrAnalyzerTest {
    @Test
    void inclusiveCountsDeduplicateRecursiveFrames() {
        Map<String, Long> counts = new LinkedHashMap<>();
        JfrAnalyzer.addInclusive(counts, List.of("A.render", "B.render", "A.render"), 7L);

        assertEquals(Map.of("A.render", 7L, "B.render", 7L), counts);
    }

    @Test
    void stackKeysAreRootToLeaf() {
        assertEquals("main -> render -> draw",
                JfrAnalyzer.stackKey(List.of("draw", "render", "main")));
    }

    @Test
    void nativeCallerAndProjectCallerAreDistinct() {
        List<String> stack = List.of(
                "org.lwjgl.vulkan.VK10.vkQueueSubmit",
                "net.vulkanmod.vulkan.Renderer.submitFrame",
                "net.minecraft.client.Minecraft.runTick",
                "main");

        assertEquals("net.vulkanmod.vulkan.Renderer.submitFrame",
                JfrAnalyzer.callerAfter(stack, "org.lwjgl.vulkan.VK10.vkQueueSubmit"));
        assertEquals("net.vulkanmod.vulkan.Renderer.submitFrame",
                JfrAnalyzer.firstProjectCaller(stack));
        assertEquals("<none>", JfrAnalyzer.firstProjectCaller(List.of("org.lwjgl.glfw.GLFW.glfwPollEvents")));
    }

    @Test
    void nativeRunnableStateIsNotTreatedAsProofOfCpuExecution() {
        assertTrue(JfrAnalyzer.isRunnable("STATE_RUNNABLE"));
        assertTrue(JfrAnalyzer.isRunnable(null));
        assertFalse(JfrAnalyzer.isRunnable("STATE_WAITING"));
    }
}
