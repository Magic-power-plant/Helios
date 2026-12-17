package net.vulkanmod.render.chunk.cull;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.vulkanmod.render.model.quad.ModelQuad;
import org.joml.Vector3fc;

/** Only accept six single-sided boundary faces with no additional, unculled geometry. */
public final class VanillaCube {
    private VanillaCube() {}

    public static boolean insideSection(Vector3fc origin) {
        return origin.x() >= 0 && origin.x() <= 15
                && origin.y() >= 0 && origin.y() <= 15
                && origin.z() >= 0 && origin.z() <= 15;
    }

    public static boolean matches(SimpleBakedModel model, BlockState state, RandomSource random) {
        if (!model.getQuads(state, null, random).isEmpty()) return false;
        for (Direction direction : Direction.values()) {
            var faces = model.getQuads(state, direction, random);
            if (faces.size() != 1) return false;
            BakedQuad face = faces.get(0);
            if (face.getDirection() != direction || !outwardFace(face.getVertices(), direction)) return false;
        }
        return true;
    }

    static boolean outwardFace(int[] vertices, Direction direction) {
        if (vertices.length != 4 * ModelQuad.VERTEX_SIZE) return false;
        int axis = switch (direction.getAxis()) {
            case X -> 0;
            case Y -> 1;
            case Z -> 2;
        };
        int sign = direction.getAxisDirection().getStep();
        int u = (axis + 1) % 3;
        int v = (axis + 2) % 3;
        int previous = 0;
        for (int i = 0; i < vertices.length; i += ModelQuad.VERTEX_SIZE) {
            float plane = Float.intBitsToFloat(vertices[i + axis]);
            float x = Float.intBitsToFloat(vertices[i + u]);
            float y = Float.intBitsToFloat(vertices[i + v]);
            if (plane != (sign > 0 ? 1 : 0) || (x != 0 && x != 1) || (y != 0 && y != 1)) return false;
            // Number the corners counterclockwise: (0,0), (1,0), (1,1), (0,1).
            // Four successive unit steps prove both 012 and 023 have the declared winding.
            int corner = y == 0 ? (int) x : 3 - (int) x;
            if (i != 0 && corner != ((previous + sign) & 3)) return false;
            previous = corner;
        }
        return true;
    }
}
