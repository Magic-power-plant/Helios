package net.vulkanmod.baseline.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.vulkanmod.baseline.AtlasTrial;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

@Mixin(SpriteLoader.class)
abstract class AtlasExperiment {
    @WrapMethod(method = "runSpriteSuppliers")
    private static CompletableFuture<List<SpriteContents>> batch(List<Supplier<SpriteContents>> sprites,
            Executor executor, Operation<CompletableFuture<List<SpriteContents>>> original) {
        return original.call(sprites, AtlasTrial.executor(sprites.size(), executor));
    }

    @WrapMethod(method = "loadAndStitch")
    private CompletableFuture<SpriteLoader.Preparations> measure(ResourceManager manager, ResourceLocation id,
            int mip, Executor executor, Operation<CompletableFuture<SpriteLoader.Preparations>> original) {
        long start = System.nanoTime();
        var result = original.call(manager, id, mip, executor);
        result.thenCompose(SpriteLoader.Preparations::waitForUpload)
                .thenAccept(prepared -> AtlasTrial.observe(id.toString(), start, prepared));
        return result;
    }
}
