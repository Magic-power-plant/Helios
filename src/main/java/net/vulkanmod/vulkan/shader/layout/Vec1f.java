package net.vulkanmod.vulkan.shader.layout;

import net.vulkanmod.vulkan.shader.Uniforms.FloatSupplier;
import net.vulkanmod.vulkan.util.MappedBuffer;
import org.lwjgl.system.MemoryUtil;

import java.util.function.Supplier;

public class Vec1f extends Uniform {
    private FloatSupplier floatSupplier;

    public Vec1f(Info info) {
        super(info);
    }

    protected void setupSupplier() {
        if (this.info.floatSupplier != null) {
            Supplier<Float> source = this.info.floatSupplier;
            this.floatSupplier = source instanceof FloatSupplier primitive ? primitive : source::get;
            supplierChanged(source);
        } else {
            this.setSupplier(this.info.bufferSupplier);
        }
    }

    @Override
    public void setSupplier(Supplier<MappedBuffer> supplier) {
        this.floatSupplier = () -> supplier.get().getFloat(0);
        supplierChanged(supplier);
    }

    void update(long ptr) {
        float f = this.floatSupplier.getAsFloat();
        long copyStart = net.vulkanmod.dev.PerformanceProbe.start(net.vulkanmod.dev.PerformanceProbe.Cpu.UNIFORM_COPY);
        try {
        MemoryUtil.memPutFloat(ptr + this.offset, f);
        } finally { net.vulkanmod.dev.PerformanceProbe.stop(net.vulkanmod.dev.PerformanceProbe.Cpu.UNIFORM_COPY, copyStart); }
    }
}
