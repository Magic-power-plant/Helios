package net.vulkanmod.gpu.backend;

import net.vulkanmod.gpu.ComputeDispatch;
import net.vulkanmod.gpu.CommandEncoder.ClearColor;
import net.vulkanmod.gpu.GpuTexture;
import net.vulkanmod.gpu.GpuTextureView;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

public interface CommandEncoderBackend {
    /** {@code colorTexture == null} means the currently bound framebuffer. */
    RenderPassBackend createRenderPass(List<GpuTextureView> colorTextures, List<OptionalInt> clearColors,
                                       @Nullable GpuTextureView depthTexture, OptionalDouble clearDepth);

    /** Backends supporting floating-point clears override this to avoid ARGB quantisation. */
    default RenderPassBackend createRenderPassWithFloatColors(List<GpuTextureView> colorTextures,
                                                             List<Optional<ClearColor>> clearColors,
                                                             @Nullable GpuTextureView depthTexture,
                                                             OptionalDouble clearDepth) {
        return createRenderPass(colorTextures, toArgbClears(clearColors), depthTexture, clearDepth);
    }

    default void generateMipmaps(GpuTexture texture) {
        throw new UnsupportedOperationException("Mipmap generation is not supported by this command encoder backend");
    }

    default void resolveTexture(GpuTexture source, GpuTexture destination) {
        throw new UnsupportedOperationException("Multisample resolve is not supported by this command encoder backend");
    }

    static List<OptionalInt> toArgbClears(List<Optional<ClearColor>> clearColors) {
        List<OptionalInt> result = new ArrayList<>(clearColors.size());
        for (Optional<ClearColor> clear : clearColors) {
            if (clear.isPresent()) {
                result.add(OptionalInt.of(clear.get().toArgb()));
            } else {
                result.add(OptionalInt.empty());
            }
        }
        return result;
    }

    static List<Optional<ClearColor>> toFloatClears(List<OptionalInt> clearColors) {
        List<Optional<ClearColor>> result = new ArrayList<>(clearColors.size());
        for (OptionalInt clear : clearColors) {
            if (clear.isPresent()) {
                result.add(Optional.of(ClearColor.fromArgb(clear.getAsInt())));
            } else {
                result.add(Optional.empty());
            }
        }
        return result;
    }

    default void dispatch(ComputeDispatch dispatch) {
        throw new UnsupportedOperationException("Compute dispatch is not supported by this command encoder backend");
    }
}
