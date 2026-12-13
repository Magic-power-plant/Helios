package net.vulkanmod.integration.opengl;

import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;

/** Run only in the OpenGL process. Minecraft's core context cannot execute display lists. */
final class LegacyReference {
    static void render() throws Exception {
        long original = glfwGetCurrentContext();
        var caps = GL.getCapabilities();
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_COMPAT_PROFILE);
        long reference = glfwCreateWindow(8, 8, "GL reference", 0, 0);
        if (reference == 0) throw new AssertionError("Missing GL compatibility context");
        try (var stack = MemoryStack.stackPush()) {
            glfwMakeContextCurrent(reference);
            GL.createCapabilities(false);
            glViewport(0, 0, 8, 8);
            glEnable(GL_DEPTH_TEST);
            glMatrixMode(GL_PROJECTION);
            glOrtho(0, 8, 0, 8, -1, 1);
            glMatrixMode(GL_MODELVIEW);
            int first = glGenLists(2);
            glNewList(first, 0x1300);
            glBegin(7);
            glColor4f(1, 0, 0, 1);
            glTexCoord2f(0, 0);
            glVertex2f(0, 0);
            glTexCoord2f(1, 0);
            glVertex2f(4, 0);
            glTexCoord2f(1, 1);
            glVertex2f(4, 4);
            glColor4f(0, 1, 0, 1);
            glTexCoord2f(0, 1);
            glVertex2f(0, 4);
            glEnd();
            glEndList();
            int source = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, source);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE,
                    stack.malloc(4).putInt(0xff00ffff).flip());
            glClearColor(0, 0, 0, 0);
            glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
            glNewList(first + 1, 0x1301);
            glPushMatrix();
            glTranslatef(2, 2, 0);
            glEnable(GL_TEXTURE_2D);
            glShadeModel(0x1D00);
            glCallList(first);
            glDisable(GL_TEXTURE_2D);
            glPopMatrix();
            glEndList();
            var result = stack.calloc(576);
            glReadPixels(0, 0, 8, 8, GL_RGBA, GL_UNSIGNED_BYTE, result);
            glReadPixels(0, 0, 8, 8, GL_DEPTH_COMPONENT, GL_FLOAT, result.position(256).asFloatBuffer());
            glGetFloatv(GL_MODELVIEW_MATRIX, result.position(512).asFloatBuffer());
            if (glGetError() != 0) throw new AssertionError("GL reference drawing failed");
            byte[] bytes = new byte[576];
            result.rewind().get(bytes);
            Files.write(Path.of("legacy.bin"), bytes);
        } finally {
            glfwMakeContextCurrent(original);
            GL.setCapabilities(caps);
            glfwDestroyWindow(reference);
            glfwDefaultWindowHints();
        }
    }
}
