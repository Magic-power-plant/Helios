package net.vulkanmod.integration.opengl;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.vulkanmod.backend.BackendSelection;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.libffi.LibFFI;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.function.IntSupplier;

import static net.vulkanmod.integration.opengl.GlCallsiteDispatch.*;
import static org.lwjgl.opengl.GL33C.GL_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL33C.GL_BLEND;
import static org.lwjgl.opengl.GL33C.GL_COLOR_ATTACHMENT0;
import static org.lwjgl.opengl.GL33C.GL_COLOR_BUFFER_BIT;
import static org.lwjgl.opengl.GL33C.GL_COMPILE_STATUS;
import static org.lwjgl.opengl.GL33C.GL_CULL_FACE;
import static org.lwjgl.opengl.GL33C.GL_CURRENT_PROGRAM;
import static org.lwjgl.opengl.GL33C.GL_DEPTH_TEST;
import static org.lwjgl.opengl.GL33C.GL_ELEMENT_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL33C.GL_ELEMENT_ARRAY_BUFFER_BINDING;
import static org.lwjgl.opengl.GL33C.GL_EXTENSIONS;
import static org.lwjgl.opengl.GL33C.GL_FLOAT;
import static org.lwjgl.opengl.GL33C.GL_FRAGMENT_SHADER;
import static org.lwjgl.opengl.GL33C.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL33C.GL_FRAMEBUFFER_BINDING;
import static org.lwjgl.opengl.GL33C.GL_FRAMEBUFFER_COMPLETE;
import static org.lwjgl.opengl.GL33C.GL_INVALID_ENUM;
import static org.lwjgl.opengl.GL33C.GL_INVALID_OPERATION;
import static org.lwjgl.opengl.GL33C.GL_LINK_STATUS;
import static org.lwjgl.opengl.GL33C.GL_MAJOR_VERSION;
import static org.lwjgl.opengl.GL33C.GL_MINOR_VERSION;
import static org.lwjgl.opengl.GL33C.GL_NEAREST;
import static org.lwjgl.opengl.GL33C.GL_NUM_EXTENSIONS;
import static org.lwjgl.opengl.GL33C.GL_RGBA;
import static org.lwjgl.opengl.GL33C.GL_RGBA8;
import static org.lwjgl.opengl.GL33C.GL_SCISSOR_TEST;
import static org.lwjgl.opengl.GL33C.GL_STATIC_DRAW;
import static org.lwjgl.opengl.GL33C.GL_TEXTURE0;
import static org.lwjgl.opengl.GL33C.GL_TEXTURE_2D;
import static org.lwjgl.opengl.GL33C.GL_TEXTURE_BINDING_2D;
import static org.lwjgl.opengl.GL33C.GL_TEXTURE_MAG_FILTER;
import static org.lwjgl.opengl.GL33C.GL_TEXTURE_MIN_FILTER;
import static org.lwjgl.opengl.GL33C.GL_TRIANGLES;
import static org.lwjgl.opengl.GL33C.GL_TRUE;
import static org.lwjgl.opengl.GL33C.GL_UNSIGNED_BYTE;
import static org.lwjgl.opengl.GL33C.GL_UNSIGNED_SHORT;
import static org.lwjgl.opengl.GL33C.GL_VERSION;
import static org.lwjgl.opengl.GL33C.GL_VERTEX_ARRAY_BINDING;
import static org.lwjgl.opengl.GL33C.GL_VERTEX_SHADER;
import static org.lwjgl.system.MemoryUtil.*;

/** Isolated real-device integration test. No LWJGL GLxx wrappers (some are themselves mixed in). */
@Mod.EventBusSubscriber(modid = "vulkanmod", value = Dist.CLIENT)
public final class EntryProbe {
    private enum Route { JAVA, POINTER, MIXED }
    private static boolean done;
    private final Route route;
    private int calls;
    private final java.util.List<Integer> errors = new java.util.ArrayList<>();
    private final java.util.Map<String, Object> queries = new LinkedHashMap<>();
    private final MemoryStack stack;
    private final SemanticGlFunctionProvider provider = GlCompatRuntime.provider();

