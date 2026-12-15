package net.vulkanmod.glredirect;

import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileModLocator;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Lets one jar carry both halves of VulkanMod. FML only discovers transformation services as top-level jars in
 * mods/, and a jar recognised as a service is excluded from mod loading. The release jar is therefore this
 * service, with the VulkanMod mod jar embedded at {@link #EMBEDDED_JAR}. This locator (loaded from the SERVICE
 * layer, like the transformation service) hands that embedded jar to FML as a normal mod file, so installing the
 * single release jar enables both the mod and automatic GL redirection.
 *
 * <p>In development the service jar has no embedded mod (the mod comes from the classpath) and this locator
 * reports nothing.
 */
public final class EmbeddedModLocator extends AbstractJarFileModLocator {
    static final String EMBEDDED_JAR = "META-INF/vulkanmod/vulkanmod-mod.jar";
    private static final Logger LOGGER = LogManager.getLogger("HeliosGLRedirect");

    @Override
    public Stream<Path> scanCandidates() {
        byte[] embedded;
        try (InputStream in = EmbeddedModLocator.class.getClassLoader().getResourceAsStream(EMBEDDED_JAR)) {
            if (in == null) return Stream.empty();
            embedded = in.readAllBytes();
        } catch (IOException e) {
            LOGGER.error("VULKANMOD_EMBEDDED_MOD unreadable", e);
            return Stream.empty();
        }
        try {
            Path target = extract(embedded);
            LOGGER.info("VULKANMOD_EMBEDDED_MOD path={} bytes={}", target, embedded.length);
            return Stream.of(target);
        } catch (IOException | NoSuchAlgorithmException e) {
            LOGGER.error("VULKANMOD_EMBEDDED_MOD extraction failed", e);
            return Stream.empty();
        }
    }

    /**
     * SecureJar needs a real file. The copy lives outside mods/ (so the mods-folder locator never sees it twice)
     * and is named by content hash, so an updated release never reuses a stale copy.
     */
    private static Path extract(byte[] embedded) throws IOException, NoSuchAlgorithmException {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(embedded);
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < 8; i++) hex.append(String.format("%02x", hash[i]));
        Path directory = FMLPaths.GAMEDIR.get().resolve(".cache").resolve("vulkanmod");
        Files.createDirectories(directory);
        Path target = directory.resolve("vulkanmod-mod-" + hex + ".jar");
        if (Files.isRegularFile(target) && Arrays.equals(Files.readAllBytes(target), embedded)) {
            return target;
        }
        Path temporary = Files.createTempFile(directory, "vulkanmod-mod-", ".tmp");
        try {
            Files.write(temporary, embedded);
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
        try (Stream<Path> old = Files.list(directory)) {
            old.filter(p -> !p.equals(target) && p.getFileName().toString().startsWith("vulkanmod-mod-"))
                    .forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                            // Still open by another running instance; removed on a later launch.
                        }
                    });
        }
        return target;
    }

    @Override
    public String name() {
        return "vulkanmod embedded mod";
    }

    @Override
    public void initArguments(Map<String, ?> arguments) {
    }
}
