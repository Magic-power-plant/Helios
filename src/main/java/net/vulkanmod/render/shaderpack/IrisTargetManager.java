package net.vulkanmod.render.shaderpack;

import net.vulkanmod.gpu.CommandEncoder;
import net.vulkanmod.gpu.CommandEncoder.ClearColor;
import net.vulkanmod.gpu.FilterMode;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import net.vulkanmod.gpu.RenderPass;
import net.vulkanmod.gpu.TextureFormat;
import net.vulkanmod.shaderpack.pipeline.IrisBufferFormat;
import net.vulkanmod.shaderpack.pipeline.IrisBufferSpec;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

/** Owns Iris attachments and implements current-face reads / alternate-face writes. */
public final class IrisTargetManager implements AutoCloseable {
    private static final Logger LOGGER = LogManager.getLogger("HeliosIris");
    private static final int TEXTURE_USAGE = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
            | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;

    private final Map<String, Target> targets = new LinkedHashMap<>();
    private final GpuDevice device;
    private final GpuTexture fallbackTexture;

    private IrisTargetManager(GpuDevice device, Map<String, Target> targets, GpuTexture fallbackTexture) {
        this.device = device;
        this.targets.putAll(targets);
        this.fallbackTexture = fallbackTexture;
    }

    public static IrisTargetManager create(GpuDevice device, Iterable<IrisBufferSpec> specs, int width, int height) {
        return create(device, specs, width, height, Set.of());
    }

    public static IrisTargetManager create(GpuDevice device, Iterable<IrisBufferSpec> specs, int width, int height,
                                           Set<String> storageImages) {
        return create(device, specs, width, height, storageImages, 1);
    }

