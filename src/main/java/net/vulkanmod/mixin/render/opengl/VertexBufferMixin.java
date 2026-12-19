package net.vulkanmod.mixin.render.opengl;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.vulkanmod.render.LegacyGpuRouting;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VertexBuffer.class)
public abstract class VertexBufferMixin {
    @Shadow private VertexFormat format;
    @Shadow private int arrayObjectId;

    @Unique
    private LegacyGpuRouting.Mesh vulkanmod$mesh;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void vulkanmod$initMesh(VertexBuffer.Usage usage, CallbackInfo ci) {
        this.vulkanmod$mesh = new LegacyGpuRouting.Mesh(usage == VertexBuffer.Usage.DYNAMIC);
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glGenBuffers()I"))
    private int vulkanmod$skipGlBufferId() {
        return 0;
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glGenVertexArrays()I"))
    private int vulkanmod$skipGlVertexArrayId() {
        return 0;
    }

    /**
     * @author
     * @reason The GPU mesh owns the buffer; no vanilla GL buffer or VAO is bound.
     */
    @Overwrite
    public void bind() {
    }

    /**
     * @author
     * @reason The GPU mesh owns the buffer; no vanilla GL buffer or VAO is bound.
     */
    @Overwrite
    public static void unbind() {
    }

    /**
     * @author
     * @reason Upload into the GPU mesh instead of vanilla GL buffer objects.
     */
    @Overwrite
    public void upload(BufferBuilder.RenderedBuffer renderedBuffer) {
        try {
            if (this.arrayObjectId == -1) {
                return;
            }
            BufferBuilder.DrawState drawState = renderedBuffer.drawState();
            this.vulkanmod$mesh.upload(renderedBuffer);
            this.format = drawState.format();
        } finally {
            renderedBuffer.release();
        }
    }

    /** Runs on the render thread after vanilla's public method has queued and copied the matrices. */
    @Inject(method = "_drawWithShader", at = @At("HEAD"), cancellable = true)
    private void vulkanmod$drawWithShader(Matrix4f modelView, Matrix4f projection, ShaderInstance shader, CallbackInfo ci) {
        this.vulkanmod$mesh.drawWithShader(modelView, projection, shader);
        ci.cancel();
    }

    /**
     * @author
     * @reason Route bound-program draws through the GPU mesh.
     */
    @Overwrite
    public void draw() {
        this.vulkanmod$mesh.draw();
    }

    /**
     * @author
     * @reason Release only the GPU mesh; no vanilla GL ids were allocated.
     */
    @Overwrite
    public void close() {
        if (this.arrayObjectId == -1) {
            return;
        }
        this.arrayObjectId = -1;
        this.vulkanmod$mesh.close();
    }
}
