package net.vulkanmod.mixin.render.biome;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.render.sky.BiomeColorSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Redirect(method = "getSkyColor", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 vulkanmod$sampleSkyColor(Vec3 position, CubicSampler.Vec3Fetcher fetcher, @Local BiomeManager biomes) {
        return BiomeColorSampler.sample(position,
                (x, y, z) -> biomes.getNoiseBiomeAtQuart(x, y, z).value().getSkyColor(), Vec3::fromRGB24);
    }
}
