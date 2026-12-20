package net.vulkanmod.render.shaderpack;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.Camera;
import net.vulkanmod.gpu.DynamicTransforms;
import net.vulkanmod.gpu.RenderPass;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.UniformType;
import net.vulkanmod.gpu.UniformValue;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Locale;

/** Supplies the common Iris uniform set and deterministic values for pack-specific uniforms. */
public final class IrisUniformBinder {
    private static final Matrix4fc IDENTITY = new Matrix4f();
    private static final Vector4f WHITE = new Vector4f(1.0F, 1.0F, 1.0F, 1.0F);
    private static final Vector3f ZERO = new Vector3f();

    private IrisUniformBinder() {
    }

    public static void bind(RenderPass pass, RenderPipeline pipeline, @Nullable DynamicTransforms transforms,
                            @Nullable Matrix4fc projection, float partialTick, float frameTimeCounter,
                            @Nullable IrisTargetManager targets, @Nullable Matrix4fc shadowModelView,
                            @Nullable Matrix4fc shadowProjection) {
        Minecraft minecraft = Minecraft.getInstance();
        DynamicTransforms values = transforms != null ? transforms : DynamicTransforms.fromRenderSystem();
        Matrix4fc projectionMatrix = projection != null ? projection : RenderSystem.getProjectionMatrix();
        for (var uniform : pipeline.uniforms().entrySet()) {
            String name = uniform.getKey();
            UniformType type = uniform.getValue();
            UniformValue value = common(name, type, minecraft, values, projectionMatrix, partialTick,
                    frameTimeCounter, targets, shadowModelView, shadowProjection);
            if (value == null) value = defaultValue(type);
            set(pass, name, coerce(value, type));
        }
    }

    public static UniformValue computeValue(String name, UniformType type, float partialTick,
                                            float frameTimeCounter, @Nullable IrisTargetManager targets,
                                            @Nullable Matrix4fc shadowModelView, @Nullable Matrix4fc shadowProjection) {
        Minecraft minecraft = Minecraft.getInstance();
        UniformValue value = common(name, type, minecraft, DynamicTransforms.fromRenderSystem(),
                RenderSystem.getProjectionMatrix(), partialTick, frameTimeCounter, targets,
                shadowModelView, shadowProjection);
        return coerce(value == null ? defaultValue(type) : value, type);
    }

