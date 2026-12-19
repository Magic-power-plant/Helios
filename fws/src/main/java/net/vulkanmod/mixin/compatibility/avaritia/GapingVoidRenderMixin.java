package net.vulkanmod.mixin.compatibility.avaritia;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.vulkanmod.integration.avaritia.AvaritiaModelCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

@Pseudo
@Mixin(targets = "committee.nova.mods.avaritia.client.render.entity.GapingVoidRender", remap = false)
public abstract class GapingVoidRenderMixin {
    @WrapOperation(
            method = "render(Lcommittee/nova/mods/avaritia/common/entity/GapingVoidEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target =
                    "Lcommittee/nova/mods/avaritia/api/client/render/model/OBJParser;parse()Ljava/util/Map;"),
            remap = false)
    private Map<String, Object> vulkanmod$cacheHemisphere(@Coerce Object parser,
                                                          Operation<Map<String, Object>> original) {
        return AvaritiaModelCache.parse(parser, original);
    }
}
