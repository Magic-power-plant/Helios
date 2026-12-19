package net.vulkanmod.integration.littletiles;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.RenderType;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Restores the LittleTiles callbacks that Helios bypasses with its custom section renderer. */
public final class LittleTilesCompat {
    private static final System.Logger LOG = System.getLogger("Helios");
    private static Field animationHandlerField;
    private static Method compileChunks;
    private static Method resortTransparency;
    private static boolean resolved;
    private static volatile boolean disabled;
    private static boolean hasSortPosition = true;
    private static double sortX;
    private static double sortY;
    private static double sortZ;

    private LittleTilesCompat() {
    }

    public static void compileChunks(Camera camera) {
        if (disabled || camera == null) return;
        Object handler = handler();
        Method method = compileChunks();
        if (handler == null || method == null || disabled) return;
        try {
            method.invoke(handler, camera);
        } catch (IllegalAccessException | InvocationTargetException failure) {
            fail("compileChunks", failure);
        }
    }

    public static void resortTransparency(RenderType renderType, double camX, double camY, double camZ) {
        if (disabled || renderType == null) return;
        Object handler = handler();
        Method method = resortTransparency();
        if (handler == null || method == null || disabled) return;
        if (hasSortPosition) {
            double dx = camX - sortX;
            double dy = camY - sortY;
            double dz = camZ - sortZ;
            if (dx * dx + dy * dy + dz * dz <= 1.0D) return;
        }
        hasSortPosition = true;
        sortX = camX;
        sortY = camY;
        sortZ = camZ;
        try {
            method.invoke(handler, renderType, camX, camY, camZ);
        } catch (IllegalAccessException | InvocationTargetException failure) {
            fail("resortTransparency", failure);
        }
    }

    private static Object handler() {
        resolve();
        if (animationHandlerField == null) return null;
        try {
            return animationHandlerField.get(null);
        } catch (IllegalAccessException failure) {
            fail("ANIMATION_HANDLER", failure);
            return null;
        }
    }

    private static Method compileChunks() {
        resolve();
        return compileChunks;
    }

    private static Method resortTransparency() {
        resolve();
        return resortTransparency;
    }

    private static synchronized void resolve() {
        if (resolved || disabled) return;
        Field field;
        Method compile;
        Method resort;
        try {
            Class<?> client = Class.forName("team.creative.littletiles.client.LittleTilesClient");
            Class<?> handler = Class.forName("team.creative.littletiles.client.level.LittleAnimationHandlerClient");
            field = client.getField("ANIMATION_HANDLER");
            compile = handler.getMethod("compileChunks", Camera.class);
            resort = handler.getMethod("resortTransparency", RenderType.class,
                    double.class, double.class, double.class);
        } catch (ReflectiveOperationException | LinkageError failure) {
            resolved = true;
            disabled = true;
            LOG.log(System.Logger.Level.WARNING, "LittleTiles animation compatibility is unavailable", failure);
            return;
        }
        animationHandlerField = field;
        compileChunks = compile;
        resortTransparency = resort;
        resolved = true;
    }

    private static void fail(String operation, ReflectiveOperationException failure) {
        disabled = true;
        Throwable cause = failure instanceof InvocationTargetException && failure.getCause() != null
                ? failure.getCause() : failure;
        LOG.log(System.Logger.Level.ERROR, "LittleTiles " + operation + " compatibility failed", cause);
    }
}