    private static UniformValue common(String name, UniformType type, Minecraft minecraft,
                                       DynamicTransforms transforms, Matrix4fc projection, float partialTick,
                                       float frameTimeCounter, @Nullable IrisTargetManager targets,
                                       @Nullable Matrix4fc shadowModelView, @Nullable Matrix4fc shadowProjection) {
        return switch (normalize(name)) {
            case "modelviewmat", "modelviewmatrix", "gbuffermodelview" -> UniformValue.of(transforms.modelView());
            case "projmat", "projectionmat", "projectionmatrix", "gbufferprojection" -> UniformValue.of(projection);
            case "texturemat", "texturematrix" -> UniformValue.of(transforms.textureMatrix());
            case "colormodulator", "color" -> UniformValue.of(transforms.colorModulator());
            case "chunkoffset", "modeloffset" -> UniformValue.of(transforms.modelOffset());
            case "linewidth" -> UniformValue.of(transforms.lineWidth());
            case "gametime", "shadergametime" -> UniformValue.of(RenderSystem.getShaderGameTime());
            case "frametimecounter" -> UniformValue.of(frameTimeCounter);
            case "fogstart" -> UniformValue.of(RenderSystem.getShaderFogStart());
            case "fogend" -> UniformValue.of(RenderSystem.getShaderFogEnd());
            case "fogcolor" -> UniformValue.of(RenderSystem.getShaderFogColor());
            case "fogshape" -> UniformValue.of(RenderSystem.getShaderFogShape().getIndex());
            case "screensize" -> UniformValue.of((float) minecraft.getWindow().getWidth(),
                    (float) minecraft.getWindow().getHeight());
            case "viewwidth" -> UniformValue.of((float) minecraft.getWindow().getWidth());
            case "viewheight" -> UniformValue.of((float) minecraft.getWindow().getHeight());
            case "aspectratio" -> UniformValue.of((float) minecraft.getWindow().getWidth()
                    / (float) Math.max(1, minecraft.getWindow().getHeight()));
            case "cameraposition", "camerapos" -> UniformValue.of(cameraPosition(minecraft));
            case "previouscameraposition", "previouscamerapos" -> UniformValue.of(cameraPosition(minecraft));
            case "worldtime" -> UniformValue.of(worldTime(minecraft));
            case "worldday" -> UniformValue.of(worldDay(minecraft));
            case "day", "daytime" -> UniformValue.of(worldDay(minecraft));
            case "rainstrength" -> UniformValue.of(rainStrength(minecraft, partialTick));
            case "wetness" -> UniformValue.of(rainStrength(minecraft, partialTick));
            case "sunposition", "shadowlightposition" -> UniformValue.of(celestialPosition(minecraft, partialTick, false));
            case "moonposition" -> UniformValue.of(celestialPosition(minecraft, partialTick, true));
            case "shadowlightdirection", "shadowdirection" ->
                    UniformValue.of(celestialPosition(minecraft, partialTick, false));
            case "near", "nearplane" -> UniformValue.of(nearPlane(projection));
            case "far", "farplane" -> UniformValue.of(farPlane(projection));
            case "shadowdistance" -> UniformValue.of(128.0F);
            case "shadowinterval", "shadowintervalsize" -> UniformValue.of(8.0F);
            case "shadowtexelsize", "shadowtexelsize0" -> UniformValue.of(shadowTexelSize(targets));
            case "shadowmodelview", "shadowmodelviewmat" ->
                    UniformValue.of(shadowModelView == null ? IDENTITY : shadowModelView);
            case "shadowprojection", "shadowprojectionmat", "shadowprojmat" ->
                    UniformValue.of(shadowProjection == null ? IDENTITY : shadowProjection);
            case "shadowfade", "shadowfade0" -> UniformValue.of(1.0F);
            case "blindness" -> UniformValue.of(0.0F);
            case "darknessfactor", "darknesslightfactor" -> UniformValue.of(0.0F);
            case "minimap", "atlasminimap" -> UniformValue.of(0.0F);
            default -> null;
        };
    }

    private static Vector3f cameraPosition(Minecraft minecraft) {
        if (minecraft == null || minecraft.gameRenderer == null) return new Vector3f();
        Camera camera = minecraft.gameRenderer.getMainCamera();
        var position = camera.getPosition();
        return new Vector3f((float) position.x, (float) position.y, (float) position.z);
    }

    private static float worldTime(Minecraft minecraft) {
        ClientLevel level = minecraft == null ? null : minecraft.level;
        return level == null ? 0.0F : (float) level.getGameTime();
    }

    private static int worldDay(Minecraft minecraft) {
        ClientLevel level = minecraft == null ? null : minecraft.level;
        return level == null ? 0 : (int) (level.getDayTime() / 24000L);
    }

    private static float rainStrength(Minecraft minecraft, float partialTick) {
        ClientLevel level = minecraft == null ? null : minecraft.level;
        return level == null ? 0.0F : level.getRainLevel(partialTick);
    }

    private static Vector3f celestialPosition(Minecraft minecraft, float partialTick, boolean moon) {
        ClientLevel level = minecraft == null ? null : minecraft.level;
        float angle = level == null ? 0.0F : level.getSunAngle(partialTick);
        float x = (float) Math.cos(angle);
        float y = (float) Math.sin(angle);
        if (moon) {
            x = -x;
            y = -y;
        }
        return new Vector3f(x, y, 0.0F).normalize();
    }

