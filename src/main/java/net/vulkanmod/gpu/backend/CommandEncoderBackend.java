package net.vulkanmod.gpu.backend;

import net.vulkanmod.gpu.GpuTextureView;
import org.jetbrains.annotations.Nullable;

import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.List;

public interface CommandEncoderBackend {
    /** {@code colorTexture == null} means the currently bound framebuffer. */
    RenderPassBackend createRenderPass(List<GpuTextureView> colorTextures, List<OptionalInt> clearColors,
                                       @Nullable GpuTextureView depthTexture, OptionalDouble clearDepth);
}
