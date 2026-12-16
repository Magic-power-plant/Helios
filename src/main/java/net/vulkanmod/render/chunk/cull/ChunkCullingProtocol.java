package net.vulkanmod.render.chunk.cull;

import org.joml.Matrix4fc;
import org.joml.Vector4f;

import java.nio.ByteBuffer;

/** Native-endian std430 contract shared with chunk_cull.csh. All offsets are bytes. */
public final class ChunkCullingProtocol {
    public static final int GROUP_SIZE = 64;
    public static final int FACE_COUNT = 7;
    public static final int HEADER_BYTES = 16 + 6 * 16;
    public static final int FACE_OFFSET = 48;
    public static final int SECTION_BYTES = FACE_OFFSET + FACE_COUNT * 16;
    public static final int COMMAND_BYTES = 5 * Integer.BYTES;
    public static final int UNDEFINED_BIT = 1 << QuadFacing.UNDEFINED.ordinal();

    private ChunkCullingProtocol() {}

    public static int visibleFaces(double x, double y, double z, int sx, int sy, int sz) {
        int mask = UNDEFINED_BIT;
        if (x >= sx) mask |= 1 << QuadFacing.X_POS.ordinal();
        if (y >= sy) mask |= 1 << QuadFacing.Y_POS.ordinal();
        if (z >= sz) mask |= 1 << QuadFacing.Z_POS.ordinal();
        if (x < sx + 16) mask |= 1 << QuadFacing.X_NEG.ordinal();
        if (y < sy + 16) mask |= 1 << QuadFacing.Y_NEG.ordinal();
        if (z < sz + 16) mask |= 1 << QuadFacing.Z_NEG.ordinal();
        return mask;
    }

    /** Snapshot the shifted graph frustum, which can outlive the camera that produced it. */
    public static final class Frustum {
        private final Vector4f[] planes = new Vector4f[6];
        private final Vector4f row = new Vector4f();
        private double x, y, z;
        private boolean ready;

        public Frustum() {
            for (int i = 0; i < planes.length; i++) planes[i] = new Vector4f();
        }

        public void capture(Matrix4fc matrix, double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
            ready = Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
            // Match FrustumIntersection.set(matrix, false) without normalizing or reordering
            // operations at the boundary. Each pair is row 3 plus/minus the corresponding axis.
            for (int axis = 0; axis < 3; axis++) {
                matrix.getRow(axis, row);
                matrix.getRow(3, planes[axis * 2]).add(row);
                matrix.getRow(3, planes[axis * 2 + 1]).sub(row);
            }
            for (var plane : planes) {
                ready &= plane.isFinite() && (plane.x != 0 || plane.y != 0 || plane.z != 0);
            }
        }

        public boolean ready() {
            return ready;
        }

        public void writeHeader(ByteBuffer data, double cameraX, double cameraY, double cameraZ, int count) {
            // Floor preserves both half-open face comparisons even next to a negative block boundary.
            data.putInt(0, (int) Math.floor(cameraX));
            data.putInt(4, (int) Math.floor(cameraY));
            data.putInt(8, (int) Math.floor(cameraZ));
            data.putInt(12, count);
            for (int i = 0; i < planes.length; i++) planes[i].get(16 + i * 16, data);
        }

        public int writeSection(ByteBuffer data, int section, int sx, int sy, int sz, int faces, int firstCommand) {
            int base = HEADER_BYTES + section * SECTION_BYTES;
            data.putInt(base, sx).putInt(base + 4, sy).putInt(base + 8, sz).putInt(base + 12, faces);
            data.putFloat(base + 16, (float) (sx - x));
            data.putFloat(base + 20, (float) (sy - y));
            data.putFloat(base + 24, (float) (sz - z));
            data.putInt(base + 28, firstCommand);
            data.putFloat(base + 32, (float) (sx + 16 - x));
            data.putFloat(base + 36, (float) (sy + 16 - y));
            data.putFloat(base + 40, (float) (sz + 16 - z));
            return base + FACE_OFFSET;
        }

        /** Exercise plane rejection even when every real section passed the graph's coarse cull. */
        public void writeOutsideProbe(ByteBuffer data, int section, int firstCommand) {
            int base = writeSection(data, section, 0, 0, 0, UNDEFINED_BIT, firstCommand);
            Vector4f near = row.set(planes[Matrix4fc.PLANE_NZ]).normalize3();
            float distance = -near.w - 64.0f;
            for (int axis = 0; axis < 3; axis++) {
                float minimum = near.get(axis) * distance;
                data.putFloat(base - 32 + axis * 4, minimum);
                data.putFloat(base - 16 + axis * 4, minimum + 16);
            }
            writeFace(data, base, QuadFacing.UNDEFINED.ordinal(), 6, -1, 0, 1);
        }
    }

    public static void writeFace(ByteBuffer data, int faceBase, int face, int indices, int firstIndex,
                                 int vertexOffset, int firstInstance) {
        int offset = faceBase + face * 16;
        data.putInt(offset, indices).putInt(offset + 4, firstIndex == -1 ? 0 : firstIndex);
        data.putInt(offset + 8, vertexOffset).putInt(offset + 12, firstInstance);
    }

    public static boolean matches(ByteBuffer data, int faceOffset, ByteBuffer commands, int command, boolean visible) {
        int offset = command * COMMAND_BYTES;
        return commands.getInt(offset) == data.getInt(faceOffset)
                && commands.getInt(offset + 4) == (visible ? 1 : 0)
                && commands.getInt(offset + 8) == data.getInt(faceOffset + 4)
                && commands.getInt(offset + 12) == data.getInt(faceOffset + 8)
                && commands.getInt(offset + 16) == data.getInt(faceOffset + 12);
    }
}
