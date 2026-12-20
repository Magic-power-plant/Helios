package net.vulkanmod.shaderpack;

import java.io.IOException;

/** Isolated ProgramSet resource boundary used by ShaderSources compilation tests. */
public final class ShaderPack {
    private ShaderPack() {
    }

    public static final class View {
        public String resolveResourcePath(String path) {
            return path;
        }

        public boolean contains(String path) {
            return false;
        }

        public String read(String path) throws IOException {
            throw new IOException("No shaderpack view resource " + path);
        }
    }
}
