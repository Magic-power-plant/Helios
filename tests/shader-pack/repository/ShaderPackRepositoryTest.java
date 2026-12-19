package net.vulkanmod.shaderpack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShaderPackRepositoryTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void scansDirectoriesAndZipsInStableNameOrder() throws IOException {
        Files.createDirectories(temporaryDirectory.resolve("zeta/shaders"));
        Files.createDirectories(temporaryDirectory.resolve("alpha/shaders"));
        Path zip = temporaryDirectory.resolve("Beta.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(zip))) {
            output.putNextEntry(new ZipEntry("shaders/placeholder.txt"));
            output.write("placeholder".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        Files.writeString(temporaryDirectory.resolve("ignored.txt"), "ignored");

        ShaderPackRepository repository = new ShaderPackRepository(temporaryDirectory);

        assertEquals(List.of("alpha", "Beta", "zeta"), repository.entries().stream()
                .map(ShaderPackEntry::name).toList());
        assertSame(repository.entries().get(1), repository.resolve("Beta"));
        assertSame(repository.entries().get(1), repository.resolve("beta"));
        assertNull(repository.resolve("missing"));
        assertNull(repository.resolve("../alpha"));
        assertTrue(repository.resolve("Beta").path().equals(zip.toAbsolutePath().normalize()));
    }

    @Test
    void missingRepositoryDirectoryIsEmpty() throws IOException {
        ShaderPackRepository repository = new ShaderPackRepository(temporaryDirectory.resolve("missing"));
        assertTrue(repository.entries().isEmpty());
        assertNull(repository.resolve("anything"));
    }
}