    private static float nearPlane(Matrix4fc projection) {
        Matrix4f matrix = new Matrix4f(projection);
        float c = matrix.m22() - 1.0F;
        float d = matrix.m32();
        if (Math.abs(c) < 1.0e-6F || Math.abs(d) < 1.0e-6F) return 0.05F;
        float near = d / c;
        return Float.isFinite(near) && near > 0.0F ? near : 0.05F;
    }

    private static float farPlane(Matrix4fc projection) {
        Matrix4f matrix = new Matrix4f(projection);
        float c = matrix.m22() + 1.0F;
        float d = matrix.m32();
        if (Math.abs(c) < 1.0e-6F || Math.abs(d) < 1.0e-6F) return 1024.0F;
        float far = d / c;
        return Float.isFinite(far) && far > 0.0F ? far : 1024.0F;
    }

    private static float[] shadowTexelSize(@Nullable IrisTargetManager targets) {
        if (targets == null) return new float[] {1.0F / 2048.0F, 1.0F / 2048.0F};
        IrisTargetManager.Target target = targets.get("shadowtex0");
        if (target == null) return new float[] {1.0F / 2048.0F, 1.0F / 2048.0F};
        return new float[] {1.0F / target.width(), 1.0F / target.height()};
    }

    private static UniformValue defaultValue(UniformType type) {
        return switch (type) {
            case FLOAT -> UniformValue.of(0.0F);
            case INT -> UniformValue.of(0);
            case VEC2 -> UniformValue.of(0.0F, 0.0F);
            case VEC3 -> UniformValue.of(0.0F, 0.0F, 0.0F);
            case VEC4 -> UniformValue.of(0.0F, 0.0F, 0.0F, 1.0F);
            case MAT4 -> UniformValue.of(IDENTITY);
        };
    }

    private static UniformValue coerce(UniformValue value, UniformType type) {
        if (value.type() == type) return value;
        return switch (type) {
            case INT -> UniformValue.of(value.type() == UniformType.INT ? value.integer() : (int) component(value, 0));
            case FLOAT -> UniformValue.of(component(value, 0));
            case VEC2 -> UniformValue.of(component(value, 0), component(value, 1));
            case VEC3 -> UniformValue.of(component(value, 0), component(value, 1), component(value, 2));
            case VEC4 -> UniformValue.of(component(value, 0), component(value, 1), component(value, 2), component(value, 3));
            case MAT4 -> value.type() == UniformType.MAT4 ? value : UniformValue.of(IDENTITY);
        };
    }

    private static float component(UniformValue value, int index) {
        if (value.type() == UniformType.INT) return value.integer();
        int count = switch (value.type()) {
            case FLOAT -> 1;
            case VEC2 -> 2;
            case VEC3 -> 3;
            case VEC4, MAT4 -> 4;
            case INT -> throw new AssertionError();
        };
        return value.component(index < count ? index : count - 1);
    }

    private static void set(RenderPass pass, String name, UniformValue value) {
        switch (value.type()) {
            case INT -> pass.setUniform(name, value.integer());
            case MAT4 -> {
                float[] matrix = new float[16];
                for (int i = 0; i < matrix.length; i++) matrix[i] = value.component(i);
                pass.setUniform(name, matrix);
            }
            default -> {
                int count = switch (value.type()) {
                    case FLOAT -> 1;
                    case VEC2 -> 2;
                    case VEC3 -> 3;
                    case VEC4 -> 4;
                    default -> throw new AssertionError();
                };
                float[] values = new float[count];
                for (int i = 0; i < count; i++) values[i] = value.component(i);
                pass.setUniform(name, values);
            }
        }
    }

    private static String normalize(String name) {
        int bracket = name.indexOf('[');
        if (bracket >= 0) name = name.substring(0, bracket);
        return name.toLowerCase(Locale.ROOT).replace("_", "");
    }
}
