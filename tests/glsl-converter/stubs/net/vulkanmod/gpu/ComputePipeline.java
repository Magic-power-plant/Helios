package net.vulkanmod.gpu;

import net.minecraft.resources.ResourceLocation;

/** Isolated ShaderSources boundary; compute dispatch and GPU execution are not tested here. */
public record ComputePipeline(ResourceLocation shader, ResourceLocation location) {}
