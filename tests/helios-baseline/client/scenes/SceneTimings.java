package net.vulkanmod.baseline.scenes;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.RenderType;
import net.vulkanmod.baseline.SceneProfile;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.vulkan.framebuffer.RenderPass;
import net.vulkanmod.vulkan.shader.ComputePipeline;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.SPIRVUtils;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.LongBuffer;

// Keep the instrumentation and the shaderc variant out of normal client launches.
@Mixin(value = SPIRVUtils.class, remap = false)
abstract class ShaderTiming {
    @Shadow private static long options;

    @Inject(method = "initCompiler", at = @At("RETURN"))
    private static void configure(CallbackInfo ci) {
        if (SceneProfile.OPTIMIZE) {
            Shaderc.shaderc_compile_options_set_optimization_level(options, Shaderc.shaderc_optimization_level_performance);
        }
    }

    @Redirect(method = "compileShader", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/util/shaderc/Shaderc;nshaderc_compile_into_spv(JJJIJJJ)J"))
    private static long compile(long compiler, long code, long length, int kind, long file, long entry, long opts) {
        long start = System.nanoTime();
        long result = Shaderc.nshaderc_compile_into_spv(compiler, code, length, kind, file, entry, opts);
        SceneProfile.shaderNs.add(System.nanoTime() - start);
        return result;
    }
}

@Mixin(value = GraphicsPipeline.class, remap = false)
abstract class GraphicsTiming {
    @Redirect(method = "createGraphicsPipeline", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/vulkan/VK10;vkCreateGraphicsPipelines(Lorg/lwjgl/vulkan/VkDevice;JLorg/lwjgl/vulkan/VkGraphicsPipelineCreateInfo$Buffer;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"))
    private int create(VkDevice device, long cache, VkGraphicsPipelineCreateInfo.Buffer info,
                       VkAllocationCallbacks allocator, LongBuffer output) {
        long start = System.nanoTime();
        int result = VK10.vkCreateGraphicsPipelines(device, cache, info, allocator, output);
        SceneProfile.pipelineNs.add(System.nanoTime() - start);
        return result;
    }
}

@Mixin(value = ComputePipeline.class, remap = false)
abstract class ComputeTiming {
    @Redirect(method = "createComputePipeline", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/vulkan/VK10;vkCreateComputePipelines(Lorg/lwjgl/vulkan/VkDevice;JLorg/lwjgl/vulkan/VkComputePipelineCreateInfo$Buffer;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"))
    private int create(VkDevice device, long cache, VkComputePipelineCreateInfo.Buffer info,
                       VkAllocationCallbacks allocator, LongBuffer output) {
        long start = System.nanoTime();
        int result = VK10.vkCreateComputePipelines(device, cache, info, allocator, output);
        SceneProfile.pipelineNs.add(System.nanoTime() - start);
        return result;
    }
}

@Mixin(value = RenderPass.class, remap = false)
abstract class PassTiming {
    @Redirect(method = "beginRenderPass", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/vulkan/VK10;vkCmdBeginRenderPass(Lorg/lwjgl/vulkan/VkCommandBuffer;Lorg/lwjgl/vulkan/VkRenderPassBeginInfo;I)V"))
    private void begin(VkCommandBuffer command, VkRenderPassBeginInfo info, int contents) {
        boolean measure = PerformanceProbe.settledSample();
        long start = System.nanoTime();
        VK10.vkCmdBeginRenderPass(command, info, contents);
        if (measure) SceneProfile.passBeginNs += System.nanoTime() - start;
    }

    @Redirect(method = "endRenderPass", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/vulkan/VK10;vkCmdEndRenderPass(Lorg/lwjgl/vulkan/VkCommandBuffer;)V"))
    private void end(VkCommandBuffer command) {
        boolean measure = PerformanceProbe.settledSample();
        long start = System.nanoTime();
        VK10.vkCmdEndRenderPass(command);
        if (measure) SceneProfile.passEndNs += System.nanoTime() - start;
    }
}

@Mixin(value = RenderType.class, priority = 900, remap = false)
abstract class BatchTiming {
    @Inject(method = "end", at = @At("HEAD"))
    private void batch(BufferBuilder builder, VertexSorting sorting, CallbackInfo ci) {
        if (builder.building() && !builder.isCurrentBatchEmpty()) {
            SceneProfile.batch((RenderType) (Object) this, builder);
        }
    }
}
