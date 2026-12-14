package net.vulkanmod.integration.opengl;

import net.vulkanmod.vulkan.VRenderSystem;
import org.joml.Matrix4d;

import java.nio.FloatBuffer;
import java.util.*;

/** Render-thread compatibility context. Display lists retain immutable arguments and resolve state at replay. */
final class GlLegacy {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    static GlLegacy context = new GlLegacy();

    private final Map<Integer, Deque<Matrix4d>> matrices = new HashMap<>();
    private final Map<Integer, List<Runnable>> lists = new HashMap<>();
    private final Set<Integer> reserved = new HashSet<>();
    private final Set<Integer> enabled = new HashSet<>();
    private final List<float[]> vertices = new ArrayList<>();
    private int mode = 0x1700;
    private int primitive = -1, list, listMode, depth;
    private List<Runnable> recording;
    private boolean compilingBegin;
    private float[] color = {1, 1, 1, 1}, normal = {0, 0, 1}, uv = {0, 0, 0, 1};
    int shade = 0x1D01, alpha = 0x207, environment = 0x2100, fogMode = 0x800;
    float reference, fogStart, fogEnd = 1, density = 1;
    float[] fogColor = new float[4];
    final GlLegacyDraw renderer = new GlLegacyDraw();

    private GlLegacy() {
        for (int stack = 0x1700; stack <= 0x1702; stack++) {
            matrices.put(stack, new ArrayDeque<>(List.of(new Matrix4d())));
        }
    }

    static void shutdown() {
        context.renderer.close();
        context = new GlLegacy();
    }

    boolean allow(String function) {
        if (!inside()) return true;
        if (function.equals("glEnd") || function.equals("glCallList") || function.startsWith("glColor3")
                || function.startsWith("glColor4") || function.startsWith("glNormal")
                || function.startsWith("glTexCoord") || function.startsWith("glVertex") && !function.startsWith("glVertexAttrib"))
            return true;
        invalid();
        return false;
    }

    private boolean compatible() {
        return primitive >= 0 || recording != null || depth > 0
                || WALKER.walk(frames -> frames.anyMatch(f -> f.getDeclaringClass().isAnnotationPresent(GlLegacyEntry.class)));
    }

    private static void error(int code) { VRenderSystem.getCompatState().errors().record(code); }
    private static void invalid() { error(0x502); }

    boolean inside() { return primitive >= 0 || compilingBegin; }

    private boolean outside() {
        if (inside() || !compatible()) { invalid(); return false; }
        return true;
    }

    private void command(Runnable command) {
        if (!compatible()) { invalid(); return; }
        if (recording != null && depth == 0) {
            recording.add(command);
            if (listMode == 0x1300) return;
        }
        command.run();
    }

    void state(Runnable action) {
        if (inside()) { invalid(); return; }
        command(() -> {
            if (primitive >= 0) invalid();
            else action.run();
        });
    }

    boolean capture(Runnable action) {
        if (inside()) { invalid(); return true; }
        if (recording == null || depth > 0) return false;
        state(action);
        return true;
    }

    boolean capability(int cap) {
        return switch (cap) {
            case 0xDE1, 0xB50, 0x4000, 0xB60, 0xBC0, 0xBA1, 0xB57 -> compatible();
            default -> false;
        };
    }

    void enable(int cap, boolean value) {
        state(() -> {
            if (value) enabled.add(cap);
            else enabled.remove(cap);
        });
    }

    boolean enabled(int cap) { return enabled.contains(cap); }

    void matrixMode(int value) {
        state(() -> {
            if (matrices.containsKey(value)) mode = value;
            else error(0x500);
        });
    }

    private int limit(int stack) { return stack == 0x1700 ? 32 : 2; }
    Matrix4d matrix(int stack) { return matrices.get(stack).element(); }

    void push() {
        state(() -> {
            var stack = matrices.get(mode);
            if (stack.size() >= limit(mode)) error(0x503);
            else stack.push(new Matrix4d(stack.element()));
        });
    }

    void pop() {
        state(() -> {
            var stack = matrices.get(mode);
            if (stack.size() == 1) error(0x504);
            else stack.pop();
        });
    }

    void matrix(Matrix4d value, boolean multiply) {
        state(() -> {
            if (multiply) matrix(mode).mul(value);
            else matrix(mode).set(value);
        });
    }

    void matrix(FloatBuffer values, boolean multiply) {
        if (!compatible()) { invalid(); return; }
        if (values == null || values.remaining() < 16) { error(0x501); return; }
        double[] data = new double[16];
        for (int i = 0; i < 16; i++) data[i] = values.get(values.position() + i);
        matrix(new Matrix4d().set(data), multiply);
    }

    void rotate(double angle, double x, double y, double z) {
        double length = Math.sqrt(x*x + y*y + z*z);
        if (length != 0) matrix(new Matrix4d().rotation(Math.toRadians(angle), x/length, y/length, z/length), true);
    }

    void ortho(double left, double right, double bottom, double top, double near, double far) {
        if (left == right || top == bottom || near == far) { error(0x501); return; }
        matrix(new Matrix4d().setOrtho(left, right, bottom, top, near, far), true);
    }

