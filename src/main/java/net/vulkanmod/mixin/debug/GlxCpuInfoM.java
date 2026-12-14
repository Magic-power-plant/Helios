package net.vulkanmod.mixin.debug;

import com.mojang.blaze3d.platform.GLX;
import net.vulkanmod.debug.CpuInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GLX.class, remap = false)
public abstract class GlxCpuInfoM {
    @Shadow(remap = false)
    private static String cpuInfo;

    @Inject(method = "_getCpuInfo", at = @At("HEAD"), remap = false)
    private static void vulkanmod$ensureCpuInfo(CallbackInfoReturnable<String> cir) {
        // Vulkan replaces RenderSystem.initRenderer and never calls GLX._init, which normally fills this cache.
        if (cpuInfo == null) {
            cpuInfo = CpuInfo.get();
        }
    }
}
