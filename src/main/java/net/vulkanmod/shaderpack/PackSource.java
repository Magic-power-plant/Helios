package net.vulkanmod.shaderpack;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.stream.Stream;

public final class PackSource implements AutoCloseable {
    private static final int MAX_ENTRIES = 100_000;
    private static final long MAX_FILE_BYTES = 16L * 1024L * 1024L;
    private static final long MAX_TOTAL_BYTES = 256L * 1024L * 1024L;
    private static final long MAX_COMPRESSION_RATIO = 200L;

    private final Path location;
    private final FileSystem fileSystem;
    private final Path root;
    private final Path realRoot;
    private final String shaderRoot;
    private final List<String> paths;
    private final Set<String> pathSet;
    private final Map<String, String> materializedIncludes = new LinkedHashMap<>();
    private Path temporaryDirectory;
    private long totalBytesRead;
    private boolean closed;

    private PackSource(Path location, FileSystem fileSystem, Path root, Path realRoot,
                       String shaderRoot, List<String> paths) {
        this.location = location;
        this.fileSystem = fileSystem;
        this.root = root;
        this.realRoot = realRoot;
        this.shaderRoot = shaderRoot;
        this.paths = List.copyOf(paths);
        this.pathSet = Set.copyOf(paths);
    }

    public static PackSource open(Path location) throws IOException {
        Objects.requireNonNull(location, "location");
        Path normalized = location.toAbsolutePath().normalize();
        if (Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
            return openDirectory(normalized);
        }
        if (Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)) {
            return openZip(normalized);
        }
        throw new IOException("Not a shaderpack directory or ZIP: " + normalized);
    }

    public Path location() {
        return location;
    }

    public boolean isZip() {
        return fileSystem != null;
    }

    public String shaderRoot() {
        return shaderRoot;
    }

    public List<String> paths() {
        ensureOpen();
        return paths;
    }

    public boolean contains(String path) {
        ensureOpen();
        return pathSet.contains(normalize(path));
    }

    public byte[] readBytes(String path) throws IOException {
        ensureOpen();
        String normalized = normalize(path);
        Path target = resolveExisting(normalized);
        long size = Files.size(target);
        if (size < 0 || size > MAX_FILE_BYTES) {
            throw new IOException("Shaderpack file exceeds the " + MAX_FILE_BYTES + " byte limit: " + normalized);
        }
        if (size > MAX_TOTAL_BYTES - totalBytesRead) {
            throw new IOException("Shaderpack exceeds the total " + MAX_TOTAL_BYTES + " byte read limit");
        }
        byte[] bytes = Files.readAllBytes(target);
        totalBytesRead += bytes.length;
        return bytes;
    }

    public String includePath(String path) throws IOException {
        return includePath(path, UnaryOperator.identity());
    }

    public String includePath(String path, UnaryOperator<String> transform) throws IOException {
        ensureOpen();
        String normalized = normalize(path);
        Path target = resolveExisting(normalized);
        String materialized = materializedIncludes.get(normalized);
        if (materialized != null) {
            return materialized;
        }
        if (temporaryDirectory == null) {
            temporaryDirectory = Files.createTempDirectory("vulkanmod-shaderpack-");
        }
        Path temporary = Files.createTempFile(temporaryDirectory, "include-", ".glsl");
        String text = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
        Files.writeString(temporary, transform.apply(text), StandardCharsets.UTF_8,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        String result = temporary.toString();
        materializedIncludes.put(normalized, result);
        return result;
    }

    public String read(String path) throws IOException {
        return new String(readBytes(path), StandardCharsets.UTF_8);
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        try {
            if (fileSystem != null) {
                fileSystem.close();
            }
        } finally {
            deleteTemporaryDirectory();
        }
    }

    private Path resolveExisting(String normalized) throws IOException {
        if (!pathSet.contains(normalized)) {
            throw new NoSuchFileException(normalized);
        }
        String relative = normalized.substring(shaderRoot.length() + 1);
        Path target = root.resolve(relative).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("Path escapes shader root: " + normalized);
        }
        if (fileSystem == null && !target.toRealPath().startsWith(realRoot)) {
            throw new IOException("Path escapes shader root: " + normalized);
        }
        return target;
    }

    private void deleteTemporaryDirectory() throws IOException {
        if (temporaryDirectory == null) {
            return;
        }
        try (Stream<Path> stream = Files.walk(temporaryDirectory)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.delete(path);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Shaderpack source is closed");
        }
    }

    private static PackSource openDirectory(Path location) throws IOException {
        Path root = location.resolve("shaders");
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Missing shaders directory in " + location);
        }
        Path realRoot = root.toRealPath();
        List<String> paths = new ArrayList<>();
        long[] totals = {0L, 0L};
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Path::compareTo)
                    .forEach(file -> {
                        try {
                            long size = Files.size(file);
                            totals[0]++;
                            totals[1] += size;
                            checkArchiveLimits(totals[0], totals[1], size, 0L, file.toString());
                            paths.add("shaders/" + relativePath(root, file));
                        } catch (IOException failure) {
                            throw new UncheckedIOException(failure);
                        }
                    });
        }
        catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
        return new PackSource(location, null, root, realRoot, "shaders", paths);
    }

    private static PackSource openZip(Path location) throws IOException {
        final String shaderRoot;
        try {
            shaderRoot = findZipShaderRoot(location);
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid ZIP shaderpack: " + location, failure);
        }
        FileSystem fileSystem = FileSystems.newFileSystem(location, (ClassLoader) null);
        try {
            Path root = fileSystem.getPath("/" + shaderRoot);
            if (!Files.isDirectory(root)) {
                throw new IOException("Missing shaders directory in " + location);
            }
            List<String> paths = new ArrayList<>();
            long[] totals = {0L, 0L};
            try (Stream<Path> stream = Files.walk(root)) {
                stream.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                        .sorted(Path::compareTo)
                        .forEach(file -> {
                            try {
                                long size = Files.size(file);
                                totals[0]++;
                                totals[1] += size;
                                checkArchiveLimits(totals[0], totals[1], size, 0L, file.toString());
                                paths.add(shaderRoot + "/" + relativePath(root, file));
                            } catch (IOException failure) {
                                throw new UncheckedIOException(failure);
                            }
                        });
            }
            catch (UncheckedIOException failure) {
                throw failure.getCause();
            }
            return new PackSource(location, fileSystem, root, null, shaderRoot, paths);
        } catch (IOException | RuntimeException failure) {
            try {
                fileSystem.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    private static String findZipShaderRoot(Path location) throws IOException {
        Set<String> roots = new HashSet<>();
        long entryCount = 0L;
        long totalSize = 0L;
        try (ZipFile zip = new ZipFile(location.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                entryCount++;
                long size = entry.getSize();
                long compressedSize = entry.getCompressedSize();
                totalSize += Math.max(0L, size);
                checkArchiveLimits(entryCount, totalSize, size, compressedSize, entry.getName());
                String name = entry.getName();
                if (name.endsWith("/")) {
                    name = name.substring(0, name.length() - 1);
                }
                validatePath(name);
                String[] parts = name.split("/");
                for (int index = 0; index < parts.length; index++) {
                    if (!parts[index].equals("shaders")) {
                        continue;
                    }
                    if (index == 0) {
                        roots.add("shaders");
                    } else if (index == 1) {
                        roots.add(parts[0] + "/shaders");
                    } else {
                        throw new IOException("Unsupported nested shaders root in ZIP entry: " + entry.getName());
                    }
                }
            }
        }
        if (roots.isEmpty()) {
            throw new IOException("Missing shaders directory in " + location);
        }
        if (roots.size() != 1) {
            throw new IOException("Multiple shaders roots in " + location + ": " + roots);
        }
        return roots.iterator().next();
    }

    private static void checkArchiveLimits(long entries, long totalSize, long fileSize,
                                           long compressedSize, String path) throws IOException {
        if (entries > MAX_ENTRIES) {
            throw new IOException("Shaderpack exceeds the " + MAX_ENTRIES + " entry limit");
        }
        if (fileSize < 0L) {
            throw new IOException("Shaderpack entry has an unknown size: " + path);
        }
        if (fileSize > MAX_FILE_BYTES) {
            throw new IOException("Shaderpack file exceeds the " + MAX_FILE_BYTES + " byte limit: " + path);
        }
        if (totalSize > MAX_TOTAL_BYTES) {
            throw new IOException("Shaderpack exceeds the total " + MAX_TOTAL_BYTES + " byte limit");
        }
        if (compressedSize > 0L && fileSize / compressedSize > MAX_COMPRESSION_RATIO) {
            throw new IOException("Shaderpack entry exceeds the compression ratio limit: " + path);
        }
    }

    private static String normalize(String path) {
        Objects.requireNonNull(path, "path");
        validatePath(path);
        return path;
    }

    private static void validateRelative(String path) {
        validatePath(path);
    }

    private static String relativePath(Path root, Path file) {
        String separator = root.getFileSystem().getSeparator();
        String relative = root.relativize(file).toString();
        if (!"/".equals(separator)) {
            relative = relative.replace(separator, "/");
        }
        validateRelative(relative);
        return relative;
    }

    private static void validatePath(String path) {
        if (path.isEmpty() || path.indexOf('\\') >= 0 || path.indexOf('\0') >= 0
                || path.startsWith("/") || path.matches("^[A-Za-z]:.*")) {
            throw new IllegalArgumentException("Invalid shaderpack path: " + path);
        }
        String[] parts = path.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IllegalArgumentException("Invalid shaderpack path: " + path);
            }
        }
    }
}
