package net.vulkanmod.integration.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.RenderType;

/** Implemented only by the Vulkan BufferSource mixin. No global source registry is needed. */
public interface GuiBufferSourceAccess {
    GuiRenderBatchState vulkanmod$guiBatches();

    boolean vulkanmod$isIdle();

    void vulkanmod$discardBatch(RenderType type);

    boolean vulkanmod$isBatchLive(RenderType type, BufferBuilder builder);

    void vulkanmod$discardBatch(RenderType type, BufferBuilder builder);
}
