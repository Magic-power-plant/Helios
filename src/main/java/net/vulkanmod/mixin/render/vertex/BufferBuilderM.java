package net.vulkanmod.mixin.render.vertex;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.DefaultedVertexConsumer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.interfaces.ExtendedVertexBuilder;
import net.vulkanmod.render.vertex.format.I32_SNorm;
import net.vulkanmod.vulkan.util.ColorUtil;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

@Mixin(BufferBuilder.class)
public abstract class BufferBuilderM extends DefaultedVertexConsumer implements ExtendedVertexBuilder {

    @Shadow private boolean fastFormat;
    @Shadow private boolean fullFormat;
    @Shadow private VertexFormat format;
    @Shadow private boolean building;
    @Shadow private int elementIndex;
    @Shadow private int nextElementByte;
    @Shadow private ByteBuffer buffer;

    @Shadow public abstract void putByte(int offset, byte value);
    @Shadow public abstract void putFloat(int offset, float value);
    @Shadow public abstract void endVertex();

    @Override
    public void vertex(float x, float y, float z, int packedColor, float u, float v, int overlay, int light, int packedNormal) {
        if (this.format == DefaultVertexFormat.NEW_ENTITY) {
            this.putFloat(0, x);
            this.putFloat(4, y);
            this.putFloat(8, z);
            this.vulkanmod$putInt(12, packedColor);
            this.putFloat(16, u);
            this.putFloat(20, v);
            this.vulkanmod$putInt(24, overlay);
            this.vulkanmod$putInt(28, light);
            this.vulkanmod$putInt(32, packedNormal);
            this.nextElementByte += 36;
            this.endVertex();
            return;
        }

        this.vulkanmod$writeGenericVertex(x, y, z, packedColor, u, v, overlay, light, packedNormal);
        this.nextElementByte += this.format.getVertexSize();
        this.endVertex();
    }

    @Override
    public boolean canWriteEntityVertex() {
        return this.building && this.elementIndex == 0 && !this.defaultColorSet
                && this.format == DefaultVertexFormat.NEW_ENTITY && this.format.getVertexSize() == 36;
    }

    @Override
    public boolean canWriteParticleVertex() {
        return this.building && this.elementIndex == 0 && !this.defaultColorSet
                && this.format == DefaultVertexFormat.PARTICLE && this.format.getVertexSize() == 28;
    }

    @Override
    public void vertex(float x, float y, float z, float u, float v, int packedColor, int light) {
        this.putFloat(0, x);
        this.putFloat(4, y);
        this.putFloat(8, z);
        this.putFloat(12, u);
        this.putFloat(16, v);
        this.vulkanmod$putInt(20, packedColor);
        this.vulkanmod$putInt(24, light);
        this.nextElementByte += 28;
        this.endVertex();
    }

    /**
     * @author
     * @reason Match the reference Vulkan port's packed native int writes for the fast 1.20.1 vertex path.
     */
    @Overwrite
    public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u, float v, int overlay, int light, float normalX, float normalY, float normalZ) {
        if (this.fastFormat && this.format != DefaultVertexFormat.POSITION_TEX_COLOR) {
            this.putFloat(0, x);
            this.putFloat(4, y);
            this.putFloat(8, z);
            this.vulkanmod$putInt(12, ColorUtil.RGBA.pack(red, green, blue, alpha));
            this.putFloat(16, u);
            this.putFloat(20, v);

            int offset;
            if (this.fullFormat) {
                this.vulkanmod$putInt(24, overlay);
                offset = 28;
            } else {
                offset = 24;
            }

            this.vulkanmod$putInt(offset, light);
            this.vulkanmod$putInt(offset + 4, I32_SNorm.packNormal(normalX, normalY, normalZ));
            this.nextElementByte += offset + 8;
            this.endVertex();
            return;
        }

        ((VertexConsumer) (Object) this).vertex((double) x, (double) y, (double) z)
                .color(red, green, blue, alpha)
                .uv(u, v)
                .overlayCoords(overlay)
                .uv2(light)
                .normal(normalX, normalY, normalZ)
                .endVertex();
    }

    private void vulkanmod$putInt(int offset, int value) {
        MemoryUtil.memPutInt(MemoryUtil.memAddress(this.buffer) + this.nextElementByte + offset, value);
    }

    private void vulkanmod$writeGenericVertex(float x, float y, float z, int packedColor, float u, float v, int overlay, int light, int packedNormal) {
        int offset = 0;

        for (VertexFormatElement element : this.format.getElements()) {
            VertexFormatElement.Usage usage = element.getUsage();

            switch (usage) {
                case POSITION -> {
                    this.putFloat(offset, x);
                    this.putFloat(offset + 4, y);
                    this.putFloat(offset + 8, z);
                }
                case COLOR -> this.vulkanmod$putInt(offset, packedColor);
                case UV -> {
                    switch (element.getIndex()) {
                        case 0 -> {
                            this.putFloat(offset, u);
                            this.putFloat(offset + 4, v);
                        }
                        case 1 -> this.vulkanmod$putInt(offset, overlay);
                        case 2 -> this.vulkanmod$putInt(offset, light);
                        default -> {
                        }
                    }
                }
                case NORMAL -> this.vulkanmod$putInt(offset, packedNormal);
                case PADDING -> {
                }
                default -> {
                }
            }

            offset += element.getByteSize();
        }
    }
}
