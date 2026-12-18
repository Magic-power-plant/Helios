package net.vulkanmod.vulkan.shader.layout;

import java.util.List;

public class PushConstants extends AlignedStruct {
    private final int stages;

    protected PushConstants(List<Uniform.Info> infoList, int size) {
        this(infoList, size, org.lwjgl.vulkan.VK10.VK_SHADER_STAGE_VERTEX_BIT);
    }

    protected PushConstants(List<Uniform.Info> infoList, int size, int stages) {
        super(infoList, size);
        this.stages = stages;
    }

    public int stages() {
        return stages;
    }

}
