package net.vulkanmod.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.vulkanmod.shaderpack.ShaderPackManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.io.BufferedReader;
import java.io.StringReader;

/** Lets vanilla ShaderInstance construction read core shader files from the selected Helios shaderpack. */
@Mixin(ShaderInstance.class)
public abstract class ShaderInstanceResourceMixin {
    @WrapOperation(
            method = "<init>(Lnet/minecraft/server/packs/resources/ResourceProvider;Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/blaze3d/vertex/VertexFormat;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/packs/resources/ResourceProvider;openAsReader(Lnet/minecraft/resources/ResourceLocation;)Ljava/io/BufferedReader;"))
    private BufferedReader vulkanmod$useShaderPackResources(ResourceProvider provider, ResourceLocation location,
                                                             Operation<BufferedReader> original) throws Throwable {
        RenderSystem.assertOnRenderThread();
        String packSource = ShaderPackManager.readActiveSource(location);
        if (packSource != null) {
            return new BufferedReader(new StringReader(packSource));
        }
        return original.call(provider, location);
    }
}