    GlQueryValues query(int pname) {
        if (!compatible()) return null;
        return switch (pname) {
            case 0xBA0 -> GlQueryValues.integers(mode);
            case 0xBA3, 0xBA4, 0xBA5 -> GlQueryValues.integers(matrices.get(pname - 0xBA3 + 0x1700).size());
            case 0xBA6, 0xBA7, 0xBA8 -> GlQueryValues.real(matrix(pname - 0xBA6 + 0x1700).get(new double[16]));
            case 0xD36 -> GlQueryValues.integers(32);
            case 0xD38, 0xD39 -> GlQueryValues.integers(2);
            case 0xB31 -> GlQueryValues.integers(64);
            case 0xB00 -> GlQueryValues.normalized(color[0], color[1], color[2], color[3]);
            case 0xB02 -> GlQueryValues.real(normal[0], normal[1], normal[2]);
            case 0xB03 -> GlQueryValues.real(uv[0], uv[1], uv[2], uv[3]);
            case 0xB54 -> GlQueryValues.integers(shade);
            case 0xB33 -> GlQueryValues.integers(list);
            case 0xB30 -> GlQueryValues.integers(listMode);
            default -> capability(pname) ? GlQueryValues.integers(enabled(pname) ? 1 : 0) : null;
        };
    }

    void begin(int value) {
        if (inside()) { invalid(); return; }
        if (value < 0 || value > 9) { error(0x500); return; }
        if (recording != null && depth == 0) compilingBegin = true;
        command(() -> {
            if (primitive >= 0) { invalid(); return; }
            primitive = value;
            vertices.clear();
        });
    }

    void color(float r, float g, float b, float a) { command(() -> color = new float[]{r,g,b,a}); }
    void normal(float x, float y, float z) { command(() -> normal = new float[]{x,y,z}); }
    void texCoord(float s, float t) { command(() -> uv = new float[]{s,t,0,1}); }

    void vertex(float x, float y, float z, float w) {
        command(() -> {
            if (primitive < 0) { invalid(); return; }
            vertices.add(new float[]{x,y,z,w, color[0],color[1],color[2],color[3],
                    normal[0],normal[1],normal[2],0, uv[0],uv[1],uv[2],uv[3]});
        });
    }

    void end() {
        if (recording != null && depth == 0) {
            if (!compilingBegin) { invalid(); return; }
            compilingBegin = false;
        }
        command(() -> {
            if (primitive < 0) { invalid(); return; }
            int complete = primitive;
            primitive = -1;
            try { renderer.draw(this, complete, vertices); }
            finally { vertices.clear(); }
        });
    }

    int genLists(int count) {
        if (!outside()) return 0;
        if (count < 0) { error(0x501); return 0; }
        if (count == 0) return 0;
        // This implementation has a finite in-memory name table. Report allocation
        // failure as glGenLists does when no range can be reserved, without
        // manufacturing GL_OUT_OF_MEMORY for a valid count.
        if (count > 1 << 20) return 0;
        int first = 1;
        for (int i = 0; i < count; i++) {
            if (reserved.contains(first + i)) {
                first += i + 1;
                i = -1;
            }
        }
        for (int i = 0; i < count; i++) reserved.add(first + i);
        return first;
    }

    void newList(int id, int compile) {
        if (!outside()) return;
        if (recording != null) { invalid(); return; }
        if (id == 0) { error(0x501); return; }
        if (compile != 0x1300 && compile != 0x1301) { error(0x500); return; }
        list = id;
        listMode = compile;
        recording = new ArrayList<>();
    }

    void endList() {
        if (recording == null || inside()) { invalid(); return; }
        lists.put(list, List.copyOf(recording));
        reserved.add(list);
        list = listMode = 0;
        recording = null;
    }

    boolean isList(int id) { return outside() && lists.containsKey(id); }

    void deleteLists(int first, int count) {
        if (!outside()) return;
        if (count < 0) { error(0x501); return; }
        reserved.removeIf(id -> Integer.compareUnsigned(id - first, count) < 0);
        lists.keySet().removeIf(id -> Integer.compareUnsigned(id - first, count) < 0);
    }

    void callList(int id) {
        command(() -> {
            if (depth >= 64) { error(0x503); return; }
            depth++;
            try { for (Runnable action : lists.getOrDefault(id, List.of())) action.run(); }
            finally { depth--; }
        });
    }

    void shadeModel(int value) {
        state(() -> {
            if (value == 0x1D00 || value == 0x1D01) shade = value;
            else error(0x500);
        });
    }

    void alphaFunc(int function, float value) {
        state(() -> {
            if (function < 0x200 || function > 0x207) { error(0x500); return; }
            alpha = function;
            reference = Math.min(1, Math.max(0, value));
        });
    }

    void texEnv(int target, int pname, int value) {
        state(() -> {
            if (target != 0x2300 || pname != 0x2200 || value != 0x2100 && value != 0x1E01 && value != 0x104)
                error(0x500);
            else environment = value;
        });
    }

    void fog(int pname, float value) {
        state(() -> {
            switch (pname) {
                case 0xB62 -> { if (value < 0) error(0x501); else density = value; }
                case 0xB63 -> fogStart = value;
                case 0xB64 -> fogEnd = value;
                case 0xB65 -> {
                    if (value == 0x2601 || value == 0x800 || value == 0x801) fogMode = (int) value;
                    else error(0x500);
                }
                default -> error(0x500);
            }
        });
    }
}
