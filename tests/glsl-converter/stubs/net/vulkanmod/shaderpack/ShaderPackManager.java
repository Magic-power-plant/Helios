package net.vulkanmod.shaderpack;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;

/** Isolated GLSL converter fixture: shaderpack lifecycle is covered by the shaderPack suite. */
public final class ShaderPackManager {
    private ShaderPackManager() {
    }

    public static String loadSource(ResourceProvider resources, ResourceLocation location) throws IOException {
        try (BufferedReader reader = resources.openAsReader(location)) {
            StringBuilder result = new StringBuilder();
            char[] buffer = new char[8192];
            int read;
            while ((read = reader.read(buffer)) >= 0) {
                result.append(buffer, 0, read);
            }
            return result.toString();
        }
    }
}
