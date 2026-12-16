package net.vulkanmod.vulkan.shader;

import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;

import java.nio.ByteBuffer;
import java.nio.LongBuffer;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.VK10.*;

public class ComputePipeline extends Pipeline {
    private long computeShaderModule = 0;
    private long computePipeline = 0;
    private final int localSizeX;
    private final int localSizeY;
    private final int localSizeZ;

    ComputePipeline(Builder builder) {
        super(builder.shaderPath);
        this.buffers = builder.UBOs;
        this.storageBuffers = builder.storageBuffers;
        this.manualUBO = builder.manualUBO;
        this.imageDescriptors = builder.imageDescriptors;
        this.pushConstants = builder.pushConstants;
        this.localSizeX = builder.computeLocalSizeX;
        this.localSizeY = builder.computeLocalSizeY;
        this.localSizeZ = builder.computeLocalSizeZ;

        try (var spirv = builder.computeShaderSPIRV) {
            createDescriptorSetLayout();
            createPipelineLayout();
            computeShaderModule = createShaderModule(spirv.bytecode());
            createComputePipeline();
            createDescriptorSets(Renderer.getFramesNum());
            PIPELINES.add(this);
        } catch (RuntimeException | Error failure) {
            cleanUp();
            throw failure;
        }
    }

    public int localSizeX() {
        return localSizeX;
    }

    public int localSizeY() {
        return localSizeY;
    }

    public int localSizeZ() {
        return localSizeZ;
    }

    public void dispatch(org.lwjgl.vulkan.VkCommandBuffer commandBuffer, int frame, int groupsX, int groupsY, int groupsZ) {
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.PIPELINE_BINDS);
        { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PIPELINE);
        try { if (net.vulkanmod.dev.Phase4Commands.ENABLED) net.vulkanmod.dev.Phase4Commands.vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, computePipeline); else vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, computePipeline); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PIPELINE, commandStart); } }
        this.descriptorSets[frame].bindSets(commandBuffer, Renderer.getDrawer().getUniformBuffer(),
                VK_PIPELINE_BIND_POINT_COMPUTE);
        vkCmdDispatch(commandBuffer, Math.max(1, groupsX), Math.max(1, groupsY), Math.max(1, groupsZ));
        Renderer.getInstance().addUsedPipeline(this);
    }

    public void dispatchIndirect(org.lwjgl.vulkan.VkCommandBuffer commandBuffer, int frame, Buffer buffer, long offset) {
        net.vulkanmod.dev.PerformanceProbe.count(net.vulkanmod.dev.PerformanceProbe.Count.PIPELINE_BINDS);
        { long commandStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PIPELINE);
        try { if (net.vulkanmod.dev.Phase4Commands.ENABLED) net.vulkanmod.dev.Phase4Commands.vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, computePipeline); else vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, computePipeline); }
        finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.COMMAND_PIPELINE, commandStart); } }
        this.descriptorSets[frame].bindSets(commandBuffer, Renderer.getDrawer().getUniformBuffer(),
                VK_PIPELINE_BIND_POINT_COMPUTE);
        vkCmdDispatchIndirect(commandBuffer, buffer.getId(), offset);
        Renderer.getInstance().addUsedPipeline(this);
    }

    private void createComputePipeline() {
        try (MemoryStack stack = stackPush()) {
            ByteBuffer entryPoint = stack.UTF8("main");

            VkPipelineShaderStageCreateInfo shaderStage = VkPipelineShaderStageCreateInfo.calloc(stack);
            shaderStage.sType(VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO);
            shaderStage.stage(VK_SHADER_STAGE_COMPUTE_BIT);
            shaderStage.module(computeShaderModule);
            shaderStage.pName(entryPoint);

            VkComputePipelineCreateInfo.Buffer pipelineInfo = VkComputePipelineCreateInfo.calloc(1, stack);
            pipelineInfo.sType(VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO);
            pipelineInfo.stage(shaderStage);
            pipelineInfo.layout(pipelineLayout);
            pipelineInfo.basePipelineHandle(VK_NULL_HANDLE);
            pipelineInfo.basePipelineIndex(-1);

            LongBuffer pPipeline = stack.mallocLong(1);
            Vulkan.checkResult(vkCreateComputePipelines(DeviceManager.vkDevice, PIPELINE_CACHE, pipelineInfo, null, pPipeline),
                    "Failed to create compute pipeline " + this.name);
            this.computePipeline = pPipeline.get(0);
        }
    }

    @Override
    public void cleanUp() {
        vkDestroyShaderModule(DeviceManager.vkDevice, computeShaderModule, null);
        if (descriptorSets != null) destroyDescriptorSets();
        vkDestroyPipeline(DeviceManager.vkDevice, computePipeline, null);
        vkDestroyDescriptorSetLayout(DeviceManager.vkDevice, descriptorSetLayout, null);
        vkDestroyPipelineLayout(DeviceManager.vkDevice, pipelineLayout, null);

        PIPELINES.remove(this);
        Renderer.getInstance().removeUsedPipeline(this);
    }
}
