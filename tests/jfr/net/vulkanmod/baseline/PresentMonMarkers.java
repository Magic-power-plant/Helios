package net.vulkanmod.baseline;

import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes process and QPC markers used to trim external PresentMon captures. */
public final class PresentMonMarkers {
    private PresentMonMarkers() {}

    public static void pid(Path root) throws IOException {
        Files.writeString(root.resolve("presentmon.pid"), Long.toString(ProcessHandle.current().pid()));
    }

    public static void sampleStart(Path root) throws IOException {
        write(root.resolve("presentmon-start.properties"));
    }

    public static void sampleStop(Path root) throws IOException {
        write(root.resolve("presentmon-stop.properties"));
    }

    private static void write(Path path) throws IOException {
        Files.writeString(path, "qpcTicks=" + GLFW.glfwGetTimerValue() + "\n" +
                "frequency=" + GLFW.glfwGetTimerFrequency() + "\n");
    }
}