    private EntryProbe(Route route, MemoryStack stack) {
        this.route = route;
        this.stack = stack;
    }

    private static void require(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }

    @SubscribeEvent
    public static void tick(TickEvent.RenderTickEvent event) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        if (done || event.phase != TickEvent.Phase.END || mc.getOverlay() != null || !(mc.screen instanceof TitleScreen)) return;
        done = true;
        try {
            String mode = System.getProperty("vulkanmod.entryBackend");
            require(BackendSelection.fellBackToOpenGl() == mode.equals("fallback"), "fallback state");
            if (!mode.equals("vulkan")) {
                require(BackendSelection.isOpenGl() && !GlCompatRuntime.isInstalled(), "OpenGL cold launch");
                require(GLFW.glfwGetCurrentContext() != 0 && GL.getCapabilities().OpenGL32, "native context");
                if (mode.equals("opengl")) LegacyReference.render();
                Files.writeString(Path.of("entry.json"), "{\"backend\":\"" + mode + "\"}");
                return;
            }
            require(GlCompatRuntime.isInstalled() && GLFW.glfwGetCurrentContext() == 0, "semantic provider required");
            require(getCapabilities() == GL.getCapabilities(), "redirected capabilities identity");
            compare();
        } catch (Throwable failure) {
            failure.printStackTrace();
            Files.writeString(Path.of("failure.txt"), failure.toString());
        } finally {
            mc.stop();
        }
    }

    private static void compare() throws Exception {
        var results = new LinkedHashMap<String, Object>();
        var diagnostics = GlCompatRuntime.provider().diagnostics();
        byte[] reference = null;
        java.util.Map<String, Object> referenceQueries = null;
        for (Route route : Route.values()) {
            long before = diagnostics.callbackCalls();
            try (var scope = MemoryStack.stackPush()) {
                var probe = new EntryProbe(route, scope);
                byte[] image = probe.draw();
                long callbacks = diagnostics.callbackCalls() - before;
                require(callbacks == switch (route) {
                    case JAVA -> 0;
                    case POINTER -> probe.calls;
                    case MIXED -> probe.calls / 2;
                }, route + " unexpected callback count " + callbacks + "/" + probe.calls);
                Files.write(Path.of(route + ".rgba"), image);
                require(reference == null || Arrays.equals(reference, image), route + " pixel mismatch");
                require(referenceQueries == null || referenceQueries.equals(probe.queries), route + " query mismatch");
                referenceQueries = probe.queries;
                reference = image;
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image));
                results.put(route.name(), java.util.Map.of("sha256", hash, "callbacks", callbacks, "calls", probe.calls,
                        "queries", probe.queries, "errors", probe.errors));
            }
        }
        try (var scope = MemoryStack.stackPush()) {
            new EntryProbe(Route.JAVA, scope).part4();
            results.put("part4", "passed");
        }
        require(diagnostics.callbackFaults() == 0 && diagnostics.wrongThreadCalls() == 0, "provider faults");
        results.put("version", GlCompatCapabilities.current().version());
        results.put("limits", GlCompatCapabilities.current().limits());
        Files.writeString(Path.of("entry.json"), new GsonBuilder().setPrettyPrinting().create().toJson(results));
        System.out.println("VULKANMOD_GL_ENTRY_PASS " + results);
    }

    private void part4() throws Exception {
        int texture = glGenTextures(), fbo = glGenFramebuffers();
        texture(texture, 8, null);
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
        int vao = glGenVertexArrays();
        glBindVertexArray(vao);
        int vs = shader(GL_VERTEX_SHADER, """
                #version 330 core
                out vec2 point;
                out float tag;
                void main() {
                    point = vec2(gl_VertexID == 1 ? 3 : -1, gl_VertexID == 2 ? 3 : -1);
                    tag = float(gl_VertexID + 7);
                    gl_Position = vec4(point, 0, 1);
                }
                """);
        int fs = shader(GL_FRAGMENT_SHADER, "#version 330 core\nout vec4 c; void main(){c=vec4(1,0,0,1);}");
        int program = glCreateProgram();
        glAttachShader(program, vs);
        glAttachShader(program, fs);
        glLinkProgram(program);
        require(glGetProgrami(program, GL_LINK_STATUS) == 1, glGetProgramInfoLog(program));
        glUseProgram(program);
        glViewport(0, 0, 8, 8);
        int query = glGenQueries();
        for (int expected : new int[]{0, 1}) {
            glBeginQuery(0x8914, query);
            if (expected == 1) glDrawArrays(GL_TRIANGLES, 0, 3);
            glEndQuery(0x8914);
            for (int mode = 0x8E13; mode <= 0x8E16; mode++) {
                glClearColor(0, 0, 0, 0);
                glClear(GL_COLOR_BUFFER_BIT);
                invoke("glBeginConditionalRender", query, mode);
                glFinish();
                glDrawArrays(GL_TRIANGLES, 0, 3);
                glEndConditionalRender();
                pixel(expected == 1 ? 0xff0000ff : 0);
            }
        }
        glBeginQuery(0x8914, query);
        glEndQuery(0x8914);
        require(glGetQueryObjecti(query, 0x8867) == 0, "pending query");
        glClear(GL_COLOR_BUFFER_BIT);
        glBeginConditionalRender(query, 0x8E14);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glEndConditionalRender();
        pixel(0xff0000ff);
        glDeleteQueries(query);
        glBeginConditionalRender(query, 0x8E13);
        error(0x502, "deleted query");
        glEndConditionalRender();
        error(0x502, "unmatched end");
        glBeginConditionalRender(query, -1);
        error(0x500, "invalid conditional mode");
        System.out.println("PART4 conditional passed");
        glTransformFeedbackVaryings(program, "point", -1);
        error(0x500, "invalid layout");
        int buffer = glGenBuffers(), second = glGenBuffers();
        for (int layout : new int[]{0x8C8C, 0x8C8D}) {
            glTransformFeedbackVaryings(program, new String[]{"point", "tag"}, layout);
            glLinkProgram(program);
            require(glGetProgrami(program, GL_LINK_STATUS) == 1, glGetProgramInfoLog(program));
            glUseProgram(program);
            var size = stack.ints(0);
            var type = stack.ints(0);
            require(glGetProgrami(program, 0x8C83) == 2 && glGetProgrami(program, 0x8C7F) == layout
                    && glGetTransformFeedbackVarying(program, 0, size, type).equals("point")
                    && type.get(0) == 0x8B50 && size.get(0) == 1, "feedback reflection");
            var name = stack.calloc(4);
            var length = stack.ints(0);
            invoke("glGetTransformFeedbackVarying", program, 1, 4, memAddress(length), memAddress(size),
                    memAddress(type), memAddress(name));
            require(length.get(0) == 3 && type.get(0) == GL_FLOAT && memASCII(name, 3).equals("tag"), "native varying");
            glGetTransformFeedbackVarying(program, 2, size, type);
            error(0x501, "invalid varying index");
            glBindBufferBase(0x8C8E, 0, buffer);
            glBufferData(0x8C8E, 36L, GL_STATIC_DRAW);
            glBindBufferBase(0x8C8E, 1, second);
            glBufferData(0x8C8E, 12L, GL_STATIC_DRAW);
            error(0, "feedback setup");
            glEnable(0x8C89);
            int written = glGenQueries();
            glBeginQuery(0x8C88, written);
            invoke("glBeginTransformFeedback", GL_TRIANGLES);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            glEndTransformFeedback();
            glEndQuery(0x8C88);
            require(glGetQueryObjecti(written, 0x8866) == 1, "captured primitive count");
            glDeleteQueries(written);
            glDisable(0x8C89);
            error(0, "capture");
            var data = stack.callocFloat(9);
            glBindBuffer(GL_ARRAY_BUFFER, buffer);
            glGetBufferSubData(GL_ARRAY_BUFFER, 0, data);
            float[] expected = layout == 0x8C8C ? new float[]{-1,-1,7,3,-1,8,-1,3,9} : new float[]{-1,-1,3,-1,-1,3};
            for (int i = 0; i < expected.length; i++)
                require(data.get(i) == expected[i], "capture " + layout + " at " + i + " got " + data.get(i));
            if (layout == 0x8C8D) {
                var tags = stack.callocFloat(3);
                glGetBufferSubData(0x8C8E, 0, tags);
                for (int i = 0; i < 3; i++) require(tags.get(i) == 7 + i, "separate tag");
            }
        }
        glDeleteBuffers(second);
        glBeginTransformFeedback(GL_TRIANGLES);
        error(0x502, "missing capture buffer");
        glBeginTransformFeedback(-1);
        error(0x500, "capture mode");
        System.out.println("PART4 feedback passed");
        int replay = shader(GL_VERTEX_SHADER, "#version 330 core\nlayout(location=0) in vec2 p; void main(){gl_Position=vec4(p,0,1);}");
        glDetachShader(program, vs);
        glAttachShader(program, replay);
        glTransformFeedbackVaryings(program, new String[0], 0x8C8C);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0L);
        glEnableVertexAttribArray(0);
        glDetachShader(program, fs);
        for (int target : new int[]{0x9100, 0x9102}) {
            int image = glGenTextures();
            glBindTexture(target, image);
            if (target == 0x9100) glTexImage2DMultisample(target, 4, GL_RGBA8, 8, 8, true);
            else invoke("glTexImage3DMultisample", target, 4, GL_RGBA8, 8, 8, 2, 0);
            error(0, "multisample storage");
            int samples = glGetTexLevelParameteri(target, 0, 0x9106);
            require(samples == 4 && glGetTexLevelParameteri(target, 0, 0x9107) == (target == 0x9100 ? 1 : 0), "samples");
            if (target == 0x9100) glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, target, image, 0);
            else glFramebufferTextureLayer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, image, 0, 1);
            require(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE, "MS FBO");
            glClearColor(0, 1, 0, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
            error(0, "MS clear");
            String sampler = target == 0x9100 ? "sampler2DMS" : "sampler2DMSArray";
            String coord = target == 0x9100 ? "ivec2(2)" : "ivec3(2,2,1)";
            int fetch = shader(GL_FRAGMENT_SHADER, "#version 330 core\nuniform " + sampler
                    + " source; out vec4 c; void main(){c=vec4(0); for(int i=0;i<4;i++)c+=texelFetch(source,"
                    + coord + ",i)*0.25;}");
            glAttachShader(program, fetch);
            glLinkProgram(program);
            require(glGetProgrami(program, GL_LINK_STATUS) == 1, glGetProgramInfoLog(program));
            glUseProgram(program);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            error(0, "MS fetch and feedback replay");
            pixel(0xff00ff00);
            glDetachShader(program, fetch);
            glDeleteShader(fetch);
            glDeleteTextures(image);
            glTexImage2DMultisample(0x9100, 0, GL_RGBA8, 8, 8, true);
            error(0x501, "MS sample count");
            if (target == 0x9100) glTexImage2DMultisample(target, 4, GL_RGBA8, 8, 8, true);
            else glTexImage3DMultisample(target, 4, GL_RGBA8, 8, 8, 2, true);
            error(0x502, "deleted MS texture");
        }
        System.out.println("PART4 multisample passed");
        glUseProgram(0);
        glDeleteProgram(program);
        glDeleteShader(vs);
        glDeleteShader(replay);
        glMatrixMode(0x1700);
        error(0x502, "core profile");
        Legacy.run(this);
        glDeleteShader(fs);
        glDeleteBuffers(buffer);
        glBindVertexArray(0);
        glDeleteVertexArrays(vao);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glDeleteFramebuffers(fbo);
        glDeleteTextures(texture);
    }

    @GlLegacyEntry
    private static final class Legacy {
        static void run(EntryProbe probe) throws Exception {
            int depth = glGenRenderbuffers();
            glBindRenderbuffer(0x8D41, depth);
            glRenderbufferStorage(0x8D41, 0x8CAC, 8, 8);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, 0x8D00, 0x8D41, depth);
            require(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE, "depth FBO");
            glEnable(GL_DEPTH_TEST);
            glDepthMask(true);
            glDepthFunc(0x201);
            glClearDepth(1.0);
            probe.error(0, "legacy depth");
            glMatrixMode(0x1701);
            glLoadIdentity();
            glOrtho(0, 8, 0, 8, -1, 1);
            glPushMatrix();
            glPushMatrix();
            probe.error(0x503, "overflow");
            glPopMatrix();
            glPopMatrix();
            probe.error(0x504, "underflow");
            glMatrixMode(0x1700);
            glLoadIdentity();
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
            probe.texture(source, 1, probe.stack.malloc(4).putInt(0xff00ffff).flip());
            glClearColor(0, 0, 0, 0);
            glClear(GL_COLOR_BUFFER_BIT | 0x100);
            glNewList(first + 1, 0x1301);
            glPushMatrix();
            probe.invoke("glTranslatef", Float.floatToIntBits(2), Float.floatToIntBits(2), 0);
            glEnable(GL_TEXTURE_2D);
            glShadeModel(0x1D00);
            glCallList(first);
            glDisable(GL_TEXTURE_2D);
            glPopMatrix();
            glEndList();
            probe.error(0, "legacy draw");
            probe.pixel(0xff00ff00);
            var matrix = new float[16];
            glGetFloatv(0xBA6, matrix);
            require(matrix[12] == 0 && matrix[0] == 1 && matrix[15] == 1, "restored matrix");
            var result = probe.stack.calloc(576);
            glReadPixels(0, 0, 8, 8, GL_RGBA, GL_UNSIGNED_BYTE, result);
            var depths = result.position(256).asFloatBuffer();
            for (int i = 0; i < 64; i++)
                glReadPixels(i % 8, i / 8, 1, 1, 0x1902, GL_FLOAT, depths.position(i));
            result.position(512).asFloatBuffer().put(matrix);
            probe.error(0, "legacy readback");
            byte[] bytes = new byte[576];
            result.rewind().get(bytes);
            Files.write(Path.of("legacy.bin"), bytes);
            Path reference = Path.of("../opengl/legacy.bin");
            if (Files.exists(reference)) {
                var expected = ByteBuffer.wrap(Files.readAllBytes(reference)).order(result.order());
                for (int i = 0; i < 256; i += 4)
                    require(expected.getInt(i) == result.getInt(i), "legacy color " + i / 4);
                for (int i = 256; i < 576; i += 4)
                    require(Math.abs(expected.getFloat(i) - result.getFloat(i)) <= 1e-6, "legacy depth/matrix " + i);
                System.out.println("PART4 legacy reference matched");
            }
            glDisable(GL_DEPTH_TEST);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, 0x8D00, 0x8D41, 0);
            glDeleteRenderbuffers(depth);
            glClear(GL_COLOR_BUFFER_BIT);
            glCallList(first + 1);
            probe.pixel(0xff00ff00);
            glDeleteLists(first, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            glCallList(first + 1);
            probe.pixel(0);
            require(!glIsList(first) && glIsList(first + 1), "list lifetime");
            glDeleteLists(first + 1, 1);
            glDeleteTextures(source);
            glBegin(4);
            glClear(GL_COLOR_BUFFER_BIT);
            glEnd();
            probe.error(0x502, "clear inside primitive");
            glBegin(4);
            glBegin(4);
            glEnd();
            probe.error(0x502, "nested begin");
            glEnd();
            probe.error(0x502, "unmatched end");
            glBegin(10);
            probe.error(0x500, "invalid primitive");
            System.out.println("PART4 legacy passed");
        }
    }

    private void pixel(int expected) {
        var pixel = stack.calloc(4);
        glReadPixels(3, 3, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
        error(0, "pixel read");
        require(pixel.getInt(0) == expected, "expected " + Integer.toHexString(expected)
                + " got " + Integer.toHexString(pixel.getInt(0)));
    }

    private boolean pointer() {
        calls++;
        return route == Route.POINTER || (route == Route.MIXED && calls % 2 == 0);
    }

    private void run(String name, Runnable java, long... args) {
        if (pointer()) invoke(name, args);
        else java.run();
    }

    private int value(String name, IntSupplier java, long... args) {
        return pointer() ? (int) invoke(name, args) : java.getAsInt();
    }

    private long invoke(String name, long... args) {
        var signature = provider.registry().contract(name).signature();
        var kinds = signature.argumentKinds();
        long address;
        try {
            var table = GL.getCapabilities();
            address = table.getClass().getField(name).getLong(table);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError(name, missing);
        }
        require(address != 0 && address == provider.getFunctionAddress(name)
                && address == GL.getFunctionProvider().getFunctionAddress(name) && args.length == kinds.length, name);
        try (var cif = signature.createCif(); var scope = MemoryStack.stackPush()) {
            var values = scope.mallocPointer(args.length);
            for (int i = 0; i < args.length; i++) {
                long p = memAddress(scope.calloc(8));
                switch (kinds[i]) {
                    case UINT8 -> memPutByte(p, (byte) args[i]);
                    case SINT32, FLOAT -> memPutInt(p, (int) args[i]);
                    case POINTER, POINTER_SIZED -> memPutAddress(p, args[i]);
                    default -> throw new AssertionError(name);
                }
                values.put(i, p);
            }
            var out = scope.calloc(16);
            LibFFI.ffi_call(cif, address, out, values);
            return out.getLong(0);
        }
    }

    private int gen(String name, IntSupplier java) {
        if (!pointer()) return java.getAsInt();
        var out = stack.ints(0);
        invoke(name, 1, memAddress(out));
        return out.get(0);
    }

    private int query(int pname) {
        if (!pointer()) return glGetInteger(pname);
        var out = stack.ints(-1);
        invoke("glGetIntegerv", pname, memAddress(out));
        return out.get(0);
    }

    private void error(int expected, String stage) {
        int actual = value("glGetError", GlCallsiteDispatch::glGetError);
        errors.add(actual);
        require(actual == expected, route + " " + stage + " GL error " + Integer.toHexString(actual));
    }

    private int shader(int type, String text) {
        int shader = value("glCreateShader", () -> glCreateShader(type), type);
        var strings = stack.pointers(memAddress(stack.UTF8(text)));
        run("glShaderSource", () -> glShaderSource(shader, text), shader, 1, memAddress(strings), 0);
        run("glCompileShader", () -> glCompileShader(shader), shader);
        var result = stack.ints(0);
        run("glGetShaderiv", () -> glGetShaderiv(shader, GL_COMPILE_STATUS, result), shader, GL_COMPILE_STATUS, memAddress(result));
        if (result.get(0) != GL_TRUE) throw new AssertionError(glGetShaderInfoLog(shader));
        return shader;
    }

    private void texture(int id, int size, ByteBuffer data) {
        run("glBindTexture", () -> glBindTexture(GL_TEXTURE_2D, id), GL_TEXTURE_2D, id);
        for (int param : new int[]{GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER}) {
            run("glTexParameteri", () -> glTexParameteri(GL_TEXTURE_2D, param, GL_NEAREST), GL_TEXTURE_2D, param, GL_NEAREST);
        }
        run("glTexImage2D", () -> glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, size, size, 0, GL_RGBA, GL_UNSIGNED_BYTE, data),
                GL_TEXTURE_2D, 0, GL_RGBA8, size, size, 0, GL_RGBA, GL_UNSIGNED_BYTE, memAddressSafe(data));
    }

    private byte[] draw() {
        String version = pointer() ? memASCII(invoke("glGetString", GL_VERSION)) : glGetString(GL_VERSION);
        require(version.startsWith(query(GL_MAJOR_VERSION) + "." + query(GL_MINOR_VERSION)), version);
        require(query(GL_NUM_EXTENSIONS) == 1, "extension count");
        String extension = pointer() ? memASCII(invoke("glGetStringi", GL_EXTENSIONS, 0)) : glGetStringi(GL_EXTENSIONS, 0);
        require(capability(extension) && getCapabilities().GL_ARB_shader_bit_encoding, extension);
        queries.put("version", version);
        queries.put("extension", extension);
        for (var limit : GlCompatCapabilities.current().limits().entrySet()) {
            int actual = query(limit.getKey());
            require(actual == limit.getValue() && actual >= 0, "device limit " + limit);
            queries.put("0x" + Integer.toHexString(limit.getKey()), actual);
        }
        error(0, "start");
        int fbo = gen("glGenFramebuffers", GlCallsiteDispatch::glGenFramebuffers);
        int target = gen("glGenTextures", GlCallsiteDispatch::glGenTextures);
        int source = gen("glGenTextures", GlCallsiteDispatch::glGenTextures);
        run("glActiveTexture", () -> glActiveTexture(GL_TEXTURE0), GL_TEXTURE0);
        texture(target, 8, null);
        run("glBindFramebuffer", () -> glBindFramebuffer(GL_FRAMEBUFFER, fbo), GL_FRAMEBUFFER, fbo);
        run("glFramebufferTexture2D", () -> glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target, 0),
                GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, target, 0);
        int status = value("glCheckFramebufferStatus", () -> glCheckFramebufferStatus(GL_FRAMEBUFFER), GL_FRAMEBUFFER);
        require(status == GL_FRAMEBUFFER_COMPLETE && query(GL_FRAMEBUFFER_BINDING) == fbo, "FBO " + status);
        queries.put("framebufferStatus", status);
        var texels = stack.malloc(16);
        texels.putInt(0xff0000ff).putInt(0xff00ff00).putInt(0xffff0000).putInt(0xffffffff).flip();
        texture(source, 2, texels);
        require(query(GL_TEXTURE_BINDING_2D) == source, "texture binding");
        error(0, "textures");
        int vertex = shader(GL_VERTEX_SHADER, """
                #version 330 core
                layout(location=0) in vec2 pos;
                out vec2 uv;
                void main() { uv = pos * 0.5 + 0.5; gl_Position = vec4(pos, 0.0, 1.0); }
                """);
        int fragment = shader(GL_FRAGMENT_SHADER, """
                #version 330 core
                in vec2 uv;
                uniform sampler2D imageTex;
                out vec4 color;
                void main() { color = texture(imageTex, uv); }
                """);
        int program = value("glCreateProgram", GlCallsiteDispatch::glCreateProgram);
        for (int shader : new int[]{vertex, fragment}) {
            run("glAttachShader", () -> glAttachShader(program, shader), program, shader);
        }
        run("glLinkProgram", () -> glLinkProgram(program), program);
        var linked = stack.ints(0);
        run("glGetProgramiv", () -> glGetProgramiv(program, GL_LINK_STATUS, linked), program, GL_LINK_STATUS, memAddress(linked));
        if (linked.get(0) != GL_TRUE) throw new AssertionError(glGetProgramInfoLog(program));
        run("glUseProgram", () -> glUseProgram(program), program);
        require(query(GL_CURRENT_PROGRAM) == program, "current program");
        error(0, "program");
        int vao = gen("glGenVertexArrays", GlCallsiteDispatch::glGenVertexArrays);
        int vbo = gen("glGenBuffers", GlCallsiteDispatch::glGenBuffers);
        int ebo = gen("glGenBuffers", GlCallsiteDispatch::glGenBuffers);
        run("glBindVertexArray", () -> glBindVertexArray(vao), vao);
        run("glBindBuffer", () -> glBindBuffer(GL_ARRAY_BUFFER, vbo), GL_ARRAY_BUFFER, vbo);
        var vertices = stack.floats(-1,-1, 1,-1, 1,1, -1,1);
        run("glBufferData", () -> glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW),
                GL_ARRAY_BUFFER, 32, memAddress(vertices), GL_STATIC_DRAW);
        run("glVertexAttribPointer", () -> glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0L), 0, 2, GL_FLOAT, 0, 8, 0);
        run("glEnableVertexAttribArray", () -> glEnableVertexAttribArray(0), 0);
        run("glBindBuffer", () -> glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo), GL_ELEMENT_ARRAY_BUFFER, ebo);
        short[] indices = {0,0,0,0,0,0, 0,1,2,2,3,0};
        run("glBufferData", () -> glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices, GL_STATIC_DRAW),
                GL_ELEMENT_ARRAY_BUFFER, 24, memAddress(stack.shorts(indices)), GL_STATIC_DRAW);
        require(query(GL_VERTEX_ARRAY_BINDING) == vao && query(GL_ELEMENT_ARRAY_BUFFER_BINDING) == ebo, "VAO/EBO");
        run("glViewport", () -> glViewport(0, 0, 8, 8), 0, 0, 8, 8);
        for (int cap : new int[]{GL_DEPTH_TEST, GL_SCISSOR_TEST, GL_CULL_FACE, GL_BLEND}) {
            run("glDisable", () -> glDisable(cap), cap);
        }
        run("glClearColor", () -> glClearColor(0, 0, 0, 0), 0, 0, 0, 0);
        run("glClear", () -> glClear(GL_COLOR_BUFFER_BIT), GL_COLOR_BUFFER_BIT);
        error(0, "clear");
        run("glDrawElements", () -> glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_SHORT, 12L), GL_TRIANGLES, 6, GL_UNSIGNED_SHORT, 12);
        error(0, "draw");
        run("glDrawElements", () -> glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_SHORT, 14L), GL_TRIANGLES, 6, GL_UNSIGNED_SHORT, 14);
        error(GL_INVALID_OPERATION, "EBO range");
        error(0, "EBO error consumed");
        var pixels = stack.calloc(256);
        run("glReadPixels", () -> glReadPixels(0, 0, 8, 8, GL_RGBA, GL_UNSIGNED_BYTE, pixels),
                0, 0, 8, 8, GL_RGBA, GL_UNSIGNED_BYTE, memAddress(pixels));
        error(0, "read");
        byte[] bytes = new byte[256];
        pixels.get(0, bytes);
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
            int expected = texels.getInt(4 * ((y / 4) * 2 + x / 4));
            require(pixels.getInt(4 * (8 * y + x)) == expected, route + " unexpected pixel " + x + "," + y);
        }
        query(-1);
        error(GL_INVALID_ENUM, "invalid enum");
        error(0, "consumed");
        glUseProgram(0);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glBindVertexArray(0);
        glDeleteVertexArrays(vao);
        glDeleteBuffers(vbo);
        glDeleteBuffers(ebo);
        glDeleteProgram(program);
        glDeleteShader(vertex);
        glDeleteShader(fragment);
        glDeleteFramebuffers(fbo);
        glDeleteTextures(source);
        glDeleteTextures(target);
        return bytes;
    }
}
