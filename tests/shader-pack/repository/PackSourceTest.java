package net.vulkanmod.shaderpack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackSourceTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void readsDirectoryPacks() throws IOException {
        Path pack = temporaryDirectory.resolve("directory-pack");
        write(pack.resolve("shaders/program.vsh"), "void main() {}");

        try (PackSource source = PackSource.open(pack)) {
            assertFalse(source.isZip());
            assertEquals("shaders", source.shaderRoot());
            assertEquals(List.of("shaders/program.vsh"), source.paths());
            assertTrue(source.contains("shaders/program.vsh"));
            assertEquals("void main() {}", source.read("shaders/program.vsh"));
            assertThrows(IllegalArgumentException.class, () -> source.read("../program.vsh"));
        }
    }

    @Test
    void supportsRootAndSingleTopLevelZipLayouts() throws IOException {
        Path rootZip = zip("root.zip", "shaders/root.vsh", "root");
        Path nestedZip = zip("nested.zip", "Pack/shaders/nested.vsh", "nested");

        try (PackSource root = PackSource.open(rootZip)) {
            assertTrue(root.isZip());
            assertEquals("shaders", root.shaderRoot());
            assertEquals("root", root.read("shaders/root.vsh"));
        }
        try (PackSource nested = PackSource.open(nestedZip)) {
            assertTrue(nested.isZip());
            assertEquals("Pack/shaders", nested.shaderRoot());
            assertEquals("nested", nested.read("Pack/shaders/nested.vsh"));
        }
    }

    @Test
    void rejectsMissingShadersRoots() throws IOException {
        Path directory = temporaryDirectory.resolve("missing-directory");
        Files.createDirectories(directory);
        Path zip = zip("missing.zip", "readme.txt", "readme");

        assertThrows(IOException.class, () -> PackSource.open(directory));
        assertThrows(IOException.class, () -> PackSource.open(zip));
    }

    @Test
    void rejectsMultipleShadersRoots() throws IOException {
        Path zip = temporaryDirectory.resolve("multiple.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(output, "shaders/a.vsh", "a");
            entry(output, "other/shaders/b.vsh", "b");
        }

        assertThrows(IOException.class, () -> PackSource.open(zip));
    }

    @Test
    void rejectsAbsoluteParentBackslashAndZipSlipEntries() throws IOException {
        List<String> unsafe = List.of(
                "../escape.txt",
                "/absolute.txt",
                "C:/absolute.txt",
                "shaders\\escape.txt",
                "shaders/../escape.txt",
                "shaders/../../escape.txt");
        for (int index = 0; index < unsafe.size(); index++) {
            Path zip = zip("unsafe-" + index + ".zip", unsafe.get(index), "bad");
            assertThrows(IOException.class, () -> PackSource.open(zip), unsafe.get(index));
        }
    }

    @Test
    void rejectsOversizedZipEntriesBeforeLoading() throws IOException {
        Path zip = temporaryDirectory.resolve("oversized.zip");
        long size = 16L * 1024L * 1024L + 1L;
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(zip))) {
            ZipEntry entry = new ZipEntry("shaders/large.vsh");
            entry.setSize(size);
            output.putNextEntry(entry);
            byte[] chunk = new byte[8192];
            long remaining = size;
            while (remaining > 0) {
                int count = (int) Math.min(chunk.length, remaining);
                output.write(chunk, 0, count);
                remaining -= count;
            }
            output.closeEntry();
        }

        IOException failure = assertThrows(IOException.class, () -> PackSource.open(zip));
        assertTrue(failure.getMessage().contains("byte limit"), failure.getMessage());
    }

    @Test
    void closeClosesZipFileSystemAndRemovesMaterializedIncludes() throws IOException {
        Path zip = zip("close.zip", "Pack/shaders/lib/include.glsl", "include");
        Path materialized;
        try (PackSource source = PackSource.open(zip)) {
            materialized = Path.of(source.includePath("Pack/shaders/lib/include.glsl"));
            assertTrue(Files.exists(materialized));
        }

        assertFalse(Files.exists(materialized));
        try (FileSystem reopened = FileSystems.newFileSystem(zip, (ClassLoader) null)) {
            assertTrue(Files.exists(reopened.getPath("/Pack/shaders/lib/include.glsl")));
        }
    }

    private Path zip(String name, String entryName, String content) throws IOException {
        Path zip = temporaryDirectory.resolve(name);
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(output, entryName, content);
        }
        return zip;
    }

    private static void entry(ZipOutputStream output, String name, String content) throws IOException {
        output.putNextEntry(new ZipEntry(name));
        output.write(content.getBytes(StandardCharsets.UTF_8));
        output.closeEntry();
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }
}
