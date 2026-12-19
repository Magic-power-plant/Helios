package net.vulkanmod.integration.avaritia;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Caches the immutable hemisphere model parsed by Re-Avaritia's Gaping Void renderer. */
public final class AvaritiaModelCache {
    private static final System.Logger LOG = System.getLogger("Helios");
    private static final Object LOCK = new Object();
    private static Key currentKey;
    private static Map<String, Object> currentValue;
    private static final AtomicBoolean WARNED = new AtomicBoolean();

    private AvaritiaModelCache() {
    }

    public static Map<String, Object> parse(Object parser, Operation<Map<String, Object>> original) {
        Key key;
        try {
            key = key(parser);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            warn(failure);
            return original.call();
        }
        synchronized (LOCK) {
            if (key.equals(currentKey) && currentValue != null) return currentValue;
            Map<String, Object> parsed = original.call();
            if (parsed != null) {
                currentKey = key;
                currentValue = parsed;
            }
            return parsed;
        }
    }

    public static void clear() {
        synchronized (LOCK) {
            currentKey = null;
            currentValue = null;
        }
    }

    private static Key key(Object parser) throws ReflectiveOperationException {
        Class<?> type = parser.getClass();
        ResourceLocation location = (ResourceLocation) field(type, "location").get(parser);
        Object provider = field(type, "provider").get(parser);
        if (provider == null) provider = Minecraft.getInstance().getResourceManager();
        Object vertexMode = field(type, "vertexMode").get(parser);
        Object coordSystem = field(type, "coordSystem").get(parser);
        boolean ignoreMtl = field(type, "ignoreMtl").getBoolean(parser);
        return new Key(location, provider, vertexMode, coordSystem, ignoreMtl);
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void warn(Exception failure) {
        if (!WARNED.compareAndSet(false, true)) return;
        LOG.log(System.Logger.Level.WARNING, "Re-Avaritia model cache is unavailable; parsing every frame", failure);
    }

    private record Key(ResourceLocation location, Object provider, Object vertexMode,
                       Object coordSystem, boolean ignoreMtl) {
    }
}