    public static IrisTargetManager create(GpuDevice device, Iterable<IrisBufferSpec> specs, int width, int height,
                                           Set<String> storageImages, int defaultSampleCount) {
        Map<String, Target> targets = new LinkedHashMap<>();
        if (specs != null) {
            for (IrisBufferSpec spec : specs) {
                Target target = createTarget(device, spec, width, height,
                        storageImages.contains(spec.name()), defaultSampleCount);
                if (targets.putIfAbsent(target.name, target) != null) {
                    target.close();
                    throw new IllegalArgumentException("Duplicate Iris buffer '" + target.name + "'");
                }
            }
        }
        GpuTexture fallback = null;
        try {
            ByteBuffer white = ByteBuffer.allocateDirect(4);
            white.put(new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}).flip();
            fallback = device.createTexture("Iris fallback sampler",
                    GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, TextureFormat.RGBA8, 1, 1);
            try (CommandEncoder encoder = device.createCommandEncoder()) {
                encoder.writeToTexture(fallback, white, 0, 0, 1, 1);
            }
            return new IrisTargetManager(device, targets, fallback);
        } catch (RuntimeException | Error failure) {
            if (fallback != null) fallback.close();
            targets.values().forEach(Target::close);
            throw failure;
        }
    }

    private static Target createTarget(GpuDevice device, IrisBufferSpec spec, int width, int height,
                                       boolean storageImage, int defaultSampleCount) {
        String name = spec.name();
        TextureFormat format = mapFormat(spec.format());
        int targetWidth = Math.max(1, (int) Math.round(width * spec.scaleX()));
        int targetHeight = Math.max(1, (int) Math.round(height * spec.scaleY()));
        boolean depth = name.startsWith("depthtex") || format.isDepth();
        boolean pingPong = !depth;
        boolean mipmap = spec.mipmap() && !depth;
        int mipLevels = mipmap ? mipLevels(targetWidth, targetHeight) : 1;
        int sampleCount = storageImage ? 1 : spec.sampleCount() > 1 ? spec.sampleCount() : defaultSampleCount;
        if (sampleCount > 1 && mipmap) {
            LOGGER.warn("Iris buffer {} requests mipmaps; disabling MSAA for that buffer", name);
            sampleCount = 1;
        }
        if (sampleCount > 1 && !device.supportsTexture(format,
                TEXTURE_USAGE | (storageImage ? GpuTexture.USAGE_STORAGE_IMAGE : 0),
                targetWidth, targetHeight, mipLevels, sampleCount)) {
            LOGGER.warn("Iris buffer {} cannot use {}x MSAA on {}; using single sample", name, sampleCount,
                    device.getBackendName());
            sampleCount = 1;
        }
        ClearColor clearColor = new ClearColor(spec.clearColor() == null ? new float[4] : spec.clearColor());

        int faces = pingPong ? 2 : 1;
        GpuTexture[] textures = new GpuTexture[faces];
        GpuTexture[] resolveTextures = sampleCount > 1 ? new GpuTexture[faces] : null;
        int usage = TEXTURE_USAGE | (storageImage ? GpuTexture.USAGE_STORAGE_IMAGE : 0);
        try {
            for (int face = 0; face < faces; face++) {
                String label = "Iris " + name + (pingPong ? (face == 0 ? " main" : " alt") : "");
                try {
                    textures[face] = device.createTexture(label, usage, format, targetWidth, targetHeight,
                            mipLevels, sampleCount);
                } catch (IllegalArgumentException unsupported) {
                    if (!mipmap || mipLevels == 1) throw unsupported;
                    LOGGER.warn("Iris buffer {} cannot allocate {} mip levels; degrading to mip level 0: {}",
                            name, mipLevels, unsupported.getMessage());
                    mipmap = false;
                    mipLevels = 1;
                    textures[face] = device.createTexture(label, usage, format, targetWidth, targetHeight, 1, 1);
                }
                GpuTexture sampled = textures[face];
                if (resolveTextures != null) {
                    resolveTextures[face] = device.createTexture(label + " resolve", usage, format,
                            targetWidth, targetHeight, mipLevels, 1);
                    sampled = resolveTextures[face];
                }
                if (depth) {
                    sampled.setTextureFilter(FilterMode.NEAREST, FilterMode.NEAREST, false);
                } else {
                    sampled.setTextureFilter(FilterMode.LINEAR, FilterMode.LINEAR, mipmap);
                }
            }
            return new Target(name, format, depth, pingPong, textures, resolveTextures,
                    spec.clear(), clearColor, mipmap);
        } catch (RuntimeException | Error failure) {
            for (GpuTexture texture : textures) {
                if (texture != null) texture.close();
            }
            if (resolveTextures != null) {
                for (GpuTexture texture : resolveTextures) {
                    if (texture != null) texture.close();
                }
            }
            throw failure;
        }
    }

    public void resetFaces() {
        targets.values().forEach(target -> target.currentFace = 0);
    }

    /** Clears each eligible attachment once at the start of the world or shadow stage. */
    public void clear(CommandEncoder encoder, Scope scope) {
        for (Target target : targets.values()) {
            boolean selected = switch (scope) {
                case WORLD -> !target.name.startsWith("shadowtex") && !target.name.startsWith("shadowcolor");
                case SHADOW -> target.name.startsWith("shadowtex") || target.name.startsWith("shadowcolor");
            };
            boolean forceDepth = target.depth && (scope == Scope.WORLD ? target.name.equals("depthtex0")
                    : target.name.equals("shadowtex0"));
            if (!selected || (!target.clear && !forceDepth)) continue;
            for (int face = 0; face < target.textures.length; face++) {
                GpuTextureView view = device.createTextureView(target.textures[face], 0, 1);
                if (target.depth) {
                    encoder.createRenderPass(() -> "Clear " + target.name, List.of(), List.of(), view,
                            OptionalDouble.of(1.0)).close();
                } else {
                    encoder.createRenderPass(() -> "Clear " + target.name, view,
                            Optional.of(target.clearColor), null, OptionalDouble.empty()).close();
                }
                if (target.resolveTextures != null) {
                    GpuTextureView resolveView = device.createTextureView(target.resolveTextures[face], 0, 1);
                    if (target.depth) {
                        encoder.createRenderPass(() -> "Clear " + target.name + " resolve", List.of(), List.of(),
                                resolveView, OptionalDouble.of(1.0)).close();
                    } else {
                        encoder.createRenderPass(() -> "Clear " + target.name + " resolve", resolveView,
                                Optional.of(target.clearColor), null, OptionalDouble.empty()).close();
                    }
                }
            }
        }
    }

    public @Nullable GpuTextureView sampleView(String name) {
        Target target = targets.get(net.vulkanmod.shaderpack.pipeline.IrisPipelineModel.canonicalBufferName(name));
        if (target == null) return null;
        GpuTexture texture = target.currentSampleTexture();
        return device.createTextureView(texture, 0, texture.mipLevels());
    }

    public @Nullable GpuTextureView writeView(String name) {
        Target target = targets.get(net.vulkanmod.shaderpack.pipeline.IrisPipelineModel.canonicalBufferName(name));
        if (target == null) return null;
        GpuTexture texture = target.pingPong ? target.textures[1 - target.currentFace] : target.currentTexture();
        return device.createTextureView(texture, 0, 1);
    }

    public @Nullable GpuTextureView depthView(String name) {
        Target target = targets.get(net.vulkanmod.shaderpack.pipeline.IrisPipelineModel.canonicalBufferName(name));
        if (target == null || !target.depth) return null;
        return device.createTextureView(target.currentTexture(), 0, 1);
    }

    public void copyCurrent(CommandEncoder encoder, String sourceName, String destinationName) {
        Target source = targets.get(net.vulkanmod.shaderpack.pipeline.IrisPipelineModel.canonicalBufferName(sourceName));
        Target destination = targets.get(net.vulkanmod.shaderpack.pipeline.IrisPipelineModel.canonicalBufferName(destinationName));
        if (source == null || destination == null || !source.depth || !destination.depth
                || source.width() != destination.width() || source.height() != destination.height()) {
            throw new IllegalArgumentException("Cannot copy Iris depth buffer " + sourceName + " -> " + destinationName);
        }
        encoder.copyTextureToTexture(source.currentSampleTexture(), destination.currentSampleTexture(),
                0, 0, 0, 0, source.width(), source.height());
    }

    public GpuTextureView fallbackView() {
        return device.createTextureView(fallbackTexture);
    }

    public void commitWrites(CommandEncoder encoder, Collection<String> names) {
        for (String name : names) {
            Target target = targets.get(name);
            if (target == null) continue;
            if (target.pingPong) target.currentFace = 1 - target.currentFace;
            if (target.resolveTextures != null) {
                encoder.resolveTexture(target.currentTexture(), target.currentSampleTexture());
            }
        }
    }

    public void generateMipmaps(CommandEncoder encoder, Collection<String> names) {
        for (String name : names) {
            Target target = targets.get(name);
            if (target == null || !target.mipmap) continue;
            encoder.generateMipmaps(target.currentSampleTexture());
        }
    }

    /** Validates that all MRT outputs exist, are colours, and have one common extent. */
    public List<String> validateOutputs(Collection<String> outputs) {
        if (outputs.isEmpty()) throw new IllegalArgumentException("Iris pass has no colour outputs");
        List<String> names = new ArrayList<>(outputs);
        Target first = targets.get(names.get(0));
        if (first == null || first.depth) throw new IllegalArgumentException("Missing colour Iris buffer " + names.get(0));
        for (int i = 1; i < names.size(); i++) {
            Target target = targets.get(names.get(i));
            if (target == null || target.depth) throw new IllegalArgumentException("Missing colour Iris buffer " + names.get(i));
            if (target.width() != first.width() || target.height() != first.height()) {
                throw new IllegalArgumentException("Iris MRT outputs differ in size: " + first.name + " and " + target.name);
            }
        }
        if (names.size() > device.maxColorAttachments()) {
            throw new UnsupportedOperationException("Iris pass needs " + names.size() + " colour attachments, but "
                    + device.getBackendName() + " supports " + device.maxColorAttachments());
        }
        return List.copyOf(names);
    }

    public @Nullable Target get(String name) {
        return targets.get(net.vulkanmod.shaderpack.pipeline.IrisPipelineModel.canonicalBufferName(name));
    }

    public Collection<Target> all() {
        return targets.values();
    }

    @Override
    public void close() {
        targets.values().forEach(Target::close);
        targets.clear();
        fallbackTexture.close();
    }

    public enum Scope { WORLD, SHADOW }

    public static final class Target {
        private final String name;
        private final TextureFormat format;
        private final boolean depth;
        private final boolean pingPong;
        private final GpuTexture[] textures;
        private final GpuTexture[] resolveTextures;
        private final boolean clear;
        private final ClearColor clearColor;
        private boolean mipmap;
        private int currentFace;

        private Target(String name, TextureFormat format, boolean depth, boolean pingPong, GpuTexture[] textures,
                       GpuTexture[] resolveTextures, boolean clear, ClearColor clearColor, boolean mipmap) {
            this.name = name;
            this.format = format;
            this.depth = depth;
            this.pingPong = pingPong;
            this.textures = textures;
            this.resolveTextures = resolveTextures;
            this.clear = clear;
            this.clearColor = clearColor;
            this.mipmap = mipmap;
        }

        public String name() { return name; }
        public TextureFormat format() { return format; }
        public boolean depth() { return depth; }
        public int width() { return textures[0].width(); }
        public int height() { return textures[0].height(); }

        private GpuTexture currentTexture() {
            return textures[currentFace];
        }

        private GpuTexture currentSampleTexture() {
            return resolveTextures == null ? currentTexture() : resolveTextures[currentFace];
        }

        private void close() {
            for (GpuTexture texture : textures) texture.close();
            if (resolveTextures != null) {
                for (GpuTexture texture : resolveTextures) texture.close();
            }
        }
    }

    private static TextureFormat mapFormat(IrisBufferFormat format) {
        return switch (format) {
            case RGBA8 -> TextureFormat.RGBA8;
            case RGBA16F -> TextureFormat.RGBA16F;
            case RGBA32F -> TextureFormat.RGBA32F;
            case RGB16F -> TextureFormat.RGB16F;
            case RG16F -> TextureFormat.RG16F;
            case R16F -> TextureFormat.R16F;
            case R11F_G11F_B10F -> TextureFormat.R11F_G11F_B10F;
            case DEPTH32F -> TextureFormat.DEPTH32F;
        };
    }

    private static int mipLevels(int width, int height) {
        return Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(width, height));
    }

}
